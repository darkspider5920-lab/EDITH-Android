package com.edith.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.app.NotificationCompat

class WakeWordService : Service() {

    companion object {
        const val ACTION_PAUSE = "com.edith.assistant.PAUSE_VOICE"
        const val ACTION_RESUME = "com.edith.assistant.RESUME_VOICE"

        @Volatile
        var isRunning = false
            private set
    }

    private val handler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var listening = false
    private var paused = false
    private var awaitingCommand = false
    private var recognitionSession = 0

    private val restart = Runnable { startRecognition() }
    private val clearAwaiting = Runnable { awaitingCommand = false }

    override fun onCreate() {
        super.onCreate()
        isRunning = true

        val manager = getSystemService(NotificationManager::class.java)

        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(
                    "edith_mic",
                    "E.D.I.T.H. microphone",
                    NotificationManager.IMPORTANCE_LOW
                )
            )
        }

    }

    private fun promoteToForeground(): Boolean {
        val notification: Notification =
            NotificationCompat.Builder(this, "edith_mic")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("EDITH voice assistant")
                .setContentText("Voice listening is active. Use Stop Voice to stop.")
                .setOngoing(true)
                .build()

        return try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(
                    4,
                    notification,
                    android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                )
            } else {
                startForeground(4, notification)
            }
            true
        } catch (e: SecurityException) {
            android.util.Log.e(
                "EDITH_VOICE",
                "Android rejected microphone foreground-service startup. Open E.D.I.T.H. and start voice while the app is visible and microphone permission is granted.",
                e
            )
            false
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!promoteToForeground()) {
            listening = false
            stopSelf(startId)
            return START_NOT_STICKY
        }

        when (intent?.action) {
            ACTION_PAUSE -> pauseRecognition()
            ACTION_RESUME -> resumeRecognition()
            else -> {
                if (!listening) {
                    listening = true
                    paused = false
                    schedule(300)
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun pauseRecognition() {
        paused = true
        recognitionSession++
        handler.removeCallbacks(restart)
        recognizer?.cancel()
        recognizer?.destroy()
        recognizer = null
    }

    private fun resumeRecognition() {
        if (!listening || !paused) return
        paused = false
        schedule(500)
    }

    private fun schedule(delay: Long) {
        if (!listening || paused) return
        handler.removeCallbacks(restart)
        handler.postDelayed(restart, delay)
    }

    private fun startRecognition() {
        if (!listening || paused) return

        recognizer?.cancel()
        recognizer?.destroy()
        recognizer = null
        val session = ++recognitionSession

        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            openAssistant("", false, "Speech recognition is unavailable on this device.")
            stopSelf()
            return
        }

        recognizer?.destroy()

        recognizer = if (
            Build.VERSION.SDK_INT >= 31 &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(this)
        ) {
            SpeechRecognizer.createOnDeviceSpeechRecognizer(this)
        } else {
            SpeechRecognizer.createSpeechRecognizer(this)
        }

        val current = recognizer ?: run {
            schedule(1500)
            return
        }

        current.setRecognitionListener(object : RecognitionListener {

            override fun onResults(results: android.os.Bundle?) {
                if (!isActiveSession(session)) return

                val candidates = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    .orEmpty()

                for (transcript in candidates) {
                    if (transcript.isNotBlank() && process(transcript)) break
                }
                schedule(700)
            }

            override fun onError(error: Int) {
                android.util.Log.w("EDITH_VOICE", "Speech recognition error: $error")
                if (!isActiveSession(session)) return

                schedule(
                    if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) 1500
                    else 1000
                )
            }

            override fun onReadyForSpeech(params: android.os.Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(partialResults: android.os.Bundle?) {}
            override fun onEvent(eventType: Int, params: android.os.Bundle?) {}
        })

        val request = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "en-IN")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        }

        try {
            current.startListening(request)
        } catch (e: Exception) {
            android.util.Log.w("EDITH_VOICE", "Could not start speech recognition.", e)
            schedule(1500)
        }
    }

    private fun isActiveSession(session: Int): Boolean {
        return session == recognitionSession && listening && !paused
    }

    private fun process(transcript: String): Boolean {
        android.util.Log.d("EDITH_VOICE", "Recognized speech: $transcript")

        if (awaitingCommand) {
            awaitingCommand = false
            handler.removeCallbacks(clearAwaiting)
            openAssistant(transcript, false)
            return true
        }

        // Accept spoken EDITH, spelled-out E D I T H, dotted E.D.I.T.H.,
        // and common recognizer variants such as "Eddie" or "Hey edit".
        val pattern = Regex(
            """(?i)(?:\bhey[\s,]+)?(?:\bedith\b|\beddie\b|\be[\s._-]*d[\s._-]*i[\s._-]*t[\s._-]*h\b)|\bhey[\s,]+edit\b"""
        )

        val match = pattern.find(transcript) ?: return false

        val command = transcript.substring(match.range.last + 1)
            .trim()
            .trimStart(',', '.', '!', '?', ':', ';')

        if (command.isNotBlank()) {
            openAssistant(command, false)
        } else {
            awaitingCommand = true
            handler.removeCallbacks(clearAwaiting)
            handler.postDelayed(clearAwaiting, 10000)
            openAssistant("", true)
        }
        return true
    }

    private fun openAssistant(
        command: String,
        wakeOnly: Boolean,
        message: String? = null
    ) {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            if (wakeOnly) putExtra("wake", true)
            if (command.isNotBlank()) putExtra("cmd", command)
            if (!message.isNullOrBlank()) putExtra("voice_status", message)
        }

        try {
            startActivity(intent)
        } catch (_: Exception) {
            // Keep service alive for another recognition cycle.
        }
    }

    override fun onDestroy() {
        listening = false
        paused = false
        awaitingCommand = false
        isRunning = false

        handler.removeCallbacksAndMessages(null)
        recognizer?.cancel()
        recognizer?.destroy()
        recognizer = null

        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
