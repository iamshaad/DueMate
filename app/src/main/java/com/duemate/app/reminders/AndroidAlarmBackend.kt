package com.duemate.app.reminders

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build

class AndroidAlarmBackend(private val context: Context) : AlarmBackend {
    private val manager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    fun canScheduleExact(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || manager.canScheduleExactAlarms()

    override fun schedule(request: AlarmRequest) {
        val pi = pendingIntent(request.taskId, request.slot, create = true)!!
        val at = request.at.toEpochMilli()
        try {
            if (request.exact && canScheduleExact()) {
                manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            } else {
                // Fallback when exact alarms are not granted/justified: fires in Doze maintenance windows,
                // typically within minutes, but the OS may delay it.
                manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            }
        } catch (_: SecurityException) {
            // Permission revoked between the check and the call.
            manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    override fun cancel(taskId: Long, slot: AlarmSlot) {
        pendingIntent(taskId, slot, create = false)?.let {
            manager.cancel(it)
            it.cancel()
        }
    }

    private fun pendingIntent(taskId: Long, slot: AlarmSlot, create: Boolean): PendingIntent? {
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = ACTION_REMINDER
            // A unique data URI makes each (task, slot) its own PendingIntent identity.
            data = Uri.parse("duemate://alarm/$taskId/${slot.name}")
            putExtra(EXTRA_TASK_ID, taskId)
            putExtra(EXTRA_SLOT, slot.name)
        }
        val flags = PendingIntent.FLAG_IMMUTABLE or
            if (create) PendingIntent.FLAG_UPDATE_CURRENT else PendingIntent.FLAG_NO_CREATE
        return PendingIntent.getBroadcast(context, 0, intent, flags)
    }

    companion object {
        const val ACTION_REMINDER = "com.duemate.app.action.REMINDER"
        const val EXTRA_TASK_ID = "task_id"
        const val EXTRA_SLOT = "slot"
    }
}
