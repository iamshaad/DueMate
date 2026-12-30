package com.duemate.app.reminders

import com.duemate.app.data.AppSettings
import com.duemate.app.data.SettingsProvider
import com.duemate.app.data.TaskCategory
import com.duemate.app.data.TaskEntity
import com.duemate.app.data.TaskStatus
import com.duemate.app.data.TaskStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

private class FakeStore : TaskStore {
    val tasks = mutableMapOf<Long, TaskEntity>()
    override suspend fun get(id: Long) = tasks[id]
    override suspend fun openTasks() = tasks.values.filter { it.isOpen }
    override suspend fun update(task: TaskEntity) { tasks[task.id] = task }
    override suspend fun markOverdue(nowMillis: Long): Int {
        var n = 0
        tasks.replaceAll { _, t -> if (t.status == TaskStatus.ACTIVE && t.deadlineAt < nowMillis) { n++; t.copy(status = TaskStatus.OVERDUE) } else t }
        return n
    }
}

private class FakeAlarms : AlarmBackend {
    val pending = mutableMapOf<Pair<Long, AlarmSlot>, AlarmRequest>()
    override fun schedule(request: AlarmRequest) { pending[request.taskId to request.slot] = request }
    override fun cancel(taskId: Long, slot: AlarmSlot) { pending.remove(taskId to slot) }
    fun next(id: Long) = pending[id to AlarmSlot.NEXT]
    fun snooze(id: Long) = pending[id to AlarmSlot.SNOOZE]
}

class ReminderCoordinatorTest {
    private val zone = ZoneId.of("Asia/Dhaka")
    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int = 0): Instant = LocalDateTime.of(y, mo, d, h, mi).atZone(zone).toInstant()

    private val store = FakeStore()
    private val alarms = FakeAlarms()
    private var now = at(2027, 1, 5, 10)
    private var settings = AppSettings(timeZoneId = "Asia/Dhaka")
    private var exact = true
    private val coordinator = ReminderCoordinator(store, SettingsProvider { settings }, alarms, { exact }, { now })

    private fun task(id: Long = 1, deadline: Instant = at(2027, 1, 15, 23, 59), status: TaskStatus = TaskStatus.ACTIVE, alarm: Boolean = false) = TaskEntity(
        id = id, title = "Summit", category = TaskCategory.CONFERENCES, deadlineAt = deadline.toEpochMilli(),
        createdAt = now.toEpochMilli(), updatedAt = now.toEpochMilli(), status = status, alarmStyle = alarm,
    ).also { store.tasks[id] = it }

    // ---- scheduling -------------------------------------------------------------------------

    @Test fun schedule_setsOneAlarmAtTheNextReminder() = runBlocking {
        task()
        coordinator.schedule(1)
        assertEquals(at(2027, 1, 6, 9), alarms.next(1)?.at)
        assertEquals(1, alarms.pending.size)
    }

    @Test fun scheduleOfMissingOrFinishedTask_cancelsEverything() = runBlocking {
        task(1)
        coordinator.schedule(1)
        store.tasks[1] = store.tasks[1]!!.copy(status = TaskStatus.COMPLETED)
        coordinator.schedule(1)
        assertTrue(alarms.pending.isEmpty())
        coordinator.schedule(999)
        assertTrue(alarms.pending.isEmpty())
    }

    @Test fun remindersDisabled_noAlarm() = runBlocking {
        task(); store.tasks[1] = store.tasks[1]!!.copy(remindersEnabled = false)
        coordinator.schedule(1)
        assertNull(alarms.next(1))
    }

    @Test fun exactAlarmsOnlyForTimeCriticalReminders_andOnlyWhenPermitted() = runBlocking {
        task()
        coordinator.schedule(1)                                // plain daily reminder -> inexact
        assertFalse(alarms.next(1)!!.exact)
        now = at(2027, 1, 14, 8); coordinator.schedule(1)      // day before -> exact
        assertTrue(alarms.next(1)!!.exact)
        exact = false; coordinator.schedule(1)                 // permission missing -> falls back, never throws
        assertFalse(alarms.next(1)!!.exact)
    }

    // ---- full chain ------------------------------------------------------------------------

    @Test fun firingEachAlarm_advancesTheChain_untilDeadline_thenStops() = runBlocking {
        val deadline = at(2027, 1, 15, 23, 59)
        task(deadline = deadline); store.tasks[1] = store.tasks[1]!!.copy(overdueReminders = false)
        coordinator.schedule(1)
        val fired = mutableListOf<Instant>()
        var guard = 0
        while (alarms.next(1) != null) {
            val req = alarms.next(1)!!
            assertTrue("each alarm is later than the previous", fired.isEmpty() || req.at.isAfter(fired.last()))
            now = req.at
            val f = coordinator.onFired(1, AlarmSlot.NEXT)
            assertNotNull(f); fired += req.at
            assertTrue("bounded chain", ++guard < 100)
        }
        assertTrue(fired.all { it.isBefore(deadline) })
        assertTrue("daily + day-before + final-day reminders were delivered", fired.size >= 8 + 3 + 4)
        val dayBefore = fired.count { it.atZone(zone).toLocalDate() == deadline.atZone(zone).toLocalDate().minusDays(1) }
        assertTrue("more than one reminder the day before", dayBefore >= 2)
    }

    @Test fun overdueChain_isBounded() = runBlocking {
        val deadline = at(2027, 1, 15, 12)
        task(deadline = deadline)
        now = at(2027, 1, 15, 13); store.markOverdue(now.toEpochMilli())
        coordinator.schedule(1)
        var n = 0
        while (alarms.next(1) != null && n < 100) { now = alarms.next(1)!!.at; coordinator.onFired(1, AlarmSlot.NEXT); n++ }
        assertEquals(AppSettings.OVERDUE_MAX_DAYS, n)
        assertNull(alarms.next(1))
    }

    @Test fun firstFiringAfterDeadline_marksTaskOverdue_andIsNeverDeleted() = runBlocking {
        task(deadline = at(2027, 1, 15, 12))
        now = at(2027, 1, 16, 9)
        val f = coordinator.onFired(1, AlarmSlot.NEXT)
        assertEquals(TaskStatus.OVERDUE, f?.task?.status)
        assertEquals(TaskStatus.OVERDUE, store.tasks[1]?.status)
    }

    // ---- completion -------------------------------------------------------------------------

    @Test fun complete_stopsAllRemindersAndKeepsTheTask() = runBlocking {
        task(); coordinator.schedule(1); coordinator.snooze(1)
        assertEquals(2, alarms.pending.size)
        assertTrue(coordinator.complete(1))
        assertTrue(alarms.pending.isEmpty())
        val t = store.tasks[1]!!
        assertEquals(TaskStatus.COMPLETED, t.status)
        assertNotNull(t.completedAt)
        assertEquals("Summit", t.title)
    }

    @Test fun alarmFiringAfterCompletion_showsNothing() = runBlocking {
        task(); coordinator.schedule(1)
        coordinator.complete(1)
        assertNull(coordinator.onFired(1, AlarmSlot.NEXT))
        assertTrue(alarms.pending.isEmpty())
    }

    @Test fun restore_reactivatesAndReschedules() = runBlocking {
        task(); coordinator.complete(1)
        coordinator.restore(1)
        assertEquals(TaskStatus.ACTIVE, store.tasks[1]!!.status)
        assertNull(store.tasks[1]!!.completedAt)
        assertNotNull(alarms.next(1))
    }

    @Test fun restore_ofPastDeadlineBecomesOverdue() = runBlocking {
        task(deadline = at(2027, 1, 1, 12)); coordinator.complete(1)
        coordinator.restore(1)
        assertEquals(TaskStatus.OVERDUE, store.tasks[1]!!.status)
    }

    @Test fun archive_cancelsReminders() = runBlocking {
        task(); coordinator.schedule(1)
        coordinator.archive(1)
        assertTrue(alarms.pending.isEmpty())
        assertEquals(TaskStatus.ARCHIVED, store.tasks[1]!!.status)
    }

    @Test fun cancel_removesBothSlots_forDeletion() = runBlocking {
        task(); coordinator.schedule(1); coordinator.snooze(1)
        coordinator.cancel(1)
        assertTrue(alarms.pending.isEmpty())
    }

    // ---- snooze -----------------------------------------------------------------------------

    @Test fun snooze_ringsAfterConfiguredInterval_withoutLosingTheRegularChain() = runBlocking {
        task(); coordinator.schedule(1)
        val regular = alarms.next(1)!!.at
        val at = coordinator.snooze(1)
        assertEquals(now.plus(Duration.ofHours(1)), at)
        assertEquals(at, alarms.snooze(1)?.at)
        assertEquals(regular, alarms.next(1)?.at)
    }

    @Test fun snooze_respectsCustomInterval() = runBlocking {
        settings = settings.copy(snoozeMinutes = 15)
        task()
        assertEquals(now.plus(Duration.ofMinutes(15)), coordinator.snooze(1))
    }

    @Test fun snooze_neverRingsAfterTheDeadline() = runBlocking {
        val deadline = at(2027, 1, 15, 23, 59)
        task(deadline = deadline)
        now = at(2027, 1, 15, 23, 30)
        val at = coordinator.snooze(1)
        assertTrue(at == null || at.isBefore(deadline))
    }

    @Test fun snooze_ofCompletedTask_isIgnored() = runBlocking {
        task(); coordinator.complete(1)
        assertNull(coordinator.snooze(1))
        assertTrue(alarms.pending.isEmpty())
    }

    @Test fun firedSnooze_doesNotScheduleAnotherRegularReminder() = runBlocking {
        task(); coordinator.schedule(1)
        coordinator.snooze(1)
        val regular = alarms.next(1)
        now = alarms.snooze(1)!!.at
        assertNotNull(coordinator.onFired(1, AlarmSlot.SNOOZE))
        assertEquals(regular, alarms.next(1))
    }

    // ---- editing ----------------------------------------------------------------------------

    @Test fun changingDeadline_reschedulesAndDropsStaleSnooze() = runBlocking {
        task(); coordinator.schedule(1); coordinator.snooze(1)
        assertEquals(ReminderKind.DAILY, alarms.next(1)!!.kind)          // Jan 6 was a plain daily reminder for a Jan 15 deadline
        store.tasks[1] = store.tasks[1]!!.copy(deadlineAt = at(2027, 1, 7, 18).toEpochMilli())
        coordinator.onTaskChanged(1)
        assertNull("snooze set for the old deadline is dropped", alarms.snooze(1))
        val new = alarms.next(1)!!
        assertEquals(at(2027, 1, 6, 9), new.at)
        assertEquals("Jan 6 is now the day before the deadline", ReminderKind.DAY_BEFORE, new.kind)
        assertTrue(new.at.isBefore(at(2027, 1, 7, 18)))
    }

    @Test fun movingDeadlineIntoThePast_marksOverdue() = runBlocking {
        task()
        store.tasks[1] = store.tasks[1]!!.copy(deadlineAt = at(2027, 1, 1, 12).toEpochMilli())
        coordinator.onTaskChanged(1)
        assertEquals(TaskStatus.OVERDUE, store.tasks[1]!!.status)
    }

    @Test fun movingOverdueDeadlineIntoFuture_reactivates() = runBlocking {
        task(deadline = at(2027, 1, 1, 12), status = TaskStatus.OVERDUE)
        store.tasks[1] = store.tasks[1]!!.copy(deadlineAt = at(2027, 1, 20, 12).toEpochMilli())
        coordinator.onTaskChanged(1)
        assertEquals(TaskStatus.ACTIVE, store.tasks[1]!!.status)
        assertNotNull(alarms.next(1))
    }

    @Test fun settingsChange_isPickedUpByRescheduleAll() = runBlocking {
        task(); coordinator.schedule(1)
        settings = settings.copy(dailyMinutes = 7 * 60)
        coordinator.rescheduleAll()
        assertEquals(at(2027, 1, 6, 7), alarms.next(1)?.at)
    }

    // ---- reboot / update / timezone ---------------------------------------------------------

    @Test fun rebootRestoresAlarmsForOpenTasksOnly() = runBlocking {
        task(1); task(2, deadline = at(2027, 2, 1, 12)); task(3, status = TaskStatus.COMPLETED); task(4, status = TaskStatus.ARCHIVED)
        coordinator.rescheduleAll()
        alarms.pending.clear() // simulate reboot wiping AlarmManager
        coordinator.rescheduleAll() // what RestoreRemindersReceiver does on BOOT_COMPLETED
        assertNotNull(alarms.next(1)); assertNotNull(alarms.next(2))
        assertNull(alarms.next(3)); assertNull(alarms.next(4))
    }

    @Test fun rescheduleAll_marksPassedDeadlinesOverdue() = runBlocking {
        task(deadline = at(2027, 1, 3, 12))
        coordinator.rescheduleAll()
        assertEquals(TaskStatus.OVERDUE, store.tasks[1]!!.status)
    }

    @Test fun timeZoneChange_movesAlarmsToTheNewLocalTime() = runBlocking {
        task(); coordinator.rescheduleAll()
        val dhaka = alarms.next(1)!!.at
        settings = settings.copy(timeZoneId = "UTC")
        coordinator.rescheduleAll()
        assertTrue(alarms.next(1)!!.at != dhaka)
        assertEquals(LocalDateTime.of(2027, 1, 5, 9, 0), alarms.next(1)!!.at.atZone(ZoneId.of("UTC")).toLocalDateTime())
    }

    @Test fun rescheduleAll_isIdempotent_noDuplicateAlarms() = runBlocking {
        task(1); task(2)
        repeat(3) { coordinator.rescheduleAll() }
        assertEquals(2, alarms.pending.size)
    }
}
