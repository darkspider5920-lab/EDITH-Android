package com.edith.assistant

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
    private val handler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var listening = false
    private var awaitingCommand = false
    private val restart = Runnable { listen() }
    private val clearAwaiting = Runnable { awaitingCommand = false }

    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(
            NotificationChannel("edith_mic", "E.D.I.T.H. microphone", NotificationManager.IMPORTANCE_LOW)
        )
        startForeground(4, NotificationCompat.Builder(this, "edith_mic")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("E.D.I.T.H. voice assistant")
            .setContentText("Microphone listening is active. Use Stop Voice to stop.")
            .setOngoing(true).build())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        listening = true
        schedule(250)
        return START_STICKY
    }

    private fun schedule(delay: Long = 700) {
        if (!listening) return
        handler.removeCallbacks(restart)
        handler.postDelayed(restart, delay)
    }

    private fun listen() {
        if (!listening) return
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            openAssistant("", false, "Speech recognition is unavailable on this device.")
            stopSelf()
            return
        }
        recognizer?.destroy()
        recognizer = if (Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(this))
            SpeechRecognizer.createOnDeviceSpeechRecognizer(this)
        else SpeechRecognizer.createSpeechRecognizer(this)

        val current = recognizer ?: return
        current.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: android.os.Bundle?) {
                val heard = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                if (heard.isNotBlank()) process(heard)
                schedule(700)
            }
            override fun onError(error: Int) { schedule(if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) 1400 else 850) }
            override fun onReadyForSpeech(params: android.os.Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(partialResults: android.os.Bundle?) {}
            override fun onEvent(eventType: Int, params: android.os.Bundle?) {}
        })
        val request = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "en-IN")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false)
        }
        try { current.startListening(request) } catch (_: Exception) { schedule(1200) }
    }

    private fun process(transcript: String) {
        if (awaitingCommand) {
            awaitingCommand = false
            handler.removeCallbacks(clearAwaiting)
            openAssistant(transcript, false)
            return
        }
        // Matches EDITH, E.D.I.T.H., E D I T H, and Hey Edith.
        val pattern = Regex("(?i)(?:\\bhey\\s+)?\\be[\\s._-]*d[\\s._-]*i[\\s._-]*t[\\s._-]*h\\b")
        val match = pattern.find(transcript) ?: return
        val command = transcript.substring(match.range.last + 1).trim().trimStart(',', '.', '!', '?', ':', ';')
        if (command.isNotBlank()) {
            openAssistant(command, false)
        } else {
            awaitingCommand = true
            handler.removeCallbacks(clearAwaiting)
            handler.postDelayed(clearAwaiting, 10000)
            openAssistant("", true)
        }
    }

    private fun openAssistant(command: String, wakeOnly: Boolean, message: String? = null) {
        val intent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (wakeOnly) intent.putExtra("wake", true)
        if (command.isNotBlank()) intent.putExtra("cmd", command)
        if (!message.isNullOrBlank()) intent.putExtra("voice_status", message)
        try { startActivity(intent) } catch (_: Exception) {}
    }

    override fun onDestroy() {
        listening = false
        awaitingCommand = false
        handler.removeCallbacksAndMessages(null)
        recognizer?.destroy()
        recognizer = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
