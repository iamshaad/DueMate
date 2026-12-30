package com.duemate.app.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

enum class TaskStatus { ACTIVE, OVERDUE, COMPLETED, ARCHIVED }

enum class TaskCategory(val label: String) {
    SCHOLARSHIPS("Scholarships"),
    INTERNSHIPS("Internships"),
    JOBS("Jobs"),
    COMPETITIONS("Competitions"),
    HACKATHONS("Hackathons"),
    UNIVERSITY_EVENTS("University Events"),
    CONFERENCES("Conferences"),
    WORKSHOPS("Workshops"),
    COURSES("Courses"),
    APPLICATIONS("Applications"),
    MEETINGS("Meetings"),
    PERSONAL("Personal Tasks"),
    OTHERS("Others"),
}

/**
 * One saved deadline. All instants are stored as epoch millis (UTC); the display zone is a setting.
 */
@Entity(tableName = "tasks", indices = [Index("status"), Index("deadlineAt")])
data class TaskEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val description: String = "",
    val category: TaskCategory = TaskCategory.OTHERS,
    val deadlineAt: Long,
    /** True when the source text had no time and the default cutoff (e.g. 11:59 PM) was assumed. */
    val deadlineTimeAssumed: Boolean = false,
    val eventAt: Long? = null,
    val applicationUrl: String? = null,
    val sourceUrl: String? = null,
    val rawText: String = "",
    /** JSON array of every date the extractor found, with what each appears to mean. */
    val extractedInfo: String = "[]",
    val extractionConfidence: Float = 0f,
    val notes: String = "",
    val status: TaskStatus = TaskStatus.ACTIVE,
    val remindersEnabled: Boolean = true,
    val alarmStyle: Boolean = false,
    val overdueReminders: Boolean = true,
    val createdAt: Long,
    val updatedAt: Long,
    val completedAt: Long? = null,
) {
    val isOpen: Boolean get() = status == TaskStatus.ACTIVE || status == TaskStatus.OVERDUE
}
