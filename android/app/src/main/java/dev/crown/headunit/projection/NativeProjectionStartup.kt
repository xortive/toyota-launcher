package dev.crown.headunit.projection

/** Matches the installed CarLink frontend's restart of its oneshot native receiver. */
object NativeProjectionStartup {
    fun request():NativeReceiverStartupResult {
        return try {
            val properties=Class.forName("android.os.SystemProperties")
            val get=properties.getMethod("get",String::class.java,String::class.java)
            val set=properties.getMethod("set",String::class.java,String::class.java)
            FactoryReceiverStartup({ key,default -> get.invoke(null,key,default) as String },
                { key,value -> set.invoke(null,key,value); Unit },Thread::sleep).request()
        } catch(e:Exception) { NativeReceiverStartupResult.Unavailable("Native receiver startup API unavailable (${receiverRootCause(e).javaClass.simpleName}); verify headunit provisioning") }
    }
}
