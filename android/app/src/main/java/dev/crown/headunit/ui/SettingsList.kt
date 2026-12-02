package dev.crown.headunit.ui

import android.content.Context
import android.widget.LinearLayout
import android.widget.ScrollView

/**
 * A scrolling column of [SettingsRow]s placed at x, y, width × height on the surface.
 * Rows that follow live values add their refresh function to [updates]; the page runs that list
 * whenever its data changes.
 */
class SettingsList(private val context:Context,private val fonts:CrownFonts,surface:CrownSurface,
    x:Int,y:Int,private val width:Int,height:Int,private val updates:MutableList<()->Unit>) {
    val rows=LinearLayout(context).apply { orientation=LinearLayout.VERTICAL }
    init {
        val scroll=ScrollView(context).apply { clipChildren=true; clipToPadding=true; addView(rows); CrownControlStyle.scroll(this) }
        surface.place(CrownScrollViewport(context,scroll),x,y,width,height)
    }
    private fun add(row:SettingsRow)=row.also { rows.addView(it) }
    /** A heading or read-only value without a frame. */
    fun info(name:String,detail:String=""):SettingsRow=add(SettingsRow(context,fonts,name,detail,boxed=false))
    /** A framed row with a "›" marker that runs [click]; [hold] adds a long-press action. */
    fun navigation(name:String,detail:String="",hold:(()->Unit)?=null,click:()->Unit):SettingsRow=
        add(SettingsRow(context,fonts,name,detail)).also { row ->
            row.navigation(click)
            hold?.let { row.setOnLongClickListener { it(); true } }
        }
    /**
     * A full-width indicator button. It is lit while [selected] returns true and hidden while
     * [available] is false, which by default means [selected] has no reported value.
     */
    fun toggle(name:String,detail:String="",selected:()->Boolean?,available:()->Boolean={ selected()!=null },click:()->Unit):CrownButton {
        val row=add(SettingsRow(context,fonts,name,detail))
        lateinit var button:CrownButton
        fun refresh() { row.showAction(available()); button.selectedState=selected()==true }
        button=row.toggle(fonts,width) { click(); refresh() }
        updates.add(::refresh); refresh()
        return button
    }
    /** A [toggle] for a reported 0/1 value: lit when non-zero; a tap writes the opposite value. */
    fun flag(name:String,detail:String="",value:()->Int?,available:()->Boolean={ value()!=null },write:(Int)->Unit)=
        toggle(name,detail,{ value()?.let { it!=0 } },available) { value()?.let { write(if(it==0)1 else 0) } }
    /** A row of 180 px option buttons; the option at [selected] is lit and a tap calls [choose] with its index. */
    fun choice(name:String,detail:String,options:List<String>,selected:()->Int,choose:(Int)->Unit):SettingsRow {
        val row=add(SettingsRow(context,fonts,name,detail))
        val buttons=options.map { option ->
            CrownButton(context,fonts,180,64,option).apply { textSizeOverride=37.8f }
                .also { row.addView(it,LinearLayout.LayoutParams(188,72).apply { leftMargin=12 }) }
        }
        fun refresh() { val index=selected(); buttons.forEachIndexed { i,button -> button.selectedState=i==index } }
        buttons.forEachIndexed { i,button -> button.setOnClickListener { choose(i); refresh() } }
        updates.add(::refresh); refresh()
        return row
    }
    /** − and + buttons around a level bar; steps stay within [minimum] and [upperBound]. */
    fun adjustment(name:String,detail:String,minimum:Int,maximum:Int,value:()->Int?,label:(Int)->String={it.toString()},step:Int=1,
        writable:()->Boolean={true},upperBound:()->Int={maximum},save:(Int)->Unit):SettingsRow {
        val row=add(SettingsRow(context,fonts,name,detail))
        val minus=CrownButton(context,fonts,76,64,"−",description="Decrease $name").apply { textSizeOverride=37.8f }
        val bar=SettingsLevelBar(context,fonts,minimum,maximum,label)
        val plus=CrownButton(context,fonts,76,64,"+",description="Increase $name").apply { textSizeOverride=37.8f }
        row.addView(minus,LinearLayout.LayoutParams(84,72)); row.addView(bar,LinearLayout.LayoutParams(300,72).apply { leftMargin=16; rightMargin=16 }); row.addView(plus,LinearLayout.LayoutParams(84,72))
        minus.setOnClickListener { if(writable())value()?.takeIf { it>minimum }?.let { save((it-step).coerceAtLeast(minimum)) } }
        plus.setOnClickListener { if(writable())value()?.takeIf { it<upperBound() }?.let { save((it+step).coerceAtMost(upperBound())) } }
        updates.add {
            val limit=upperBound();bar.upperBound(limit)
            val current=value()?.takeIf { it in minimum..limit }
            row.showAction(current!=null); bar.value=current
            minus.actionAvailable=writable() && current!=null && current>minimum; plus.actionAvailable=writable() && current!=null && current<limit
        }
        return row
    }
    /** A value with a "Change" button that runs [change] while [available] is true. */
    fun setting(name:String,value:()->String,available:()->Boolean,change:()->Unit):SettingsRow {
        val row=add(SettingsRow(context,fonts,name,""))
        val button=CrownButton(context,fonts,176,64,"Change").apply { textSizeOverride=37.8f }
        row.addView(button,LinearLayout.LayoutParams(184,72)); button.setOnClickListener { change() }
        updates.add { row.subtitle.text=value(); button.actionAvailable=available(); row.showAction(available()) }
        return row
    }
}
