package com.duemate.app.reminders

import com.duemate.app.data.SettingsProvider
import com.duemate.app.data.TaskEntity
import com.duemate.app.data.TaskStatus
import com.duemate.app.data.TaskStore
import java.time.Duration
import java.time.Instant

enum class AlarmSlot { NEXT, SNOOZE }

data class AlarmRequest(val taskId: Long, val slot: AlarmSlot, val at: Instant, val kind: ReminderKind, val exact: Boolean)

/** Thin seam over AlarmManager so the scheduling rules can be tested with a fake. */
interface AlarmBackend {
    fun schedule(request: AlarmRequest)
    fun cancel(taskId: Long, slot: AlarmSlot)
}

/** What the notification layer should show after an alarm fires. */
data class FiredReminder(val task: TaskEntity, val slot: AlarmSlot)

/**
 * Owns the lifecycle of a task's alarms.
 *
 * Design: each open task has at most ONE pending "next reminder" alarm (slot NEXT) plus at most one snooze alarm.
 * When the alarm fires, the notification is shown and the next reminder is computed from the planner. That keeps the
 * number of OS alarms tiny, and every change (edit, complete, delete, boot, timezone change) is just "call schedule(id)".
 */
class ReminderCoordinator(
    private val store: TaskStore,
    private val settings: SettingsProvider,
    private val alarms: AlarmBackend,
    private val canScheduleExact: () -> Boolean,
    private val clock: () -> Instant = { Instant.now() },
) {

    /** (Re)computes and sets the next reminder for one task, or cancels everything if it no longer needs any. */
    suspend fun schedule(taskId: Long) {
        val task = store.get(taskId)
        if (task == null || !task.isOpen) {
            cancel(taskId)
            return
        }
        scheduleNext(task)
    }

    private suspend fun scheduleNext(task: TaskEntity) {
        if (!task.remindersEnabled) {
            alarms.cancel(task.id, AlarmSlot.NEXT)
            return
        }
        val s = settings.current()
        val now = clock()
        val next = ReminderPlanner.next(
            deadline = Instant.ofEpochMilli(task.deadlineAt), from = now, settings = s,
            zone = s.zone(), includeOverdue = task.overdueReminders,
        )
        if (next == null) {
            alarms.cancel(task.id, AlarmSlot.NEXT)
        } else {
            alarms.schedule(AlarmRequest(task.id, AlarmSlot.NEXT, next.at, next.kind, exact = wantsExact(task, next.kind)))
        }
    }

    private fun wantsExact(task: TaskEntity, kind: ReminderKind): Boolean =
        canScheduleExact() && (task.alarmStyle || kind == ReminderKind.FINAL_DAY || kind == ReminderKind.DAY_BEFORE)

    fun cancel(taskId: Long) {
        alarms.cancel(taskId, AlarmSlot.NEXT)
        alarms.cancel(taskId, AlarmSlot.SNOOZE)
    }

    /** Marks the task completed and removes every pending alarm for it. */
    suspend fun complete(taskId: Long): Boolean {
        val task = store.get(taskId) ?: return false
        val now = clock().toEpochMilli()
        store.update(task.copy(status = TaskStatus.COMPLETED, completedAt = now, updatedAt = now))
        cancel(taskId)
        return true
    }

    /** Undo for a mistaken "I've done it" (also un-archives). */
    suspend fun restore(taskId: Long) {
        val task = store.get(taskId) ?: return
        val now = clock().toEpochMilli()
        val status = if (task.deadlineAt < now) TaskStatus.OVERDUE else TaskStatus.ACTIVE
        store.update(task.copy(status = status, completedAt = null, updatedAt = now))
        schedule(taskId)
    }

    suspend fun archive(taskId: Long) {
        val task = store.get(taskId) ?: return
        store.update(task.copy(status = TaskStatus.ARCHIVED, updatedAt = clock().toEpochMilli()))
        cancel(taskId)
    }

    /** Called after the deadline or any reminder option of a task was edited. */
    suspend fun onTaskChanged(taskId: Long) {
        val task = store.get(taskId) ?: return
        val now = clock().toEpochMilli()
        if (task.isOpen) {
            val status = if (task.deadlineAt < now) TaskStatus.OVERDUE else TaskStatus.ACTIVE
            if (status != task.status) store.update(task.copy(status = status, updatedAt = now))
            // A moved deadline invalidates any snooze that was set for the old one.
            alarms.cancel(taskId, AlarmSlot.SNOOZE)
        }
        schedule(taskId)
    }

    /**
     * Snooze: one extra alarm [AppSettings.snoozeMinutes] from now. The regular chain keeps going independently,
     * so snoozing can never cause the real deadline reminders to be lost. Returns when it will ring, or null.
     */
    suspend fun snooze(taskId: Long): Instant? {
        val task = store.get(taskId)?.takeIf { it.isOpen } ?: return null
        val s = settings.current()
        val now = clock()
        val deadline = Instant.ofEpochMilli(task.deadlineAt)
        var at = now.plus(Duration.ofMinutes(s.snoozeMinutes.toLong()))
        if (now.isBefore(deadline) && !at.isBefore(deadline)) {
            // Snooze would land after the deadline: ring one minute before it instead (if that is still in the future).
            at = deadline.minus(Duration.ofMinutes(1))
            if (!at.isAfter(now.plus(Duration.ofMinutes(1)))) return null
        }
        alarms.schedule(AlarmRequest(taskId, AlarmSlot.SNOOZE, at, ReminderPlanner.kindFor(at, deadline, s.zone()), exact = canScheduleExact() && task.alarmStyle))
        return at
    }

    /**
     * Alarm fired. Returns the task to notify about, or null if there is nothing to show
     * (completed / archived / deleted in the meantime). The next reminder is scheduled here, before returning.
     */
    suspend fun onFired(taskId: Long, slot: AlarmSlot): FiredReminder? {
        var task = store.get(taskId)
        if (task == null || !task.isOpen || !task.remindersEnabled) {
            cancel(taskId)
            return null
        }
        val now = clock()
        if (task.status == TaskStatus.ACTIVE && task.deadlineAt < now.toEpochMilli()) {
            task = task.copy(status = TaskStatus.OVERDUE, updatedAt = now.toEpochMilli())
            store.update(task)
        }
        if (slot == AlarmSlot.NEXT) scheduleNext(task)
        return FiredReminder(task, slot)
    }

    /** Boot, app update, time/zone change, settings change, exact-alarm permission change, or periodic safety net. */
    suspend fun rescheduleAll() {
        store.markOverdue(clock().toEpochMilli())
        store.openTasks().forEach { scheduleNext(it) }
    }
}
