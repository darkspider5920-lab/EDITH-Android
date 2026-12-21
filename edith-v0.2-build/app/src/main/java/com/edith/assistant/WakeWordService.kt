package com.edith.assistant
import android.app.*
import android.content.Intent
import android.os.*
import android.speech.*
import androidx.core.app.NotificationCompat

class WakeWordService:Service(){
 private var sr:SpeechRecognizer?=null
 private var listening=true
 override fun onCreate(){
  super.onCreate()
  val nm=getSystemService(NotificationManager::class.java)
  if(Build.VERSION.SDK_INT>=26) nm.createNotificationChannel(NotificationChannel("edith_mic","E.D.I.T.H. microphone",NotificationManager.IMPORTANCE_LOW))
  startForeground(4,NotificationCompat.Builder(this,"edith_mic").setSmallIcon(android.R.drawable.ic_btn_speak_now).setContentTitle("E.D.I.T.H. listening").setContentText("Foreground microphone service is active").build())
  listen()
 }
 private fun listen(){
  if(!SpeechRecognizer.isRecognitionAvailable(this)) return
  sr=SpeechRecognizer.createSpeechRecognizer(this)
  sr?.setRecognitionListener(object:RecognitionListener{
   override fun onResults(b:Bundle?){ val s=b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
    if(s.contains("edith",true)){ val cmd=s.substringAfter("edith").trim(); if(cmd.isNotEmpty()) { val i=Intent(this@WakeWordService,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); i.putExtra("cmd",cmd); startActivity(i) } }
    if(listening){ sr?.destroy(); listen() }
   }
   override fun onError(e:Int){ if(listening){sr?.destroy();listen()} }
   override fun onReadyForSpeech(p:Bundle?){}; override fun onBeginningOfSpeech(){}; override fun onRmsChanged(r:Float){}; override fun onBufferReceived(b:ByteArray?){}; override fun onEndOfSpeech(){}; override fun onPartialResults(b:Bundle?){}; override fun onEvent(t:Int,b:Bundle?){}
  })
  sr?.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(RecognizerIntent.EXTRA_LANGUAGE,"en-IN"))
 }
 override fun onStartCommand(i:Intent?,f:Int,id:Int)=START_STICKY
 override fun onDestroy(){listening=false;sr?.destroy();super.onDestroy()}
 override fun onBind(i:Intent?):IBinder?=null
}
