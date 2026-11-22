package io.github.sevgjan.reminders

import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

enum class Repeat(val label: String) { NEVER("Never"), DAILY("Every day"), WEEKLY("Every week"), MONTHLY("Every month") }

/**
 * A reminder. [date] and [time] are optional: no date means "someday", a date without a time shows up
 * on that day without alerting, and a date with a time alerts at that time.
 */
@Serializable
data class Reminder(
    val id: Long,
    val title: String,
    val date: String? = null, // ISO yyyy-MM-dd
    val time: String? = null, // HH:mm
    val repeat: Repeat = Repeat.NEVER,
    val done: Boolean = false,
    val doneAt: Long? = null,
    /** Due moment (epoch millis) that has already been alerted, so each due time alerts once. */
    val alerted: Long? = null,
) {
    val localDate: LocalDate? get() = date?.let(LocalDate::parse)
    val localTime: LocalTime? get() = time?.let(LocalTime::parse)
}

object ReminderLogic {
    private val timeFormat = DateTimeFormatter.ofPattern("HH:mm")

    /** Epoch millis when [r] should alert, or null when it has no date and time. */
    fun dueAt(r: Reminder, zone: ZoneId): Long? {
        val date = r.localDate ?: return null
        val time = r.localTime ?: return null
        return LocalDateTime.of(date, time).atZone(zone).toInstant().toEpochMilli()
    }

    /** Open reminders whose alert time has come and that haven't alerted for it yet. */
    fun dueForAlert(list: List<Reminder>, now: Long, zone: ZoneId): List<Reminder> =
        list.filter { r -> !r.done && dueAt(r, zone)?.let { it <= now && r.alerted != it } == true }
            .sortedBy { dueAt(it, zone) }

    /** Earliest alert still to come, for the in-app timer. */
    fun nextAlert(list: List<Reminder>, now: Long, zone: ZoneId): Long? =
        list.filter { !it.done }.mapNotNull { dueAt(it, zone) }.filter { it > now }.minOrNull()

    /**
     * Alerts still to come until [until], for exact alarms: open reminders with a date and time, not yet
     * alerted for that moment, grouped by moment (reminders due in the same minute alert together), earliest first.
     */
    fun upcomingAlerts(list: List<Reminder>, now: Long, until: Long, zone: ZoneId): List<Pair<Long, List<Reminder>>> =
        list.filter { !it.done }
            .mapNotNull { r -> dueAt(r, zone)?.takeIf { it > now && it <= until && r.alerted != it }?.let { it to r } }
            .groupBy({ it.first }, { it.second })
            .toSortedMap()
            .map { (at, rs) -> at to rs.sortedBy { it.id } }

    /** TODAY: open reminders due today or earlier, by date then time (no time first). */
    fun today(list: List<Reminder>, today: LocalDate): List<Reminder> =
        list.filter { r -> !r.done && r.localDate?.let { !it.isAfter(today) } == true }.sortedWith(byDue)

    /** ALL: every open reminder, dated ones by date, then the undated ones in the order they were added. */
    fun all(list: List<Reminder>): List<Reminder> =
        list.filter { !it.done }.sortedWith(compareBy<Reminder> { it.localDate == null }.then(byDue).thenBy { it.id })

    fun done(list: List<Reminder>): List<Reminder> = list.filter { it.done }.sortedByDescending { it.doneAt ?: it.id }

    private val byDue = compareBy<Reminder>({ it.localDate }, { it.localTime ?: LocalTime.MIN })

    /**
     * Checking off a repeating reminder moves it to its next date after [today] (keeping it open);
     * anything else is marked done.
     */
    fun complete(r: Reminder, today: LocalDate, now: Long): Reminder {
        val date = r.localDate
        if (r.repeat == Repeat.NEVER || date == null) return r.copy(done = true, doneAt = now)
        // Count steps from the original date so a reminder on the 31st doesn't drift to the 28th after February.
        var steps = 1L
        while (!advance(date, r.repeat, steps).isAfter(today)) steps++
        return r.copy(date = advance(date, r.repeat, steps).toString(), alerted = null)
    }

    private fun advance(date: LocalDate, repeat: Repeat, steps: Long): LocalDate = when (repeat) {
        Repeat.NEVER -> date
        Repeat.DAILY -> date.plusDays(steps)
        Repeat.WEEKLY -> date.plusWeeks(steps)
        Repeat.MONTHLY -> date.plusMonths(steps)
    }

    /** "Today", "Tomorrow", "Yesterday", a weekday within the coming week, else "Mon 3 Nov" (plus year if not this year). */
    fun dateLabel(date: LocalDate, today: LocalDate): String = when {
        date == today -> "Today"
        date == today.plusDays(1) -> "Tomorrow"
        date == today.minusDays(1) -> "Yesterday"
        date.isAfter(today) && date.isBefore(today.plusDays(7)) -> date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
        else -> {
            val day = date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)
            val month = date.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)
            if (date.year == today.year) "$day ${date.dayOfMonth} $month" else "$day ${date.dayOfMonth} $month ${date.year}"
        }
    }

    /** Detail line under a reminder: "Today 14:30 · every day", or null when there's nothing to say. */
    fun detail(r: Reminder, today: LocalDate): String? {
        val parts = buildList {
            val date = r.localDate
            if (date != null) add(listOfNotNull(dateLabel(date, today), r.time).joinToString(" "))
            if (r.repeat != Repeat.NEVER) add(r.repeat.label.lowercase())
        }
        return parts.joinToString(" · ").ifEmpty { null }
    }

    fun isOverdue(r: Reminder, now: Long, today: LocalDate, zone: ZoneId): Boolean {
        val date = r.localDate ?: return false
        return if (r.localTime != null) dueAt(r, zone)!! < now else date.isBefore(today)
    }

    fun formatTime(time: LocalTime): String = time.format(timeFormat)

    fun localDate(epochMillis: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalDate()
}
