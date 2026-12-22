package com.edith.assistant

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class GeminiClient(private val apiKey: String) {

    companion object {
        private const val PRIMARY_MODEL = "gemini-3.8-flash"
        private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"

        private const val CONNECT_TIMEOUT = 10000
        private const val READ_TIMEOUT = 20000
        private const val MAX_HISTORY = 12

        private val RETRYABLE_CODES = setOf(
            429, 500, 502, 503, 504
        )
    }

    private val executor = Executors.newSingleThreadExecutor()
    private val history = JSONArray()
    private val lock = Any()
    private val closed = AtomicBoolean(false)

    private class GeminiHttpException(
        val code: Int,
        message: String
    ) : Exception(message)

    fun send(message: String, callback: (Result<String>) -> Unit) {
        sendInternal(message, true, callback)
    }

    fun testConnection(callback: (Result<String>) -> Unit) {
        sendInternal("Reply with exactly READY.", false, callback)
    }

    private fun sendInternal(
        message: String,
        remember: Boolean,
        callback: (Result<String>) -> Unit
    ) {
        if (closed.get()) {
            callback(
                Result.failure(
                    IllegalStateException("AI client is closed. Reopen E.D.I.T.H.")
                )
            )
            return
        }

        executor.execute {
            var userAdded = false

            try {
                val contents = synchronized(lock) {
                    val copy = JSONArray()

                    if (remember) {
                        history.put(
                            JSONObject()
                                .put("role", "user")
                                .put(
                                    "parts",
                                    JSONArray().put(
                                        JSONObject().put("text", message)
                                    )
                                )
                        )

                        userAdded = true

                        val start = (history.length() - MAX_HISTORY)
                            .coerceAtLeast(0)

                        for (i in start until history.length()) {
                            copy.put(history.getJSONObject(i))
                        }
                    } else {
                        copy.put(
                            JSONObject()
                                .put("role", "user")
                                .put(
                                    "parts",
                                    JSONArray().put(
                                        JSONObject().put("text", message)
                                    )
                                )
                        )
                    }

                    copy
                }

                val body = JSONObject()
                    .put(
                        "systemInstruction",
                        JSONObject().put(
                            "parts",
                            JSONArray().put(
                                JSONObject().put(
                                    "text",
                                    "You are E.D.I.T.H., a warm, intelligent, witty personal Android assistant. " +
                                    "Speak naturally and conversationally. Answer clearly. " +
                                    "Keep casual conversations engaging. " +
                                    "Never claim to have performed a phone action unless the Android app confirms it."
                                )
                            )
                        )
                    )
                    .put("contents", contents)
                    .put(
                        "generationConfig",
                        JSONObject().put("maxOutputTokens", 1200)
                    )

                val answer = try {
                    requestWithFailover(body)
                } catch (e: Exception) {
                    throw e
                }

                if (remember) {
                    synchronized(lock) {
                        history.put(
                            JSONObject()
                                .put("role", "model")
                                .put(
                                    "parts",
                                    JSONArray().put(
                                        JSONObject().put("text", answer)
                                    )
                                )
                        )

                        while (history.length() > MAX_HISTORY) {
                            history.remove(0)
                        }
                    }
                }

                callback(Result.success(answer))

            } catch (e: SocketTimeoutException) {
                removeFailedUser(userAdded)
                callback(
                    Result.failure(
                        IllegalStateException(
                            "Gemini connection timed out. Please try again.",
                            e
                        )
                    )
                )
            } catch (e: UnknownHostException) {
                removeFailedUser(userAdded)
                callback(
                    Result.failure(
                        IllegalStateException(
                            "No internet connection or DNS access is available.",
                            e
                        )
                    )
                )
            } catch (e: Exception) {
                removeFailedUser(userAdded)
                callback(Result.failure(e))
            }
        }
    }

    private fun requestWithFailover(body: JSONObject): String {

        val models = listOf(
            PRIMARY_MODEL,
            FALLBACK_MODEL
        )

        var lastError: Exception? = null

        for ((modelIndex, model) in models.withIndex()) {

            val maxAttempts = 3

            for (attempt in 1..maxAttempts) {

                try {
                    return requestModel(model, body)

                } catch (e: GeminiHttpException) {

                    lastError = e

                    if (e.code !in RETRYABLE_CODES) {
                        if (e.code == 404 && modelIndex == 0) {
                            break
                        }
                        throw e
                    }

                    if (attempt < maxAttempts) {
                        Thread.sleep(if (attempt == 1) 1000L else 2000L)
                    }

                } catch (e: SocketTimeoutException) {

                    lastError = e

                    if (attempt < maxAttempts) {
                        Thread.sleep(1000L * attempt)
                    }

                } catch (e: IOException) {

                    lastError = e

                    if (attempt < maxAttempts) {
                        Thread.sleep(1000L * attempt)
                    }
                }
            }
        }

        val error = lastError

        if (error is GeminiHttpException) {
            throw IllegalStateException(
                "GEMINI TEMPORARILY UNAVAILABLE. " +
                "Primary and fallback models failed. " +
                "Last error: HTTP ${error.code}: ${error.message}",
                error
            )
        }

        throw IllegalStateException(
            "GEMINI TEMPORARILY UNAVAILABLE. " +
            "Primary and fallback models could not respond.",
            error
        )
    }

    private fun requestModel(
        model: String,
        body: JSONObject
    ): String {

        var connection: HttpURLConnection? = null

        try {
            val endpoint =
                "https://generativelanguage.googleapis.com/v1beta/models/" +
                "$model:generateContent"

            connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = CONNECT_TIMEOUT
                readTimeout = READ_TIMEOUT
                doOutput = true

                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("x-goog-api-key", apiKey)
            }

            connection.outputStream.use {
                it.write(body.toString().toByteArray(Charsets.UTF_8))
            }

            val code = connection.responseCode

            val stream = if (code in 200..299) {
                connection.inputStream
            } else {
                connection.errorStream
            }

            val responseText =
                stream?.bufferedReader()?.use { it.readText() }.orEmpty()

            if (code !in 200..299) {

                val error = runCatching {
                    JSONObject(responseText).optJSONObject("error")
                }.getOrNull()

                val detail = error?.optString("message").orEmpty()
                    .ifBlank { responseText.take(300) }

                throw GeminiHttpException(
                    code,
                    when (code) {
                        400 -> "Invalid Gemini request."
                        401, 403 -> "API key invalid or permission denied."
                        404 -> "Model unavailable or not found."
                        429 -> "Gemini quota or rate limit reached."
                        500, 502, 503, 504 ->
                            "Google Gemini service temporarily unavailable."
                        else -> "Gemini HTTP error."
                    } + "\n" + detail
                )
            }

            val response = JSONObject(responseText)

            val candidate = response.optJSONArray("candidates")
                ?.optJSONObject(0)

            val parts = candidate?.optJSONObject("content")
                ?.optJSONArray("parts")

            val answer = if (parts == null) {
                ""
            } else {
                (0 until parts.length())
                    .mapNotNull {
                        parts.optJSONObject(it)
                            ?.optString("text")
                            ?.takeIf(String::isNotBlank)
                    }
                    .joinToString("\n")
                    .trim()
            }

            if (answer.isBlank()) {
                throw IllegalStateException(
                    "Gemini returned no text."
                )
            }

            return answer

        } finally {
            connection?.disconnect()
        }
    }

    private fun removeFailedUser(added: Boolean) {
        if (!added) return

        synchronized(lock) {
            if (
                history.length() > 0 &&
                history.optJSONObject(history.length() - 1)
                    ?.optString("role") == "user"
            ) {
                history.remove(history.length() - 1)
            }
        }
    }

    fun close() {
        if (closed.compareAndSet(false, true)) {
            executor.shutdownNow()
        }
    }
}
