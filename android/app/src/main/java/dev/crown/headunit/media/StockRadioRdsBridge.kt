package dev.crown.headunit.media

import android.os.Handler
import android.os.Looper
import android.os.Message
import java.util.WeakHashMap

data class NativeRadioRdsEvent(val id:Int,val data:Int) {
    val supported get()=id in listOf(0,1,2,6,7,8,9,10,11)
    fun switchedFrequency(state:RadioState):Int? {
        val low=state.minimum ?: return null;val high=state.maximum ?: return null
        return data.takeIf { id==9 && state.fm==true && state.values[15]==1 && it in low..high }
    }
}

/** Routes the retained FmService.Rdscallback before its stock application/persistence side effects.
 * The handler belongs to the loaded radio APK in this process, not MainServer or the OEM process.
 * Keep the passive interceptor after retirement: late native events must not run uninitialized OEM UI.
 */
class StockRadioRdsBridge private constructor(loader:ClassLoader) {
    private class Owner(val generation:()->Int,val callback:(Int,NativeRadioRdsEvent)->Unit)
    private data class Pending(val owner:Owner,val generation:Int,val event:NativeRadioRdsEvent)
    private var owner:Owner?=null
    private val lock=Any()
    private val pending=mutableMapOf<Int,Pending>()
    private val main=Handler(Looper.getMainLooper())
    private val runnable=loader.loadClass("com.android.fmradio.Runnable_RdsHandle")
    private val id=runnable.getDeclaredField("mID").apply { isAccessible=true }
    private val data=runnable.getDeclaredField("mD0").apply { isAccessible=true }
    init {
        // Resolve the exact captured callback signature without constructing/starting FmService.
        loader.loadClass("com.android.fmradio.FmService").getDeclaredMethod("Rdscallback",
            Int::class.javaPrimitiveType,Int::class.javaPrimitiveType,Int::class.javaPrimitiveType,Int::class.javaPrimitiveType)
        val field=loader.loadClass("com.lsec.core.util.UiNotifyEvent").getField("HANDLER_UI")
        val original=field.get(null) as Handler
        field.set(null,object:Handler(Looper.getMainLooper()) {
            override fun sendMessageAtTime(message:Message,uptimeMillis:Long):Boolean {
                val task=message.callback
                if(task==null || !runnable.isInstance(task))return original.sendMessageAtTime(message,uptimeMillis)
                val event=runCatching { NativeRadioRdsEvent(id.getInt(task),data.getInt(task)) }.getOrNull()
                message.recycle()
                if(event!=null && event.supported)enqueue(event,uptimeMillis)
                return true
            }
        })
    }
    private fun enqueue(event:NativeRadioRdsEvent,time:Long) {
        synchronized(lock) {
            val target=owner ?: return
            val generation=target.generation().takeIf { it>=0 } ?: return
            val alreadyQueued=event.id in pending
            pending[event.id]=Pending(target,generation,event)
            if(!alreadyQueued)main.postAtTime({
                synchronized(lock) {
                    val next=pending.remove(event.id) ?: return@postAtTime
                    if(owner===next.owner && next.owner.generation()==next.generation)
                        next.owner.callback(next.generation,next.event)
                }
            },time)
        }
    }
    fun listen(generation:()->Int,callback:(Int,NativeRadioRdsEvent)->Unit):AutoCloseable {
        val target=Owner(generation,callback)
        synchronized(lock) { check(owner==null) { "Radio callback owner already attached" };owner=target }
        return AutoCloseable { synchronized(lock) { if(owner===target) { owner=null;pending.clear() } } }
    }
    companion object {
        private val bridges=WeakHashMap<ClassLoader,StockRadioRdsBridge>()
        @Synchronized fun prepare(loader:ClassLoader)=bridges.getOrPut(loader) { StockRadioRdsBridge(loader) }
    }
}
