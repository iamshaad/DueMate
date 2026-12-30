package com.duemate.app.ui.screens

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.InputChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.duemate.app.data.AppSettings
import com.duemate.app.data.OverdueFrequency
import com.duemate.app.data.ThemeMode
import com.duemate.app.ui.Format
import com.duemate.app.ui.PermissionBanners
import com.duemate.app.ui.SettingsViewModel
import com.duemate.app.ui.TimePickerDialogWrapper
import com.duemate.app.ui.openBatterySettings
import com.duemate.app.ui.rememberPermissionState
import java.time.LocalTime
import java.time.ZoneId

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(onBack: () -> Unit, vm: SettingsViewModel = viewModel()) {
    val s by vm.settings.collectAsStateWithLifecycle(initialValue = AppSettings())
    val context = LocalContext.current
    val perms = rememberPermissionState()
    var pickFor by remember { mutableStateOf<((Int) -> Unit)?>(null) }
    var pickInitial by remember { mutableStateOf(9 * 60) }

    fun askTime(initial: Int, onPick: (Int) -> Unit) { pickInitial = initial; pickFor = onPick }
    fun toast(m: String) = Toast.makeText(context, m, Toast.LENGTH_LONG).show()

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri -> uri?.let { vm.export(it, ::toast) } }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { vm.import(it, ::toast) } }

    Scaffold(
        topBar = {
            TopAppBar(title = { Text("Settings") }, navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } })
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (!perms.notifications || !perms.exactAlarms) PermissionBanners(perms)

            Group("Reminder schedule") {
                TimeRow("Daily reminder", s.dailyMinutes) { askTime(s.dailyMinutes) { m -> vm.update { it.copy(dailyMinutes = m) } } }
                SwitchRow("Second daily reminder", "An extra evening nudge on regular days.", s.secondDailyEnabled) { c -> vm.update { it.copy(secondDailyEnabled = c) } }
                if (s.secondDailyEnabled) TimeRow("Second reminder time", s.secondDailyMinutes) { askTime(s.secondDailyMinutes) { m -> vm.update { it.copy(secondDailyMinutes = m) } } }

                TimeList("Day before the deadline", s.dayBeforeMinutes, onAdd = { askTime(14 * 60) { m -> vm.update { it.copy(dayBeforeMinutes = (it.dayBeforeMinutes + m).distinct().sorted()) } } },
                    onRemove = { m -> vm.update { it.copy(dayBeforeMinutes = it.dayBeforeMinutes - m) } })
                TimeList("Deadline day", s.deadlineDayMinutes, onAdd = { askTime(12 * 60) { m -> vm.update { it.copy(deadlineDayMinutes = (it.deadlineDayMinutes + m).distinct().sorted()) } } },
                    onRemove = { m -> vm.update { it.copy(deadlineDayMinutes = it.deadlineDayMinutes - m) } })

                ChoiceRow("Extra final-day reminder before the deadline", listOf(0, 30, 60, 120), s.finalOffsetMinutes, { if (it == 0) "Off" else minutesLabel(it) + " before" }) { v -> vm.update { it.copy(finalOffsetMinutes = v) } }
                ChoiceRow("Repeat on deadline day after the last time", listOf(0, 60, 120, 180), s.deadlineDayRepeatMinutes, { if (it == 0) "Off" else "every " + minutesLabel(it) }) { v -> vm.update { it.copy(deadlineDayRepeatMinutes = v) } }
                ChoiceRow("Snooze", listOf(15, 30, 60, 120, 240), s.snoozeMinutes, { minutesLabel(it) }) { v -> vm.update { it.copy(snoozeMinutes = v) } }
                Text("Reminders never fire after the deadline, and never closer than 10 minutes to another.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Group("Overdue") {
                ChoiceRow("Overdue reminders", OverdueFrequency.values().toList(), s.overdueFrequency, { it.label }) { v -> vm.update { it.copy(overdueFrequency = v) } }
                Text("Stops after 14 days. Overdue tasks are never deleted automatically.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Group("Sound & vibration") {
                SwitchRow("Notification sound", "Applies to all reminders.", s.soundEnabled) { c -> vm.update { it.copy(soundEnabled = c) } }
                SwitchRow("Vibration", "Applies to all reminders.", s.vibrationEnabled) { c -> vm.update { it.copy(vibrationEnabled = c) } }
                SwitchRow("Day-before alarm", "For tasks marked alarm-style.", s.alarmDayBefore) { c -> vm.update { it.copy(alarmDayBefore = c) } }
                SwitchRow("Deadline-day alarm", "For tasks marked alarm-style.", s.alarmDeadlineDay) { c -> vm.update { it.copy(alarmDeadlineDay = c) } }
                OutlinedButton(onClick = { vm.sendTestNotification() }, modifier = Modifier.fillMaxWidth()) { Text("Send a test notification") }
            }

            Group("New tasks") {
                SwitchRow("Reminders on by default", "", s.defaultRemindersEnabled) { c -> vm.update { it.copy(defaultRemindersEnabled = c) } }
                SwitchRow("Alarm-style by default", "Louder alerts for day-before and final-day reminders.", s.defaultAlarmStyle) { c -> vm.update { it.copy(defaultAlarmStyle = c) } }
                TimeRow("Assumed time when none is given", s.defaultDeadlineMinutes) { askTime(s.defaultDeadlineMinutes) { m -> vm.update { it.copy(defaultDeadlineMinutes = m) } } }
            }

            Group("Time zone & appearance") {
                var zoneText by remember(s.timeZoneId) { mutableStateOf(s.timeZoneId) }
                val valid = zoneText.isBlank() || runCatching { ZoneId.of(zoneText.trim()) }.isSuccess
                OutlinedTextField(
                    zoneText, { zoneText = it }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("Time zone (blank = device: ${ZoneId.systemDefault()})") },
                    placeholder = { Text("e.g. Asia/Dhaka") }, isError = !valid,
                    supportingText = { if (!valid) Text("Unknown time zone ID") },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { vm.update { it.copy(timeZoneId = zoneText.trim()) } }, enabled = valid && zoneText.trim() != s.timeZoneId) { Text("Apply") }
                    OutlinedButton(onClick = { zoneText = "Asia/Dhaka"; vm.update { it.copy(timeZoneId = "Asia/Dhaka") } }) { Text("Use Asia/Dhaka") }
                }
                ChoiceRow("Theme", ThemeMode.values().toList(), s.themeMode, { it.label }) { v -> vm.update { it.copy(themeMode = v) } }
            }

            Group("Reliability") {
                Text(
                    "Android can delay or drop alarms on phones with aggressive battery saving (common on Xiaomi, Oppo, Vivo, Samsung and others). " +
                        "DueMate re-arms its reminders after restarts and about every 12 hours, but cannot guarantee delivery under every battery configuration. " +
                        "For the best results, set DueMate to “Unrestricted” battery use.",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedButton(onClick = { openBatterySettings(context) }, modifier = Modifier.fillMaxWidth()) { Text("Open battery settings") }
            }

            Group("Backup (stays on your device)") {
                Text("Export your saved deadlines to a JSON file you control, or restore from one.", style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { exportLauncher.launch("duemate-backup.json") }, Modifier.weight(1f)) { Text("Export") }
                    OutlinedButton(onClick = { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) }, Modifier.weight(1f)) { Text("Import") }
                }
            }

            Group("Optional AI extraction") {
                Text(
                    "Off by default. DueMate works fully without it. When on, and only for captures where you tick “Improve with AI”, the pasted text is sent to the endpoint below. " +
                        "Use any OpenAI-compatible service. Your key is stored encrypted on this device and is never part of the app.",
                    style = MaterialTheme.typography.bodySmall,
                )
                SwitchRow("Enable AI option", "", s.aiEnabled) { c -> vm.update { it.copy(aiEnabled = c) } }
                if (s.aiEnabled) {
                    var url by remember(s.aiBaseUrl) { mutableStateOf(s.aiBaseUrl) }
                    var model by remember(s.aiModel) { mutableStateOf(s.aiModel) }
                    var key by remember { mutableStateOf("") }
                    var hasKey by remember { mutableStateOf(vm.hasAiKey()) }
                    OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("API base URL (https)") })
                    OutlinedTextField(model, { model = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Model") })
                    OutlinedTextField(
                        key, { key = it }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text(if (hasKey) "API key saved — enter a new one to replace" else "API key") },
                        visualTransformation = PasswordVisualTransformation(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            if (!url.trim().startsWith("https://")) { toast("The API URL must start with https://"); return@Button }
                            vm.update { it.copy(aiBaseUrl = url.trim().trimEnd('/'), aiModel = model.trim()) }
                            if (key.isNotBlank()) { vm.setAiKey(key); key = ""; hasKey = true }
                            toast("AI settings saved.")
                        }) { Text("Save") }
                        if (hasKey) TextButton(onClick = { vm.setAiKey(null); hasKey = false }) { Text("Remove key") }
                    }
                }
            }

            Text("DueMate 1.0 · Never Miss What Matters.\nNo account. Your data stays on this device.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

    pickFor?.let { cb ->
        TimePickerDialogWrapper(LocalTime.of(pickInitial / 60, pickInitial % 60), onDismiss = { pickFor = null }) { t -> cb(t.hour * 60 + t.minute) }
    }
}

private fun minutesLabel(m: Int) = when {
    m % 60 == 0 && m >= 60 -> "${m / 60} hour${if (m == 60) "" else "s"}"
    else -> "$m min"
}

@Composable
private fun Group(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), shape = MaterialTheme.shapes.medium,
        ) { Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { content() } }
    }
}

@Composable
private fun TimeRow(label: String, minutes: Int, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        OutlinedButton(onClick = onClick) { Text(Format.minutes(minutes)) }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun TimeList(label: String, minutes: List<Int>, onAdd: () -> Unit, onRemove: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            minutes.forEach { m ->
                InputChip(selected = false, onClick = { onRemove(m) }, label = { Text(Format.minutes(m)) },
                    trailingIcon = { Icon(Icons.Filled.Clear, "Remove ${Format.minutes(m)}") })
            }
            TextButton(onClick = onAdd) { Icon(Icons.Filled.Add, null); Text(" Add time") }
        }
        if (minutes.isEmpty()) Text("No times — nothing is scheduled for this day.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun <T> ChoiceRow(label: String, options: List<T>, selected: T, text: (T) -> String, onSelect: (T) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { o -> FilterChip(selected = o == selected, onClick = { onSelect(o) }, label = { Text(text(o)) }) }
        }
    }
}
