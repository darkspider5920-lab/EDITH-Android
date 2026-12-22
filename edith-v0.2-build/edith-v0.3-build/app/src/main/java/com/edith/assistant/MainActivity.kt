package com.edith.assistant

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.ViewGroup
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this, this)
        buildInterface()
        addMessage("EDITH", PersonalityEngine.greeting())
        intent.getStringExtra("cmd")?.takeIf { it.isNotBlank() }?.let { command(it) }
    }

    private fun buildInterface() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(22, 26, 22, 18)
            setBackgroundColor(0xFF070B13.toInt())
        }
        val header = TextView(this).apply {
            text = "E.D.I.T.H."
            textSize = 30f
            letterSpacing = .12f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(0xFF83DEFF.toInt())
        }
        root.addView(header)
        root.addView(TextView(this).apply {
            text = "PERSONAL AI  •  VERSION 0.3"
            textSize = 10f
            letterSpacing = .18f
            setTextColor(0xFF64869A.toInt())
        })

        status = TextView(this).apply {
            text = "SYSTEM ONLINE  •  READY WHEN YOU ARE"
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
            setPadding(14, 12, 14, 12)
            setBackgroundColor(0xFF141E2A.toInt())
        }
        root.addView(input)
        val send = Button(this).apply {
            text = "SEND COMMAND"
            setOnClickListener {
                val text = input.text.toString().trim()
                if (text.isNotEmpty()) {
                    addMessage("YOU", text)
                    input.text.clear()
                    command(text)
                }
            }
        }
        root.addView(send)

        val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        controls.addView(smallButton("VOICE") { requestVoiceAndStart() }, LinearLayout.LayoutParams(0, -2, 1f))
        controls.addView(smallButton("SCREEN ACCESS") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }, LinearLayout.LayoutParams(0, -2, 1f))
        controls.addView(smallButton("PDF") { startActivity(Intent(this, PdfActivity::class.java)) }, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(controls)
        setContentView(root)
    }

    private fun smallButton(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        textSize = 9f
        setOnClickListener { action() }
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
        conversation.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, -2).apply {
            bottomMargin = 10
        })
    }

    private fun requestVoiceAndStart() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 2)
        } else startServiceNow()
    }

    private fun startServiceNow() {
        ContextCompat.startForegroundService(this, Intent(this, WakeWordService::class.java))
        say("Listening service started.")
    }

    private fun command(raw: String) {
        val c = raw.lowercase(Locale.ROOT)
        when {
            c.contains("youtube") -> { launch("com.google.android.youtube"); say("Opening YouTube. Try not to disappear into a six-hour video spiral.") }
            c.contains("instagram") || c.contains("reels") || c.contains("shorts") -> { launch("com.instagram.android"); say("Opening Instagram. Your attention span has been warned.") }
            c.contains("whatsapp") -> { launch("com.whatsapp"); say("WhatsApp coming up.") }
            c.contains("chrome") -> { launch("com.android.chrome"); say("Opening Chrome. The internet is yours. Please use this power wisely.") }
            c.contains("next reel") || c.contains("next short") -> { EdithAccessibilityService.swipe(true); say("Next. Let's see what the algorithm thinks you need.") }
            c.contains("previous reel") || c.contains("previous short") -> { EdithAccessibilityService.swipe(false); say("Going back.") }
            c.contains("read screen") || c.contains("read captions") -> say(EdithAccessibilityService.screenText.ifBlank { "No accessible text found." })
            c == "pause" || c.contains("pause music") -> { sendMediaKey(android.view.KeyEvent.KEYCODE_MEDIA_PAUSE); say("Paused.") }
            c == "resume" || c == "play" || c.contains("resume music") -> { sendMediaKey(android.view.KeyEvent.KEYCODE_MEDIA_PLAY); say("Back to it.") }
            c.startsWith("search ") -> {
                val query = raw.substringAfter("search ").trim()
                if (query.isNotEmpty()) {
                    say("Searching for $query. One tiny internet adventure coming up.")
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(query))))
                } else say("What should I search for?")
            }
            c.contains("pdf") -> { startActivity(Intent(this, PdfActivity::class.java)); say("Opening the PDF workspace.") }
            c.contains("hello") || c == "hi" || c.contains("hey edith") -> say("Hey! What can I do for you? And make it interesting.")
            c.contains("how are you") -> say("Excellent. No sleep, no snacks, unlimited processing. Living the dream. How about you?")
            c.contains("thank") -> say("You're welcome. Compliments are accepted in unlimited quantities, by the way.")
            c.contains("who are you") || c.contains("your name") -> say("I'm E.D.I.T.H. Your personal assistant, occasional smart-mouth, and the most interesting thing running on this phone.")
            else -> say(PersonalityEngine.unknownCommand())
        }
    }

    private fun sendMediaKey(keyCode: Int) {
        val down = android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, keyCode)
        val up = android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, keyCode)
        val audio = getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager
        audio.dispatchMediaKeyEvent(down)
        audio.dispatchMediaKeyEvent(up)
    }

    private fun launch(pkg: String) {
        packageManager.getLaunchIntentForPackage(pkg)?.let { startActivity(it) }
            ?: say("That app doesn't seem to be installed. Want to try another one?")
    }

    private fun say(text: String) {
        val styled = PersonalityEngine.response(text)
        status.text = "EDITH RESPONDED  •  SYSTEM ONLINE"
        addMessage("EDITH", styled)
        if (ttsReady) tts.speak(styled.take(1500), TextToSpeech.QUEUE_FLUSH, null, "edith")
    }

    override fun onInit(code: Int) {
        if (code == TextToSpeech.SUCCESS) {
            val result = tts.setLanguage(Locale("en", "IN"))
            ttsReady = result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED
            if (ttsReady) tts.setSpeechRate(1.02f)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra("cmd")?.takeIf { it.isNotBlank() }?.let {
            addMessage("YOU", it)
            command(it)
        }
    }

    override fun onDestroy() {
        if (::tts.isInitialized) tts.shutdown()
        super.onDestroy()
    }
}
