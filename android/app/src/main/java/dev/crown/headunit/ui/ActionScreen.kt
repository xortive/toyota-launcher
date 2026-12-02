package dev.crown.headunit.ui

import android.content.Context
import android.graphics.Paint
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.*
import dev.crown.headunit.navigation.Page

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
    /** Greedy word wrap at the label font; text past the last allowed line joins it and ellipsizes. */
    private fun wrap(text:String,size:Float,max:Int):List<String> {
        val paint=android.text.TextPaint().apply { typeface=fonts.light; textSize=size }
        val lines=mutableListOf<String>()
        for(paragraph in text.split('\n')) {
            var line=""
            for(word in paragraph.split(' ').filter { it.isNotEmpty() }) {
                val next=if(line.isEmpty()) word else "$line $word"
                if(line.isEmpty() || paint.measureText(next)<=DETAIL_WIDTH) line=next else { lines.add(line); line=word }
            }
            lines.add(line)
        }
        return if(lines.size<=max) lines else lines.take(max-1)+lines.drop(max-1).joinToString(" ")
    }
    /** Stacks [count] single-line labels from [top]; the returned setter rewraps new text into them. */
    private fun detail(count:Int,top:Int,lineHeight:Int,size:Float,align:Paint.Align):(String)->Unit {
        val labels=List(count) { i ->
            CrownLabel(context,fonts,DETAIL_WIDTH,lineHeight,"",size,align=align).apply { ellipsize=true }
                .also { surface.place(it,66,top+i*lineHeight,DETAIL_WIDTH,lineHeight) }
        }
        fun show(text:String) {
            val lines=wrap(text,size,count)
            labels.forEachIndexed { i,label -> label.value=lines.getOrElse(i) { "" } }
        }
        return ::show
    }
    fun build() {
        if(spec.options.isNotEmpty() && !spec.confirm) {
            // Up to 3 lines of 34 px, centred on y=140 when single; extra lines move the option list down.
            val count=wrap(spec.detail,24f,3).size
            val shift=maxOf(0,count*34-48)
            val message=detail(count,116+maxOf(0,48-count*34)/2,34,24f,Paint.Align.LEFT)
            message(spec.detail)
            val rows=LinearLayout(context).apply { orientation=LinearLayout.VERTICAL }
            spec.options.forEachIndexed { i,name ->
                val b=CrownButton(context,fonts,1132,92,name).apply { textSizeOverride=37.8f; selectedState=i==spec.selected }
                rows.addView(b,LinearLayout.LayoutParams(-1,100).apply { bottomMargin=16 })
                b.setOnClickListener { message(submit(i,"") ?: spec.detail) }
            }
            val scroll=ScrollView(context).apply { clipChildren=true;clipToPadding=true;CrownControlStyle.scroll(this);addView(rows) }
            surface.place(CrownScrollViewport(context,scroll),66,178+shift,1148,506-shift)
            return
        }
        // Up to 6 lines of 38 px, centred on y=168 when single; text taller than 72 px moves the controls down.
        val count=wrap(spec.detail,28f,6).size
        val shift=maxOf(0,count*38-72)
        detail(count,132+maxOf(0,72-count*38)/2,38,28f,Paint.Align.CENTER)(spec.detail)
        val validation=CrownLabel(context,fonts,1148,52,"",26f,align=Paint.Align.CENTER)
        if(spec.confirm) {
            surface.place(validation,66,240+shift,1148,52)
            button(spec.options.firstOrNull() ?: "Confirm",330,332+shift,300) { validation.value=submit(0,"") ?: "" }
            button("Cancel",662,332+shift,300,back)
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
            surface.place(input,166,228+shift,948,88);surface.place(validation,66,334+shift,1148,52)
            button("Set",330,416+shift,300) { validation.value=submit(0,input.text.toString()) ?: "" }
            button("Cancel",662,416+shift,300,back)
        }
    }
}

private const val DETAIL_WIDTH=1148

/** The INTERACTION page: one action screen; [submit] returns an error to show, or null when handled. */
class ActionPage(host:PageHost,private val screen:ActionScreen,private val submit:(Int,String)->String?):CrownPage(host,Page.INTERACTION) {
    private var view:ActionScreenView?=null
    override val title get()=screen.title
    override fun build() { view=ActionScreenView(activity,surface,fonts,screen,submit,host::back).also { it.build() } }
    /** The screen with the text typed so far, saved so Back and recreation keep it. */
    fun draft()=view?.draft() ?: screen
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
