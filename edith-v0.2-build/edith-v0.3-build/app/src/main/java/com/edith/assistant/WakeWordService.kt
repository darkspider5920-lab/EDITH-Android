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
import androidx.core.app.NotificationCompat

/**
 * Runs Sherpa-ONNX English streaming ASR locally.
 * The first run downloads the model; subsequent recognition is offline.
 */
class WakeWordService : Service() {

    companion object {
        const val ACTION_PAUSE = "com.edith.assistant.PAUSE_VOICE"
        const val ACTION_RESUME = "com.edith.assistant.RESUME_VOICE"

        @Volatile
        var isRunning = false
            private set
    }

    private val handler = Handler(Looper.getMainLooper())
    private var offlineAsr: EdithOfflineAsr? = null
    private var listening = false
    private var paused = false
    private var awaitingCommand = false
    private var initializing = false
    private var offlineReady = false

    private val clearAwaiting = Runnable { awaitingCommand = false }

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        offlineAsr = EdithOfflineAsr(applicationContext)

        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(
                    "edith_mic",
                    "EDITH microphone",
                    NotificationManager.IMPORTANCE_LOW
                )
            )
        }
    }

    private fun promoteToForeground(): Boolean {
        val notification: Notification =
            NotificationCompat.Builder(this, "edith_mic")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("EDITH offline voice assistant")
                .setContentText("On-device English speech recognition is active.")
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
                "Android rejected microphone foreground-service startup. Open EDITH and start voice while the app is visible and microphone permission is granted.",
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
                    startRecognition()
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun pauseRecognition() {
        paused = true
        handler.removeCallbacks(clearAwaiting)
        offlineAsr?.stopListening()
    }

    private fun resumeRecognition() {
        if (!listening || !paused) return
        paused = false
        startRecognition()
    }

    private fun startRecognition() {
        if (!listening || paused) return

        if (!offlineReady) {
            if (initializing) return
            initializing = true
            // Show setup messages only during the first successful model setup.
            // A recreated Android service must rebuild the recognizer, but should not
            // make every later voice activation look like a fresh download.
            val setupPrefs = getSharedPreferences("edith_voice", MODE_PRIVATE)
            val firstSetup = !setupPrefs.getBoolean("offline_asr_setup_complete", false)
            if (firstSetup) {
                openAssistant(
                    "",
                    false,
                    silentMessage = "Preparing offline speech recognition. The first setup needs internet to download the English model."
                )
            }
            offlineAsr?.initialize { success, detail ->
                handler.post {
                    initializing = false
                    if (!listening || paused) return@post
                    if (success) {
                        offlineReady = true
                        if (firstSetup) {
                            setupPrefs.edit().putBoolean("offline_asr_setup_complete", true).apply()
                            openAssistant("", false, "Offline speech recognition is ready.")
                        }
                        startRecognition()
                    } else {
                        openAssistant(
                            "",
                            false,
                            "Offline speech setup failed: $detail. Check your internet connection and try again."
                        )
                        stopSelf()
                    }
                }
            }
            return
        }

        offlineAsr?.startListening(
            onTranscript = { transcript ->
                handler.post {
                    if (isRunning && listening && !paused) process(transcript)
                }
            },
            onStatus = { message ->
                handler.post {
                    if (isRunning && listening && !paused &&
                        message.startsWith("Offline microphone error")
                    ) {
                        openAssistant("", false, message)
                    }
                }
            }
        )
    }

    private fun process(transcript: String): Boolean {
        android.util.Log.d("EDITH_VOICE", "Offline speech recognized: $transcript")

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
        message: String? = null,
        silentMessage: String? = null
    ) {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            if (wakeOnly) putExtra("wake", true)
            if (command.isNotBlank()) putExtra("cmd", command)
            if (!message.isNullOrBlank()) putExtra("voice_status", message)
            if (!silentMessage.isNullOrBlank()) putExtra("voice_status_silent", silentMessage)
        }
        try {
            startActivity(intent)
        } catch (_: Exception) {
            // Keep the voice service alive for the next recognition result.
        }
    }

    override fun onDestroy() {
        listening = false
        paused = false
        awaitingCommand = false
        initializing = false
        isRunning = false
        handler.removeCallbacksAndMessages(null)
        offlineAsr?.close()
        offlineAsr = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
