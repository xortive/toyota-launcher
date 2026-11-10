package dev.crown.headunit.projection

sealed interface NativeReceiverStartupResult {
    data object Requested:NativeReceiverStartupResult
    data class Disabled(val message:String):NativeReceiverStartupResult
    data class Unavailable(val message:String):NativeReceiverStartupResult
}

/** Factory f.c.run: missing service -> property 0, 20 ms, property 1 -> lookup in 800 ms. */
class FactoryReceiverStartup(private val get:(String,String)->String,
    private val set:(String,String)->Unit,private val pause:(Long)->Unit) {
    fun request():NativeReceiverStartupResult = try {
        when {
            get("sys.fyt.carplay","0")!="1" -> NativeReceiverStartupResult.Disabled("Factory CarPlay is disabled (sys.fyt.carplay)")
            get("sys.lsec.cp.mode","normal")!="normal" -> NativeReceiverStartupResult.Disabled("Factory receiver is in another projection mode (sys.lsec.cp.mode)")
            else -> {
                set("sys.fyt.carplay","0")
                try { pause(20) } catch(_:InterruptedException) { /* Factory still fires the enable edge. */ }
                finally { set("sys.fyt.carplay","1") }
                NativeReceiverStartupResult.Requested
            }
        }
    } catch(failure:Exception) {
        val cause=receiverRootCause(failure)
        NativeReceiverStartupResult.Unavailable("Native receiver startup property access failed (${cause.javaClass.simpleName}); verify headunit provisioning")
    }
}

sealed interface NativeReceiverLookup<out T> {
    data class Ready<T>(val receiver:T):NativeReceiverLookup<T>
    data class Recheck(val delayMs:Long=800):NativeReceiverLookup<Nothing>
    data class Failed(val message:String):NativeReceiverLookup<Nothing>
    data object Canceled:NativeReceiverLookup<Nothing>
}

/** One native-lane operation. The owner schedules/cancels rechecks with its attempt's deadlines. */
class NativeReceiverSupervision<T>(private val lookup:()->T?,private val startup:()->NativeReceiverStartupResult,
    private val active:()->Boolean={ true }) {
    fun check():NativeReceiverLookup<T> {
        val receiver=try { lookup() } catch(failure:Exception) {
            return NativeReceiverLookup.Failed("CarPlay Binder lookup failed (${receiverRootCause(failure).javaClass.simpleName}); verify native receiver access")
        }
        if(receiver!=null)return NativeReceiverLookup.Ready(receiver)
        if(!active())return NativeReceiverLookup.Canceled
        return when(val result=startup()) {
            NativeReceiverStartupResult.Requested -> NativeReceiverLookup.Recheck()
            is NativeReceiverStartupResult.Disabled -> NativeReceiverLookup.Failed(result.message)
            is NativeReceiverStartupResult.Unavailable -> NativeReceiverLookup.Failed(result.message)
        }
    }
}

internal fun receiverRootCause(failure:Throwable):Throwable {
    var cause=failure
    while(cause is java.lang.reflect.InvocationTargetException && cause.cause!=null)cause=cause.cause!!
    return cause
}
