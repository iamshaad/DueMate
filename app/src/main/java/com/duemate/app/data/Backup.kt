package com.duemate.app.data

import org.json.JSONArray
import org.json.JSONObject

/** Local-only JSON export/import so users can back up or move their data without any cloud account. */
object Backup {
    const val VERSION = 1

    fun export(tasks: List<TaskEntity>, now: Long = System.currentTimeMillis()): String {
        val arr = JSONArray()
        tasks.forEach { t ->
            arr.put(
                JSONObject()
                    .put("title", t.title).put("description", t.description).put("category", t.category.name)
                    .put("deadlineAt", t.deadlineAt).put("deadlineTimeAssumed", t.deadlineTimeAssumed)
                    .put("eventAt", t.eventAt ?: JSONObject.NULL)
                    .put("applicationUrl", t.applicationUrl ?: JSONObject.NULL)
                    .put("sourceUrl", t.sourceUrl ?: JSONObject.NULL)
                    .put("rawText", t.rawText).put("extractedInfo", t.extractedInfo)
                    .put("extractionConfidence", t.extractionConfidence.toDouble())
                    .put("notes", t.notes).put("status", t.status.name)
                    .put("remindersEnabled", t.remindersEnabled).put("alarmStyle", t.alarmStyle)
                    .put("overdueReminders", t.overdueReminders)
                    .put("createdAt", t.createdAt).put("updatedAt", t.updatedAt)
                    .put("completedAt", t.completedAt ?: JSONObject.NULL),
            )
        }
        return JSONObject().put("app", "DueMate").put("version", VERSION).put("exportedAt", now).put("tasks", arr).toString(2)
    }

    /** Parses a backup. Throws IllegalArgumentException with a readable message when the file is not a DueMate backup. */
    fun parse(json: String): List<TaskEntity> {
        val root = try { JSONObject(json) } catch (e: Exception) { throw IllegalArgumentException("This file is not valid JSON.") }
        require(root.optString("app") == "DueMate") { "This file is not a DueMate backup." }
        val arr = root.optJSONArray("tasks") ?: throw IllegalArgumentException("The backup contains no tasks list.")
        fun JSONObject.str(k: String): String? = if (isNull(k)) null else optString(k).takeIf { it.isNotEmpty() }
        fun JSONObject.lng(k: String): Long? = if (isNull(k) || !has(k)) null else optLong(k)
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val title = o.str("title") ?: return@mapNotNull null
            val deadline = o.lng("deadlineAt") ?: return@mapNotNull null
            TaskEntity(
                title = title, description = o.optString("description"),
                category = runCatching { TaskCategory.valueOf(o.optString("category")) }.getOrDefault(TaskCategory.OTHERS),
                deadlineAt = deadline, deadlineTimeAssumed = o.optBoolean("deadlineTimeAssumed"),
                eventAt = o.lng("eventAt"), applicationUrl = o.str("applicationUrl"), sourceUrl = o.str("sourceUrl"),
                rawText = o.optString("rawText"), extractedInfo = o.optString("extractedInfo", "[]"),
                extractionConfidence = o.optDouble("extractionConfidence", 0.0).toFloat(),
                notes = o.optString("notes"),
                status = runCatching { TaskStatus.valueOf(o.optString("status")) }.getOrDefault(TaskStatus.ACTIVE),
                remindersEnabled = o.optBoolean("remindersEnabled", true), alarmStyle = o.optBoolean("alarmStyle"),
                overdueReminders = o.optBoolean("overdueReminders", true),
                createdAt = o.lng("createdAt") ?: System.currentTimeMillis(),
                updatedAt = o.lng("updatedAt") ?: System.currentTimeMillis(),
                completedAt = o.lng("completedAt"),
            )
        }
    }
}
