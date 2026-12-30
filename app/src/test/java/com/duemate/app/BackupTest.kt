package com.duemate.app

import com.duemate.app.data.Backup
import com.duemate.app.data.TaskCategory
import com.duemate.app.data.TaskEntity
import com.duemate.app.data.TaskStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

class BackupTest {
    private val zone = ZoneId.of("Asia/Dhaka")
    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int = 0): Instant = LocalDateTime.of(y, mo, d, h, mi).atZone(zone).toInstant()

    private val task = TaskEntity(
        id = 7, title = "Summit \"2027\"", description = "বাংলা description", category = TaskCategory.SCHOLARSHIPS,
        deadlineAt = at(2027, 1, 15, 23, 59).toEpochMilli(), deadlineTimeAssumed = true, applicationUrl = "https://example.com/apply",
        rawText = "line1\nline2 ১৫ জানুয়ারি", notes = "note", status = TaskStatus.COMPLETED, createdAt = 1, updatedAt = 2, completedAt = 3,
    )

    @Test fun backupRoundTrip_preservesEverything() {
        val parsed = Backup.parse(Backup.export(listOf(task, task.copy(applicationUrl = null, status = TaskStatus.ACTIVE, completedAt = null))))
        assertEquals(2, parsed.size)
        val p = parsed[0]
        assertEquals(task.copy(id = 0), p)
        assertNull(parsed[1].applicationUrl)
        assertEquals(TaskStatus.ACTIVE, parsed[1].status)
    }

    @Test fun backupRejectsGarbage() {
        listOf("not json", "{}", """{"app":"Other","tasks":[]}""").forEach {
            try { Backup.parse(it); fail("should reject: $it") } catch (_: IllegalArgumentException) { }
        }
    }
}
