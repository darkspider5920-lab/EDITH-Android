package com.edith.assistant
import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.Bundle
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

class PdfActivity:AppCompatActivity(){
 private var uri:android.net.Uri?=null
 private lateinit var result:TextView
 override fun onCreate(b:Bundle?){super.onCreate(b);val l=LinearLayout(this).apply{orientation=1;setPadding(18,24,18,18)};result=TextView(this).apply{text="PDF workspace";textSize=16f};fun add(t:String,f:()->Unit){l.addView(Button(this).apply{text=t;setOnClickListener{f()}})};add("Choose PDF"){val i=Intent(Intent.ACTION_OPEN_DOCUMENT).apply{type="application/pdf";addCategory(Intent.CATEGORY_OPENABLE)};startActivityForResult(i,9)};add("OCR first page"){ocr()};l.addView(ScrollView(this).apply{addView(result)});setContentView(l)}
 @Deprecated("Deprecated API") override fun onActivityResult(r:Int,c:Int,d:Intent?){super.onActivityResult(r,c,d);if(r==9&&c==Activity.RESULT_OK){uri=d?.data;result.text="PDF selected: $uri"}}
 private fun ocr(){val u=uri?:run{result.text="Choose a PDF first.";return};try{val fd=contentResolver.openFileDescriptor(u,"r")!!;val renderer=PdfRenderer(fd);val page=renderer.openPage(0);val bmp=Bitmap.createBitmap(page.width*2,page.height*2,Bitmap.Config.ARGB_8888);page.render(bmp,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);page.close();renderer.close();fd.close();TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).process(InputImage.fromBitmap(bmp,0)).addOnSuccessListener{result.text=it.text.ifBlank{"No text detected."}}.addOnFailureListener{result.text="OCR failed: ${it.message}"} }catch(e:Exception){result.text="Could not OCR this PDF: ${e.message}"}}
}
