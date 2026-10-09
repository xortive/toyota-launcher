package dev.crown.headunit.media

import android.content.Context
import android.os.Bundle

/** Uses the installed FYT JNI wrapper and system FM service; no vendor binaries are bundled. */
class StockRadioEngine(context:Context) {
    private var receiver:Any?=null
    private var command:java.lang.reflect.Method?=null
    init {
        runCatching {
            val stock=context.createPackageContext("com.syu.radio",Context.CONTEXT_INCLUDE_CODE or Context.CONTEXT_IGNORE_SECURITY)
            val type=stock.classLoader.loadClass("com.android.fmradio.FmNative")
            receiver=type.getMethod("getInstance").invoke(null)
            command=type.getMethod("test_fmsyu_jni",Int::class.javaPrimitiveType,Any::class.java,Any::class.java)
        }
    }
    private fun invoke(name:String,vararg args:Any):Any?=runCatching {
        val target=receiver ?: return null
        val types=args.map { if(it is Float) Float::class.javaPrimitiveType!! else it.javaClass }.toTypedArray()
        target.javaClass.getDeclaredMethod(name,*types).apply { isAccessible=true }.invoke(target,*args)
    }.getOrNull()
    fun open()=invoke("openDev")==true
    fun tune(frequency:Int)=invoke("test_tune",if(frequency>5000)frequency/100f else frequency.toFloat())==true
    fun stop() { invoke("test_stopScan") }
    fun query(type:Int,input:Bundle?=Bundle()):Bundle? {
        val target=receiver ?: return null
        val output=Bundle()
        return runCatching {
            val result=command?.invoke(target,type,input,output) as? Int
            if(result!=null && result>=0) output else null
        }.getOrNull()
    }
}
