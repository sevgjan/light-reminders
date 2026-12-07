package io.github.sevgjan.reminders

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReminderLogicTest {
    private val zone = ZoneOffset.UTC
    private val today = LocalDate.of(2026, 11, 9) // a Monday
    private fun at(h: Int, m: Int, day: LocalDate = today) = LocalDateTime.of(day, LocalTime.of(h, m)).toInstant(zone).toEpochMilli()

    private val milk = Reminder(1, "Milk", date = "2026-11-09", time = "14:30")
    private val call = Reminder(2, "Call", date = "2026-11-09")
    private val later = Reminder(3, "Later", date = "2026-11-12", time = "09:00")
    private val someday = Reminder(4, "Someday")
    private val old = Reminder(5, "Old", date = "2026-11-01")
    private val list = listOf(later, someday, milk, call, old)

    @Test
    fun aDailyReminderAlertsEveryDayEvenWhenNotCheckedOff() {
        // Due on the 7th at 13:00, alerted then, never checked off.
        val daily = Reminder(10, "Pills", date = "2026-11-07", time = "13:00", repeat = Repeat.DAILY, alerted = at(13, 0, today.minusDays(2)))
        val plan = ReminderLogic.upcomingAlerts(listOf(daily), at(10, 0), at(10, 0) + 3L * 86_400_000, zone)
        assertEquals((0L..2).map { at(13, 0, today.plusDays(it)) to listOf(daily) }, plan)
        // Missed ones are caught once, for the latest time only.
        assertEquals(listOf(daily), ReminderLogic.dueForAlert(listOf(daily), at(14, 0), zone))
        assertEquals(emptyList(), ReminderLogic.dueForAlert(listOf(daily.copy(alerted = at(13, 0))), at(14, 0), zone))
        assertEquals(at(13, 0, today.plusDays(1)), ReminderLogic.nextAlert(listOf(daily), at(14, 0), zone))
    }

    @Test
    fun plansAlarmsForUpcomingAlertsOnly() {
        val twin = Reminder(6, "Twin", date = "2026-11-09", time = "14:30")
        val done = Reminder(7, "Done", date = "2026-11-10", time = "08:00", done = true)
        val seen = Reminder(8, "Seen", date = "2026-11-10", time = "09:00", alerted = at(9, 0, today.plusDays(1)))
        val far = Reminder(9, "Far", date = "2027-03-01", time = "09:00")
        val all = list + listOf(twin, done, seen, far)
        val plan = ReminderLogic.upcomingAlerts(all, at(10, 0), at(10, 0) + 30L * 86_400_000, zone)
        // Same minute groups together; no date, no time, done, already alerted, past and beyond the horizon are left out.
        assertEquals(listOf(at(14, 30) to listOf(milk, twin), at(9, 0, today.plusDays(3)) to listOf(later)), plan)
    }

    @Test
    fun alertsOnceWhenDue() {
        assertEquals(emptyList(), ReminderLogic.dueForAlert(list, at(14, 29), zone))
        val due = ReminderLogic.dueForAlert(list, at(14, 30), zone)
        assertEquals(listOf(milk), due)
        val alerted = list.map { if (it.id == milk.id) it.copy(alerted = ReminderLogic.dueAt(it, zone)) else it }
        assertEquals(emptyList(), ReminderLogic.dueForAlert(alerted, at(15, 0), zone))
    }

    @Test
    fun doneRemindersNeverAlert() {
        assertEquals(emptyList(), ReminderLogic.dueForAlert(listOf(milk.copy(done = true)), at(15, 0), zone))
    }

    @Test
    fun nextAlertIsTheEarliestFutureTime() {
        assertEquals(at(14, 30), ReminderLogic.nextAlert(list, at(10, 0), zone))
        assertEquals(at(9, 0, LocalDate.of(2026, 11, 12)), ReminderLogic.nextAlert(list, at(15, 0), zone))
    }

    @Test
    fun todayHasOverdueAndToday() {
        assertEquals(listOf(old, call, milk), ReminderLogic.today(list, today))
    }

    @Test
    fun allPutsUndatedLast() {
        assertEquals(listOf(old, call, milk, later, someday), ReminderLogic.all(list))
    }

    @Test
    fun completingRepeatingMovesToNextDate() {
        val daily = milk.copy(repeat = Repeat.DAILY, alerted = 123)
        val next = ReminderLogic.complete(daily, today, 0)
        assertEquals("2026-11-10", next.date)
        assertEquals(false, next.done)
        assertNull(next.alerted)

        // An overdue weekly one skips to the first date after today.
        val weekly = old.copy(repeat = Repeat.WEEKLY)
        assertEquals("2026-11-15", ReminderLogic.complete(weekly, today, 0).date)

        val monthly = Reminder(6, "Rent", date = "2026-01-31", repeat = Repeat.MONTHLY)
        assertEquals("2026-11-30", ReminderLogic.complete(monthly, today, 0).date)
    }

    @Test
    fun completingOneOffMarksDone() {
        val done = ReminderLogic.complete(milk, today, 42)
        assertTrue(done.done)
        assertEquals(42L, done.doneAt)
    }

    @Test
    fun dateLabels() {
        assertEquals("Today", ReminderLogic.dateLabel(today, today))
        assertEquals("Tomorrow", ReminderLogic.dateLabel(today.plusDays(1), today))
        assertEquals("Yesterday", ReminderLogic.dateLabel(today.minusDays(1), today))
        assertEquals("Thursday", ReminderLogic.dateLabel(today.plusDays(3), today))
        assertEquals("Mon 16 Nov", ReminderLogic.dateLabel(today.plusDays(7), today))
        assertEquals("Fri 1 Jan 2027", ReminderLogic.dateLabel(LocalDate.of(2027, 1, 1), today))
    }

    @Test
    fun detailLine() {
        assertEquals("Today 14:30 · every day", ReminderLogic.detail(milk.copy(repeat = Repeat.DAILY), today))
        assertNull(ReminderLogic.detail(someday, today))
    }

    @Test
    fun overdue() {
        assertTrue(ReminderLogic.isOverdue(milk, at(15, 0), today, zone))
        assertEquals(false, ReminderLogic.isOverdue(call, at(23, 0), today, zone))
        assertTrue(ReminderLogic.isOverdue(old, at(8, 0), today, zone))
    }

    @Test
    fun morningSummaryOncePerDayAfterItsTime() {
        assertNull(Alerts.summaryFor(list, today, LocalTime.of(7, 59), Summary.EIGHT, null))
        assertEquals(listOf(old, call, milk), Alerts.summaryFor(list, today, LocalTime.of(8, 0), Summary.EIGHT, "2026-11-08"))
        assertNull(Alerts.summaryFor(list, today, LocalTime.of(9, 0), Summary.EIGHT, "2026-11-09"))
        assertNull(Alerts.summaryFor(list, today, LocalTime.of(9, 0), Summary.OFF, null))
    }

    @Test
    fun jobFlagAcceptsTheSdkKeyValueForm() {
        assertTrue(mapOf("waiter" to "true").flag("waiter"))
        assertTrue(mapOf("waiter" to "waiter=true").flag("waiter"))
        assertEquals(false, emptyMap<String, String>().flag("waiter"))
    }

    @Test
    fun summaryAlarmIsTheNextUnsentSummaryTime() {
        val day = today.toString()
        assertEquals(at(8, 0), Alerts.nextSummary(at(7, 0), zone, Summary.EIGHT, null))
        assertEquals(at(8, 0, today.plusDays(1)), Alerts.nextSummary(at(9, 0), zone, Summary.EIGHT, null))
        assertEquals(at(8, 0, today.plusDays(1)), Alerts.nextSummary(at(7, 0), zone, Summary.EIGHT, day))
        assertNull(Alerts.nextSummary(at(7, 0), zone, Summary.OFF, null))
    }
}
