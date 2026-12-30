package com.duemate.app.extraction

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/** Compact, human-readable record of what the extractor found, stored in TaskEntity.extractedInfo. */
object DetectedDatesJson {
    data class Entry(val kind: DateKind, val date: LocalDate, val text: String, val reason: String, val confidence: Float)

    fun encode(dates: List<DetectedDate>): String {
        val arr = JSONArray()
        dates.forEach {
            arr.put(
                JSONObject()
                    .put("kind", it.kind.name).put("date", it.date.toString())
                    .put("text", it.matchedText).put("reason", it.reason)
                    .put("confidence", it.confidence.toDouble()),
            )
        }
        return arr.toString()
    }

    fun decode(json: String): List<Entry> = runCatching {
        val arr = JSONArray(json)
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.getJSONObject(i)
            runCatching {
                Entry(
                    DateKind.valueOf(o.getString("kind")), LocalDate.parse(o.getString("date")),
                    o.optString("text"), o.optString("reason"), o.optDouble("confidence", 0.0).toFloat(),
                )
            }.getOrNull()
        }
    }.getOrDefault(emptyList())
}
