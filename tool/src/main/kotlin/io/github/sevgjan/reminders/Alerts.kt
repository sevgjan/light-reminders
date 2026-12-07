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
import kotlin.time.Duration.Companion.days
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
    val action = input.value("alert_action")
    if (action != null) Alerts.onAlertAction(context, action) else Alerts.run(context, waiter = input.flag("waiter"))
    LightJobResult.Success(outputFilePath = null, message = null)
}

/**
 * SDK 0.2.3 hands jobs their input as "key=value" (it stringifies the map entry, not the value),
 * so accept that as well as the plain value.
 */
internal fun Map<String, String>.flag(key: String): Boolean = this[key] == "true" || this[key] == "$key=true"

internal fun Map<String, String>.value(key: String): String? = this[key]?.removePrefix("$key=")

/** The alarm that brings the morning summary: no screen of its own, it only runs the job. */
private const val SUMMARY_ALARM = "summary"

/** Sideload builds plan alarms this far ahead; opening the tool or any alert tops them up again. */
private val PLAN_AHEAD = 30.days
private const val MAX_ALARMS = 200
private const val ALARM_GROUP = "reminders"

/**
 * Sideload builds (with the alerts module) set one exact alarm per reminder time, plus one for the
 * morning summary, and do nothing in between: no periodic check, no waiting job holding the phone awake.
 *
 * Notifications at the minute, with the tool closed. The SDK has no exact alarms, only one-time and
 * periodic (15 min) work, so this is the Pray tool's approach: a periodic run checks what's next;
 * when a reminder is near, a one-time run waits for it inside the job (chaining itself when the wait
 * is longer than [MAX_WAIT]) and posts on time. While the tool is open, its own timer does the same.
 */
object Alerts {
    suspend fun schedule(context: SealedLightContext) {
        LightWork.cancel(context, CHECK_JOB) // the untagged periodic job of the first test builds
        if (FullScreen.available) {
            LightWork.cancel(context, WAITER_TAG)
            LightWork.cancel(context, PERIODIC_TAG) // the summary has its own alarm now
            planAlarms(context)
            return
        }
        LightWork.enqueuePeriodic(context, CHECK_JOB, repeatInterval = 15.minutes, tag = PERIODIC_TAG)
        armWaiter(context)
    }

    /** Replaces the exact alarms with one per upcoming reminder time and the next summary (sideload builds). */
    private suspend fun planAlarms(context: SealedLightContext) {
        val store = ReminderStore(context.dataStore)
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val plan = ReminderLogic.upcomingAlerts(store.reminders.first(), now, now + PLAN_AHEAD.inWholeMilliseconds, zone).take(MAX_ALARMS)
        // Each moment gets its own id, so a daily reminder's alarms for the coming days don't replace each other.
        var texts = plan.map { (at, due) -> describe(due).let { it.copy(id = "$at/${it.id}") } }
        var times = plan.map { it.first }
        nextSummary(now, zone, store.summary.first(), store.summarySentOn())?.let { at ->
            // No title: the alerts module shows nothing and only runs the job, which posts the summary.
            texts = texts + AlertText(SUMMARY_ALARM, "", "", "")
            times = times + at
        }
        FullScreen.schedule(
            group = ALARM_GROUP,
            ids = texts.map { it.id },
            times = times,
            titles = texts.map { it.title },
            bigs = texts.map { it.big },
            texts = texts.map { it.text },
            actions = ALERT_ACTIONS,
            job = CHECK_JOB,
        )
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
        if (FullScreen.available) {
            // Alarms do the exact-minute work; a periodic run left over from an older build plans and stops itself.
            planAlarms(context)
            LightWork.cancel(context, PERIODIC_TAG)
            return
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
            val ids = due.associate { it.id to ReminderLogic.lastDue(it, now, zone) }
            store.update { all -> all.map { r -> ids[r.id]?.let { r.copy(alerted = it) } ?: r } }
            post(context, due)
            return true
        }
        return postSummary(context, now)
    }

    /** Posts the morning summary if it's time and it hasn't gone out today. Returns true if it posted. */
    private suspend fun postSummary(context: SealedLightContext, now: Long): Boolean {
        val store = ReminderStore(context.dataStore)
        val zone = ZoneId.systemDefault()
        val list = store.reminders.first()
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

    /** When the summary alarm should next go off: today at its time if that's still ahead and unsent, else tomorrow. */
    fun nextSummary(now: Long, zone: ZoneId, summary: Summary, sentOn: String?): Long? {
        val at = summary.time?.let(LocalTime::parse) ?: return null
        val moment = Instant.ofEpochMilli(now).atZone(zone)
        val today = moment.toLocalDate()
        val day = if (sentOn == today.toString() || !moment.toLocalTime().isBefore(at)) today.plusDays(1) else today
        return day.atTime(at).atZone(zone).toInstant().toEpochMilli()
    }

    fun clear(context: SealedLightContext) = context.notifications.cancel()

    /**
     * From the full-screen alert: "DONE:<ids>" checks those reminders off; "SNOOZED:<ids>" is a snooze
     * coming due, shown again only for reminders still open and due (not checked off, deleted, or moved later).
     */
    suspend fun onAlertAction(context: SealedLightContext, action: String) {
        val (label, alertId) = action.split(":", limit = 2).let { it[0] to it.getOrElse(1) { "" } }
        // Alarm ids are "moment/id,id"; older ones, and notifications, are just the ids.
        val moment = alertId.substringBefore("/", "").toLongOrNull()
        val ids = alertId.substringAfter("/").split(",").mapNotNull { it.toLongOrNull() }.toSet()
        val store = ReminderStore(context.dataStore)
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        if (label == "FIRED" && alertId == SUMMARY_ALARM) {
            // Catch up anything missed while the phone was off (the two minutes leave alone a reminder whose
            // own alarm is going off right now), then the summary, then the next day's alarm.
            check(context, now - 2.minutes.inWholeMilliseconds)
            postSummary(context, now)
            planAlarms(context)
            return
        }
        when (label) {
            "FIRED" -> {
                // An alarm showed these: don't alert them again, and keep the plan topped up.
                store.update { all -> all.map { r -> if (r.id in ids) (moment ?: ReminderLogic.lastDue(r, now, zone))?.let { r.copy(alerted = it) } ?: r else r } }
                if (FullScreen.available) planAlarms(context)
            }
            "DONE" -> {
                val today = ReminderLogic.localDate(now, zone)
                store.update { all -> all.map { if (it.id in ids && !it.done) ReminderLogic.complete(it, today, now) else it } }
                if (FullScreen.available) planAlarms(context) // a repeating reminder moved to its next date
            }
            "SNOOZED" -> {
                val still = store.reminders.first().filter { r ->
                    r.id in ids && !r.done && ReminderLogic.dueAt(r, zone)?.let { it <= now } == true
                }
                if (still.isNotEmpty()) post(context, still)
            }
        }
    }

    /** Due reminders go full screen when the sideload alerts module is present. */
    private fun alertFullScreen(reminders: List<Reminder>): Boolean {
        val a = describe(reminders)
        return FullScreen.show(a.id, a.title, a.big, a.text, ALERT_ACTIONS, CHECK_JOB)
    }

    private val ALERT_ACTIONS = listOf("DONE", "SNOOZE", "CLOSE")

    /** What the full-screen alert says for reminders due together. */
    private data class AlertText(val id: String, val title: String, val big: String, val text: String)

    private fun describe(reminders: List<Reminder>): AlertText {
        val one = reminders.singleOrNull()
        return AlertText(
            id = reminders.joinToString(",") { it.id.toString() },
            title = one?.title ?: "${reminders.size} reminders",
            big = one?.time ?: reminders.mapNotNull { it.time }.maxOrNull().orEmpty(),
            text = if (one != null) "" else reminders.joinToString(", ") { it.title },
        )
    }

    // POST_NOTIFICATIONS is requested when the tool opens; without it Android drops the post.
    @SuppressLint("MissingPermission")
    private fun post(context: SealedLightContext, reminders: List<Reminder>, title: String? = null) {
        if (title == null && alertFullScreen(reminders)) return
        val heading = title ?: if (reminders.size == 1) reminders[0].title else "${reminders.size} reminders"
        val text = if (reminders.size == 1 && title == null) {
            reminders[0].time ?: "Reminder"
        } else {
            reminders.joinToString(", ") { it.title }
        }
        runCatching { context.notifications.post(heading, text) }
    }
}
