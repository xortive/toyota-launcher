package dev.crown.headunit.projection

import android.content.Context
import android.os.Build
import android.provider.Settings

/** Read once per session. Do not include the app-scoped Android ID in diagnostics. */
object AndroidAutoIdentity {
    fun read(context:Context):AutoReceiverIdentity {
        val pm=context.packageManager
        val version=runCatching { pm.getPackageInfo(context.packageName,0).versionName }.getOrNull()
        val label=runCatching { pm.getApplicationLabel(context.applicationInfo).toString() }.getOrNull()
        val id=runCatching { Settings.Secure.getString(context.contentResolver,Settings.Secure.ANDROID_ID) }.getOrNull()
        return AutoReceiverIdentity(AutoReceiverIdentity.reported(Build.MANUFACTURER),
            AutoReceiverIdentity.reported(Build.MODEL),AutoReceiverIdentity.reported(Build.DISPLAY),
            AutoReceiverIdentity.reported(version),AutoReceiverIdentity.reported(label),AutoReceiverIdentity.reported(id))
    }
    fun carInfo(runtime:OemAutoRuntime,identity:AutoReceiverIdentity,driverSide:Int):Any =
        runtime.new("com.google.android.projection.protocol.GalReceiver\$CarInfo",*identity.arguments(driverSide))
}
