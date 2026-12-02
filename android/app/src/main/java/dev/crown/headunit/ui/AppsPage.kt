package dev.crown.headunit.ui

import android.content.ComponentName
import android.content.Intent
import android.view.Gravity
import android.view.View
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import dev.crown.headunit.media.AudioSource
import dev.crown.headunit.media.MediaRepository
import dev.crown.headunit.navigation.Page
import java.util.concurrent.Executors

/** Six-column grid of installed apps; the factory radio, audio and Bluetooth apps open their launcher pages. */
class AppsPage(host:PageHost):CrownPage(host,Page.APPS) {
    override fun build() {
        val packageManager=activity.packageManager
        val entries=packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),0)
            .filter { it.activityInfo.packageName!=activity.packageName && it.activityInfo.packageName!="com.syu.carlink" }
            .distinctBy { ComponentName(it.activityInfo.packageName,it.activityInfo.name) }
            .map { val title=it.loadLabel(packageManager).toString(); Triple(it,title,title.lowercase(java.util.Locale.getDefault())) }
            .sortedBy { it.third }
        val scroll=ScrollView(activity).apply {
            isFillViewport=true; clipChildren=true; clipToPadding=true; CrownControlStyle.scroll(this)
            setPadding(0,8,8,8)
        }
        val grid=GridLayout(activity).apply { columnCount=6 }
        entries.forEach { (entry,title) ->
            val tile=LinearLayout(activity).apply {
                orientation=LinearLayout.VERTICAL
                gravity=Gravity.CENTER
                setPadding(12,12,20,20)
                isClickable=true; isFocusable=true; contentDescription="Open $title"
                background=CrownControlStyle.row()
            }
            val icon=ImageView(activity).apply {
                scaleType=ImageView.ScaleType.FIT_CENTER
                importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            tile.addView(icon,LinearLayout.LayoutParams(64,64))
            iconLoader.execute {
                if(!host.showing(this)) return@execute
                val drawable=entry.loadIcon(packageManager)
                icon.post { if(host.showing(this) && !activity.isDestroyed) icon.setImageDrawable(drawable) }
            }
            tile.addView(TextView(activity).apply {
                text=title; typeface=fonts.light; setTextColor(CrownPalette.cream)
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,20f)
                gravity=Gravity.CENTER; maxLines=2; includeFontPadding=false
                ellipsize=android.text.TextUtils.TruncateAt.END
                importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
            },LinearLayout.LayoutParams(-1,64))
            tile.setOnClickListener {
                val info=entry.activityInfo
                when(info.packageName) {
                    "com.syu.radio"->if(MediaRepository.get(activity).select(AudioSource.RADIO)) host.navigate(Page.RADIO)
                    "com.syu.eq"->host.navigate(Page.EQUALIZER)
                    "com.syu.bt"->host.navigate(Page.BT_MUSIC)
                    else->runCatching { activity.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                        .setComponent(ComponentName(info.packageName,info.name))) }
                        .onFailure { toast("Unable to open $title") }
                }
            }
            // Six columns of 168+16 px fill the 1104 px left inside the 1148 px viewport after its scrollbar rail.
            grid.addView(tile,GridLayout.LayoutParams().apply {
                width=168; height=168; setMargins(8,8,8,8)
            })
        }
        scroll.addView(grid)
        surface.place(CrownScrollViewport(activity,scroll),66,106,1148,510)
    }
    private companion object {
        /** Icons decode one at a time off the main thread; the thread lives for the process. */
        val iconLoader by lazy { Executors.newSingleThreadExecutor { task -> Thread(task,"CrownAppIcons").apply { isDaemon=true } } }
    }
}
