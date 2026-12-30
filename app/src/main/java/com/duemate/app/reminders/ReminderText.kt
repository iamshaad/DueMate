package com.duemate.app.reminders

import com.duemate.app.data.TaskEntity
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

data class NotificationText(val title: String, val body: String, val bigText: String)

object ReminderText {
    private val dateFmt = DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.ENGLISH)
    private val timeFmt = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)

    fun formatDeadline(task: TaskEntity, zone: ZoneId): String {
        val z = Instant.ofEpochMilli(task.deadlineAt).atZone(zone)
        return "${dateFmt.format(z)}, ${timeFmt.format(z)}"
    }

    /** Wording is derived from the current time, not from what was scheduled, so a late alarm still reads correctly. */
    fun build(task: TaskEntity, now: Instant, zone: ZoneId): NotificationText {
        val deadline = Instant.ofEpochMilli(task.deadlineAt)
        val kind = ReminderPlanner.kindFor(now, deadline, zone)
        val whenText = formatDeadline(task, zone)
        val daysLeft = ChronoUnit.DAYS.between(now.atZone(zone).toLocalDate(), deadline.atZone(zone).toLocalDate())

        return when (kind) {
            ReminderKind.OVERDUE -> {
                val daysLate = ChronoUnit.DAYS.between(deadline.atZone(zone).toLocalDate(), now.atZone(zone).toLocalDate())
                val late = if (daysLate <= 0) "today" else "$daysLate day${if (daysLate == 1L) "" else "s"} ago"
                NotificationText(
                    "⏰ Deadline passed", "${task.title} — it was due $late.",
                    "${task.title}\nThe deadline passed ($whenText). You can still open it, mark it done, or archive it.",
                )
            }
            ReminderKind.FINAL_DAY -> {
                val left = Duration.between(now, deadline)
                val hours = left.toHours(); val mins = left.toMinutes() % 60
                val remaining = if (hours > 0) "${hours}h ${mins}m left" else "${left.toMinutes().coerceAtLeast(1)} min left"
                NotificationText(
                    "🚨 Final day! $remaining", task.title,
                    "Today is the last day: ${task.title}\nDeadline: $whenText ($remaining). Don't miss this opportunity!",
                )
            }
            ReminderKind.DAY_BEFORE -> NotificationText(
                "⚠️ Deadline tomorrow!", "${task.title} — only 1 day left.",
                "${task.title}\nOnly 1 day left. Complete it before the deadline.\nDeadline: $whenText",
            )
            else -> NotificationText(
                "Don't forget! $daysLeft days left", task.title,
                "${task.title}\nThe deadline is approaching — you still have time.\nDeadline: $whenText ($daysLeft days left)",
            )
        }
    }
}
