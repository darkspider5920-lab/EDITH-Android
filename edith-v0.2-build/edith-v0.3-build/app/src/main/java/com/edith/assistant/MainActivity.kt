package com.edith.assistant

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import java.util.Locale

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {
    private lateinit var tts: TextToSpeech
    private lateinit var status: TextView
    private lateinit var conversation: LinearLayout
    private lateinit var chatScroll: ScrollView
    private lateinit var input: EditText
    private lateinit var actionPanel: LinearLayout
    private var ttsReady = false
    private var gemini: GeminiClient? = null
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        tts = TextToSpeech(this, this)
        connectGemini()
        buildInterface()
        addMessage("E.D.I.T.H.", "Systems online. " + if (gemini == null) "Add your Gemini API key in AI Settings to enable general questions." else "AI connection is configured. Ask me anything.")
        handleIncomingIntent(intent)
    }

    private fun connectGemini() {
        gemini?.close()
        gemini = SecureKeyStore.read(this)?.takeIf { it.isNotBlank() }?.let { GeminiClient(it) }
    }

    private fun buildInterface() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(22), dp(20), dp(10))
            setBackgroundColor(0xFF070B13.toInt())
            isFocusableInTouchMode = true
        }
        root.addView(TextView(this).apply {
            text = "E.D.I.T.H."
            textSize = 29f
            letterSpacing = .12f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(0xFF83DEFF.toInt())
        })
        root.addView(TextView(this).apply {
            text = "PERSONAL AI  /  VERSION 1.0"
            textSize = 10f
            letterSpacing = .16f
            setTextColor(0xFF64869A.toInt())
            setPadding(0, 2, 0, 8)
        })
        status = TextView(this).apply {
            text = "●  SYSTEM ONLINE"
            textSize = 11f
            letterSpacing = .06f
            setTextColor(0xFF65DDBB.toInt())
            setPadding(0, 4, 0, 12)
        }
        root.addView(status)

        chatScroll = ScrollView(this).apply { isFillViewport = true; clipToPadding = false; setPadding(0, 4, 0, 8) }
        conversation = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, 10) }
        chatScroll.addView(conversation)
        root.addView(chatScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val composer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(0, 8, 0, 6)
        }
        input = EditText(this).apply {
            hint = "Message E.D.I.T.H.…"
            textSize = 15f
            setTextColor(0xFFF2F7FA.toInt())
            setHintTextColor(0xFF8293A1.toInt())
            setSingleLine(true)
            imeOptions = EditorInfo.IME_ACTION_SEND
            setPadding(dp(16), dp(12), dp(12), dp(12))
            minHeight = dp(48)
            setBackgroundColor(0xFF172434.toInt())
            setOnEditorActionListener { _, action, _ ->
                if (action == EditorInfo.IME_ACTION_SEND) { submitText(); true } else false
            }
        }
        composer.addView(input, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        composer.addView(Button(this).apply { text = "SEND"; textSize = 11f; setOnClickListener { submitText() } })
        root.addView(composer)

        actionPanel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 2, 0, 0) }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(smallButton("VOICE") { requestVoiceAndStart() }, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(smallButton("AI SETTINGS") { showAiSettings() }, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(smallButton("PDF") { startActivity(Intent(this@MainActivity, PdfActivity::class.java)) }, LinearLayout.LayoutParams(0, -2, 1f))
        actionPanel.addView(row)
        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row2.addView(smallButton("SCREEN ACCESS") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }, LinearLayout.LayoutParams(0, -2, 1f))
        row2.addView(smallButton("STOP VOICE") {
            stopService(Intent(this@MainActivity, WakeWordService::class.java))
            status.text = "●  VOICE SERVICE STOPPED"
        }, LinearLayout.LayoutParams(0, -2, 1f))
        actionPanel.addView(row2)
        root.addView(actionPanel)

        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            view.setPadding(
                dp(20),
                maxOf(dp(22), bars.top),
                dp(20),
                maxOf(bars.bottom, ime.bottom) + dp(10)
            )
            actionPanel.visibility = if (insets.isVisible(WindowInsetsCompat.Type.ime())) View.GONE else View.VISIBLE
            insets
        }
        setContentView(root)
        ViewCompat.requestApplyInsets(root)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun smallButton(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        textSize = 9f
        setOnClickListener { action() }
    }

    private fun submitText() {
        val message = input.text.toString().trim()
        if (message.isNotEmpty()) {
            input.text.clear()
            addMessage("YOU", message)
            handleRequest(message)
        }
    }

    private fun addMessage(speaker: String, message: String) {
        val user = speaker == "YOU" || speaker == "YOU (VOICE)"
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(14, 10, 14, 10)
            setBackgroundColor(if (user) 0xFF142536.toInt() else 0xFF101923.toInt())
        }
        card.addView(TextView(this).apply {
            text = speaker; textSize = 10f; letterSpacing = .12f
            setTextColor(if (user) 0xFF83DEFF.toInt() else 0xFF65DDBB.toInt())
        })
        card.addView(TextView(this).apply {
            text = message; textSize = 15f; setTextColor(0xFFEAF2F7.toInt()); setPadding(0, 5, 0, 0)
        })
        conversation.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, -2).apply { bottomMargin = 10 })
        chatScroll.post { chatScroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun handleRequest(raw: String) {
        if (busy) { say("One moment, I'm still handling the previous request."); return }
        val text = raw.trim()
        val lower = text.lowercase(Locale.ROOT)
        when {
            lower in listOf("hi", "hello", "hey", "hey edith") -> { say("Hey! I'm here. What's on your mind?"); return }
            lower.startsWith("open ") || lower.startsWith("launch ") -> {
                val name = if (lower.startsWith("open ")) text.substring(5).trim() else text.substring(7).trim()
                if (openInstalledApp(name)) return
                say("I couldn't find an installed app matching " + name + "."); return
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
                say(EdithAccessibilityService.screenText.ifBlank { "No accessible text found. Enable E.D.I.T.H. screen access first." }); return
            }
            lower.startsWith("search ") -> {
                val query = text.substringAfter("search ").trim()
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(query))))
                say("Searching the web for " + query + "."); return
            }
            lower.startsWith("call ") -> {
                val number = text.substringAfter("call ").trim()
                if (number.matches(Regex("[+0-9 ()-]{5,}"))) {
                    startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(number))))
                    say("Dialler opened. Confirm the number before placing the call."); return
                }
            }
            lower.contains("pdf") -> {
                startActivity(Intent(this, PdfActivity::class.java)); say("Opening the PDF workspace."); return
            }
        }
        askGemini(text)
    }

    private fun openInstalledApp(requested: String): Boolean {
        if (requested.isBlank()) return false
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val match = packageManager.queryIntentActivities(launcher, 0).firstOrNull {
            val label = it.loadLabel(packageManager).toString().lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "")
            val target = requested.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "")
            label == target || label.contains(target) || target.contains(label)
        } ?: return false
        val launch = packageManager.getLaunchIntentForPackage(match.activityInfo.packageName) ?: return false
        return try { startActivity(launch); say("Opening " + match.loadLabel(packageManager) + "."); true } catch (_: Exception) { false }
    }

    private fun askGemini(text: String) {
        val client = gemini
        if (client == null) { say("General AI chat isn't configured. Add your Gemini API key in AI Settings."); return }
        busy = true
        status.text = "●  GEMINI IS THINKING…"
        client.send(text) { result ->
            runOnUiThread {
                busy = false
                result.onSuccess { say(it) }.onFailure {
                    status.text = "●  AI REQUEST FAILED"
                    say(it.message ?: "Gemini request failed. Check your internet connection and API key.")
                }
            }
        }
    }

    private fun showAiSettings() {
        val field = EditText(this).apply {
            hint = "Enter a new Gemini API key"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val note = TextView(this).apply {
            text = if (SecureKeyStore.read(this@MainActivity).isNullOrBlank())
                "No key saved. Your key is encrypted on this phone."
            else "A key is already saved. Enter a new one only to replace it. The saved key is never displayed."
            textSize = 12f
        }
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(26, 8, 26, 0); addView(field); addView(note) }
        android.app.AlertDialog.Builder(this).setTitle("Gemini API settings").setView(panel)
            .setPositiveButton("SAVE") { _, _ ->
                val key = field.text.toString().trim()
                if (key.isNotEmpty()) {
                    SecureKeyStore.save(this, key); connectGemini()
                    say("Gemini key saved on this device. Try asking me a general question.")
                } else say("No new key entered; existing settings were left unchanged.")
            }
            .setNeutralButton("REMOVE KEY") { _, _ ->
                SecureKeyStore.clear(this); connectGemini(); say("Gemini key removed. Offline commands remain available.")
            }
            .setNegativeButton("CANCEL", null).show()
    }

    private fun requestVoiceAndStart() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 2)
        else startServiceNow()
    }

    private fun startServiceNow() {
        try {
            ContextCompat.startForegroundService(this, Intent(this, WakeWordService::class.java))
            status.text = "●  VOICE LISTENING ACTIVE"
            addMessage("E.D.I.T.H.", "Voice listening is active. Say E.D.I.T.H., wait for the listening prompt, then speak your command.")
        } catch (e: Exception) { say("Couldn't start voice service: " + e.message) }
    }

    private fun say(message: String) {
        status.text = "●  SYSTEM ONLINE"
        addMessage("E.D.I.T.H.", message)
        if (ttsReady) tts.speak(message.take(1800), TextToSpeech.QUEUE_FLUSH, null, "edith")
    }

    override fun onInit(code: Int) {
        if (code == TextToSpeech.SUCCESS) {
            val result = tts.setLanguage(Locale("en", "IN"))
            ttsReady = result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED
            if (ttsReady) tts.setSpeechRate(1.0f)
        }
    }

    private fun handleIncomingIntent(source: Intent?) {
        source?.getStringExtra("voice_status")?.takeIf { it.isNotBlank() }?.let { say(it) }
        if (source?.getBooleanExtra("wake", false) == true) {
            status.text = "●  LISTENING FOR YOUR COMMAND"
            addMessage("E.D.I.T.H.", "I'm listening. Tell me what you need.")
        }
        source?.getStringExtra("cmd")?.takeIf { it.isNotBlank() }?.let {
            addMessage("YOU (VOICE)", it); handleRequest(it)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent); setIntent(intent); handleIncomingIntent(intent)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 2 && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) startServiceNow()
        else if (requestCode == 2) say("Microphone permission is needed for voice commands.")
    }

    override fun onDestroy() {
        gemini?.close()
        if (::tts.isInitialized) tts.shutdown()
        super.onDestroy()
    }
}
