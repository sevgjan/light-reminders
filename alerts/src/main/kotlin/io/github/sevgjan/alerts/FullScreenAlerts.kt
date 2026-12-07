package io.github.sevgjan.alerts

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.provider.Settings
import android.util.Log
import com.thelightphone.sdk.LightWork
import com.thelightphone.sdk.SealedLightContext

private const val TAG = "FullScreenAlerts"
private const val CHANNEL = "alerts"
private const val NOTIFY_TAG = "alert"

/** One alert on screen: what it says, its buttons, and the tool job that hears about a button press. */
internal data class Alert(
    val id: String,
    val title: String,
    val big: String,
    val text: String,
    val actions: List<String>,
    val job: String?,
) {
    fun into(intent: Intent): Intent = intent
        .putExtra("id", id).putExtra("title", title).putExtra("big", big).putExtra("text", text)
        .putExtra("actions", actions.toTypedArray()).putExtra("job", job)

    companion object {
        fun from(intent: Intent): Alert? {
            val id = intent.getStringExtra("id") ?: return null
            return Alert(
                id = id,
                title = intent.getStringExtra("title").orEmpty(),
                big = intent.getStringExtra("big").orEmpty(),
                text = intent.getStringExtra("text").orEmpty(),
                actions = intent.getStringArrayExtra("actions")?.toList().orEmpty(),
                job = intent.getStringExtra("job"),
            )
        }
    }
}

/**
 * Entry point for tools, called from bridge/FullScreen.kt, which sideload builds swap in for the
 * tool's no-op stub.
 *
 * Buttons: SNOOZE asks for 15, 30 or 60 minutes and brings the alert back then, CLOSE just closes it, and any other
 * label is handed to the tool's [job] as input `alert_action` = "LABEL:id" before closing. When a
 * snooze with a [job] comes due, the job gets "SNOOZED:id" and decides whether to show it again.
 */
object FullScreenAlerts {
    /** Shows a full-screen alert. Returns false when it can't (no context, no permission), so the tool falls back. */
    @JvmStatic
    fun show(id: String, title: String, big: String, text: String, actions: Array<String>, job: String?): Boolean {
        val app = AlertsInit.app ?: return false
        return show(app, Alert(id, title, big, text, actions.toList(), job))
    }

    /**
     * Replaces [group]'s scheduled alerts with exact alarms, one per entry (the lists run in parallel;
     * [times] are epoch millis). An empty list clears the group. Returns false without a context.
     */
    @JvmStatic
    fun schedule(
        group: String,
        ids: List<String>,
        times: List<Long>,
        titles: List<String>,
        bigs: List<String>,
        texts: List<String>,
        actions: List<String>,
        job: String?,
    ): Boolean {
        val app = AlertsInit.app ?: return false
        val planned = ids.indices.map { i -> Planned(times[i], Alert(ids[i], titles[i], bigs[i], texts[i], actions, job)) }
        ScheduledAlerts.replace(app, group, planned)
        return true
    }

    /** Closes the alert with [id] if it is still up. */
    @JvmStatic
    fun cancel(id: String) {
        val app = AlertsInit.app ?: return
        app.getSystemService(NotificationManager::class.java).cancel(NOTIFY_TAG, id.hashCode())
        AlertActivity.close(id)
    }

    internal fun show(app: Context, alert: Alert): Boolean {
        val nm = app.getSystemService(NotificationManager::class.java)
        val canPost = nm.areNotificationsEnabled()
        val canDraw = Settings.canDrawOverlays(app)
        if (!canPost && !canDraw) return false

        val open = alert.into(Intent(app, AlertActivity::class.java))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
        val pi = PendingIntent.getActivity(app, alert.id.hashCode(), open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

        // Screen off or locked: Android opens the full-screen intent and wakes the screen (the LightsApp call path).
        if (canPost) {
            val n = Notification.Builder(app, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle(alert.title)
                .setContentText(listOf(alert.big, alert.text).filter { it.isNotBlank() }.joinToString(" · "))
                .setCategory(Notification.CATEGORY_ALARM)
                .setFullScreenIntent(pi, true)
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build()
            runCatching { nm.notify(NOTIFY_TAG, alert.id.hashCode(), n) }.onFailure { Log.w(TAG, "notify", it) }
        }
        // Screen on: Android would only show a heads-up banner, which LightOS doesn't draw. Opening the
        // activity directly works while the tool is in front, or anywhere once SYSTEM_ALERT_WINDOW is granted.
        runCatching { app.startActivity(open) }.onFailure { Log.w(TAG, "startActivity", it) }
        return true
    }

    internal fun act(app: Context, alert: Alert, action: String) {
        app.getSystemService(NotificationManager::class.java).cancel(NOTIFY_TAG, alert.id.hashCode())
        when (action) {
            "CLOSE", "DISMISS" -> Unit
            "SNOOZE:15", "SNOOZE:30", "SNOOZE:60" -> snooze(app, alert, action.substringAfter(':').toInt())
            else -> alert.job?.let { job ->
                val ok = runCatching {
                    LightWork.enqueue(SealedLightContext(app), job, mapOf("alert_action" to "$action:${alert.id}"), tag = "$job-alert-action")
                }.getOrDefault(false)
                if (!ok) Log.w(TAG, "no job $job for $action")
            }
        }
    }

    private fun snooze(app: Context, alert: Alert, minutes: Int) {
        val am = app.getSystemService(AlarmManager::class.java)
        val at = System.currentTimeMillis() + minutes * 60_000L
        val fire = PendingIntent.getBroadcast(
            app, alert.id.hashCode(), alert.into(Intent(app, SnoozeReceiver::class.java)),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        if (am.canScheduleExactAlarms()) {
            val show = PendingIntent.getActivity(
                app, alert.id.hashCode(), alert.into(Intent(app, AlertActivity::class.java)),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            am.setAlarmClock(AlarmManager.AlarmClockInfo(at, show), fire)
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, fire)
        }
    }
}

/**
 * A snooze came due. When the alert belongs to a tool job, the tool decides whether it still applies
 * (Reminders skips reminders checked off, deleted or moved meanwhile) and shows it again itself;
 * otherwise the same alert comes back.
 */
class SnoozeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val alert = Alert.from(intent) ?: return
        val app = context.applicationContext
        val job = alert.job
        val handed = job != null && runCatching {
            LightWork.enqueue(SealedLightContext(app), job, mapOf("alert_action" to "SNOOZED:${alert.id}"), tag = "$job-alert-snooze")
        }.getOrDefault(false)
        if (!handed) FullScreenAlerts.show(app, alert)
    }
}

/** Hands the module the application context at process start and creates the alert channel. */
class AlertsInit : ContentProvider() {
    override fun onCreate(): Boolean {
        val ctx = context!!.applicationContext
        app = ctx
        ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Alerts", NotificationManager.IMPORTANCE_HIGH).apply {
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 400, 200, 400, 200, 400)
            },
        )
        return true
    }

    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0

    companion object {
        @Volatile
        internal var app: Context? = null
    }
}
