package dev.crown.headunit.ui

import android.content.Context
import android.graphics.Paint
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.*

/** Serializable full-page task, with no dialog window or callback tied to an old page. */
data class ActionScreen(
    val action:String,val title:String,val detail:String="",val options:List<String> = emptyList(),
    val selected:Int=-1,val value:String="",val numeric:Boolean=false,val args:List<String> = emptyList(),
    val confirm:Boolean=false
) {
    fun bundle()=Bundle().apply {
        putString("action",action);putString("title",title);putString("detail",detail)
        putStringArrayList("options",ArrayList(options));putInt("selected",selected)
        putString("value",value);putBoolean("numeric",numeric);putStringArrayList("args",ArrayList(args));putBoolean("confirm",confirm)
    }
    companion object {
        fun restore(b:Bundle)=ActionScreen(b.getString("action", ""),b.getString("title", ""),b.getString("detail", ""),b.getStringArrayList("options").orEmpty(),b.getInt("selected",-1),b.getString("value", ""),b.getBoolean("numeric"),b.getStringArrayList("args").orEmpty(),b.getBoolean("confirm"))
    }
}

class ActionScreenView(private val context:Context,private val surface:CrownSurface,private val fonts:CrownFonts,
                     private val spec:ActionScreen,private val submit:(Int,String)->String?,private val back:()->Unit) {
    private var inputView:EditText?=null
    fun draft()=spec.copy(value=inputView?.text?.toString() ?: spec.value)
    private fun button(name:String,x:Int,y:Int,w:Int,click:()->Unit) {
        val b=CrownButton(context,fonts,w,80,name).apply { textSizeOverride=37.8f }
        surface.place(b,x,y,w+8,88);b.setOnClickListener { click() }
    }
    fun build() {
        if(spec.options.isNotEmpty() && !spec.confirm) {
            val message=CrownLabel(context,fonts,1148,48,spec.detail,24f).apply { ellipsize=true }
            surface.place(message,66,116,1148,48)
            val rows=LinearLayout(context).apply { orientation=LinearLayout.VERTICAL }
            spec.options.forEachIndexed { i,name ->
                val b=CrownButton(context,fonts,1132,92,name).apply { textSizeOverride=37.8f; selectedState=i==spec.selected }
                rows.addView(b,LinearLayout.LayoutParams(-1,100).apply { bottomMargin=16 })
                b.setOnClickListener { message.value=submit(i,"") ?: spec.detail }
            }
            val scroll=ScrollView(context).apply { clipChildren=true;clipToPadding=true;CrownControlStyle.scroll(this);addView(rows) }
            surface.place(CrownScrollViewport(context,scroll),66,178,1148,506)
            return
        }
        val detail=CrownLabel(context,fonts,1148,72,spec.detail,28f,align=Paint.Align.CENTER).apply { ellipsize=true }
        surface.place(detail,66,132,1148,72)
        val validation=CrownLabel(context,fonts,1148,52,"",26f,align=Paint.Align.CENTER)
        if(spec.confirm) {
            surface.place(validation,66,240,1148,52)
            button(spec.options.firstOrNull() ?: "Confirm",330,332,300) { validation.value=submit(0,"") ?: "" }
            button("Cancel",662,332,300,back)
        } else {
            val input=EditText(context).apply {
                typeface=fonts.light;setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,42f)
                setTextColor(CrownPalette.cream);setSingleLine();includeFontPadding=false;gravity=Gravity.CENTER
                inputType=if(spec.numeric) android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL else android.text.InputType.TYPE_CLASS_TEXT
                imeOptions=android.view.inputmethod.EditorInfo.IME_ACTION_DONE
                background=CrownControlStyle.field();setPadding(20,0,20,0);setText(spec.value);selectAll();contentDescription=spec.title
            }
            input.setOnEditorActionListener { _,action,_ ->
                if(action==android.view.inputmethod.EditorInfo.IME_ACTION_DONE) { validation.value=submit(0,input.text.toString()) ?: ""; true } else false
            }
            inputView=input
            surface.place(input,166,228,948,88);surface.place(validation,66,334,1148,52)
            button("Set",330,416,300) { validation.value=submit(0,input.text.toString()) ?: "" }
            button("Cancel",662,416,300,back)
        }
    }
}

/** Nested full-page tasks also trim repeated actions instead of forming Back loops. */
class ActionPath:ArrayList<ActionScreen>() {
    fun open(screen:ActionScreen) {
        val existing=indexOfFirst { it.action==screen.action && it.args==screen.args }
        if(existing>=0) while(lastIndex>=existing) removeAt(lastIndex)
        add(screen)
    }
    fun previous():Boolean { if(isNotEmpty()) removeAt(lastIndex); return isNotEmpty() }
}
