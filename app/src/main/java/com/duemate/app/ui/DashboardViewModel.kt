package com.duemate.app.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.duemate.app.DueMateApp
import com.duemate.app.data.AppSettings
import com.duemate.app.data.TaskCategory
import com.duemate.app.data.TaskEntity
import com.duemate.app.data.TaskStatus
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant

enum class SortMode(val label: String) { NEAREST("Nearest deadline"), RECENT("Recently added") }
enum class StatusFilter(val label: String) { ALL("All"), ACTIVE("Active"), OVERDUE("Overdue"), COMPLETED("Completed"), ARCHIVED("Archived") }
enum class DeadlineFilter(val label: String) { ANY("Any time"), TODAY("Today"), WEEK("Next 7 days"), MONTH("Next 30 days") }

data class DashboardState(
    val now: Instant = Instant.now(),
    val settings: AppSettings = AppSettings(),
    val urgent: List<TaskEntity> = emptyList(),
    val upcoming: List<TaskEntity> = emptyList(),
    val overdue: List<TaskEntity> = emptyList(),
    val completed: List<TaskEntity> = emptyList(),
    val archived: List<TaskEntity> = emptyList(),
    val totalActive: Int = 0,
    val dueSoonCount: Int = 0,
    val overdueCount: Int = 0,
    val completedCount: Int = 0,
    val loaded: Boolean = false,
    val hasAnyTasks: Boolean = false,
    val filtering: Boolean = false,
)

class DashboardViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as DueMateApp

    var query by mutableStateOf("")
    var category by mutableStateOf<TaskCategory?>(null)
    var status by mutableStateOf(StatusFilter.ALL)
    var deadlineFilter by mutableStateOf(DeadlineFilter.ANY)
    var sort by mutableStateOf(SortMode.NEAREST)

    private val filters = MutableStateFlow(Filters())
    private data class Filters(
        val query: String = "", val category: TaskCategory? = null, val status: StatusFilter = StatusFilter.ALL,
        val deadline: DeadlineFilter = DeadlineFilter.ANY, val sort: SortMode = SortMode.NEAREST,
    )

    fun applyFilters() {
        filters.value = Filters(query.trim(), category, status, deadlineFilter, sort)
    }

    fun clearFilters() {
        query = ""; category = null; status = StatusFilter.ALL; deadlineFilter = DeadlineFilter.ANY
        applyFilters()
    }

    /** Ticks every minute so "2h left" and the Urgent/Overdue grouping stay current while the app is open. */
    private val ticker = flow { while (true) { emit(Instant.now()); delay(60_000) } }

    val state: StateFlow<DashboardState> = combine(
        app.tasks.observeAll(), app.settingsRepository.settings, filters, ticker,
    ) { all, settings, f, now ->
        val zone = settings.zone()
        fun matches(t: TaskEntity): Boolean {
            if (f.category != null && t.category != f.category) return false
            if (f.query.isNotEmpty()) {
                val q = f.query
                val hit = t.title.contains(q, true) || t.description.contains(q, true) || t.notes.contains(q, true) ||
                    t.rawText.contains(q, true) || t.category.label.contains(q, true)
                if (!hit) return false
            }
            if (f.deadline != DeadlineFilter.ANY) {
                val days = Format.daysUntil(now, Instant.ofEpochMilli(t.deadlineAt), zone)
                val ok = when (f.deadline) {
                    DeadlineFilter.TODAY -> days == 0L
                    DeadlineFilter.WEEK -> days in 0..7
                    DeadlineFilter.MONTH -> days in 0..30
                    DeadlineFilter.ANY -> true
                }
                if (!ok) return false
            }
            return true
        }

        val visible = all.filter(::matches)
        val cmp: Comparator<TaskEntity> = if (f.sort == SortMode.NEAREST) compareBy { it.deadlineAt } else compareByDescending { it.createdAt }
        fun isOverdue(t: TaskEntity) = t.isOpen && t.deadlineAt <= now.toEpochMilli()

        val overdue = visible.filter(::isOverdue).sortedWith(cmp)
        val open = visible.filter { it.isOpen && !isOverdue(it) }
        val urgent = open.filter { Format.urgency(it, now, zone).let { u -> u == Urgency.URGENT || u == Urgency.SOON } }.sortedWith(cmp)
        val upcoming = open.filterNot { it in urgent }.sortedWith(cmp)
        val completed = visible.filter { it.status == TaskStatus.COMPLETED }.sortedByDescending { it.completedAt ?: it.updatedAt }
        val archived = visible.filter { it.status == TaskStatus.ARCHIVED }.sortedByDescending { it.updatedAt }

        fun only(s: StatusFilter) = DashboardState(
            now = now, settings = settings, loaded = true, hasAnyTasks = all.isNotEmpty(), filtering = true,
            urgent = if (s == StatusFilter.ACTIVE) urgent else emptyList(),
            upcoming = if (s == StatusFilter.ACTIVE) upcoming else emptyList(),
            overdue = if (s == StatusFilter.OVERDUE) overdue else emptyList(),
            completed = if (s == StatusFilter.COMPLETED) completed else emptyList(),
            archived = if (s == StatusFilter.ARCHIVED) archived else emptyList(),
        )

        val summaryActive = all.count { it.isOpen && it.deadlineAt > now.toEpochMilli() }
        val base = if (f.status == StatusFilter.ALL) {
            DashboardState(
                now = now, settings = settings, loaded = true, hasAnyTasks = all.isNotEmpty(),
                urgent = urgent, upcoming = upcoming, overdue = overdue, completed = completed,
                filtering = f.query.isNotEmpty() || f.category != null || f.deadline != DeadlineFilter.ANY,
            )
        } else only(f.status)
        base.copy(
            totalActive = summaryActive,
            dueSoonCount = all.count { t ->
                t.isOpen && !isOverdue(t) && Format.urgency(t, now, zone).let { it == Urgency.URGENT || it == Urgency.SOON }
            },
            overdueCount = all.count(::isOverdue),
            completedCount = all.count { it.status == TaskStatus.COMPLETED },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DashboardState())

    // ---- quick actions used by cards -------------------------------------------------------

    fun complete(id: Long) = viewModelScope.launch { app.coordinator.complete(id); app.notifications.cancel(id) }
    fun restore(id: Long) = viewModelScope.launch { app.coordinator.restore(id) }
}
