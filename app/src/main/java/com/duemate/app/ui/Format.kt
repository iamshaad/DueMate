package com.duemate.app.ui

import com.duemate.app.data.TaskEntity
import com.duemate.app.data.TaskStatus
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

enum class Urgency { OVERDUE, URGENT, SOON, NORMAL, DONE }

object Format {
    private val dateFmt = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH)
    private val longDateFmt = DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", Locale.ENGLISH)
    private val timeFmt = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)

    const val URGENT_DAYS = 3L

    fun date(d: LocalDate): String = dateFmt.format(d)
    fun longDate(d: LocalDate): String = longDateFmt.format(d)
    fun time(t: LocalTime): String = timeFmt.format(t)
    fun minutes(m: Int): String = time(LocalTime.of(m / 60, m % 60))

    fun deadline(task: TaskEntity, zone: ZoneId): String {
        val z = Instant.ofEpochMilli(task.deadlineAt).atZone(zone)
        return "${date(z.toLocalDate())}, ${time(z.toLocalTime())}"
    }

    fun instant(ms: Long, zone: ZoneId): String {
        val z = Instant.ofEpochMilli(ms).atZone(zone)
        return "${date(z.toLocalDate())}, ${time(z.toLocalTime())}"
    }

    fun urgency(task: TaskEntity, now: Instant, zone: ZoneId): Urgency {
        if (task.status == TaskStatus.COMPLETED || task.status == TaskStatus.ARCHIVED) return Urgency.DONE
        val deadline = Instant.ofEpochMilli(task.deadlineAt)
        if (!now.isBefore(deadline)) return Urgency.OVERDUE
        val days = daysUntil(now, deadline, zone)
        return when {
            days <= 1 -> Urgency.URGENT
            days <= URGENT_DAYS -> Urgency.SOON
            else -> Urgency.NORMAL
        }
    }

    /** Calendar days between today and the deadline's date in [zone]. */
    fun daysUntil(now: Instant, deadline: Instant, zone: ZoneId): Long =
        ChronoUnit.DAYS.between(now.atZone(zone).toLocalDate(), deadline.atZone(zone).toLocalDate())

    /** Short, highly visible badge text. */
    fun remainingBadge(task: TaskEntity, now: Instant, zone: ZoneId): String {
        if (task.status == TaskStatus.COMPLETED) return "Completed"
        if (task.status == TaskStatus.ARCHIVED) return "Archived"
        val deadline = Instant.ofEpochMilli(task.deadlineAt)
        if (!now.isBefore(deadline)) {
            val late = ChronoUnit.DAYS.between(deadline.atZone(zone).toLocalDate(), now.atZone(zone).toLocalDate())
            return if (late <= 0) "Overdue · today" else "Overdue · ${late}d"
        }
        val left = Duration.between(now, deadline)
        val days = daysUntil(now, deadline, zone)
        return when {
            left.toHours() < 1 -> "${left.toMinutes().coerceAtLeast(1)} min left"
            days <= 0 -> "${left.toHours()}h left · today"
            days == 1L -> "Tomorrow"
            else -> "$days days left"
        }
    }

    /** Detail-screen countdown, e.g. "4 days, 3 hours remaining". */
    fun remainingLong(task: TaskEntity, now: Instant): String {
        val deadline = Instant.ofEpochMilli(task.deadlineAt)
        val d = Duration.between(now, deadline)
        val abs = d.abs()
        val days = abs.toDays(); val hours = abs.toHours() % 24; val mins = abs.toMinutes() % 60
        val text = buildString {
            if (days > 0) append("$days day${if (days == 1L) "" else "s"}, ")
            if (days > 0 || hours > 0) append("$hours hour${if (hours == 1L) "" else "s"}") else append("$mins minute${if (mins == 1L) "" else "s"}")
        }.trimEnd(',', ' ')
        return if (d.isNegative) "Passed $text ago" else "$text remaining"
    }

    fun greeting(hour: Int): String = when (hour) {
        in 5..11 -> "Good morning"
        in 12..16 -> "Good afternoon"
        in 17..21 -> "Good evening"
        else -> "Hello"
    }
}
