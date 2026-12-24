package com.edith.assistant

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import com.k2fsa.sherpa.onnx.EndpointConfig
import com.k2fsa.sherpa.onnx.EndpointRule
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Downloads an English streaming ASR model once; inference is fully offline. */
class EdithOfflineAsr(context: Context) {
    companion object {
        private const val TAG = "EdithOfflineAsr"
        private const val SAMPLE_RATE = 16000
        private const val MODEL_NAME = "sherpa-onnx-streaming-zipformer-en-2023-02-21"
        private const val MODEL_BASE =
            "https://huggingface.co/csukuangfj/$MODEL_NAME/resolve/main/"
        private val MODEL_FILES = listOf(
            "encoder-epoch-99-avg-1.int8.onnx" to 100_000_000L,
            "decoder-epoch-99-avg-1.int8.onnx" to 300_000L,
            "joiner-epoch-99-avg-1.int8.onnx" to 100_000L,
            "tokens.txt" to 1_000L
        )
    }

    private val appContext = context.applicationContext
    private val modelDirectory = File(appContext.filesDir, "offline-asr/$MODEL_NAME")
    private val initializer = Executors.newSingleThreadExecutor()
    private val recording = AtomicBoolean(false)

    @Volatile private var recognizer: OnlineRecognizer? = null
    @Volatile private var audioRecord: AudioRecord? = null
    @Volatile private var recordingThread: Thread? = null

    fun isReady(): Boolean = recognizer != null

    fun initialize(onReady: (Boolean, String) -> Unit) {
        initializer.execute {
            try {
                modelDirectory.mkdirs()
                for ((fileName, minimumBytes) in MODEL_FILES) {
                    val target = File(modelDirectory, fileName)
                    if (!target.exists() || target.length() < minimumBytes) {
                        downloadModelFile(fileName, target, minimumBytes)
                    }
                }

                val model = OnlineModelConfig(
                    transducer = OnlineTransducerModelConfig(
                        encoder = File(modelDirectory, MODEL_FILES[0].first).absolutePath,
                        decoder = File(modelDirectory, MODEL_FILES[1].first).absolutePath,
                        joiner = File(modelDirectory, MODEL_FILES[2].first).absolutePath
                    ),
                    tokens = File(modelDirectory, "tokens.txt").absolutePath,
                    numThreads = 2,
                    debug = false,
                    provider = "cpu",
                    modelType = "zipformer"
                )
                val config = OnlineRecognizerConfig(
                    featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
                    modelConfig = model,
                    endpointConfig = EndpointConfig(
                        rule1 = EndpointRule(false, 0.8f, 0.0f),
                        rule2 = EndpointRule(true, 0.5f, 0.0f),
                        rule3 = EndpointRule(false, 0.0f, 15.0f)
                    ),
                    enableEndpoint = true,
                    decodingMethod = "greedy_search"
                )

                recognizer?.release()
                recognizer = OnlineRecognizer(assetManager = null, config = config)
                Log.i(TAG, "Offline English streaming recognizer is ready.")
                onReady(true, "Offline speech recognition is ready.")
            } catch (error: Throwable) {
                Log.e(TAG, "Could not initialize offline speech recognition.", error)
                recognizer = null
                onReady(false, error.message ?: "Unknown model setup error")
            }
        }
    }

    private fun downloadModelFile(fileName: String, destination: File, minimumBytes: Long) {
        val temporary = File(destination.parentFile, "$fileName.download")
        temporary.delete()
        val connection = (URL(MODEL_BASE + fileName).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 60_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "EDITH-Android/1.2")
        }
        try {
            connection.connect()
            if (connection.responseCode !in 200..299) {
                throw IllegalStateException("Model download failed (HTTP " + connection.responseCode + ") for " + fileName)
            }
            connection.inputStream.use { input ->
                temporary.outputStream().buffered().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                    }
                }
            }
            if (temporary.length() < minimumBytes) {
                throw IllegalStateException("Downloaded model file is incomplete: $fileName")
            }
            if (destination.exists()) destination.delete()
            if (!temporary.renameTo(destination)) {
                temporary.copyTo(destination, overwrite = true)
                temporary.delete()
            }
        } finally {
            connection.disconnect()
            if (temporary.exists()) temporary.delete()
        }
    }

    fun startListening(
        onTranscript: (String) -> Unit,
        onStatus: (String) -> Unit
    ) {
        val activeRecognizer = recognizer ?: run {
            onStatus("Offline speech model is not ready yet.")
            return
        }
        if (!recording.compareAndSet(false, true)) return

        recordingThread = Thread({
            var stream: com.k2fsa.sherpa.onnx.OnlineStream? = null
            var recorder: AudioRecord? = null
            try {
                val minimumBuffer = AudioRecord.getMinBufferSize(
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                if (minimumBuffer <= 0) {
                    throw IllegalStateException("This device cannot open a 16 kHz microphone stream.")
                }
                recorder = AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    maxOf(minimumBuffer * 2, SAMPLE_RATE * 2)
                )
                if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                    throw IllegalStateException("The microphone could not be initialized.")
                }

                audioRecord = recorder
                val activeStream = activeRecognizer.createStream()
                stream = activeStream
                val pcm = ShortArray(1600)
                recorder.startRecording()
                onStatus("Listening offline. Say EDITH, then your command.")

                while (recording.get()) {
                    val count = recorder.read(pcm, 0, pcm.size)
                    if (count <= 0) continue
                    val samples = FloatArray(count) { index -> pcm[index] / 32768.0f }
                    activeStream.acceptWaveform(samples, SAMPLE_RATE)
                    while (activeRecognizer.isReady(activeStream)) {
                        activeRecognizer.decode(activeStream)
                    }
                    if (activeRecognizer.isEndpoint(activeStream)) {
                        val transcript = activeRecognizer.getResult(activeStream).text.trim()
                        if (transcript.isNotBlank()) onTranscript(transcript)
                        activeRecognizer.reset(activeStream)
                    }
                }
            } catch (error: Throwable) {
                if (recording.get()) {
                    Log.e(TAG, "Offline microphone recognition failed.", error)
                    onStatus("Offline microphone error: " + (error.message ?: "unknown error"))
                }
            } finally {
                recording.set(false)
                try { recorder?.stop() } catch (_: Exception) {}
                recorder?.release()
                audioRecord = null
                stream?.release()
                recordingThread = null
            }
        }, "EDITH-Offline-ASR").apply {
            isDaemon = true
            start()
        }
    }

    fun stopListening() {
        recording.set(false)
        try { audioRecord?.stop() } catch (_: Exception) {}
    }

    fun close() {
        stopListening()
        initializer.shutdownNow()
        try { recognizer?.release() } catch (_: Exception) {}
        recognizer = null
    }
}
