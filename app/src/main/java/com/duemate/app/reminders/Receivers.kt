package com.duemate.app.reminders

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast
import com.duemate.app.DueMateApp
import com.duemate.app.MainActivity
import kotlinx.coroutines.launch
import java.time.Instant

/** Runs suspend work inside a broadcast without losing the process (goAsync gives ~10 s). */
abstract class AsyncReceiver : BroadcastReceiver() {
    final override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as DueMateApp
        val pending = goAsync()
        app.appScope.launch {
            try {
                handle(app, intent)
            } finally {
                pending?.finish()
            }
        }
    }

    abstract suspend fun handle(app: DueMateApp, intent: Intent)
}

/** The alarm itself: show the notification, then schedule the next reminder. */
class ReminderReceiver : AsyncReceiver() {
    override suspend fun handle(app: DueMateApp, intent: Intent) {
        val taskId = intent.getLongExtra(AndroidAlarmBackend.EXTRA_TASK_ID, -1)
        if (taskId < 0) return
        val slot = runCatching { AlarmSlot.valueOf(intent.getStringExtra(AndroidAlarmBackend.EXTRA_SLOT) ?: "") }.getOrDefault(AlarmSlot.NEXT)
        val fired = app.coordinator.onFired(taskId, slot) ?: run {
            app.notifications.cancel(taskId)
            return
        }
        app.notifications.show(fired.task, Instant.now(), app.settingsRepository.current())
    }
}

/** Done / Snooze buttons on the notification. Dismissing the notification does NOT come through here. */
class NotificationActionReceiver : AsyncReceiver() {
    override suspend fun handle(app: DueMateApp, intent: Intent) {
        val taskId = intent.getLongExtra(MainActivity.EXTRA_TASK_ID, -1)
        if (taskId < 0) return
        when (intent.action) {
            ACTION_DONE -> {
                app.coordinator.complete(taskId)
                app.notifications.cancel(taskId)
            }
            ACTION_SNOOZE -> {
                val at = app.coordinator.snooze(taskId)
                app.notifications.cancel(taskId)
                if (at == null) {
                    // Nothing to snooze to (e.g. the deadline is imminent); the regular chain still continues.
                    app.coordinator.schedule(taskId)
                }
            }
        }
    }

    companion object {
        const val ACTION_DONE = "com.duemate.app.action.DONE"
        const val ACTION_SNOOZE = "com.duemate.app.action.SNOOZE"
    }
}

/** Alarms do not survive a reboot, and time/zone/permission changes can invalidate them: rebuild everything. */
class RestoreRemindersReceiver : AsyncReceiver() {
    override suspend fun handle(app: DueMateApp, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_LOCKED_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_TIME_CHANGED,
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED,
            -> app.coordinator.rescheduleAll()
        }
    }
}
