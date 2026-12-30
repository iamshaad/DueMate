package com.duemate.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.duemate.app.DueMateApp
import com.duemate.app.data.AppSettings
import com.duemate.app.data.TaskEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import java.time.Instant

/** Actions on one saved task. Every action keeps the alarms in sync through the ReminderCoordinator. */
class DetailsViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as DueMateApp

    fun task(id: Long): Flow<TaskEntity?> = app.tasks.observe(id)
    val settings get() = app.settingsRepository.settings

    fun complete(id: Long) = viewModelScope.launch {
        app.coordinator.complete(id)
        app.notifications.cancel(id)
    }

    fun restore(id: Long) = viewModelScope.launch { app.coordinator.restore(id) }

    fun archive(id: Long) = viewModelScope.launch {
        app.coordinator.archive(id)
        app.notifications.cancel(id)
    }

    fun delete(id: Long, then: () -> Unit) = viewModelScope.launch {
        app.coordinator.cancel(id)
        app.notifications.cancel(id)
        app.tasks.delete(id)
        then()
    }

    /** Returns the time the snooze will ring, or null if it could not be scheduled. */
    fun snooze(id: Long, onResult: (Instant?) -> Unit) = viewModelScope.launch {
        val at = app.coordinator.snooze(id)
        app.notifications.cancel(id)
        onResult(at)
    }

    fun saveNotes(task: TaskEntity, notes: String) = viewModelScope.launch {
        app.tasks.update(task.copy(notes = notes, updatedAt = System.currentTimeMillis()))
    }

    fun setReminderOptions(task: TaskEntity, enabled: Boolean, alarm: Boolean, overdue: Boolean) = viewModelScope.launch {
        app.tasks.update(task.copy(remindersEnabled = enabled, alarmStyle = alarm, overdueReminders = overdue, updatedAt = System.currentTimeMillis()))
        app.coordinator.onTaskChanged(task.id)
        if (!enabled) app.notifications.cancel(task.id)
    }

    fun changeDeadline(task: TaskEntity, newDeadlineAt: Long) = viewModelScope.launch {
        app.tasks.update(task.copy(deadlineAt = newDeadlineAt, deadlineTimeAssumed = false, updatedAt = System.currentTimeMillis()))
        app.coordinator.onTaskChanged(task.id)
    }

    fun zone(settings: AppSettings) = settings.zone()
}
