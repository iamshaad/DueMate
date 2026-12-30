package com.duemate.app

import android.content.Context
import android.content.Intent
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.duemate.app.data.AppDatabase
import com.duemate.app.data.TaskCategory
import com.duemate.app.data.TaskEntity
import com.duemate.app.data.TaskStatus
import com.duemate.app.reminders.AlarmSlot
import com.duemate.app.reminders.NotificationActionReceiver
import com.duemate.app.reminders.RestoreRemindersReceiver
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * Run on a device/emulator: ./gradlew connectedDebugAndroidTest
 * Uses the real app database + AlarmManager so "persistence after restart" and "notification buttons" are tested for real.
 */
@RunWith(AndroidJUnit4::class)
class PersistenceAndReceiversTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val app get() = context as DueMateApp

    private fun newTask(title: String, daysAhead: Long) = TaskEntity(
        title = title, category = TaskCategory.APPLICATIONS,
        deadlineAt = Instant.now().plus(daysAhead, ChronoUnit.DAYS).toEpochMilli(),
        createdAt = System.currentTimeMillis(), updatedAt = System.currentTimeMillis(),
    )

    @Before fun clean() = runBlocking { app.tasks.all().forEach { app.coordinator.cancel(it.id); app.tasks.delete(it.id) } }
    @After fun cleanUp() = clean()

    @Test fun dataSurvivesReopeningTheDatabase() = runBlocking {
        val id = app.tasks.insert(newTask("Persist me", 5).copy(notes = "বাংলা note", rawText = "raw"))
        // A brand new Room instance over the same file == process restart.
        val reopened = Room.databaseBuilder(context, AppDatabase::class.java, AppDatabase.NAME).build()
        val loaded = reopened.taskDao().get(id)
        assertNotNull(loaded)
        assertEquals("Persist me", loaded!!.title)
        assertEquals("বাংলা note", loaded.notes)
        reopened.close()
    }

    @Test fun doneButton_completesTaskAndCancelsAlarms() = runBlocking {
        val id = app.tasks.insert(newTask("Done via notification", 3))
        app.coordinator.schedule(id)
        assertNotNull(alarmPendingIntentExists(id, AlarmSlot.NEXT))

        NotificationActionReceiver().onReceive(
            context, Intent(NotificationActionReceiver.ACTION_DONE).putExtra(MainActivity.EXTRA_TASK_ID, id),
        )
        awaitStatus(id, TaskStatus.COMPLETED)
        assertNull("alarm must be cancelled", alarmPendingIntentExists(id, AlarmSlot.NEXT))
    }

    @Test fun snoozeButton_createsSnoozeAlarm_andKeepsTaskOpen() = runBlocking {
        val id = app.tasks.insert(newTask("Snooze me", 3))
        app.coordinator.schedule(id)
        NotificationActionReceiver().onReceive(
            context, Intent(NotificationActionReceiver.ACTION_SNOOZE).putExtra(MainActivity.EXTRA_TASK_ID, id),
        )
        awaitCondition { alarmPendingIntentExists(id, AlarmSlot.SNOOZE) != null }
        assertEquals(TaskStatus.ACTIVE, app.tasks.get(id)!!.status)
    }

    @Test fun bootReceiver_restoresAlarmsForOpenTasks() = runBlocking {
        val id = app.tasks.insert(newTask("After reboot", 4))
        app.coordinator.cancel(id) // pretend the reboot wiped AlarmManager
        assertNull(alarmPendingIntentExists(id, AlarmSlot.NEXT))
        RestoreRemindersReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
        awaitCondition { alarmPendingIntentExists(id, AlarmSlot.NEXT) != null }
        assertTrue(true)
    }

    // ---- helpers ----------------------------------------------------------------------------

    private fun alarmPendingIntentExists(id: Long, slot: AlarmSlot): android.app.PendingIntent? {
        val i = Intent(context, com.duemate.app.reminders.ReminderReceiver::class.java).apply {
            action = com.duemate.app.reminders.AndroidAlarmBackend.ACTION_REMINDER
            data = android.net.Uri.parse("duemate://alarm/$id/${slot.name}")
        }
        return android.app.PendingIntent.getBroadcast(context, 0, i, android.app.PendingIntent.FLAG_NO_CREATE or android.app.PendingIntent.FLAG_IMMUTABLE)
    }

    private suspend fun awaitStatus(id: Long, status: TaskStatus) = awaitCondition { app.tasks.get(id)?.status == status }

    private suspend fun awaitCondition(timeoutMs: Long = 5000, check: suspend () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) { if (check()) return; kotlinx.coroutines.delay(100) }
        throw AssertionError("condition not met within ${timeoutMs}ms")
    }
}
