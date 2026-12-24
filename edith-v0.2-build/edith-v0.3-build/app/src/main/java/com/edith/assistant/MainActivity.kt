package com.edith.assistant

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.provider.ContactsContract
import android.speech.tts.TextToSpeech
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import java.util.Locale

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {
    private lateinit var tts: TextToSpeech
    private lateinit var offlineTts: EdithOfflineTts
    private lateinit var status: TextView
    private lateinit var conversation: LinearLayout
    private lateinit var chatScroll: ScrollView
    private lateinit var input: EditText
    private lateinit var actionPanel: LinearLayout
    private var ttsReady = false
    private var voiceActive = false
    private var gemini: GeminiClient? = null
    private var busy = false

    private var pendingContactAction: String? = null
    private var pendingContactMessage: String = ""

    private val contactPicker = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val uri = result.data?.data
        if (result.resultCode != RESULT_OK || uri == null) {
            pendingContactAction = null
            say("Contact selection cancelled.")
        } else {
            try {
                var number = ""
                contentResolver.query(
                    uri,
                    arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
                    null, null, null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        number = cursor.getString(0).orEmpty()
                    }
                }

                val action = pendingContactAction
                pendingContactAction = null
                val message = pendingContactMessage
                pendingContactMessage = ""

                if (number.isBlank() || action == null) {
                    say("I couldn't retrieve that contact's phone number.")
                } else {
                    performPhoneAction(action, number, message)
                }
            } catch (e: Exception) {
                pendingContactAction = null
                say("Couldn't access the selected contact: " + e.message)
            }
        }
    }


    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
        tts = TextToSpeech(this, this)
        connectGemini()
        buildInterface()
        offlineTts = EdithOfflineTts(applicationContext)
        offlineTts.initialize { ready ->
            runOnUiThread {
                if (ready && !isFinishing) {
                    status.text = "●  OFFLINE FEMALE VOICE READY"
                }
            }
        }
        addMessage("EDITH", "Systems online. " + if (gemini == null) "Add your Gemini API key in AI Settings to enable general questions." else "AI connection is configured. Ask me anything.")
        handleIncomingIntent(intent)
    }

    private fun connectGemini() {
        gemini?.close()
        gemini = SecureKeyStore.read(this)?.takeIf { it.isNotBlank() }?.let { GeminiClient(it) }
    }

    private fun buildInterface() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(18), dp(22), dp(10))
            setBackgroundColor(0xFF050A12.toInt())
            isFocusableInTouchMode = true
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        val brand = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        brand.addView(TextView(this).apply {
            text = "EDITH"
            textSize = 25f
            letterSpacing = .18f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(0xFFB8F5FF.toInt())
        })
        brand.addView(TextView(this).apply {
            text = "PERSONAL INTELLIGENCE SYSTEM"
            textSize = 9f
            letterSpacing = .16f
            setTextColor(0xFF63899C.toInt())
        })
        header.addView(brand, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(TextView(this).apply {
            text = "V 1.0"
            textSize = 10f
            letterSpacing = .12f
            setTextColor(0xFF6DE6E2.toInt())
            setPadding(dp(10), dp(7), dp(10), dp(7))
            background = glowPanel(0xFF10232D.toInt(), 0xFF245766.toInt())
        })
        root.addView(header)

        status = TextView(this).apply {
            text = "●  SYSTEM ONLINE  ·  READY"
            textSize = 10f
            letterSpacing = .12f
            setTextColor(0xFF66E5C4.toInt())
            setPadding(0, dp(13), 0, dp(2))
        }
        root.addView(status)

        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER
            setPadding(0, dp(2), 0, dp(2))
        }
        hero.addView(EdithCoreView(this), LinearLayout.LayoutParams(-1, dp(190)))
        hero.addView(TextView(this).apply {
            text = "GOOD TO SEE YOU"
            textSize = 10f
            letterSpacing = .24f
            gravity = android.view.Gravity.CENTER
            setTextColor(0xFF7AB8C8.toInt())
        })
        hero.addView(TextView(this).apply {
            text = "I'm ready when you are."
            textSize = 17f
            gravity = android.view.Gravity.CENTER
            setTextColor(0xFFE6F8FC.toInt())
            setPadding(0, dp(5), 0, dp(7))
        })
        root.addView(hero)

        val voiceButton = TextView(this).apply {
            text = "◉     TAP TO SPEAK"
            textSize = 12f
            letterSpacing = .16f
            gravity = android.view.Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(0xFF07131C.toInt())
            setPadding(dp(18), dp(14), dp(18), dp(14))
            background = glowPanel(0xFF78E9F0.toInt(), 0xFF78E9F0.toInt())
            setOnClickListener { requestVoiceAndStart() }
        }
        root.addView(voiceButton, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(2); bottomMargin = dp(10)
        })

        chatScroll = ScrollView(this).apply {
            isFillViewport = false
            clipToPadding = false
            setPadding(0, dp(2), 0, dp(4))
        }
        conversation = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(4))
        }
        chatScroll.addView(conversation)
        root.addView(chatScroll, LinearLayout.LayoutParams(-1, 0, 1f))

        actionPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(4), 0, dp(5))
        }
        val shortcuts = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        shortcuts.addView(shortcutCard("CALLS", "Open dialler") {
            startActivity(Intent(Intent.ACTION_DIAL))
        }, LinearLayout.LayoutParams(0, dp(62), 1f).apply { rightMargin = dp(6) })
        shortcuts.addView(shortcutCard("MESSAGES", "Compose SMS") {
            startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")))
        }, LinearLayout.LayoutParams(0, dp(62), 1f).apply { leftMargin = dp(3); rightMargin = dp(3) })
        shortcuts.addView(shortcutCard("PDF LAB", "Read documents") {
            startActivity(Intent(this@MainActivity, PdfActivity::class.java))
        }, LinearLayout.LayoutParams(0, dp(62), 1f).apply { leftMargin = dp(6) })
        actionPanel.addView(shortcuts)

        val toolsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        toolsRow.addView(smallButton("AI SETTINGS") { showAiSettings() }, LinearLayout.LayoutParams(0, -2, 1f))
        toolsRow.addView(smallButton("SCREEN ACCESS") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }, LinearLayout.LayoutParams(0, -2, 1f))
        toolsRow.addView(smallButton("STOP VOICE") {
            voiceActive = false
            stopService(Intent(this@MainActivity, WakeWordService::class.java))
            status.text = "●  VOICE SERVICE STOPPED"
        }, LinearLayout.LayoutParams(0, -2, 1f))
        actionPanel.addView(toolsRow)
        root.addView(actionPanel)

        val composer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(0, dp(7), 0, dp(2))
        }
        input = EditText(this).apply {
            hint = "Ask EDITH anything..."
            textSize = 14f
            setTextColor(0xFFEAF7FA.toInt())
            setHintTextColor(0xFF6F8795.toInt())
            setSingleLine(true)
            imeOptions = EditorInfo.IME_ACTION_SEND
            setPadding(dp(15), dp(11), dp(12), dp(11))
            minHeight = dp(48)
            background = glowPanel(0xFF101D2A.toInt(), 0xFF244352.toInt())
            setOnEditorActionListener { _, action, _ ->
                if (action == EditorInfo.IME_ACTION_SEND) { submitText(); true } else false
            }
        }
        composer.addView(input, LinearLayout.LayoutParams(0, -2, 1f))
        val send = TextView(this).apply {
            text = "➤"
            textSize = 20f
            gravity = android.view.Gravity.CENTER
            setTextColor(0xFF8CF5F2.toInt())
            setPadding(dp(15), dp(8), dp(8), dp(8))
            setOnClickListener { submitText() }
        }
        composer.addView(send)
        root.addView(composer)

        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            val keyboardVisible = insets.isVisible(WindowInsetsCompat.Type.ime())

            view.setPadding(
                dp(22),
                maxOf(dp(12), bars.top),
                dp(22),
                if (keyboardVisible) ime.bottom + dp(8)
                else bars.bottom + dp(8)
            )

            actionPanel.visibility = if (keyboardVisible) View.GONE else View.VISIBLE
            hero.visibility = if (keyboardVisible) View.GONE else View.VISIBLE
            voiceButton.visibility = if (keyboardVisible) View.GONE else View.VISIBLE

            if (keyboardVisible) {
                chatScroll.post { chatScroll.fullScroll(View.FOCUS_DOWN) }
            }

            insets
        }
        setContentView(root)
        ViewCompat.requestApplyInsets(root)
    }

    private fun glowPanel(fill: Int, stroke: Int): android.graphics.drawable.GradientDrawable =
        android.graphics.drawable.GradientDrawable().apply {
            shape = android.graphics.drawable.GradientDrawable.RECTANGLE
            cornerRadius = dp(16).toFloat()
            setColor(fill)
            setStroke(dp(1), stroke)
        }

    private fun shortcutCard(title: String, subtitle: String, action: () -> Unit): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(7), dp(6), dp(7))
            background = glowPanel(0xFF0B1723.toInt(), 0xFF1B3D4C.toInt())
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
            addView(TextView(this@MainActivity).apply {
                text = title; textSize = 10f; letterSpacing = .08f
                typeface = Typeface.DEFAULT_BOLD; setTextColor(0xFF8DEBF0.toInt())
            })
            addView(TextView(this@MainActivity).apply {
                text = subtitle; textSize = 9f; setTextColor(0xFF7894A3.toInt())
                setPadding(0, dp(3), 0, 0)
            })
        }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun smallButton(label: String, action: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 9f
        letterSpacing = .04f
        gravity = android.view.Gravity.CENTER
        setTextColor(0xFF8DAFBC.toInt())
        setPadding(dp(4), dp(10), dp(4), dp(10))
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
                if (EdithAccessibilityService.swipe(true)) say("Next.") else say("Enable EDITH screen access in Android Accessibility settings first.")
                return
            }
            lower.contains("previous reel") || lower.contains("previous short") -> {
                if (EdithAccessibilityService.swipe(false)) say("Going back.") else say("Enable EDITH screen access in Android Accessibility settings first.")
                return
            }
            lower.contains("read screen") || lower.contains("read captions") -> {
                if (!EdithAccessibilityService.isConnected()) {
                    say("Screen access is not enabled. Please enable EDITH in Android Accessibility settings.")
                    return
                }

                val content = EdithAccessibilityService.screenText
                val age = System.currentTimeMillis() - EdithAccessibilityService.lastUpdated

                if (content.isBlank() || age > 15000) {
                    say("I can't find fresh readable text on the current screen. Try again after the page loads.")
                } else {
                    say(content)
                }
                return
            }
            lower.startsWith("search ") -> {
                val query = text.substringAfter("search ").trim()
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(query))))
                say("Searching the web for " + query + "."); return
            }
            lower.startsWith("call ") -> {
                val target = text.substringAfter("call ").trim()
                if (target.isNotBlank()) {
                    beginPhoneAction("call", target, "")
                    return
                }
            }
            lower.contains("pdf") -> {
                startActivity(Intent(this, PdfActivity::class.java)); say("Opening the PDF workspace."); return
            }
            else -> {
                val messagePattern = Regex(
                    "^(?:send\\s+)?(whatsapp|sms|text|message)(?:\\s+message)?(?:\\s+to)?\\s+(.+?)\\s+(?:saying|that says|:)\\s+(.+)$",
                    RegexOption.IGNORE_CASE
                )
                val match = messagePattern.matchEntire(text)
                if (match != null) {
                    val kind = match.groupValues[1].lowercase(Locale.ROOT)
                    val target = match.groupValues[2].trim()
                    val message = match.groupValues[3].trim()
                    val action = if (kind == "whatsapp") "whatsapp" else "sms"
                    beginPhoneAction(action, target, message)
                    return
                }
            }
        }
        askGemini(text)
    }


    private fun beginPhoneAction(action: String, target: String, message: String) {
        if (target.matches(Regex("[+0-9 ()-]{5,}"))) {
            performPhoneAction(action, target, message)
            return
        }

        pendingContactAction = action
        pendingContactMessage = message

        try {
            contactPicker.launch(
                Intent(
                    Intent.ACTION_PICK,
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI
                )
            )
            say("Please select the contact you mean.")
        } catch (e: Exception) {
            pendingContactAction = null
            say("Couldn't open the contact picker: " + e.message)
        }
    }

    private fun performPhoneAction(action: String, number: String, message: String) {
        try {
            when (action) {
                "call" -> {
                    startActivity(
                        Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(number)))
                    )
                    say("Dialler opened. Check the number before placing the call.")
                }
                "sms" -> {
                    val intent = Intent(
                        Intent.ACTION_SENDTO,
                        Uri.parse("smsto:" + Uri.encode(number))
                    ).apply {
                        putExtra("sms_body", message)
                    }
                    startActivity(intent)
                    say("Your message is ready. Review it before sending.")
                }
                "whatsapp" -> {
                    var digits = number.filter { it.isDigit() }

                    // Normalize Indian mobile numbers for WhatsApp.
                    if (digits.length == 10) digits = "91$digits"
                    if (digits.length == 12 && digits.startsWith("91")) {
                        // Already in international format.
                    } else if (digits.length < 8) {
                        say("That number doesn't look valid for WhatsApp.")
                        return
                    }

                    val url = "https://wa.me/$digits?text=" + Uri.encode(message)
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    say("Opening WhatsApp with your message ready. Review it before sending.")
                }
            }
        } catch (e: Exception) {
            say("Couldn't complete that phone action: " + e.message)
        }
    }

    private fun normalizeAppName(value: String): String {
        return value.lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9]"), "")
    }

    private fun editDistance(a: String, b: String): Int {
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length

        var previous = IntArray(b.length + 1) { it }

        for (i in a.indices) {
            val current = IntArray(b.length + 1)
            current[0] = i + 1

            for (j in b.indices) {
                val cost = if (a[i] == b[j]) 0 else 1
                current[j + 1] = minOf(
                    current[j] + 1,
                    previous[j + 1] + 1,
                    previous[j] + cost
                )
            }
            previous = current
        }
        return previous[b.length]
    }

    private fun openInstalledApp(requested: String): Boolean {
        val target = normalizeAppName(requested)
        if (target.isBlank()) return false

        val aliases = mapOf(
            "yt" to "youtube",
            "yout" to "youtube",
            "wa" to "whatsapp",
            "watsapp" to "whatsapp",
            "whatapp" to "whatsapp",
            "insta" to "instagram",
            "instagram" to "instagram",
            "ig" to "instagram",
            "fb" to "facebook",
            "gpay" to "googlepay",
            "googlepay" to "googlepay",
            "paytm" to "paytm",
            "chrome" to "chrome",
            "telegram" to "telegram",
            "snap" to "snapchat"
        )

        val wanted = aliases[target] ?: target

        val launcher = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)

        val installedApps = packageManager
            .queryIntentActivities(launcher, 0)
            .distinctBy { it.activityInfo.packageName }

        data class Match(
            val score: Int,
            val label: String,
            val packageName: String
        )

        val candidates = installedApps.mapNotNull { info ->
            val label = info.loadLabel(packageManager).toString()
            val normalized = normalizeAppName(label)

            if (normalized.isBlank()) return@mapNotNull null

            val distance = editDistance(wanted, normalized)

            val score = when {
                normalized == wanted -> 100
                normalized.startsWith(wanted) && wanted.length >= 3 -> 90
                wanted.startsWith(normalized) && normalized.length >= 4 -> 85
                normalized.contains(wanted) && wanted.length >= 4 -> 80
                distance == 1 && wanted.length >= 5 -> 75
                distance == 2 && wanted.length >= 7 -> 65
                else -> 0
            }

            if (score == 0) null
            else Match(score, label, info.activityInfo.packageName)
        }.sortedByDescending { it.score }

        val best = candidates.firstOrNull() ?: return false

        if (candidates.size > 1 &&
            candidates[1].score == best.score &&
            candidates[1].packageName != best.packageName
        ) {
            say("I found multiple apps with similar names. Please say the full app name.")
            return true
        }

        val launchIntent = packageManager
            .getLaunchIntentForPackage(best.packageName)
            ?: return false

        return try {
            startActivity(launchIntent)
            say("Opening ${best.label}.")
            true
        } catch (_: Exception) {
            say("I found ${best.label}, but Android couldn't open it.")
            true
        }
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
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }

        val note = TextView(this).apply {
            text = if (SecureKeyStore.read(this@MainActivity).isNullOrBlank())
                "No key saved. Your key is encrypted on this phone."
            else "A key is already saved. Enter a new one only to replace it. The saved key is never displayed."
            textSize = 12f
        }

        val testStatus = TextView(this).apply {
            text = "Connection has not been tested."
            textSize = 12f
            setPadding(0, 12, 0, 4)
        }

        val testButton = android.widget.Button(this).apply {
            text = "TEST CONNECTION"
        }

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(26, 8, 26, 0)
            addView(field)
            addView(note)
            addView(testButton)
            addView(testStatus)
        }

        val dialog = android.app.AlertDialog.Builder(this)
            .setTitle("Gemini API settings")
            .setView(panel)
            .setPositiveButton("SAVE", null)
            .setNeutralButton("REMOVE KEY", null)
            .setNegativeButton("CANCEL", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener {
                    val key = field.text.toString().trim()
                    if (key.isNotEmpty()) {
                        SecureKeyStore.save(this, key)
                        connectGemini()
                        say("Gemini key saved on this device. Try asking me a general question.")
                        dialog.dismiss()
                    } else {
                        say("No new key entered; existing settings were left unchanged.")
                        dialog.dismiss()
                    }
                }

            dialog.getButton(android.app.AlertDialog.BUTTON_NEUTRAL)
                .setOnClickListener {
                    SecureKeyStore.clear(this)
                    connectGemini()
                    say("Gemini key removed. Offline commands remain available.")
                    dialog.dismiss()
                }

            testButton.setOnClickListener {
                val enteredKey = field.text.toString().trim()
                val client = if (enteredKey.isNotEmpty()) {
                    GeminiClient(enteredKey)
                } else {
                    gemini
                }

                if (client == null) {
                    testStatus.text = "No API key available. Enter a key first."
                    return@setOnClickListener
                }

                testButton.isEnabled = false
                testStatus.text = "Connecting to Gemini..."

                client.testConnection { result ->
                    runOnUiThread {
                        testButton.isEnabled = true
                        result.onSuccess {
                            testStatus.text = "CONNECTED: Gemini responded successfully."
                        }.onFailure {
                            testStatus.text = "FAILED: ${it.message ?: "Unknown connection error"}"
                        }
                    }

                    if (enteredKey.isNotEmpty()) client.close()
                }
            }
        }

        dialog.show()
    }

    private fun requestVoiceAndStart() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 2)
            return
        }

        // TAP TO SPEAK is an activation button, not a request to recreate an
        // already-running microphone service or initialize the ASR again.
        if (WakeWordService.isRunning) {
            voiceActive = true
            status.text = "●  VOICE LISTENING ACTIVE"
            return
        }

        startServiceNow()
    }

    private fun startServiceNow() {
        try {
            ContextCompat.startForegroundService(this, Intent(this, WakeWordService::class.java))
            voiceActive = true
            status.text = "●  VOICE LISTENING ACTIVE"
            addMessage("EDITH", "Voice listening is active. Say EDITH, wait for the listening prompt, then speak your command.")
        } catch (e: Exception) { say("Couldn't start voice service: " + e.message) }
    }

    private fun pauseVoiceForSpeech() {
        if (!WakeWordService.isRunning) return

        startService(
            Intent(this, WakeWordService::class.java).apply {
                action = WakeWordService.ACTION_PAUSE
            }
        )
    }

    private fun resumeVoiceAfterSpeech() {
        if (!WakeWordService.isRunning) return

        startService(
            Intent(this, WakeWordService::class.java).apply {
                action = WakeWordService.ACTION_RESUME
            }
        )
    }

    private fun prepareForSpeech(message: String): String {
        return message
            // Speak the assistant's name as a word, never as five separated letters.
            .replace(
                Regex("""(?i)\be[\s._-]*d[\s._-]*i[\s._-]*t[\s._-]*h\b"""),
                "EDITH"
            )
            // Remove decorative and markdown symbols without affecting ordinary words.
            .replace(Regex("""[*#$]"""), " ")
            .replace(Regex("""[\x60_~|{}\[\]<>]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    private fun speakWithAndroidTts(message: String) {
        val spokenText = prepareForSpeech(message)
        if (!ttsReady || spokenText.isBlank()) return
        pauseVoiceForSpeech()
        val result = tts.speak(
            spokenText.take(1800),
            TextToSpeech.QUEUE_FLUSH,
            null,
            "edith"
        )
        if (result == TextToSpeech.ERROR) {
            resumeVoiceAfterSpeech()
        }
    }

    private fun say(message: String) {
        status.text = "●  SYSTEM ONLINE"
        addMessage("EDITH", message)
        val spokenText = prepareForSpeech(message)
        if (spokenText.isBlank()) return

        if (::offlineTts.isInitialized && offlineTts.isReady()) {
            pauseVoiceForSpeech()
            val started = offlineTts.speak(
                spokenText.take(1800),
                onComplete = { runOnUiThread { resumeVoiceAfterSpeech() } },
                onError = {
                    runOnUiThread {
                        speakWithAndroidTts(spokenText)
                    }
                }
            )
            if (!started) speakWithAndroidTts(spokenText)
        } else {
            speakWithAndroidTts(spokenText)
        }
    }

    override fun onInit(code: Int) {
        if (code == TextToSpeech.SUCCESS) {
            val result = tts.setLanguage(Locale("en", "IN"))
            ttsReady = result != TextToSpeech.LANG_MISSING_DATA &&
                result != TextToSpeech.LANG_NOT_SUPPORTED

            if (ttsReady) {
                tts.setSpeechRate(1.0f)

                tts.setOnUtteranceProgressListener(
                    object : android.speech.tts.UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {}

                        override fun onDone(utteranceId: String?) {
                            runOnUiThread { resumeVoiceAfterSpeech() }
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            runOnUiThread { resumeVoiceAfterSpeech() }
                        }

                        override fun onError(utteranceId: String?, errorCode: Int) {
                            runOnUiThread { resumeVoiceAfterSpeech() }
                        }
                    }
                )
            }
        }
    }

    private fun handleIncomingIntent(source: Intent?) {
        source?.getStringExtra("voice_status_silent")?.takeIf { it.isNotBlank() }?.let {
            status.text = "●  " + it.uppercase()
            addMessage("EDITH", it)
        }
        source?.getStringExtra("voice_status")?.takeIf { it.isNotBlank() }?.let { say(it) }
        if (source?.getBooleanExtra("wake", false) == true) {
            status.text = "●  LISTENING FOR YOUR COMMAND"
            addMessage("EDITH", "I'm listening. Tell me what you need.")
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
        if (::offlineTts.isInitialized) offlineTts.close()

        if (::tts.isInitialized) {
            tts.stop()
            tts.shutdown()
        }

        super.onDestroy()
    }
}


private class EdithCoreView(context: android.content.Context) : View(context) {
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private val cyan = android.graphics.Color.rgb(91, 231, 244)
    private val pale = android.graphics.Color.rgb(190, 250, 255)
    private var phase = 0f

    override fun onDraw(canvas: android.graphics.Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val pulse = 1f + 0.035f * kotlin.math.sin(phase.toDouble()).toFloat()
        paint.style = android.graphics.Paint.Style.FILL
        paint.shader = android.graphics.RadialGradient(cx, cy, dp(82).toFloat(),
            intArrayOf(0x5535D9F2, 0x2220A9D2, 0x00000000), null,
            android.graphics.Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, dp(82).toFloat(), paint)
        paint.shader = null
        paint.style = android.graphics.Paint.Style.STROKE
        paint.strokeWidth = dp(1.2f)
        paint.color = 0x8854DFF0.toInt()
        canvas.drawCircle(cx, cy, dp(67) * pulse, paint)
        paint.strokeWidth = dp(1f)
        paint.color = 0x5568CDE0
        canvas.drawCircle(cx, cy, dp(55), paint)
        val rect = android.graphics.RectF(cx - dp(46), cy - dp(46), cx + dp(46), cy + dp(46))
        paint.color = cyan
        paint.strokeWidth = dp(2f)
        canvas.drawArc(rect, phase * 35f, 235f, false, paint)
        paint.color = 0x9978EAF4.toInt()
        canvas.drawArc(rect, 210f - phase * 22f, 85f, false, paint)
        paint.style = android.graphics.Paint.Style.FILL
        paint.color = pale
        paint.textAlign = android.graphics.Paint.Align.CENTER
        paint.typeface = android.graphics.Typeface.create("sans-serif-light", android.graphics.Typeface.NORMAL)
        paint.textSize = dp(39f)
        canvas.drawText("E", cx, cy + dp(13), paint)
        paint.textSize = dp(8f)
        paint.letterSpacingCompat(canvas, cx, cy + dp(29), "NEURAL CORE")
        phase += 0.035f
        postInvalidateDelayed(45)
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
    private fun dp(value: Int): Float = value * resources.displayMetrics.density
    private fun android.graphics.Paint.letterSpacingCompat(canvas: android.graphics.Canvas, x: Float, y: Float, text: String) {
        val spacing = dp(1.8f)
        var cursor = x - measureText(text) / 2f - spacing * (text.length - 1) / 2f
        for (ch in text) {
            val part = ch.toString()
            canvas.drawText(part, cursor, y, this)
            cursor += measureText(part) + spacing
        }
    }
}
