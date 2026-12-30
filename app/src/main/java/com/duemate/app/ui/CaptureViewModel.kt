package com.duemate.app.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.duemate.app.DueMateApp
import com.duemate.app.data.TaskCategory
import com.duemate.app.data.TaskEntity
import com.duemate.app.data.TaskStatus
import com.duemate.app.extraction.DateKind
import com.duemate.app.extraction.DetectedDate
import com.duemate.app.extraction.DetectedDatesJson
import com.duemate.app.extraction.ExtractionResult
import com.duemate.app.extraction.FetchResult
import com.duemate.app.extraction.OpenAiCompatibleProvider
import com.duemate.app.extraction.TextHeuristics
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

/** Everything the review screen edits. Nothing is saved until the user confirms. */
data class Draft(
    val editingId: Long? = null,
    val title: String = "",
    val description: String = "",
    val category: TaskCategory = TaskCategory.OTHERS,
    val deadlineDate: LocalDate? = null,
    val deadlineTime: LocalTime = LocalTime.of(23, 59),
    val timeAssumed: Boolean = true,
    val eventDate: LocalDate? = null,
    val applicationUrl: String = "",
    val sourceUrl: String = "",
    val notes: String = "",
    val rawText: String = "",
    val remindersEnabled: Boolean = true,
    val alarmStyle: Boolean = false,
    val overdueReminders: Boolean = true,
    val extraction: ExtractionResult? = null,
    val extractedInfoJson: String = "[]",
    val confidence: Float = 0f,
    /** The user ticked "I've checked this date" for an uncertain detection. */
    val deadlineConfirmed: Boolean = false,
    val createdAt: Long? = null,
    val completedAt: Long? = null,
    val status: TaskStatus = TaskStatus.ACTIVE,
) {
    val needsConfirmation: Boolean get() = editingId == null && (extraction?.deadlineNeedsConfirmation ?: false) && !deadlineConfirmed
}

sealed interface SaveOutcome {
    data class Saved(val id: Long) : SaveOutcome
    data class Duplicate(val existing: TaskEntity) : SaveOutcome
    data class Invalid(val message: String) : SaveOutcome
    /** The deadline is already in the past; the user must confirm before it is saved as Overdue. */
    data object InPast : SaveOutcome
}

class CaptureViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as DueMateApp

    var input by mutableStateOf("")
    var busy by mutableStateOf(false); private set
    var message by mutableStateOf<String?>(null); private set
    var useAi by mutableStateOf(false)
    var draft by mutableStateOf(Draft()); private set

    /** A link we could not read: kept so the manual-paste fallback still saves it as the source. */
    var pendingSourceUrl by mutableStateOf<String?>(null); private set

    fun receiveShared(text: String) {
        input = text.trim()
        message = null
        pendingSourceUrl = null
        useAi = false
    }

    fun resetCapture() {
        input = ""; message = null; pendingSourceUrl = null; busy = false; useAi = false
    }

    private suspend fun aiReady(): Boolean = useAi && app.settingsRepository.current().aiEnabled && app.secrets.aiKey() != null

    /** Runs the analysis; [onReady] is called when the review screen should open. */
    fun analyze(onReady: () -> Unit) {
        val text = input.trim()
        if (text.isEmpty()) { message = "Paste some text or a link first."; return }
        if (busy) return
        viewModelScope.launch {
            busy = true; message = null
            try {
                val settings = app.settingsRepository.current()
                val zone = settings.zone()
                val today = LocalDate.now(zone)

                val link = TextHeuristics.linkToFetch(text, today)
                var analysisText = text
                var source: String? = pendingSourceUrl

                if (link != null) {
                    source = link
                    when (val r = app.fetcher.fetch(link)) {
                        is FetchResult.Success -> {
                            val lead = TextHeuristics.textWithoutUrls(text)
                            analysisText = listOf(lead, r.combinedText()).filter { it.isNotBlank() }.joinToString("\n")
                        }
                        is FetchResult.Failure -> {
                            pendingSourceUrl = link
                            message = r.message
                            return@launch
                        }
                    }
                }

                var result = app.extractor.extract(analysisText, source, today)
                if (aiReady()) {
                    val provider = OpenAiCompatibleProvider(settings.aiBaseUrl, app.secrets.aiKey()!!, settings.aiModel)
                    provider.refine(analysisText, result, today)
                        .onSuccess { result = it }
                        .onFailure { message = "AI refinement failed (${it.message}). Showing the on-device result instead." }
                }
                draft = draftFrom(result, analysisText, source, settings.defaultDeadlineMinutes, settings.defaultRemindersEnabled, settings.defaultAlarmStyle)
                onReady()
            } finally {
                busy = false
            }
        }
    }

    /** "Enter manually": open the review screen with whatever we know (e.g. just the link). */
    fun startManual(onReady: () -> Unit) {
        viewModelScope.launch {
            val s = app.settingsRepository.current()
            val text = input.trim()
            val src = pendingSourceUrl ?: text.takeIf { TextHeuristics.isHttpUrl(it) }
            val extraction = if (text.isNotEmpty() && src == null) app.extractor.extract(text, null, LocalDate.now(s.zone())) else null
            draft = if (extraction != null) {
                draftFrom(extraction, text, null, s.defaultDeadlineMinutes, s.defaultRemindersEnabled, s.defaultAlarmStyle)
            } else Draft(
                sourceUrl = src.orEmpty(),
                deadlineTime = LocalTime.of(s.defaultDeadlineMinutes / 60, s.defaultDeadlineMinutes % 60),
                remindersEnabled = s.defaultRemindersEnabled, alarmStyle = s.defaultAlarmStyle,
                rawText = if (src == null) text else "",
            )
            onReady()
        }
    }

    fun startNew(onReady: () -> Unit) = startManual(onReady)

    fun startEdit(task: TaskEntity, zoneId: java.time.ZoneId) {
        val z = Instant.ofEpochMilli(task.deadlineAt).atZone(zoneId)
        draft = Draft(
            editingId = task.id, title = task.title, description = task.description, category = task.category,
            deadlineDate = z.toLocalDate(), deadlineTime = z.toLocalTime().withSecond(0).withNano(0),
            timeAssumed = task.deadlineTimeAssumed,
            eventDate = task.eventAt?.let { Instant.ofEpochMilli(it).atZone(zoneId).toLocalDate() },
            applicationUrl = task.applicationUrl.orEmpty(), sourceUrl = task.sourceUrl.orEmpty(),
            notes = task.notes, rawText = task.rawText, remindersEnabled = task.remindersEnabled,
            alarmStyle = task.alarmStyle, overdueReminders = task.overdueReminders,
            extractedInfoJson = task.extractedInfo, confidence = task.extractionConfidence,
            createdAt = task.createdAt, completedAt = task.completedAt, status = task.status, deadlineConfirmed = true,
        )
    }

    fun update(transform: (Draft) -> Draft) { draft = transform(draft) }

    private fun draftFrom(
        r: ExtractionResult, raw: String, source: String?, defaultMinutes: Int, remind: Boolean, alarm: Boolean,
    ): Draft {
        val dl: DetectedDate? = r.deadline
        val defaultTime = LocalTime.of(defaultMinutes / 60, defaultMinutes % 60)
        return Draft(
            title = r.title, description = r.description, category = r.category,
            deadlineDate = dl?.date,
            deadlineTime = dl?.time ?: defaultTime,
            timeAssumed = dl?.time == null,
            eventDate = r.eventDate?.date,
            applicationUrl = r.applicationUrl.orEmpty(),
            sourceUrl = source ?: r.sourceUrl.orEmpty(),
            rawText = raw, remindersEnabled = remind, alarmStyle = alarm,
            extraction = r, extractedInfoJson = DetectedDatesJson.encode(r.dates),
            confidence = r.overallConfidence,
            deadlineConfirmed = dl != null && !dl.needsConfirmation,
        )
    }

    /** Validates and stores the draft, then (re)schedules its reminders. */
    suspend fun save(force: Boolean = false, confirmedPast: Boolean = false): SaveOutcome {
        val d = draft
        val s = app.settingsRepository.current()
        val zone = s.zone()
        if (d.title.isBlank()) return SaveOutcome.Invalid("Please give this a title.")
        val date = d.deadlineDate ?: return SaveOutcome.Invalid("Please set a deadline date.")
        for (u in listOf(d.applicationUrl, d.sourceUrl)) {
            if (u.isNotBlank() && !TextHeuristics.isHttpUrl(u)) return SaveOutcome.Invalid("“$u” is not a valid link (it should start with http:// or https://).")
        }
        if (d.needsConfirmation) return SaveOutcome.Invalid("Please confirm the highlighted deadline before saving.")

        val deadlineAt = ZonedDateTime.of(date, d.deadlineTime, zone).toInstant().toEpochMilli()
        val now = System.currentTimeMillis()

        if (d.editingId == null && deadlineAt < now && !confirmedPast) return SaveOutcome.InPast
        if (d.editingId == null && !force) {
            app.tasks.findDuplicate(d.title.trim(), deadlineAt, d.sourceUrl.ifBlank { null })?.let { return SaveOutcome.Duplicate(it) }
        }

        val status = when {
            d.status == TaskStatus.COMPLETED || d.status == TaskStatus.ARCHIVED -> d.status
            deadlineAt < now -> TaskStatus.OVERDUE
            else -> TaskStatus.ACTIVE
        }
        val entity = TaskEntity(
            id = d.editingId ?: 0,
            title = d.title.trim(), description = d.description.trim(), category = d.category,
            deadlineAt = deadlineAt, deadlineTimeAssumed = d.timeAssumed,
            eventAt = d.eventDate?.let { ZonedDateTime.of(it, LocalTime.NOON, zone).toInstant().toEpochMilli() },
            applicationUrl = d.applicationUrl.trim().ifBlank { null },
            sourceUrl = d.sourceUrl.trim().ifBlank { null },
            rawText = d.rawText, extractedInfo = d.extractedInfoJson, extractionConfidence = d.confidence,
            notes = d.notes, status = status, remindersEnabled = d.remindersEnabled,
            alarmStyle = d.alarmStyle, overdueReminders = d.overdueReminders,
            createdAt = d.createdAt ?: now, updatedAt = now, completedAt = d.completedAt,
        )
        val id = if (d.editingId == null) app.tasks.insert(entity) else { app.tasks.update(entity); entity.id }
        app.coordinator.onTaskChanged(id)
        resetCapture()
        draft = Draft()
        return SaveOutcome.Saved(id)
    }

    val detectedKinds: List<DateKind> get() = DateKind.values().toList()
}
