package io.github.sevgjan.alerts

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import com.thelightphone.sdk.LightWork
import com.thelightphone.sdk.SealedLightContext
import org.json.JSONArray
import org.json.JSONObject

private const val TAG = "ScheduledAlerts"
private const val PREFS = "io.github.sevgjan.alerts.schedule"
private const val ACTION_FIRE = "io.github.sevgjan.alerts.FIRE"

/** Alerts that fire more than this late (phone was off) are dropped instead of shown. */
private const val STALE_MS = 30 * 60_000L

/** One planned alert: shown full screen at [at] (epoch millis). */
internal data class Planned(val at: Long, val alert: Alert) {
    fun toJson(): JSONObject = JSONObject()
        .put("at", at).put("id", alert.id).put("title", alert.title).put("big", alert.big)
        .put("text", alert.text).put("actions", JSONArray(alert.actions)).put("job", alert.job ?: JSONObject.NULL)

    companion object {
        fun fromJson(o: JSONObject): Planned = Planned(
            at = o.getLong("at"),
            alert = Alert(
                id = o.getString("id"),
                title = o.optString("title"),
                big = o.optString("big"),
                text = o.optString("text"),
                actions = o.optJSONArray("actions")?.let { a -> List(a.length()) { a.getString(it) } }.orEmpty(),
                job = if (o.isNull("job")) null else o.optString("job"),
            ),
        )
    }
}

/**
 * Exact alarms for alerts known ahead of time (prayer times, reminders). A tool hands over a whole
 * group at once; it replaces the group's previous alarms. Nothing runs between alarms: each one wakes
 * the phone only at its minute. The group is kept in SharedPreferences so [RearmReceiver] can set the
 * alarms again after a reboot or an app update, which clear them.
 */
internal object ScheduledAlerts {
    fun replace(app: Context, group: String, planned: List<Planned>) {
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        load(app, group).forEach { cancel(app, group, it) }
        prefs.edit().putString(group, JSONArray(planned.map { it.toJson() }).toString()).apply()
        arm(app, group, planned)
    }

    /** Sets every stored group's future alarms again. */
    fun rearmAll(app: Context) {
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.all.keys.forEach { group -> arm(app, group, load(app, group)) }
    }

    private fun load(app: Context, group: String): List<Planned> {
        val raw = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(group, null) ?: return emptyList()
        return runCatching {
            val a = JSONArray(raw)
            List(a.length()) { Planned.fromJson(a.getJSONObject(it)) }
        }.getOrElse { Log.w(TAG, "bad schedule for $group", it); emptyList() }
    }

    private fun arm(app: Context, group: String, planned: List<Planned>) {
        val am = app.getSystemService(AlarmManager::class.java)
        val now = System.currentTimeMillis()
        val exact = am.canScheduleExactAlarms()
        planned.filter { it.at > now }.forEach { p ->
            val pi = pending(app, group, p, PendingIntent.FLAG_UPDATE_CURRENT) ?: return@forEach
            if (exact) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, p.at, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, p.at, pi)
            }
        }
        Log.i(TAG, "$group: ${planned.count { it.at > now }} alarms set (exact=$exact)")
    }

    private fun cancel(app: Context, group: String, p: Planned) {
        val pi = pending(app, group, p, PendingIntent.FLAG_NO_CREATE) ?: return
        app.getSystemService(AlarmManager::class.java).cancel(pi)
        pi.cancel()
    }

    /** One PendingIntent per alert: the data URI makes each distinct (extras don't count). */
    private fun pending(app: Context, group: String, p: Planned, flags: Int): PendingIntent? {
        val intent = p.alert.into(Intent(app, AlarmReceiver::class.java))
            .setAction(ACTION_FIRE)
            .setData(Uri.parse("alert://${Uri.encode(group)}/${Uri.encode(p.alert.id)}"))
            .putExtra("at", p.at)
        return PendingIntent.getBroadcast(app, 0, intent, flags or PendingIntent.FLAG_IMMUTABLE)
    }
}

/**
 * An alarm came due: show the alert (unless it has no title), then tell the tool's job ("FIRED:id") so it can top up its
 * schedule (Pray keeps a week ahead).
 */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val alert = Alert.from(intent) ?: return
        val app = context.applicationContext
        val late = System.currentTimeMillis() - intent.getLongExtra("at", 0L)
        // An alert without a title is only a wake-up for the tool's job (Reminders' morning summary).
        if (alert.title.isEmpty()) Unit
        else if (late < STALE_MS) FullScreenAlerts.show(app, alert) else Log.i(TAG, "dropped ${alert.id}, ${late / 60_000} min late")
        alert.job?.let { job ->
            runCatching {
                LightWork.enqueue(SealedLightContext(app), job, mapOf("alert_action" to "FIRED:${alert.id}"), tag = "$job-alert-fired")
            }.onFailure { Log.w(TAG, "enqueue $job", it) }
        }
    }
}

/** Reboots and app updates clear alarms; set them again. */
class RearmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        ScheduledAlerts.rearmAll(context.applicationContext)
    }
}
