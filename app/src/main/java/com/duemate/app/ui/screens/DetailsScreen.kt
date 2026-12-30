package com.duemate.app.ui.screens

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Snooze
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material.icons.filled.Event
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.duemate.app.data.AppSettings
import com.duemate.app.data.TaskEntity
import com.duemate.app.data.TaskStatus
import com.duemate.app.extraction.DetectedDatesJson
import com.duemate.app.ui.CaptureViewModel
import com.duemate.app.ui.ConfirmDoneDialog
import com.duemate.app.ui.DatePickerDialogWrapper
import com.duemate.app.ui.DetailsViewModel
import com.duemate.app.ui.Format
import com.duemate.app.ui.RemainingBadge
import com.duemate.app.ui.TimePickerDialogWrapper
import com.duemate.app.ui.openUrl
import com.duemate.app.ui.urgencyStyle
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailsScreen(taskId: Long, capture: CaptureViewModel, onBack: () -> Unit, onEdit: () -> Unit, vm: DetailsViewModel = viewModel()) {
    val context = LocalContext.current
    val loaded by remember(taskId) { vm.task(taskId).map { LoadedTask(it) } }.collectAsStateWithLifecycle(initialValue = null)
    val settings by vm.settings.collectAsStateWithLifecycle(initialValue = AppSettings())
    val zone = settings.zone()

    // Live clock so "remaining hours" stays correct while the screen is open.
    var now by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(Unit) { while (true) { delay(30_000); now = Instant.now() } }

    var confirmDone by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var changeDate by remember { mutableStateOf(false) }
    var pickedDate by remember { mutableStateOf<LocalDate?>(null) }
    var showRaw by remember { mutableStateOf(false) }

    val t = loaded?.task
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Details") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = {
                    if (t != null) {
                        IconButton(onClick = { capture.startEdit(t, zone); onEdit() }) { Icon(Icons.Filled.Edit, "Edit details") }
                    }
                },
            )
        },
    ) { padding ->
        if (loaded == null) return@Scaffold
        if (t == null) {
            Column(Modifier.fillMaxSize().padding(padding).padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Text("This task no longer exists.", style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = onBack) { Text("Back") }
            }
            return@Scaffold
        }

        val urgency = Format.urgency(t, now, zone)
        val st = urgencyStyle(urgency)
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(t.title, style = MaterialTheme.typography.headlineMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(t.category.label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Text("·", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(statusLabel(t.status), style = MaterialTheme.typography.labelLarge, color = st.accent)
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = st.container),
                border = BorderStroke(1.5.dp, st.accent.copy(alpha = 0.6f)), shape = MaterialTheme.shapes.medium,
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Deadline", style = MaterialTheme.typography.labelLarge, color = st.accent)
                    Text(Format.deadline(t, zone), style = MaterialTheme.typography.titleLarge, color = st.accent)
                    if (t.deadlineTimeAssumed) Text("Time assumed (end of day). Use “Change deadline” if the real cutoff differs.", style = MaterialTheme.typography.bodySmall)
                    if (t.isOpen) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            RemainingBadge(Format.remainingBadge(t, now, zone), urgency)
                            Text(Format.remainingLong(t, now), style = MaterialTheme.typography.bodyMedium, color = st.accent)
                        }
                    } else if (t.status == TaskStatus.COMPLETED) {
                        Text("Completed ${t.completedAt?.let { Format.instant(it, zone) } ?: ""}", style = MaterialTheme.typography.bodyMedium, color = st.accent)
                    }
                }
            }

            // ---- primary actions ----
            if (t.isOpen) {
                Button(onClick = { confirmDone = true }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.CheckCircle, null, Modifier.size(20.dp)); Text("  I've Done It")
                }
            } else if (t.status == TaskStatus.COMPLETED || t.status == TaskStatus.ARCHIVED) {
                Button(onClick = { vm.restore(t.id) }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.Undo, null, Modifier.size(20.dp)); Text("  Restore as active")
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = { openUrl(context, t.applicationUrl) }, enabled = !t.applicationUrl.isNullOrBlank(), modifier = Modifier.weight(1f)) {
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.size(18.dp)); Text("  Apply Now")
                }
                OutlinedButton(onClick = { openUrl(context, t.sourceUrl) }, enabled = !t.sourceUrl.isNullOrBlank(), modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.Link, null, Modifier.size(18.dp)); Text("  Source post")
                }
            }
            if (t.isOpen) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = { pickedDate = null; changeDate = true }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Filled.Event, null, Modifier.size(18.dp)); Text("  Change deadline")
                    }
                    OutlinedButton(
                        onClick = {
                            vm.snooze(t.id) { at ->
                                val msg = if (at != null) "Snoozed until ${Format.time(at.atZone(zone).toLocalTime())}" else "Can't snooze — the deadline is too close. Regular reminders continue."
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            }
                        },
                        modifier = Modifier.weight(1f),
                    ) { Icon(Icons.Filled.Snooze, null, Modifier.size(18.dp)); Text("  Snooze ${settings.snoozeMinutes} min") }
                }
            }

            if (t.description.isNotBlank()) Section("About") { Text(t.description, style = MaterialTheme.typography.bodyLarge) }

            Section("Key information") {
                InfoRow("Application link", t.applicationUrl ?: "Not saved")
                InfoRow("Original source", t.sourceUrl ?: "Not saved")
                t.eventAt?.let { InfoRow("Event date", Format.date(Instant.ofEpochMilli(it).atZone(zone).toLocalDate())) }
                InfoRow("Saved", Format.instant(t.createdAt, zone))
                if (t.extractionConfidence > 0f) InfoRow("Extraction confidence", "${(t.extractionConfidence * 100).toInt()}%")
                val found = DetectedDatesJson.decode(t.extractedInfo)
                if (found.isNotEmpty()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Text("Dates found in the original text", style = MaterialTheme.typography.labelLarge)
                    found.forEach { Text("• ${Format.date(it.date)} — ${it.kind.label}", style = MaterialTheme.typography.bodySmall) }
                }
            }

            Section("Reminders") {
                Text(
                    when {
                        !t.remindersEnabled -> "Reminders are off for this task."
                        !t.isOpen -> "Reminders stopped."
                        else -> "Daily until the day before, several times the day before and on the final day${if (t.overdueReminders) ", then a few overdue nudges" else ""}. Dismissing a notification never completes the task."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                SwitchRow("Reminders", "Turn all reminders for this task on or off.", t.remindersEnabled, t.isOpen) { vm.setReminderOptions(t, it, t.alarmStyle, t.overdueReminders) }
                SwitchRow("Alarm-style alerts", "Loud sound + long vibration.", t.alarmStyle, t.isOpen && t.remindersEnabled) { vm.setReminderOptions(t, t.remindersEnabled, it, t.overdueReminders) }
                SwitchRow("Overdue reminders", "Bounded to 14 days.", t.overdueReminders, t.isOpen && t.remindersEnabled) { vm.setReminderOptions(t, t.remindersEnabled, t.alarmStyle, it) }
            }

            var notes by remember(t.id) { mutableStateOf(t.notes) }
            Section("Personal notes") {
                OutlinedTextField(notes, { notes = it }, Modifier.fillMaxWidth(), minLines = 2, maxLines = 8, placeholder = { Text("Documents to prepare, login info reminders, people to contact…") })
                if (notes != t.notes) TextButton(onClick = { vm.saveNotes(t, notes) }) { Text("Save notes") }
            }

            if (t.rawText.isNotBlank()) {
                Section("Original text") {
                    Text(
                        if (showRaw) t.rawText else t.rawText.take(220) + if (t.rawText.length > 220) "…" else "",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (t.rawText.length > 220) TextButton(onClick = { showRaw = !showRaw }) { Text(if (showRaw) "Show less" else "Show all") }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                if (t.status != TaskStatus.ARCHIVED) {
                    OutlinedButton(onClick = { vm.archive(t.id); onBack() }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Filled.Archive, null, Modifier.size(18.dp)); Text("  Archive")
                    }
                }
                OutlinedButton(
                    onClick = { confirmDelete = true }, modifier = Modifier.weight(1f),
                    colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Icon(Icons.Filled.Delete, null, Modifier.size(18.dp)); Text("  Delete") }
            }
        }

        if (confirmDone) ConfirmDoneDialog(t.title, onConfirm = { vm.complete(t.id); confirmDone = false }, onDismiss = { confirmDone = false })
        if (confirmDelete) AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this task?") },
            text = { Text("“${t.title}” and its reminders will be permanently removed. Archive it instead if you may need it later.") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; vm.delete(t.id) { onBack() } }) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
        if (changeDate && pickedDate == null) {
            DatePickerDialogWrapper(Instant.ofEpochMilli(t.deadlineAt).atZone(zone).toLocalDate(), { if (pickedDate == null) changeDate = false }) { pickedDate = it }
        }
        pickedDate?.let { date ->
            TimePickerDialogWrapper(Instant.ofEpochMilli(t.deadlineAt).atZone(zone).toLocalTime(), "New deadline time", { pickedDate = null; changeDate = false }) { time ->
                vm.changeDeadline(t, ZonedDateTime.of(date, time, zone).toInstant().toEpochMilli())
            }
        }
    }
}

/** Distinguishes "still loading" (null) from "loaded, but deleted" (task == null). */
private data class LoadedTask(val task: TaskEntity?)

private fun statusLabel(s: TaskStatus) = when (s) {
    TaskStatus.ACTIVE -> "Active"
    TaskStatus.OVERDUE -> "Overdue"
    TaskStatus.COMPLETED -> "Completed"
    TaskStatus.ARCHIVED -> "Archived"
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), shape = MaterialTheme.shapes.medium,
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            content()
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
}
