package com.duemate.app.extraction

import com.duemate.app.data.TaskCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.LocalTime

/**
 * Optional refinement step. Off by default; only runs when the user has enabled it in Settings,
 * supplied their own endpoint + key, and ticked "use AI" for that specific capture.
 * Whatever it returns is merged into the local result and still goes through the review screen.
 */
interface AiExtractionProvider {
    /** Host that will receive the text — shown to the user before anything is sent. */
    val destinationHost: String
    suspend fun refine(text: String, local: ExtractionResult, today: LocalDate): Result<ExtractionResult>
}

/** Works with any OpenAI-compatible `/chat/completions` endpoint. The key is supplied at runtime from SecretStore. */
class OpenAiCompatibleProvider(
    private val baseUrl: String,
    private val apiKey: String,
    private val model: String,
) : AiExtractionProvider {

    override val destinationHost: String = runCatching { URL(baseUrl).host }.getOrDefault(baseUrl)

    override suspend fun refine(text: String, local: ExtractionResult, today: LocalDate): Result<ExtractionResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                val system = "You extract deadline information from announcements (English, Bangla or mixed). " +
                    "Today is $today. Reply with ONLY a JSON object with keys: title (string), description (one or two sentences), " +
                    "category (one of ${TaskCategory.values().joinToString { it.name }}), " +
                    "applicationDeadline (YYYY-MM-DD or null), deadlineTime (HH:mm or null), eventDate (YYYY-MM-DD or null), " +
                    "applicationUrl (string or null). Never use the event date as the application deadline. " +
                    "If the year is not stated and you are unsure, return null for applicationDeadline."
                val body = JSONObject()
                    .put("model", model)
                    .put("temperature", 0)
                    .put("response_format", JSONObject().put("type", "json_object"))
                    .put(
                        "messages",
                        JSONArray()
                            .put(JSONObject().put("role", "system").put("content", system))
                            .put(JSONObject().put("role", "user").put("content", text.take(8000))),
                    )
                val conn = (URL(baseUrl.trimEnd('/') + "/chat/completions").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"; doOutput = true
                    connectTimeout = 10_000; readTimeout = 30_000
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("Authorization", "Bearer $apiKey")
                }
                try {
                    conn.outputStream.use { it.write(body.toString().toByteArray()) }
                    if (conn.responseCode !in 200..299) error("AI service returned HTTP ${conn.responseCode}")
                    val resp = conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
                    val content = JSONObject(resp).getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
                    merge(local, JSONObject(content), today)
                } finally {
                    conn.disconnect()
                }
            }
        }

    private fun merge(local: ExtractionResult, ai: JSONObject, today: LocalDate): ExtractionResult {
        fun str(k: String) = ai.optString(k, "").takeIf { it.isNotBlank() && it != "null" }
        val date = str("applicationDeadline")?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        val time = str("deadlineTime")?.let { runCatching { LocalTime.parse(it) }.getOrNull() }
        val event = str("eventDate")?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        val warnings = local.warnings.toMutableList()
        var deadline = local.deadline
        if (date != null) {
            deadline = DetectedDate(
                date = date, time = time ?: deadline?.takeIf { it.date == date }?.time,
                kind = DateKind.APPLICATION_DEADLINE,
                confidence = if (deadline?.date == date) maxOf(0.9f, deadline.confidence) else 0.7f,
                matchedText = date.toString(), reason = "Suggested by the AI service you configured — please verify.",
            )
            if (local.deadline != null && local.deadline.date != date) {
                warnings += "The AI suggestion (${date}) differs from the rule-based result (${local.deadline.date}). Check both."
            }
        }
        val category = str("category")?.let { runCatching { TaskCategory.valueOf(it) }.getOrNull() } ?: local.category
        return local.copy(
            title = str("title")?.take(120) ?: local.title,
            description = str("description")?.take(400) ?: local.description,
            category = category,
            deadline = deadline,
            eventDate = event?.let {
                DetectedDate(it, null, DateKind.EVENT_DATE, 0.7f, it.toString(), "Suggested by the AI service.")
            } ?: local.eventDate,
            applicationUrl = str("applicationUrl")?.takeIf { TextHeuristics.isHttpUrl(it) } ?: local.applicationUrl,
            warnings = warnings,
            usedAi = true,
        )
    }
}
