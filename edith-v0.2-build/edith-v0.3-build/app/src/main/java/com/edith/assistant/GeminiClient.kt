package com.edith.assistant

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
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
                        JSONObject().put("text", "You are E.D.I.T.H., a warm, witty, concise personal Android assistant. Speak naturally. Never claim to have performed phone actions unless the app confirms them.")
                    )))
                    .put("contents", contents)
                    .put("generationConfig", JSONObject().put("temperature", 0.7).put("maxOutputTokens", 700))
                val url = URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-4-hydrogen:generateContent")
                val connection = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 20000
                    readTimeout = 45000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("x-goog-api-key", apiKey)
                }
                try {
                    connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                    val code = connection.responseCode
                    val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                    val responseText = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                    if (code !in 200..299) throw IllegalStateException("Gemini API error ($code): " + responseText.take(300))
                    val response = JSONObject(responseText)
                    val answer = response.optJSONArray("candidates")?.optJSONObject(0)
                        ?.optJSONObject("content")?.optJSONArray("parts")?.optJSONObject(0)
                        ?.optString("text").orEmpty().trim()
                    if (answer.isBlank()) throw IllegalStateException("Gemini returned an empty response.")
                    synchronized(lock) {
                        history.put(JSONObject().put("role", "model").put("parts",
                            JSONArray().put(JSONObject().put("text", answer))))
                        while (history.length() > 12) history.remove(0)
                    }
                    callback(Result.success(answer))
                } finally {
                    connection.disconnect()
                }
            } catch (e: Exception) {
                synchronized(lock) {
                    if (history.length() > 0 && history.optJSONObject(history.length() - 1)?.optString("role") == "user") history.remove(history.length() - 1)
                }
                callback(Result.failure(e))
            }
        }
    }

    fun close() { executor.shutdownNow() }
}
