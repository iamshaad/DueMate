package com.duemate.app.reminders

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.duemate.app.MainActivity
import com.duemate.app.R
import com.duemate.app.data.AppSettings
import com.duemate.app.data.TaskEntity
import com.duemate.app.extraction.TextHeuristics
import java.time.Instant

enum class ChannelTier(val baseId: String, val title: String, val description: String) {
    STANDARD("reminders", "Reminders", "Regular daily deadline reminders"),
    URGENT("urgent", "Urgent reminders", "Day-before and final-day reminders"),
    ALARM("alarm", "Alarm-style reminders", "Loud alarm sound and long vibration for tasks you marked as alarm-style"),
    OVERDUE("overdue", "Overdue reminders", "Reminders about deadlines that have already passed"),
}

class NotificationHelper(private val context: Context) {
    private val manager = NotificationManagerCompat.from(context)
    private val systemManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    fun canPost(): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        return manager.areNotificationsEnabled()
    }

    /**
     * Android freezes a channel's sound/vibration after creation, so the user's sound/vibration choice is part of
     * the channel id. Changing the setting simply selects (and lazily creates) a different channel.
     */
    private fun ensureChannel(tier: ChannelTier, sound: Boolean, vibration: Boolean): String {
        val id = "${tier.baseId}_${if (sound) "s" else "m"}${if (vibration) "v" else "q"}"
        if (systemManager.getNotificationChannel(id) != null) return id

        val importance = when (tier) {
            ChannelTier.STANDARD, ChannelTier.OVERDUE -> NotificationManager.IMPORTANCE_DEFAULT
            else -> NotificationManager.IMPORTANCE_HIGH
        }
        val channel = NotificationChannel(id, tier.title, importance).apply {
            description = tier.description
            enableVibration(vibration)
            if (vibration) vibrationPattern = when (tier) {
                ChannelTier.ALARM -> longArrayOf(0, 800, 300, 800, 300, 800, 300, 800)
                ChannelTier.URGENT -> longArrayOf(0, 400, 200, 400)
                else -> longArrayOf(0, 250, 200, 250)
            }
            if (sound) {
                if (tier == ChannelTier.ALARM) {
                    val uri: Uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                        ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                    setSound(
                        uri,
                        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
                    )
                } else {
                    setSound(
                        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
                    )
                }
            } else setSound(null, null)
        }
        // Retire older sound/vibration variants of the same tier so the system settings list stays tidy.
        systemManager.notificationChannels
            .filter { it.id.startsWith(tier.baseId + "_") && it.id != id }
            .forEach { systemManager.deleteNotificationChannel(it.id) }
        systemManager.createNotificationChannel(channel)
        return id
    }

    fun createDefaultChannels(settings: AppSettings) {
        ChannelTier.values().forEach { ensureChannel(it, settings.soundEnabled, settings.vibrationEnabled) }
    }

    fun show(task: TaskEntity, now: Instant, settings: AppSettings) {
        if (!canPost()) return
        val zone = settings.zone()
        val deadline = Instant.ofEpochMilli(task.deadlineAt)
        val kind = ReminderPlanner.kindFor(now, deadline, zone)
        val text = ReminderText.build(task, now, zone)
        val tier = when (kind) {
            ReminderKind.OVERDUE -> ChannelTier.OVERDUE
            ReminderKind.FINAL_DAY -> if (task.alarmStyle && settings.alarmDeadlineDay) ChannelTier.ALARM else ChannelTier.URGENT
            ReminderKind.DAY_BEFORE -> if (task.alarmStyle && settings.alarmDayBefore) ChannelTier.ALARM else ChannelTier.URGENT
            else -> ChannelTier.STANDARD
        }
        val channelId = ensureChannel(tier, settings.soundEnabled, settings.vibrationEnabled)
        val notificationId = task.id.toInt()

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_stat_duemate)
            .setContentTitle(text.title)
            .setContentText(text.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text.bigText))
            .setCategory(if (tier == ChannelTier.ALARM) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_REMINDER)
            .setPriority(if (tier == ChannelTier.STANDARD || tier == ChannelTier.OVERDUE) NotificationCompat.PRIORITY_DEFAULT else NotificationCompat.PRIORITY_HIGH)
            .setColor(0xFF0F766E.toInt())
            .setWhen(now.toEpochMilli())
            .setAutoCancel(true)
            .setContentIntent(openIntent(task.id))

        // Tapping the notification opens details ("Open"). Android shows at most three action buttons.
        val url = task.applicationUrl?.takeIf { TextHeuristics.isHttpUrl(it) }
        if (url != null && tier != ChannelTier.OVERDUE) {
            builder.addAction(0, "Apply Now", applyIntent(task.id, url))
        }
        builder.addAction(0, "Done", actionIntent(NotificationActionReceiver.ACTION_DONE, task.id))
        builder.addAction(0, "Snooze", actionIntent(NotificationActionReceiver.ACTION_SNOOZE, task.id))
        if (url == null || tier == ChannelTier.OVERDUE) builder.addAction(0, "Open", openIntent(task.id))

        manager.notify(notificationId, builder.build())
    }

    fun showTest(settings: AppSettings) {
        if (!canPost()) return
        val channelId = ensureChannel(ChannelTier.URGENT, settings.soundEnabled, settings.vibrationEnabled)
        manager.notify(
            TEST_ID,
            NotificationCompat.Builder(context, channelId)
                .setSmallIcon(R.drawable.ic_stat_duemate)
                .setContentTitle("DueMate test reminder")
                .setContentText("Notifications are working. Never miss what matters.")
                .setAutoCancel(true)
                .build(),
        )
    }

    fun cancel(taskId: Long) = manager.cancel(taskId.toInt())

    private fun openIntent(taskId: Long): PendingIntent {
        val i = Intent(context, MainActivity::class.java).apply {
            action = MainActivity.ACTION_OPEN_TASK
            data = Uri.parse("duemate://task/$taskId")
            putExtra(MainActivity.EXTRA_TASK_ID, taskId)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(context, 0, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun applyIntent(taskId: Long, url: String): PendingIntent {
        val i = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK }
        // distinct data (the URL) + request code keeps this PendingIntent separate from the others
        return PendingIntent.getActivity(context, taskId.toInt(), i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun actionIntent(action: String, taskId: Long): PendingIntent {
        val i = Intent(context, NotificationActionReceiver::class.java).apply {
            this.action = action
            data = Uri.parse("duemate://action/$action/$taskId")
            putExtra(MainActivity.EXTRA_TASK_ID, taskId)
        }
        return PendingIntent.getBroadcast(context, 0, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    companion object {
        const val TEST_ID = Int.MAX_VALUE - 1
    }
}
