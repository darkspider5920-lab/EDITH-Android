package com.edith.assistant
import android.accessibilityservice.*
import android.graphics.Path
import android.view.KeyEvent
import android.view.accessibility.*
class EdithAccessibilityService:AccessibilityService(){
 override fun onAccessibilityEvent(e:AccessibilityEvent?){ val r=rootInActiveWindow?:return; val out=mutableListOf<String>(); collect(r,out); screenText=out.distinct().joinToString(". "); r.recycle() }
 private fun collect(n:AccessibilityNodeInfo,o:MutableList<String>){ n.text?.toString()?.takeIf{it.isNotBlank()}?.let{o.add(it)}; n.contentDescription?.toString()?.takeIf{it.isNotBlank()}?.let{o.add(it)}; for(i in 0 until n.childCount){n.getChild(i)?.let{collect(it,o);it.recycle()}} }
 override fun onInterrupt(){}
 override fun onServiceConnected(){ active=this; super.onServiceConnected() }
 override fun onDestroy(){ active=null; super.onDestroy() }
 companion object{
  @Volatile var screenText=""
  @Volatile private var active:EdithAccessibilityService?=null
  fun swipe(next:Boolean):Boolean { val s=active?:return false; val d=s.resources.displayMetrics; val x=d.widthPixels*.5f; val y1=if(next)d.heightPixels*.8f else d.heightPixels*.25f; val y2=if(next)d.heightPixels*.25f else d.heightPixels*.8f; val p=Path().apply{moveTo(x,y1);lineTo(x,y2)}; return s.dispatchGesture(GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(p,0,350)).build(),null,null) }
  fun media(k:Int){ active?.performGlobalAction(GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN) /* media transport depends on target app */ }
 }
}
