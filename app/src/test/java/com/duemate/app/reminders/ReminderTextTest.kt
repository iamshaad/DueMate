package com.duemate.app.reminders

import com.duemate.app.data.TaskCategory
import com.duemate.app.data.TaskEntity
import com.duemate.app.data.TaskStatus
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

class ReminderTextTest {
    private val zone = ZoneId.of("Asia/Dhaka")
    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int = 0): Instant = LocalDateTime.of(y, mo, d, h, mi).atZone(zone).toInstant()

    private val open = TaskEntity(
        id = 7, title = "National Youth Leadership Summit 2027", category = TaskCategory.CONFERENCES,
        deadlineAt = at(2027, 1, 15, 23, 59).toEpochMilli(), createdAt = 1, updatedAt = 2, status = TaskStatus.ACTIVE,
    )

    @Test fun dailyText_showsNameDaysLeftAndDeadline() {
        val t = ReminderText.build(open, at(2027, 1, 10, 9), zone)
        assertTrue(t.title.contains("5 days"))
        assertTrue(t.body.contains("National Youth Leadership Summit 2027"))
        assertTrue(t.bigText.contains("January 15, 2027"))
    }

    @Test fun dayBeforeText_saysTomorrow() {
        val t = ReminderText.build(open, at(2027, 1, 14, 9), zone)
        assertTrue(t.title.contains("Deadline tomorrow"))
        assertTrue(t.body.contains("1 day left"))
    }

    @Test fun finalDayText_saysFinalDay() {
        val t = ReminderText.build(open, at(2027, 1, 15, 9), zone)
        assertTrue(t.title.contains("Final day"))
        assertTrue(t.bigText.contains("last day"))
    }

    @Test fun overdueText_saysDeadlinePassed() {
        val t = ReminderText.build(open, at(2027, 1, 17, 9), zone)
        assertTrue(t.title.contains("passed"))
        assertTrue(t.body.contains("2 days ago"))
    }
}
