package com.duemate.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.duemate.app.data.TaskCategory
import com.duemate.app.data.TaskEntity
import com.duemate.app.extraction.DateKind
import com.duemate.app.ui.CaptureViewModel
import com.duemate.app.ui.DatePickerDialogWrapper
import com.duemate.app.ui.Format
import com.duemate.app.ui.SaveOutcome
import com.duemate.app.ui.TimePickerDialogWrapper
import com.duemate.app.ui.theme.LocalStatusColors
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReviewScreen(vm: CaptureViewModel, onBack: () -> Unit, onSaved: (Long) -> Unit, onOpenExisting: (Long) -> Unit) {
    val d = vm.draft
    val scope = rememberCoroutineScope()
    var pickDeadlineDate by remember { mutableStateOf(false) }
    var pickDeadlineTime by remember { mutableStateOf(false) }
    var pickEventDate by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var duplicate by remember { mutableStateOf<TaskEntity?>(null) }
    var pastWarning by remember { mutableStateOf(false) }
    val status = LocalStatusColors.current
    val extraction = d.extraction
    val editing = d.editingId != null

    fun doSave(force: Boolean = false, confirmedPast: Boolean = false) = scope.launch {
        when (val r = vm.save(force, confirmedPast)) {
            is SaveOutcome.Saved -> onSaved(r.id)
            is SaveOutcome.Duplicate -> duplicate = r.existing
            is SaveOutcome.Invalid -> error = r.message
            SaveOutcome.InPast -> pastWarning = true
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (editing) "Edit details" else "Review & save") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (!editing) {
                Text(
                    if (extraction?.deadline != null) "Check what DueMate found. Nothing is saved until you confirm."
                    else "No reliable deadline was detected. Enter one below — nothing is saved until you confirm.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                extraction?.warnings?.forEach { w -> WarningRow(w) }
            }

            // ---- deadline: the most important block, highlighted ----
            val uncertain = !editing && extraction?.deadlineNeedsConfirmation == true
            Card(
                colors = CardDefaults.cardColors(containerColor = if (uncertain) status.soonContainer else MaterialTheme.colorScheme.primaryContainer),
                border = BorderStroke(2.dp, if (uncertain) status.soon else MaterialTheme.colorScheme.primary),
                shape = MaterialTheme.shapes.medium,
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Application deadline", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = { pickDeadlineDate = true }, modifier = Modifier.weight(1.4f)) {
                            Icon(Icons.Filled.CalendarMonth, null, Modifier.size(18.dp))
                            Text("  " + (d.deadlineDate?.let { Format.date(it) } ?: "Set date"))
                        }
                        OutlinedButton(onClick = { pickDeadlineTime = true }, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Filled.Schedule, null, Modifier.size(18.dp)); Text("  " + Format.time(d.deadlineTime))
                        }
                    }
                    if (d.timeAssumed) {
                        Text(
                            "No time was given, so ${Format.time(d.deadlineTime)} (end of day, your time zone) is assumed. Change it if the real cutoff is earlier.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    extraction?.deadline?.let { dl ->
                        Text("Why: ${dl.reason}", style = MaterialTheme.typography.bodySmall)
                        Text("Confidence: ${(dl.confidence * 100).toInt()}%", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                    }
                    if (uncertain) {
                        Row(
                            Modifier.fillMaxWidth().clickable { vm.update { it.copy(deadlineConfirmed = !it.deadlineConfirmed) } },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = d.deadlineConfirmed, onCheckedChange = { c -> vm.update { it.copy(deadlineConfirmed = c) } })
                            Text("I've checked this date and it is correct", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }

            // ---- every date found, with what it appears to be ----
            if (extraction != null && extraction.dates.isNotEmpty()) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Dates found in the text", style = MaterialTheme.typography.titleSmall)
                        extraction.dates.forEachIndexed { i, dd ->
                            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("${Format.date(dd.date)} — ${dd.kind.label}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                Text(dd.reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (dd.date != d.deadlineDate) {
                                        TextButton(onClick = {
                                            vm.update { it.copy(deadlineDate = dd.date, deadlineTime = dd.time ?: it.deadlineTime, timeAssumed = dd.time == null, deadlineConfirmed = true) }
                                        }) { Text("Use as deadline") }
                                    }
                                    if (dd.kind != DateKind.APPLICATION_DEADLINE && dd.date != d.eventDate) {
                                        TextButton(onClick = { vm.update { it.copy(eventDate = dd.date) } }) { Text("Use as event date") }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            OutlinedTextField(d.title, { v -> vm.update { it.copy(title = v) } }, Modifier.fillMaxWidth(), label = { Text("Opportunity / event title") }, isError = d.title.isBlank())
            OutlinedTextField(d.description, { v -> vm.update { it.copy(description = v) } }, Modifier.fillMaxWidth(), label = { Text("Short description") }, minLines = 2, maxLines = 6)

            Text("Category", style = MaterialTheme.typography.labelLarge)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(TaskCategory.values().toList()) { c ->
                    FilterChip(selected = d.category == c, onClick = { vm.update { it.copy(category = c) } }, label = { Text(c.label) })
                }
            }

            OutlinedButton(onClick = { pickEventDate = true }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.CalendarMonth, null, Modifier.size(18.dp))
                Text("  Event date (optional): " + (d.eventDate?.let { Format.date(it) } ?: "not set"))
            }
            if (d.eventDate != null) TextButton(onClick = { vm.update { it.copy(eventDate = null) } }) { Text("Remove event date") }

            OutlinedTextField(d.applicationUrl, { v -> vm.update { it.copy(applicationUrl = v) } }, Modifier.fillMaxWidth(), label = { Text("Application / registration link") }, singleLine = true,
                supportingText = { if (d.applicationUrl.isBlank()) Text("No application link found — add one if there is one.") })
            OutlinedTextField(d.sourceUrl, { v -> vm.update { it.copy(sourceUrl = v) } }, Modifier.fillMaxWidth(), label = { Text("Original source link") }, singleLine = true)
            OutlinedTextField(d.notes, { v -> vm.update { it.copy(notes = v) } }, Modifier.fillMaxWidth(), label = { Text("Additional notes") }, minLines = 2, maxLines = 6)

            // ---- reminders ----
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Reminder schedule", style = MaterialTheme.typography.titleSmall)
                    SwitchRow("Remind me until it's done", "Daily, then more often the day before and on the final day.", d.remindersEnabled) { c -> vm.update { it.copy(remindersEnabled = c) } }
                    SwitchRow("Alarm-style alerts", "Louder sound and stronger vibration for day-before and final-day reminders.", d.alarmStyle, d.remindersEnabled) { c -> vm.update { it.copy(alarmStyle = c) } }
                    SwitchRow("Remind me if it becomes overdue", "Bounded: at most daily for 2 weeks.", d.overdueReminders, d.remindersEnabled) { c -> vm.update { it.copy(overdueReminders = c) } }
                    Text("Times can be changed in Settings.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }

            Button(
                onClick = {
                    error = null
                    if (d.deadlineDate != null && d.needsConfirmation) { error = "Please tick the box to confirm the highlighted deadline."; return@Button }
                    doSave()
                },
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            ) { Text(if (editing) "Save changes" else "Save & schedule reminders") }
        }
    }

    if (pickDeadlineDate) DatePickerDialogWrapper(d.deadlineDate, { pickDeadlineDate = false }) { p ->
        vm.update { it.copy(deadlineDate = p, deadlineConfirmed = true) }
    }
    if (pickDeadlineTime) TimePickerDialogWrapper(d.deadlineTime, "Deadline time", { pickDeadlineTime = false }) { t ->
        vm.update { it.copy(deadlineTime = t, timeAssumed = false) }
    }
    if (pickEventDate) DatePickerDialogWrapper(d.eventDate, { pickEventDate = false }) { p -> vm.update { it.copy(eventDate = p) } }

    if (pastWarning) AlertDialog(
        onDismissRequest = { pastWarning = false },
        title = { Text("This deadline has already passed") },
        text = { Text("DueMate will save it as Overdue. Is the date right? You can go back and change it.") },
        confirmButton = { TextButton(onClick = { pastWarning = false; doSave(confirmedPast = true) }) { Text("Save as overdue") } },
        dismissButton = { TextButton(onClick = { pastWarning = false }) { Text("Change date") } },
    )

    duplicate?.let { existing ->
        AlertDialog(
            onDismissRequest = { duplicate = null },
            title = { Text("Looks like a duplicate") },
            text = { Text("“${existing.title}” with the same deadline or source link is already saved.") },
            confirmButton = { TextButton(onClick = { duplicate = null; doSave(force = true, confirmedPast = true) }) { Text("Save anyway") } },
            dismissButton = { TextButton(onClick = { val id = existing.id; duplicate = null; onOpenExisting(id) }) { Text("Open existing") } },
        )
    }
}

@Composable
private fun WarningRow(text: String) {
    val s = LocalStatusColors.current
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
        Icon(Icons.Filled.Warning, null, tint = s.soon, modifier = Modifier.size(18.dp))
        Text(text, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun SwitchRow(title: String, subtitle: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked && enabled, onCheckedChange = onChange, enabled = enabled)
    }
}
