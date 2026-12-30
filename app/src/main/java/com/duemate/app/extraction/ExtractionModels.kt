package com.duemate.app.extraction

import com.duemate.app.data.TaskCategory
import java.time.LocalDate
import java.time.LocalTime

enum class DateKind(val label: String, val isDeadline: Boolean) {
    APPLICATION_DEADLINE("Application deadline", true),
    REGISTRATION_DEADLINE("Registration deadline", true),
    SUBMISSION_DEADLINE("Submission deadline", true),
    PAYMENT_DEADLINE("Payment deadline", true),
    EVENT_DATE("Event date", false),
    INTERVIEW_DATE("Interview date", false),
    MEETING_DATE("Meeting date", false),
    ANNOUNCEMENT_DATE("Announcement / result date", false),
    UNKNOWN("Unclassified date", false),
}

/** A date found in the text, what it appears to mean, and how sure we are. */
data class DetectedDate(
    val date: LocalDate,
    val time: LocalTime?,
    val kind: DateKind,
    /** 0..1 */
    val confidence: Float,
    val matchedText: String,
    /** Human-readable explanation shown on the review screen. */
    val reason: String,
    val yearInferred: Boolean = false,
    /** Numeric date such as 03/04/2027 where day/month order is genuinely unclear. */
    val ambiguous: Boolean = false,
    val start: Int = 0,
    val end: Int = 0,
) {
    val needsConfirmation: Boolean get() = yearInferred || ambiguous || confidence < CONFIRM_BELOW

    companion object {
        const val CONFIRM_BELOW = 0.75f
    }
}

data class ExtractionResult(
    val title: String,
    val description: String,
    val category: TaskCategory,
    val categoryConfidence: Float,
    val dates: List<DetectedDate>,
    /** Best deadline candidate, or null when nothing reliable was found. */
    val deadline: DetectedDate?,
    val eventDate: DetectedDate?,
    val applicationUrl: String?,
    val sourceUrl: String?,
    val otherUrls: List<String>,
    val warnings: List<String>,
    val usedAi: Boolean = false,
) {
    val overallConfidence: Float get() = deadline?.confidence ?: 0f
    val deadlineNeedsConfirmation: Boolean get() = deadline == null || deadline.needsConfirmation
}
