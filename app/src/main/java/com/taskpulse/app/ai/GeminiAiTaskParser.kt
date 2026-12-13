package com.taskpulse.app.ai

import com.taskpulse.app.BuildConfig
import com.taskpulse.app.data.datastore.AppDataStore
import com.taskpulse.app.domain.model.Priority
import com.taskpulse.app.domain.model.RecurrenceType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.LocalTime
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class GeminiAiTaskParser @Inject constructor(
    private val fallback: HeuristicAiTaskParser,
    private val appDataStore: AppDataStore,
) : AiTaskParser {

    override suspend fun parse(message: String): Result<TaskDraft> {
        val manualKey = appDataStore.getGeminiApiKey()
        val apiKey = if (manualKey.isNotBlank()) manualKey else BuildConfig.GEMINI_API_KEY
        if (apiKey.isBlank()) return fallback.parse(message)
        return try {
            val parsed = parseDraftJson(requestGemini(message, apiKey))
            Result.success(parsed)
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (e: Exception) {
            val reason = (e as? AiConfigurationException)?.message ?: "Gemini did not return a usable draft."
            fallback.parse(message).fold(
                { Result.success(it.copy(notice = reason)) },
                { Result.failure(IllegalArgumentException("$reason ${it.message}")) }
            )
        }
    }

    private val api = "https://generativelanguage.googleapis.com/v1beta"
    private fun connection(url: String, key: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 10000
        readTimeout = 15000
        setRequestProperty("x-goog-api-key", key)
    }
    private fun response(c: HttpURLConnection): JSONObject = try {
        val code = c.responseCode
        if (code !in 200..299) throw AiConfigurationException("Gemini request failed (HTTP $code).")
        JSONObject(c.inputStream.bufferedReader().use { it.readText() })
    } finally { c.disconnect() }

    private fun selectModel(key: String): String {
        val models = response(connection("$api/models?pageSize=1000", key)).getJSONArray("models")
        return (0 until models.length()).map { models.getJSONObject(it) }
            .filter { it.optJSONArray("supportedGenerationMethods")?.toString()?.contains("generateContent") == true }
            .map { it.getString("name") }
            .filter { it.matches(Regex("models/gemini-[0-9.]+-flash(-lite)?")) }
            .maxByOrNull { it.substringAfter("gemini-").substringBefore("-").toDoubleOrNull() ?: 0.0 }
            ?: throw AiConfigurationException("No compatible Gemini Flash model available.")
    }

    private suspend fun requestGemini(message: String, apiKey: String): String = withContext(Dispatchers.IO) {
        val model = selectModel(apiKey)
        val connection = connection("$api/$model:generateContent", apiKey).apply {
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
        }

        val prompt = """
            You are a task parser. Current local date and time: ${java.time.LocalDateTime.now()}.
            Convert user reminder request into strict JSON with keys:
            title, description, date, time, recurrence, priority.

            Rules:
            - date format: yyyy-MM-dd
            - time format: HH:mm (24-hour)
            - recurrence: NONE, DAILY, WEEKDAYS, WEEKLY, MONTHLY
            - priority: LOW, MEDIUM, HIGH, CRITICAL
            - If date or time is invalid or time is missing, return an empty JSON object.
            - Return JSON only, no markdown.

            User message:
            $message
        """.trimIndent()

        val body = JSONObject().apply {
            put("contents", JSONArray().put(
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))
            ))
            put("generationConfig", JSONObject().apply {
                put("temperature", 0.1)
                put("responseMimeType", "application/json")
            })
        }

        OutputStreamWriter(connection.outputStream).use { it.write(body.toString()) }

        val root = response(connection)
        val text = root
            .optJSONArray("candidates")
            ?.optJSONObject(0)
            ?.optJSONObject("content")
            ?.optJSONArray("parts")
            ?.optJSONObject(0)
            ?.optString("text")
            ?.trim()
            ?: error("Gemini returned empty response")

        text.removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
    }

    private fun parseDraftJson(jsonText: String): TaskDraft {
        val json = JSONObject(jsonText)
        val title = json.optString("title").ifBlank { "Reminder" }
        val description = json.optString("description")
        val date = LocalDate.parse(json.getString("date"))
        val time = LocalTime.parse(json.getString("time"))
        val recurrence = RecurrenceType.valueOf(json.optString("recurrence", "NONE").uppercase())
        require(recurrence != RecurrenceType.CUSTOM)
        val priority = runCatching {
            Priority.valueOf(json.optString("priority", "MEDIUM").uppercase())
        }.getOrDefault(Priority.MEDIUM)

        return TaskDraft(
            title = title,
            description = description,
            date = date,
            time = time,
            recurrence = recurrence,
            priority = priority,
        )
    }
}
