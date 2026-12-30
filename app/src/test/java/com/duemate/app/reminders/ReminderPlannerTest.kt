package com.duemate.app.reminders

import com.duemate.app.data.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class ReminderPlannerTest {
    private val zone = ZoneId.of("Asia/Dhaka")
    private val settings = AppSettings()
    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int = 0): Instant = LocalDateTime.of(y, mo, d, h, mi).atZone(zone).toInstant()
    private fun local(i: Instant) = i.atZone(zone).toLocalDateTime()

    private val deadline = at(2027, 1, 15, 23, 59)

    private fun plan(now: Instant, s: AppSettings = settings, overdue: Boolean = false, dl: Instant = deadline) =
        ReminderPlanner.plan(dl, now, s, zone, overdue)

    @Test fun daily_oneReminderPerDayAtConfiguredTime() {
        val p = plan(at(2027, 1, 5, 10)).filter { it.kind == ReminderKind.DAILY }
        // Jan 6..13 = 8 days (Jan 5 09:00 already passed)
        assertEquals(8, p.size)
        assertTrue(p.all { local(it.at).hour == 9 && local(it.at).minute == 0 })
        assertEquals(LocalDate.of(2027, 1, 6), local(p.first().at).toLocalDate())
        assertEquals(LocalDate.of(2027, 1, 13), local(p.last().at).toLocalDate())
    }

    @Test fun daily_startsTodayWhenSavedBeforeDailyTime() {
        val p = plan(at(2027, 1, 5, 7))
        assertEquals(at(2027, 1, 5, 9), p.first().at)
    }

    @Test fun daily_secondReminderWhenEnabled() {
        val s = settings.copy(secondDailyEnabled = true)
        val day = plan(at(2027, 1, 5, 7), s).filter { local(it.at).toLocalDate() == LocalDate.of(2027, 1, 5) }
        assertEquals(listOf(9, 20), day.map { local(it.at).hour })
    }

    @Test fun dayBefore_multipleHighPriorityReminders() {
        val p = plan(at(2027, 1, 5, 10)).filter { local(it.at).toLocalDate() == LocalDate.of(2027, 1, 14) }
        assertEquals(listOf(9, 14, 20), p.map { local(it.at).hour })
        assertTrue(p.all { it.kind == ReminderKind.DAY_BEFORE })
    }

    @Test fun deadlineDay_morningAfternoonEveningAndBeforeDeadline_neverAfter() {
        val p = plan(at(2027, 1, 5, 10)).filter { local(it.at).toLocalDate() == LocalDate.of(2027, 1, 15) }
        assertTrue("expected several final-day reminders, got ${p.size}", p.size >= 4)
        assertTrue(p.all { it.kind == ReminderKind.FINAL_DAY })
        val hours = p.map { local(it.at).hour }
        assertTrue(9 in hours && 14 in hours && 18 in hours)
        assertTrue("one reminder shortly before the deadline", p.any { Duration.between(it.at, deadline).toMinutes() in 1..90 })
        assertTrue(p.all { it.at.isBefore(deadline) })
    }

    @Test fun nothingIsEverScheduledAtOrAfterTheDeadline_whenOverdueRemindersOff() {
        val all = plan(at(2026, 12, 1, 8))
        assertTrue(all.all { it.at.isBefore(deadline) })
    }

    @Test fun remindersAreSortedAndAtLeastTenMinutesApart() {
        val s = settings.copy(dayBeforeMinutes = listOf(540, 545, 840), deadlineDayMinutes = listOf(540, 541))
        val p = plan(at(2027, 1, 12, 8), s)
        assertEquals(p.sortedBy { it.at }, p)
        p.zipWithNext().forEach { (a, b) -> assertTrue(Duration.between(a.at, b.at).toMinutes() >= ReminderPlanner.MIN_GAP_MINUTES) }
    }

    @Test fun deadlineEarlyInDay_onlyRemindersBeforeIt() {
        val early = at(2027, 1, 15, 10, 0)
        val p = plan(at(2027, 1, 14, 21), dl = early).filter { local(it.at).toLocalDate() == LocalDate.of(2027, 1, 15) }
        assertTrue(p.all { it.at.isBefore(early) })
        assertEquals(listOf(9), p.map { local(it.at).hour }) // 9:00 only; 14:00/18:00 are after the 10:00 cutoff
    }

    @Test fun savedCloseToDeadline_stillGetsOneNudge() {
        val now = at(2027, 1, 15, 23, 0)
        val p = plan(now)
        assertEquals(1, p.size)
        assertTrue(p[0].at.isAfter(now) && p[0].at.isBefore(deadline))
    }

    @Test fun deadlineInPast_noBeforeDeadlineReminders() {
        assertTrue(plan(at(2027, 1, 20, 8)).isEmpty())
    }

    @Test fun overdue_dailyAfterDeadline_boundedTo14Days() {
        val now = at(2027, 1, 16, 0, 5)
        val p = plan(now, overdue = true)
        assertTrue(p.all { it.kind == ReminderKind.OVERDUE })
        assertEquals(AppSettings.OVERDUE_MAX_DAYS, p.size)
        assertEquals(at(2027, 1, 16, 9), p.first().at)
        assertTrue(p.last().at.isBefore(deadline.plus(Duration.ofDays(AppSettings.OVERDUE_MAX_DAYS + 1L))))
    }

    @Test fun overdue_offProducesNothing() {
        val s = settings.copy(overdueFrequency = com.duemate.app.data.OverdueFrequency.OFF)
        assertTrue(plan(at(2027, 1, 16, 0, 5), s, overdue = true).isEmpty())
    }

    @Test fun overdue_everyThreeDays() {
        val s = settings.copy(overdueFrequency = com.duemate.app.data.OverdueFrequency.EVERY_3_DAYS)
        val p = plan(at(2027, 1, 16, 0, 5), s, overdue = true)
        p.zipWithNext().forEach { (a, b) -> assertEquals(3L, Duration.between(a.at, b.at).toDays()) }
    }

    @Test fun kindFor_matchesCalendarDays() {
        assertEquals(ReminderKind.DAILY, ReminderPlanner.kindFor(at(2027, 1, 10, 9), deadline, zone))
        assertEquals(ReminderKind.DAY_BEFORE, ReminderPlanner.kindFor(at(2027, 1, 14, 9), deadline, zone))
        assertEquals(ReminderKind.FINAL_DAY, ReminderPlanner.kindFor(at(2027, 1, 15, 9), deadline, zone))
        assertEquals(ReminderKind.OVERDUE, ReminderPlanner.kindFor(at(2027, 1, 16, 9), deadline, zone))
    }

    @Test fun usesConfiguredTimeZone_notUtc() {
        val utcPlan = ReminderPlanner.plan(deadline, at(2027, 1, 5, 7), settings, ZoneId.of("UTC"), false)
        val dhakaPlan = plan(at(2027, 1, 5, 7))
        assertTrue(utcPlan.first().at != dhakaPlan.first().at)
        assertEquals(at(2027, 1, 5, 9), dhakaPlan.first().at)
    }
}
