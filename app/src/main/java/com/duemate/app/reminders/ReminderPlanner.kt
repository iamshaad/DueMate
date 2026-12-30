package com.duemate.app.reminders

import com.duemate.app.data.AppSettings
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

enum class ReminderKind { DAILY, DAY_BEFORE, FINAL_DAY, OVERDUE, SNOOZE }

data class PlannedReminder(val at: Instant, val kind: ReminderKind)

/**
 * Pure function of (deadline, now, settings) -> upcoming reminder instants.
 * Nothing here touches Android, so every scheduling rule is unit-testable.
 *
 *  - Days before the day-before: the daily time(s).
 *  - Day before the deadline: the day-before times (higher priority).
 *  - Deadline day: the deadline-day times, repeats every N minutes after the last one, plus one reminder
 *    [AppSettings.finalOffsetMinutes] before the deadline instant. Never after the deadline.
 *  - After the deadline: optional, bounded overdue reminders.
 */
object ReminderPlanner {
    /** Reminders closer together than this are merged so the user is never double-pinged. */
    const val MIN_GAP_MINUTES = 10L

    fun plan(
        deadline: Instant,
        from: Instant,
        settings: AppSettings,
        zone: ZoneId,
        includeOverdue: Boolean,
        horizonDays: Long = 400,
    ): List<PlannedReminder> {
        val out = mutableListOf<PlannedReminder>()
        if (from.isBefore(deadline)) out += beforeDeadline(deadline, from, settings, zone, horizonDays)
        if (includeOverdue) out += overdue(deadline, from, settings, zone)
        return out.sortedBy { it.at }
    }

    fun next(deadline: Instant, from: Instant, settings: AppSettings, zone: ZoneId, includeOverdue: Boolean): PlannedReminder? =
        plan(deadline, from, settings, zone, includeOverdue).firstOrNull()

    /** How the moment [now] relates to [deadline]; drives notification wording and channel priority. */
    fun kindFor(now: Instant, deadline: Instant, zone: ZoneId): ReminderKind {
        if (!now.isBefore(deadline)) return ReminderKind.OVERDUE
        val days = ChronoUnit.DAYS.between(now.atZone(zone).toLocalDate(), deadline.atZone(zone).toLocalDate())
        return when {
            days <= 0 -> ReminderKind.FINAL_DAY
            days == 1L -> ReminderKind.DAY_BEFORE
            else -> ReminderKind.DAILY
        }
    }

    private fun at(date: LocalDate, minutes: Int, zone: ZoneId): Instant =
        ZonedDateTime.of(date, LocalTime.of(minutes / 60, minutes % 60), zone).toInstant()

    private fun beforeDeadline(
        deadline: Instant, from: Instant, s: AppSettings, zone: ZoneId, horizonDays: Long,
    ): List<PlannedReminder> {
        val dl = deadline.atZone(zone)
        val deadlineDate = dl.toLocalDate()
        val dlMinutes = dl.hour * 60 + dl.minute
        val startDate = from.atZone(zone).toLocalDate()
        val lastDate = minOf(deadlineDate, startDate.plusDays(horizonDays))

        val raw = mutableListOf<PlannedReminder>()
        var d = startDate
        while (!d.isAfter(lastDate)) {
            when (d) {
                deadlineDate -> {
                    val minutes = sortedSetOf<Int>()
                    minutes += s.deadlineDayMinutes
                    if (s.deadlineDayRepeatMinutes > 0 && s.deadlineDayMinutes.isNotEmpty()) {
                        var t = s.deadlineDayMinutes.max() + s.deadlineDayRepeatMinutes
                        while (t < dlMinutes) { minutes += t; t += s.deadlineDayRepeatMinutes }
                    }
                    if (s.finalOffsetMinutes > 0 && dlMinutes - s.finalOffsetMinutes > 0) minutes += dlMinutes - s.finalOffsetMinutes
                    minutes.filter { it in 0..1439 }.forEach { raw += PlannedReminder(at(d, it, zone), ReminderKind.FINAL_DAY) }
                }
                deadlineDate.minusDays(1) ->
                    s.dayBeforeMinutes.forEach { raw += PlannedReminder(at(d, it, zone), ReminderKind.DAY_BEFORE) }
                else -> {
                    raw += PlannedReminder(at(d, s.dailyMinutes, zone), ReminderKind.DAILY)
                    if (s.secondDailyEnabled) raw += PlannedReminder(at(d, s.secondDailyMinutes, zone), ReminderKind.DAILY)
                }
            }
            d = d.plusDays(1)
        }

        val kept = mutableListOf<PlannedReminder>()
        for (r in raw.filter { it.at.isAfter(from) && it.at.isBefore(deadline) }.sortedBy { it.at }) {
            val last = kept.lastOrNull()
            if (last == null || Duration.between(last.at, r.at).toMinutes() >= MIN_GAP_MINUTES) kept += r
        }

        // Saved very close to the deadline (every configured time already passed): still give one last nudge.
        if (kept.isEmpty()) {
            val remaining = Duration.between(from, deadline)
            if (remaining.toMinutes() >= 4) kept += PlannedReminder(from.plus(remaining.dividedBy(2)), ReminderKind.FINAL_DAY)
        }
        return kept
    }

    private fun overdue(deadline: Instant, from: Instant, s: AppSettings, zone: ZoneId): List<PlannedReminder> {
        val step = s.overdueFrequency.everyNDays
        if (step <= 0) return emptyList()
        val deadlineDate = deadline.atZone(zone).toLocalDate()
        val eligible = (0..AppSettings.OVERDUE_MAX_DAYS).map { at(deadlineDate.plusDays(it.toLong()), s.dailyMinutes, zone) }
            .filter { it.isAfter(deadline) }
        return eligible.filterIndexed { i, _ -> i % step == 0 }
            .filter { it.isAfter(from) }
            .map { PlannedReminder(it, ReminderKind.OVERDUE) }
    }
}
