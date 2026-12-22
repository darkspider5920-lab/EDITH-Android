package com.edith.assistant

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.SocketTimeoutException
import java.util.concurrent.Executors

class GeminiClient(private val apiKey: String) {
    private val executor = Executors.newSingleThreadExecutor()
    private val history = JSONArray()
    private val lock = Any()

    fun send(message: String, callback: (Result<String>) -> Unit) {
        executor.execute {
            try {
                val contents = synchronized(lock) {
                    history.put(JSONObject().put("role", "user").put("parts",
                        JSONArray().put(JSONObject().put("text", message))))
                    val copy = JSONArray()
                    val start = (history.length() - 12).coerceAtLeast(0)
                    for (i in start until history.length()) copy.put(history.getJSONObject(i))
                    copy
                }
                val body = JSONObject()
                    .put("systemInstruction", JSONObject().put("parts", JSONArray().put(
                        JSONObject().put("text", "You are E.D.I.T.H., a helpful, warm, witty personal Android assistant. Answer general questions clearly and naturally. Keep casual conversation friendly. Never claim to have performed phone actions unless the app confirms them.")
                    )))
                    .put("contents", contents)
                    .put("generationConfig", JSONObject().put("temperature", 0.7).put("maxOutputTokens", 500)
                        .put("thinkingConfig", JSONObject().put("thinkingLevel", "LOW")))

                val url = URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.8-flash:generateContent")
                val connection = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 20000
                    readTimeout = 60000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("x-goog-api-key", apiKey)
                }
                try {
                    connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                    val code = connection.responseCode
                    val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                    val responseText = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                    if (code !in 200..299) {
                        val error = runCatching { JSONObject(responseText).optJSONObject("error") }.getOrNull()
                        val detail = error?.optString("message").orEmpty().ifBlank { responseText.take(240) }
                        val apiStatus = error?.optString("status").orEmpty()
                        throw IllegalStateException("Gemini API error HTTP " + code + " " + apiStatus + ": " + detail)
                    }
                    val response = JSONObject(responseText)
                    val candidate = response.optJSONArray("candidates")?.optJSONObject(0)
                    val parts = candidate?.optJSONObject("content")?.optJSONArray("parts")
                    val answer = if (parts == null) "" else (0 until parts.length())
                        .mapNotNull { i -> parts.optJSONObject(i)?.optString("text")?.takeIf { it.isNotBlank() } }
                        .joinToString("\n").trim()
                    if (answer.isBlank()) {
                        val block = response.optJSONObject("promptFeedback")?.optString("blockReason").orEmpty()
                        val finish = candidate?.optString("finishReason").orEmpty()
                        throw IllegalStateException("Gemini returned no text. Block reason: " + block + ". Finish reason: " + finish)
                    }
                    synchronized(lock) {
                        history.put(JSONObject().put("role", "model").put("parts",
                            JSONArray().put(JSONObject().put("text", answer))))
                        while (history.length() > 12) history.remove(0)
                    }
                    callback(Result.success(answer))
                } finally { connection.disconnect() }
            } catch (e: Exception) {
                synchronized(lock) {
                    if (history.length() > 0 && history.optJSONObject(history.length() - 1)?.optString("role") == "user")
                        history.remove(history.length() - 1)
                }
                val failure = if (e is SocketTimeoutException)
                    IllegalStateException("Gemini took too long to respond. Check your connection and try once more.", e)
                else e
                callback(Result.failure(failure))
            }
        }
    }

    fun close() { executor.shutdownNow() }
}
