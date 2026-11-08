package io.github.sevgjan.reminders

import android.annotation.SuppressLint
import com.thelightphone.sdk.LightJob
import com.thelightphone.sdk.LightJobHandler
import com.thelightphone.sdk.LightJobResult
import com.thelightphone.sdk.LightJobState
import com.thelightphone.sdk.LightWork
import com.thelightphone.sdk.SealedLightContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes

const val CHECK_JOB = "check-reminders"
private const val PERIODIC_TAG = "check-reminders-periodic"
private const val WAITER_TAG = "check-reminders-soon"
private val WAITER_INPUT = mapOf("waiter" to "true")

/** A background worker may run for about 10 minutes, so never wait longer than this in one run. */
private val MAX_WAIT = 9.minutes

/** Hand the next reminder to a one-time waiting run when it is this close. */
private val HANDOFF = 20.minutes

@LightJob(CHECK_JOB)
val checkReminders: LightJobHandler = { context, input ->
    Alerts.run(context, waiter = input.flag("waiter"))
    LightJobResult.Success(outputFilePath = null, message = null)
}

/**
 * SDK 0.2.3 hands jobs their input as "key=value" (it stringifies the map entry, not the value),
 * so accept that as well as the plain value.
 */
internal fun Map<String, String>.flag(key: String): Boolean = this[key] == "true" || this[key] == "$key=true"

/**
 * Notifications at the minute, with the tool closed. The SDK has no exact alarms, only one-time and
 * periodic (15 min) work, so this is the Pray tool's approach: a periodic run checks what's next;
 * when a reminder is near, a one-time run waits for it inside the job (chaining itself when the wait
 * is longer than [MAX_WAIT]) and posts on time. While the tool is open, its own timer does the same.
 */
object Alerts {
    suspend fun schedule(context: SealedLightContext) {
        LightWork.cancel(context, CHECK_JOB) // the untagged periodic job of the first test builds
        LightWork.enqueuePeriodic(context, CHECK_JOB, repeatInterval = 15.minutes, tag = PERIODIC_TAG)
        armWaiter(context)
    }

    /** Starts a waiting run unless one is already queued or waiting (enqueueing replaces, which would cancel it). */
    private suspend fun armWaiter(context: SealedLightContext) {
        val state = LightWork.getState(context, WAITER_TAG)
        if (state != LightJobState.Running && state != LightJobState.Enqueued) {
            LightWork.enqueue(context, CHECK_JOB, WAITER_INPUT, tag = WAITER_TAG)
        }
    }

    internal suspend fun run(context: SealedLightContext, waiter: Boolean) {
        check(context)
        val store = ReminderStore(context.dataStore)
        val zone = ZoneId.systemDefault()
        suspend fun nextWait(): Duration? {
            val now = System.currentTimeMillis()
            return ReminderLogic.nextAlert(store.reminders.first(), now, zone)?.let { (it - now).milliseconds }
        }
        if (!waiter) {
            // A later periodic run hands it off if nothing is near yet.
            if (nextWait()?.let { it <= HANDOFF } == true) armWaiter(context)
            return
        }
        // Wait in steps of at most a minute, so a reminder added or moved meanwhile is still caught.
        var waited = Duration.ZERO
        while (true) {
            val wait = nextWait() ?: return
            if (wait > HANDOFF) return
            if (waited + wait > MAX_WAIT) {
                delay(MAX_WAIT - waited)
                LightWork.enqueue(context, CHECK_JOB, WAITER_INPUT, tag = WAITER_TAG) // continue in a fresh run
                return
            }
            val step = minOf(wait, 1.minutes)
            delay(step)
            waited += step
            check(context)
        }
    }

    /** Posts a notification for anything that has come due, and the morning summary. Returns true if it posted. */
    suspend fun check(context: SealedLightContext, now: Long = System.currentTimeMillis()): Boolean {
        val store = ReminderStore(context.dataStore)
        val zone = ZoneId.systemDefault()
        val list = store.reminders.first()
        val due = ReminderLogic.dueForAlert(list, now, zone)
        if (due.isNotEmpty()) {
            val ids = due.associate { it.id to ReminderLogic.dueAt(it, zone) }
            store.update { all -> all.map { r -> ids[r.id]?.let { r.copy(alerted = it) } ?: r } }
            post(context, due)
            return true
        }

        val moment = Instant.ofEpochMilli(now).atZone(zone)
        val today = moment.toLocalDate()
        val time = moment.toLocalTime()
        val summary = summaryFor(list, today, time, store.summary.first(), store.summarySentOn()) ?: return false
        store.markSummarySent(today.toString())
        if (summary.isEmpty()) return false
        post(context, summary, title = if (summary.size == 1) "Today: ${summary[0].title}" else "${summary.size} reminders today")
        return true
    }

    /**
     * The morning summary, once a day after the chosen time: today's open reminders (overdue ones too).
     * Null when it isn't time or it already went out today; empty when there's nothing to say.
     */
    fun summaryFor(list: List<Reminder>, today: LocalDate, now: LocalTime, summary: Summary, sentOn: String?): List<Reminder>? {
        val at = summary.time?.let(LocalTime::parse) ?: return null
        if (now.isBefore(at) || sentOn == today.toString()) return null
        return ReminderLogic.today(list, today)
    }

    fun clear(context: SealedLightContext) = context.notifications.cancel()

    // POST_NOTIFICATIONS is requested when the tool opens; without it Android drops the post.
    @SuppressLint("MissingPermission")
    private fun post(context: SealedLightContext, reminders: List<Reminder>, title: String? = null) {
        val heading = title ?: if (reminders.size == 1) reminders[0].title else "${reminders.size} reminders"
        val text = if (reminders.size == 1 && title == null) {
            reminders[0].time ?: "Reminder"
        } else {
            reminders.joinToString(", ") { it.title }
        }
        runCatching { context.notifications.post(heading, text) }
    }
}
