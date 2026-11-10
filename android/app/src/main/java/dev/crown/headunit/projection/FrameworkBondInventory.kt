package dev.crown.headunit.projection

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.IInterface
import dev.crown.headunit.media.BtDevice
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReadWriteLock

/** Read-only adapter inventory; caller runs it off the projection owner. No discovery, pairing or power changes. */
object FrameworkBondInventory {
    @SuppressLint("MissingPermission")
    fun read(context:Context):AutoBondRoster {
        val permission=if(Build.VERSION.SDK_INT>=31)Manifest.permission.BLUETOOTH_CONNECT else Manifest.permission.BLUETOOTH
        if(context.checkSelfPermission(permission)!=PackageManager.PERMISSION_GRANTED)return AutoBondRoster()
        return runCatching {
            val adapter=context.getSystemService(BluetoothManager::class.java)?.adapter ?: return AutoBondRoster()
            if(adapter.state!=BluetoothAdapter.STATE_ON)return AutoBondRoster()
            val local=if(context.checkSelfPermission("android.permission.LOCAL_MAC_ADDRESS")==PackageManager.PERMISSION_GRANTED)
                AutoDeviceAddress.identity(adapter.address) else null
            val trusted=Build.VERSION.SDK_INT in 29..30 && context.packageManager.checkSignatures(context.packageName,"android")==PackageManager.SIGNATURE_MATCH
            val strict=if(trusted)strictDevices(adapter) else null
            // On legacy Android a missing service can produce an empty public result.
            // Only the successful strict Binder read can establish an empty roster.
            val devices=strict ?: adapter.bondedDevices?.takeIf {it.isNotEmpty()}?.toList() ?: return AutoBondRoster()
            if(adapter.state!=BluetoothAdapter.STATE_ON)return AutoBondRoster()
            val records=devices.map {BtDevice(it.address,it.name.orEmpty(),true)}
            if(records.any {AutoDeviceAddress.normalize(it.address)==null})return AutoBondRoster()
            AutoBondRoster(true,local,records)
        }.getOrDefault(AutoBondRoster())
    }
    // Android 10/11 ApplicationInfo exempts platform-signed apps from hidden-API enforcement.
    // The caller gates this captured read-only layout on that signature and those two SDKs.
    @SuppressLint("SoonBlockedPrivateApi","PrivateApi")
    private fun strictDevices(adapter:BluetoothAdapter):List<BluetoothDevice>? = runCatching {
        // Captured legacy public API calls this exact zero-argument service method.
        // Unsupported layouts/signatures fall back to nonempty public snapshots.
        val lock=adapter.javaClass.getDeclaredField("mServiceLock").apply {isAccessible=true}.get(adapter) as ReadWriteLock
        val read=lock.readLock()
        if(!read.tryLock(50,TimeUnit.MILLISECONDS))return null
        try {
            val service=adapter.javaClass.getDeclaredField("mService").apply {isAccessible=true}.get(adapter) as? IInterface ?: return null
            val binder=service.asBinder()
            if(!binder.isBinderAlive || binder.interfaceDescriptor!="android.bluetooth.IBluetooth")return null
            val method=service.javaClass.methods.singleOrNull {it.name=="getBondedDevices" && it.parameterCount==0 && it.returnType==Array<BluetoothDevice>::class.java} ?: return null
            method.isAccessible=true
            val result=method.invoke(service) as? Array<*> ?: return null
            if(!binder.isBinderAlive || result.any {it !is BluetoothDevice})return null
            result.map {it as BluetoothDevice}
        } finally {read.unlock()}
    }.getOrNull()
}
