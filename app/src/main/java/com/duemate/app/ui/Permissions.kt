package com.duemate.app.ui

import android.Manifest
import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver

data class PermissionState(val notifications: Boolean, val exactAlarms: Boolean)

fun readPermissionState(context: Context): PermissionState {
    val notif = (Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED) &&
        NotificationManagerCompat.from(context).areNotificationsEnabled()
    val exact = Build.VERSION.SDK_INT < 31 ||
        (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).canScheduleExactAlarms()
    return PermissionState(notif, exact)
}

fun openNotificationSettings(context: Context) {
    context.startActivity(
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
}

fun openExactAlarmSettings(context: Context) {
    if (Build.VERSION.SDK_INT >= 31) {
        context.startActivity(
            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

fun openBatterySettings(context: Context) {
    runCatching {
        context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/** Re-reads permission state each time the app returns to the foreground (e.g. back from system settings). */
@Composable
fun rememberPermissionState(): PermissionState {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) tick++ }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    @Suppress("UNUSED_EXPRESSION") tick
    return readPermissionState(context)
}

/**
 * Explains *why* each permission is needed before asking. Notification permission is the one that matters;
 * the exact-alarm banner only appears once notifications work, and only as a gentle upgrade.
 */
@Composable
fun PermissionBanners(state: PermissionState, onRefresh: () -> Unit = {}) {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { onRefresh() }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!state.notifications) {
            BannerCard(
                title = "Turn on notifications",
                body = "DueMate can only remind you if it is allowed to show notifications. Without this, deadlines are saved but you won't be alerted.",
                action = "Allow",
            ) {
                if (Build.VERSION.SDK_INT >= 33 &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
                ) {
                    // If the user has denied twice Android silently ignores this request, so fall back to system settings.
                    val activity = context as? android.app.Activity
                    if (activity != null && !activity.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS) && wasAskedBefore(context)) {
                        openNotificationSettings(context)
                    } else {
                        markAsked(context)
                        launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                } else openNotificationSettings(context)
            }
        } else if (!state.exactAlarms) {
            BannerCard(
                title = "Allow exact timing (optional)",
                body = "Without “Alarms & reminders” access, DueMate still reminds you, but Android may deliver reminders a few minutes late. " +
                    "It is used only for day-before, final-day and alarm-style reminders.",
                action = "Open settings",
            ) { openExactAlarmSettings(context) }
        }
    }
}

private fun wasAskedBefore(context: Context) = context.getSharedPreferences("duemate_ui", Context.MODE_PRIVATE).getBoolean("asked_notif", false)
private fun markAsked(context: Context) = context.getSharedPreferences("duemate_ui", Context.MODE_PRIVATE).edit().putBoolean("asked_notif", true).apply()

@Composable
private fun BannerCard(title: String, body: String, action: String, onAction: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { TextButton(onClick = onAction) { Text(action) } }
        }
    }
}
