package com.edith.assistant

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.util.Log
import com.github.csukuangfj.piper.phonemize.piperPhonemizeInitialize
import com.github.csukuangfj.piper.phonemize.piperPhonemizeText
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Bundled Piper female voice for E.D.I.T.H.
 *
 * The ONNX model is copied from APK assets to app-private storage because
 * sherpa-onnx loads the model from a filesystem path. No network access is used.
 */
class EdithOfflineTts(private val context: Context) {
    companion object {
        private const val TAG = "EdithOfflineTts"
        private const val ASSET_DIR = "edith-voice"
        private const val MODEL_FILE = "en_US-hfc_female-medium.onnx"
        private const val TOKENS_FILE = "tokens.txt"
        private const val MODEL_BYTES = 63149198L
    }

    private val executor = Executors.newSingleThreadExecutor()
    private val closed = AtomicBoolean(false)
    @Volatile private var ready = false
    @Volatile private var engine: OfflineTts? = null
    @Volatile private var activeTrack: AudioTrack? = null

    fun isReady(): Boolean = ready && !closed.get()

    fun initialize(onReady: (Boolean) -> Unit) {
        executor.execute {
            val success = try {
                piperPhonemizeInitialize(context)
                val modelDir = File(context.filesDir, ASSET_DIR)
                if (!modelDir.exists()) modelDir.mkdirs()

                val model = copyAssetIfNeeded("$ASSET_DIR/$MODEL_FILE", File(modelDir, MODEL_FILE), MODEL_BYTES)
                val tokens = copyAssetIfNeeded("$ASSET_DIR/$TOKENS_FILE", File(modelDir, TOKENS_FILE), 0L)
                copyAssetIfNeeded("$ASSET_DIR/$MODEL_FILE.json", File(modelDir, "$MODEL_FILE.json"), 0L)
                copyAssetIfNeeded("$ASSET_DIR/MODEL_CARD", File(modelDir, "MODEL_CARD"), 0L)

                val vits = OfflineTtsVitsModelConfig().apply {
                    this.model = model.absolutePath
                    lexicon = ""
                    this.tokens = tokens.absolutePath
                    dataDir = ""
                    dictDir = ""
                    noiseScale = 0.667f
                    noiseScaleW = 0.8f
                    lengthScale = 1.0f
                }
                val modelConfig = OfflineTtsModelConfig().apply {
                    this.vits = vits
                    numThreads = 2
                    debug = false
                    provider = "cpu"
                }
                val config = OfflineTtsConfig().apply {
                    this.model = modelConfig
                    ruleFsts = ""
                    ruleFars = ""
                    maxNumSentences = 10
                    silenceScale = 1.0f
                }

                engine = OfflineTts(null, config)
                ready = true
                Log.i(TAG, "Bundled Piper female voice initialized.")
                true
            } catch (e: Throwable) {
                ready = false
                Log.e(TAG, "Offline voice initialization failed; Android TTS will be used.", e)
                false
            }
            onReady(success)
        }
    }

    private fun copyAssetIfNeeded(assetPath: String, destination: File, expectedBytes: Long): File {
        if (destination.exists() &&
            destination.length() > 0L &&
            (expectedBytes <= 0L || destination.length() == expectedBytes)
        ) {
            return destination
        }

        destination.parentFile?.mkdirs()
        val temporary = File(destination.parentFile, destination.name + ".tmp")
        context.assets.open(assetPath).use { input ->
            temporary.outputStream().buffered().use { output ->
                input.copyTo(output)
            }
        }

        if (expectedBytes > 0L && temporary.length() != expectedBytes) {
            temporary.delete()
            throw IllegalStateException("Voice model asset size check failed.")
        }
        if (destination.exists()) destination.delete()
        if (!temporary.renameTo(destination)) {
            temporary.copyTo(destination, overwrite = true)
            temporary.delete()
        }
        return destination
    }

    fun speak(
        text: String,
        onComplete: () -> Unit,
        onError: (Throwable) -> Unit
    ): Boolean {
        val tts = engine ?: return false
        if (!isReady() || text.isBlank()) return false

        executor.execute {
            var track: AudioTrack? = null
            try {
                val language = tts.lang().ifEmpty { "en-us" }
                val phonemeResult = piperPhonemizeText(text, language)
                    ?: throw IllegalStateException("The voice phonemizer could not process this text.")
                val phonemeCodepoints = try {
                    Array(phonemeResult.numSentences) { index ->
                        phonemeResult.getPhonemes(index)
                    }
                } finally {
                    phonemeResult.close()
                }

                val generation = GenerationConfig(sid = 0, speed = 1.0f).apply {
                    this.phonemeCodepoints = phonemeCodepoints
                }
                val audio = tts.generateWithConfig(text = "", config = generation)
                if (audio.samples.isEmpty()) {
                    throw IllegalStateException("The offline voice returned no audio.")
                }

                val sampleRate = audio.sampleRate
                val minBuffer = AudioTrack.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_FLOAT
                )
                if (minBuffer <= 0) throw IllegalStateException("Unsupported audio output format.")

                val attributes = AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build()
                val format = AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setSampleRate(sampleRate)
                    .build()

                track = AudioTrack(
                    attributes,
                    format,
                    maxOf(minBuffer, audio.samples.size * 4),
                    AudioTrack.MODE_STREAM,
                    AudioManager.AUDIO_SESSION_ID_GENERATE
                )
                activeTrack = track
                track.play()

                var offset = 0
                while (offset < audio.samples.size && !closed.get()) {
                    val count = minOf(4096, audio.samples.size - offset)
                    val written = track.write(
                        audio.samples,
                        offset,
                        count,
                        AudioTrack.WRITE_BLOCKING
                    )
                    if (written <= 0) throw IllegalStateException("Audio playback failed: $written")
                    offset += written
                }
                            // Wait until Android has actually played the generated audio.
                val playbackDeadline =
                android.os.SystemClock.elapsedRealtime() +
                (audio.samples.size * 1000L / sampleRate) + 2000L

                while (
                track.playbackHeadPosition.toLong() < audio.samples.size.toLong() &&
                android.os.SystemClock.elapsedRealtime() < playbackDeadline &&
                !closed.get()
                ) {
                Thread.sleep(10)
                }

                track.stop()
                onComplete() 
             } catch (e: Exception) {
                Log.e(TAG, "Offline speech playback failed.", e)
                onError(e)
            } finally {
                if (activeTrack === track) activeTrack = null
                try {
                    track?.release()
                } catch (_: Exception) {
                }
            }
        }
        return true
    }

    fun close() {
        if (!closed.compareAndSet(false, true)) return
        ready = false
        try {
            activeTrack?.pause()
            activeTrack?.flush()
            activeTrack?.release()
        } catch (_: Exception) {
        }
        activeTrack = null
        executor.shutdownNow()
        try {
            engine?.release()
        } catch (_: Exception) {
        }
        engine = null
    }
}
