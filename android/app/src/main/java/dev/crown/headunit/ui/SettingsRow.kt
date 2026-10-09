package dev.crown.headunit.ui

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/** Shared settings typography, spacing and action placement in the 720p design. */
class SettingsRow(context:Context,fonts:CrownFonts,name:String,detail:String,boxed:Boolean=true):LinearLayout(context) {
    val title=caption(context,fonts,name,37.8f).apply { isAllCaps=true }
    val subtitle=caption(context,fonts,detail,22f)
    init {
        orientation=HORIZONTAL; gravity=Gravity.CENTER_VERTICAL
        setPadding(22,16,30,24)
        if(boxed) background=CrownControlStyle.row()
        val captions=LinearLayout(context).apply {
            orientation=VERTICAL; gravity=Gravity.CENTER_VERTICAL
            addView(title,LayoutParams(-1,50))
            addView(subtitle,LayoutParams(-1,32).apply { topMargin=8 })
        }
        addView(captions,LayoutParams(0,-1,1f))
        layoutParams=LayoutParams(-1,132).apply { bottomMargin=12 }
        subtitle.visibility=if(detail.isBlank()) View.GONE else View.VISIBLE
        subtitle.addTextChangedListener(object:android.text.TextWatcher {
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int) {}
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int) { subtitle.visibility=if(s.isNullOrBlank()) View.GONE else View.VISIBLE }
            override fun afterTextChanged(s:android.text.Editable?) {}
        })
    }
    fun navigation(action:()->Unit) {
        isClickable=true; isFocusable=true
        addView(TextView(context).apply {
            text="›"; typeface=title.typeface; setTextColor(CrownPalette.cream)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,37.8f)
            gravity=Gravity.CENTER; includeFontPadding=false
        },LayoutParams(48,72))
        setOnClickListener { action() }
    }
    fun toggle(fonts:CrownFonts,width:Int=1148,click:()->Unit):CrownButton {
        val name=title.text.toString()
        val detail=subtitle.text.toString()
        removeAllViews(); background=null; setPadding(0,0,0,0)
        orientation=VERTICAL
        return CrownButton(context,fonts,width-8,124,name,indicator=true,description=name).apply {
            textSizeOverride=37.8f; detailLabel=detail
            this@SettingsRow.addView(this,LayoutParams(-1,132))
            setOnClickListener { click() }
        }
    }
    companion object {
        private fun caption(context:Context,fonts:CrownFonts,value:String,size:Float)=TextView(context).apply {
            text=value; typeface=fonts.light; setTextColor(CrownPalette.cream)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,size)
            includeFontPadding=false; maxLines=1; ellipsize=android.text.TextUtils.TruncateAt.END
            gravity=Gravity.CENTER_VERTICAL
        }
    }
}
