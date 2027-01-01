package com.duemate.app.ui.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.duemate.app.data.TaskCategory
import com.duemate.app.data.TaskEntity
import com.duemate.app.ui.ConfirmDoneDialog
import com.duemate.app.ui.DashboardViewModel
import com.duemate.app.ui.DeadlineFilter
import com.duemate.app.ui.Format
import com.duemate.app.ui.PermissionBanners
import com.duemate.app.ui.SectionHeader
import com.duemate.app.ui.SortMode
import com.duemate.app.ui.StatusFilter
import com.duemate.app.ui.TaskCard
import com.duemate.app.ui.rememberPermissionState
import com.duemate.app.ui.theme.LocalStatusColors
import java.time.ZonedDateTime

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(onCapture: () -> Unit, onOpen: (Long) -> Unit, onSettings: () -> Unit, vm: DashboardViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val zone = state.settings.zone()
    val perms = rememberPermissionState()
    var confirmDone by remember { mutableStateOf<TaskEntity?>(null) }
    var showFilters by remember { mutableStateOf(false) }
    val status = LocalStatusColors.current
    // Read theme colours here: the LazyColumn builder below is not a @Composable context.
    val primaryColor = MaterialTheme.colorScheme.primary
    val outlineColor = MaterialTheme.colorScheme.outline

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onCapture,
                icon = { Icon(Icons.Filled.Add, null) },
                text = { Text("Capture a Deadline") },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                val now = ZonedDateTime.ofInstant(state.now, zone)
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("DueMate", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
                        Text(Format.greeting(now.hour), style = MaterialTheme.typography.titleMedium)
                        Text(Format.longDate(now.toLocalDate()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = onSettings) { Icon(Icons.Filled.Settings, "Settings") }
                }
            }

            if (!perms.notifications || !perms.exactAlarms) item { PermissionBanners(perms) }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    SummaryTile("Active", state.totalActive, MaterialTheme.colorScheme.primary, Modifier.weight(1f))
                    SummaryTile("Due soon", state.dueSoonCount, status.soon, Modifier.weight(1f))
                    SummaryTile("Overdue", state.overdueCount, status.urgent, Modifier.weight(1f))
                    SummaryTile("Done", state.completedCount, status.done, Modifier.weight(1f))
                }
            }

            item {
                OutlinedTextField(
                    value = vm.query, onValueChange = { vm.query = it; vm.applyFilters() },
                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                    placeholder = { Text("Search title, keyword or notes") },
                    leadingIcon = { Icon(Icons.Filled.Search, null) },
                    trailingIcon = {
                        Row {
                            if (vm.query.isNotEmpty()) IconButton(onClick = { vm.query = ""; vm.applyFilters() }) { Icon(Icons.Filled.Clear, "Clear search") }
                            IconButton(onClick = { showFilters = !showFilters }) { Icon(Icons.Filled.FilterList, "Filters") }
                        }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { vm.applyFilters() }),
                    shape = MaterialTheme.shapes.large,
                )
            }

            if (showFilters) item { FilterPanel(vm) }

            if (state.loaded && !state.hasAnyTasks) {
                item { EmptyState(onCapture) }
            } else if (state.loaded) {
                val none = state.urgent.isEmpty() && state.upcoming.isEmpty() && state.overdue.isEmpty() && state.completed.isEmpty() && state.archived.isEmpty()
                if (none) item { NothingMatches { vm.clearFilters() } }

                section("Urgent", state.urgent, status.urgent, state, zone, onOpen, { confirmDone = it }, vm)
                section("Overdue", state.overdue, status.urgent, state, zone, onOpen, { confirmDone = it }, vm)
                section("Upcoming", state.upcoming, primaryColor, state, zone, onOpen, { confirmDone = it }, vm)
                section("Completed", state.completed, status.done, state, zone, onOpen, { confirmDone = it }, vm)
                section("Archived", state.archived, outlineColor, state, zone, onOpen, { confirmDone = it }, vm)
            }
        }
    }

    confirmDone?.let { t ->
        ConfirmDoneDialog(t.title, onConfirm = { vm.complete(t.id); confirmDone = null }, onDismiss = { confirmDone = null })
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.section(
    title: String, tasks: List<TaskEntity>, color: Color,
    state: com.duemate.app.ui.DashboardState, zone: java.time.ZoneId,
    onOpen: (Long) -> Unit, onDone: (TaskEntity) -> Unit, vm: DashboardViewModel,
) {
    if (tasks.isEmpty()) return
    item(key = "h_$title") { SectionHeader(title, tasks.size, color) }
    items(tasks, key = { "${title}_${it.id}" }) { t ->
        Box(Modifier.animateContentSize()) {
            TaskCard(t, state.now, zone, onOpen = { onOpen(t.id) }, onDone = { onDone(t) }, onRestore = { vm.restore(t.id) })
        }
    }
}

@Composable
private fun SummaryTile(label: String, value: Int, color: Color, modifier: Modifier) {
    Card(
        modifier = modifier, shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("$value", style = MaterialTheme.typography.titleLarge, color = if (value > 0) color else MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.Bold)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

@Composable
private fun FilterPanel(vm: DashboardViewModel) {
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Status", style = MaterialTheme.typography.labelLarge)
            ChipRow(StatusFilter.values().toList(), vm.status, { it.label }) { vm.status = it; vm.applyFilters() }
            Text("Deadline", style = MaterialTheme.typography.labelLarge)
            ChipRow(DeadlineFilter.values().toList(), vm.deadlineFilter, { it.label }) { vm.deadlineFilter = it; vm.applyFilters() }
            Text("Category", style = MaterialTheme.typography.labelLarge)
            val cats: List<TaskCategory?> = listOf<TaskCategory?>(null) + TaskCategory.values().toList()
            ChipRow(cats, vm.category, { it?.label ?: "All" }) { vm.category = it; vm.applyFilters() }
            Text("Sort by", style = MaterialTheme.typography.labelLarge)
            ChipRow(SortMode.values().toList(), vm.sort, { it.label }) { vm.sort = it; vm.applyFilters() }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> ChipRow(items: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(items) { item ->
            FilterChip(selected = item == selected, onClick = { onSelect(item) }, label = { Text(label(item)) })
        }
    }
}

@Composable
private fun EmptyState(onCapture: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 40.dp, horizontal = 12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(Icons.Outlined.TaskAlt, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
        Text("Nothing to remember yet", style = MaterialTheme.typography.titleLarge)
        Text(
            "Found a scholarship, internship or event? Paste the caption or share the post to DueMate and it will pull out the deadline and remind you until you're done.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        androidx.compose.material3.Button(onClick = onCapture) { Text("+ Capture a Deadline") }
    }
}

@Composable
private fun NothingMatches(onClear: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("No matches", style = MaterialTheme.typography.titleMedium)
        Text("Nothing fits the current search and filters.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        androidx.compose.material3.TextButton(onClick = onClear) { Text("Clear filters") }
    }
}
