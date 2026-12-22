package com.edith.assistant

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.util.Locale

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {
    private lateinit var tts: TextToSpeech
    private lateinit var status: TextView
    private lateinit var conversation: LinearLayout
    private lateinit var input: EditText
    private var ttsReady = false
    private var gemini: GeminiClient? = null
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this, this)
        connectGemini()
        buildInterface()
        addMessage("EDITH", "Systems online. " + if (gemini == null) "Gemini needs configuration in AI Settings." else "Gemini is configured.")
        handleVoiceIntent(intent)
    }

    private fun connectGemini() {
        gemini?.close()
        gemini = SecureKeyStore.read(this)?.takeIf { it.isNotBlank() }?.let { GeminiClient(it) }
    }

    private fun buildInterface() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(22, 26, 22, 18)
            setBackgroundColor(0xFF070B13.toInt())
        }
        root.addView(TextView(this).apply {
            text = "E.D.I.T.H."
            textSize = 30f
            letterSpacing = .12f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(0xFF83DEFF.toInt())
        })
        root.addView(TextView(this).apply {
            text = "PERSONAL AI  •  VERSION 1.0 DEV"
            textSize = 10f
            letterSpacing = .18f
            setTextColor(0xFF64869A.toInt())
        })
        status = TextView(this).apply {
            text = "SYSTEM ONLINE  •  READY"
            textSize = 11f
            letterSpacing = .08f
            setTextColor(0xFF65DDBB.toInt())
            setPadding(0, 22, 0, 14)
        }
        root.addView(status)

        val scroll = ScrollView(this).apply { isFillViewport = true }
        conversation = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 4, 0, 12)
        }
        scroll.addView(conversation)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        input = EditText(this).apply {
            hint = "Talk to me…"
            setTextColor(0xFFF2F7FA.toInt())
            setHintTextColor(0xFF70808C.toInt())
            setSingleLine(true)
            imeOptions = EditorInfo.IME_ACTION_SEND
            setPadding(14, 12, 14, 12)
            setBackgroundColor(0xFF141E2A.toInt())
            setOnEditorActionListener { _, action, _ ->
                if (action == EditorInfo.IME_ACTION_SEND) { submitText(); true } else false
            }
        }
        root.addView(input)
        root.addView(Button(this).apply {
            text = "SEND"
            setOnClickListener { submitText() }
        })

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(smallButton("VOICE") { requestVoiceAndStart() }, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(smallButton("AI SETTINGS") { showAiSettings() }, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(smallButton("PDF") { startActivity(Intent(this@MainActivity, PdfActivity::class.java)) }, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(row)

        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row2.addView(smallButton("SCREEN ACCESS") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }, LinearLayout.LayoutParams(0, -2, 1f))
        row2.addView(smallButton("STOP VOICE") {
            stopService(Intent(this@MainActivity, WakeWordService::class.java))
            status.text = "VOICE SERVICE STOPPED"
        }, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(row2)
        setContentView(root)
    }

    private fun smallButton(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        textSize = 9f
        setOnClickListener { action() }
    }

    private fun submitText() {
        val text = input.text.toString().trim()
        if (text.isNotEmpty()) {
            input.text.clear()
            addMessage("YOU", text)
            handleRequest(text)
        }
    }

    private fun addMessage(speaker: String, message: String) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(14, 10, 14, 10)
            setBackgroundColor(if (speaker == "YOU") 0xFF142536.toInt() else 0xFF101923.toInt())
        }
        card.addView(TextView(this).apply {
            text = speaker
            textSize = 10f
            letterSpacing = .12f
            setTextColor(if (speaker == "YOU") 0xFF83DEFF.toInt() else 0xFF65DDBB.toInt())
        })
        card.addView(TextView(this).apply {
            text = message
            textSize = 15f
            setTextColor(0xFFEAF2F7.toInt())
            setPadding(0, 5, 0, 0)
        })
        conversation.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, -2).apply { bottomMargin = 10 })
    }

    private fun handleRequest(raw: String) {
        if (busy) { say("One moment, I'm still handling the previous request."); return }
        val text = raw.trim()
        val lower = text.lowercase(Locale.ROOT)

        when {
            lower in listOf("hi", "hello", "hey", "hey edith") -> { say("Hey! I'm here. What's on your mind?"); return }
            lower.startsWith("open ") || lower.startsWith("launch ") -> {
                val name = text.substringAfter("open ", text.substringAfter("launch ")).trim()
                if (openInstalledApp(name)) return
                say("I couldn't find an installed app matching " + name + ".")
                return
            }
            lower.contains("next reel") || lower.contains("next short") || lower == "scroll" -> {
                if (EdithAccessibilityService.swipe(true)) say("Next.") else say("Enable E.D.I.T.H. screen access in Android Accessibility settings first.")
                return
            }
            lower.contains("previous reel") || lower.contains("previous short") -> {
                if (EdithAccessibilityService.swipe(false)) say("Going back.") else say("Enable E.D.I.T.H. screen access in Android Accessibility settings first.")
                return
            }
            lower.contains("read screen") || lower.contains("read captions") -> {
                say(EdithAccessibilityService.screenText.ifBlank { "No accessible text found. Enable E.D.I.T.H. screen access first." })
                return
            }
            lower.startsWith("search ") -> {
                val query = text.substringAfter("search ").trim()
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(query))))
                say("Searching the web for " + query + ".")
                return
            }
            lower.contains("call ") -> {
                val number = text.substringAfter("call ").trim()
                if (number.matches(Regex("[+0-9 ()-]{5,}"))) {
                    startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(number))))
                    say("Dialler opened. Confirm the number before placing the call.")
                    return
                }
            }
            lower.contains("pdf") -> {
                startActivity(Intent(this, PdfActivity::class.java))
                say("Opening the PDF workspace.")
                return
            }
        }
        askGemini(text)
    }

    private fun openInstalledApp(requested: String): Boolean {
        if (requested.isBlank()) return false
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val matches = packageManager.queryIntentActivities(launcher, 0)
        val target = requested.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "")
        val match = matches.firstOrNull {
            val label = it.loadLabel(packageManager).toString().lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "")
            label == target || label.contains(target) || target.contains(label)
        } ?: return false
        val launchIntent = packageManager.getLaunchIntentForPackage(match.activityInfo.packageName) ?: return false
        return try {
            startActivity(launchIntent)
            say("Opening " + match.loadLabel(packageManager) + ".")
            true
        } catch (_: Exception) { false }
    }

    private fun askGemini(text: String) {
        val client = gemini
        if (client == null) {
            say("I can handle supported phone commands offline, but Gemini isn't configured. Open AI Settings and add your API key.")
            return
        }
        busy = true
        status.text = "GEMINI IS THINKING…"
        client.send(text) { result ->
            runOnUiThread {
                busy = false
                result.onSuccess { say(it) }
                    .onFailure { say("Gemini request failed: " + (it.message ?: "Check internet and API key.")) }
            }
        }
    }

    private fun showAiSettings() {
        val field = EditText(this).apply {
            hint = "Paste Gemini API key"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(SecureKeyStore.read(this@MainActivity).orEmpty())
        }
        val note = TextView(this).apply {
            text = "Encrypted with Android Keystore on this phone. Do not commit the key to GitHub."
            textSize = 12f
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(26, 8, 26, 0)
            addView(field)
            addView(note)
        }
        android.app.AlertDialog.Builder(this)
            .setTitle("Gemini API settings")
            .setView(panel)
            .setPositiveButton("SAVE") { _, _ ->
                val key = field.text.toString().trim()
                if (key.isNotEmpty()) {
                    SecureKeyStore.save(this, key)
                    connectGemini()
                    say("Gemini key saved on this device. Send me a message to test it.")
                } else say("No key entered; existing settings were left unchanged.")
            }
            .setNeutralButton("REMOVE KEY") { _, _ ->
                SecureKeyStore.clear(this)
                connectGemini()
                say("Gemini key removed. Offline commands remain available.")
            }
            .setNegativeButton("CANCEL", null)
            .show()
    }

    private fun requestVoiceAndStart() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 2)
        } else startServiceNow()
    }

    private fun startServiceNow() {
        try {
            ContextCompat.startForegroundService(this, Intent(this, WakeWordService::class.java))
            say("Voice service started. Say E.D.I.T.H. followed by your request.")
        } catch (e: Exception) { say("Couldn't start voice service: " + e.message) }
    }

    private fun say(message: String) {
        status.text = "EDITH RESPONDED  •  SYSTEM ONLINE"
        addMessage("EDITH", message)
        if (ttsReady) tts.speak(message.take(1800), TextToSpeech.QUEUE_FLUSH, null, "edith")
    }

    override fun onInit(code: Int) {
        if (code == TextToSpeech.SUCCESS) {
            val result = tts.setLanguage(Locale("en", "IN"))
            ttsReady = result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED
            if (ttsReady) tts.setSpeechRate(1.0f)
        }
    }

    private fun handleVoiceIntent(source: Intent?) {
        source?.getStringExtra("cmd")?.takeIf { it.isNotBlank() }?.let {
            addMessage("YOU (VOICE)", it)
            handleRequest(it)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleVoiceIntent(intent)
    }

    override fun onDestroy() {
        gemini?.close()
        if (::tts.isInitialized) tts.shutdown()
        super.onDestroy()
    }
}
