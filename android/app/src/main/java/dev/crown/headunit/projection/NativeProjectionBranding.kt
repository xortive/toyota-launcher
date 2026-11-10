package dev.crown.headunit.projection

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import dev.crown.headunit.R
import java.io.File
import java.io.FileOutputStream

/** Native 213 reads a local PNG; external app storage keeps it outside app-private /data. */
data class NativeProjectionBranding(val label:String,val path:String,val width:Int=180,val height:Int=180) {
    init {
        require(label.isNotBlank() && label.length<=64)
        require(File(path).isAbsolute && width in 1..512 && height in 1..512)
    }
    companion object {
        fun prepare(context:Context):NativeProjectionBranding {
            val directory=File(checkNotNull(context.getExternalFilesDir(null)) { "CarPlay branding storage unavailable" },"carplay")
            check(directory.isDirectory || directory.mkdirs()) { "CarPlay branding directory unavailable" }
            val destination=File(directory,"home.png")
            // Generate from the shipped vector on setup so upgrades cannot retain an obsolete icon.
            val bitmap=Bitmap.createBitmap(180,180,Bitmap.Config.ARGB_8888)
            val temporary=File(directory,"home.pending.png")
            try {
                val icon=checkNotNull(context.getDrawable(R.drawable.projection_home))
                icon.setBounds(0,0,180,180); icon.draw(Canvas(bitmap))
                FileOutputStream(temporary).use { check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it)) }
                check(temporary.length() in 1..262144) { "CarPlay branding PNG invalid" }
                check(temporary.renameTo(destination)) { "CarPlay branding publication failed" }
                check(destination.isFile && destination.canRead()) { "CarPlay branding PNG unavailable" }
                return NativeProjectionBranding("Home",destination.absolutePath)
            } finally { bitmap.recycle(); temporary.delete() }
        }
    }
}
