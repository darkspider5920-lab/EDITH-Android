package com.edith.assistant

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.util.Locale

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {
 private lateinit var tts: TextToSpeech
 private lateinit var status: TextView
 override fun onCreate(savedInstanceState: Bundle?) {
  super.onCreate(savedInstanceState); tts=TextToSpeech(this,this)
  val box=LinearLayout(this).apply { orientation=1; setPadding(24,32,24,24); setBackgroundColor(0xFF080B12.toInt()) }
  box.addView(TextView(this).apply { text="E.D.I.T.H."; textSize=30f; setTextColor(0xFF70D6FF.toInt()) })
  status=TextView(this).apply { text="Your assistant is ready."; textSize=16f; setTextColor(-1); setPadding(0,20,0,20) }; box.addView(status)
  val input=EditText(this).apply { hint="Type a command"; setTextColor(-1) }; box.addView(input)
  fun btn(label:String, fn:()->Unit) { box.addView(Button(this).apply { text=label; setOnClickListener { fn() } }) }
  btn("Run command") { command(input.text.toString()) }
  btn("Start voice wake-word service") { if(ContextCompat.checkSelfPermission(this,Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED) ActivityCompat.requestPermissions(this,arrayOf(Manifest.permission.RECORD_AUDIO),2) else startServiceNow() }
  btn("Enable screen interaction") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
  btn("Open PDF workspace") { startActivity(Intent(this,PdfActivity::class.java)) }
  setContentView(box)
 }
 private fun startServiceNow(){ ContextCompat.startForegroundService(this,Intent(this,WakeWordService::class.java)); say("Listening service started.") }
 private fun command(raw:String) {
  val c=raw.lowercase(Locale.ROOT)
  when {
   "youtube" in c -> launch("com.google.android.youtube")
   "instagram" in c || "reels" in c || "shorts" in c -> launch("com.instagram.android")
   "whatsapp" in c -> launch("com.whatsapp")
   "chrome" in c -> launch("com.android.chrome")
   "next reel" in c || "next short" in c -> EdithAccessibilityService.swipe(true)
   "previous reel" in c || "previous short" in c -> EdithAccessibilityService.swipe(false)
   "read screen" in c || "read captions" in c -> say(EdithAccessibilityService.screenText.ifBlank{"No accessible text found."})
   "pause" in c -> EdithAccessibilityService.media(android.view.KeyEvent.KEYCODE_MEDIA_PAUSE)
   "resume" in c || "play" in c -> EdithAccessibilityService.media(android.view.KeyEvent.KEYCODE_MEDIA_PLAY)
   "search " in c -> startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://www.google.com/search?q="+Uri.encode(raw.substringAfter("search ")))))
   "pdf" in c -> startActivity(Intent(this,PdfActivity::class.java))
   else -> say("I can launch apps, search, navigate visible reels, read accessible screen text and open PDF tools.")
  }
 }
 private fun launch(pkg:String){ packageManager.getLaunchIntentForPackage(pkg)?.let{startActivity(it)} ?: say("App not installed.") }
 private fun say(s:String){ status.text=s; tts.speak(s.take(1500),TextToSpeech.QUEUE_FLUSH,null,"edith") }
 override fun onInit(code:Int){ if(code==TextToSpeech.SUCCESS) tts.language=Locale("en","IN") }
 override fun onDestroy(){ tts.shutdown(); super.onDestroy() }
}
