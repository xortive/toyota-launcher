package dev.crown.headunit.media

import android.content.Context
import android.os.Bundle

/** Uses the installed FYT JNI wrapper and system FM service; no vendor binaries are bundled. */
interface RadioEngine {
    val supported:Boolean
    val failureClass:String?
    fun open():Boolean
    fun tune(frequency:Int):Boolean
    fun stop()
    fun listen(generation:()->Int,callback:(Int,NativeRadioRdsEvent)->Unit):AutoCloseable?=null
    fun queryReply(type:Int,input:Bundle?=Bundle()):StockRadioEngine.Reply?
    fun query(type:Int,input:Bundle?=Bundle()):Bundle?=queryReply(type,input)?.takeIf { it.status>=0 }?.data
}
class StockRadioEngine(context:Context):RadioEngine {
    private var receiver:Any?=null
    private var command:java.lang.reflect.Method?=null
    private var rds:StockRadioRdsBridge?=null
    override val supported get()=receiver!=null && command!=null
    override var failureClass:String?=null; private set
    init {
        runCatching {
            val stock=context.createPackageContext("com.syu.radio",Context.CONTEXT_INCLUDE_CODE or Context.CONTEXT_IGNORE_SECURITY)
            rds=runCatching { StockRadioRdsBridge.prepare(stock.classLoader) }.getOrNull()
            val type=stock.classLoader.loadClass("com.android.fmradio.FmNative")
            receiver=type.getMethod("getInstance").invoke(null)
            command=type.getMethod("test_fmsyu_jni",Int::class.javaPrimitiveType,Any::class.java,Any::class.java)
        }.onFailure { failureClass=root(it).javaClass.simpleName }
    }
    private fun root(value:Throwable):Throwable=if(value is java.lang.reflect.InvocationTargetException)value.targetException else value
    private fun invoke(name:String,vararg args:Any):Any?=runCatching {
        failureClass=null
        val target=receiver ?: return null
        val types=args.map { if(it is Float) Float::class.javaPrimitiveType!! else it.javaClass }.toTypedArray()
        target.javaClass.getDeclaredMethod(name,*types).apply { isAccessible=true }.invoke(target,*args)
    }.onFailure { failureClass=root(it).javaClass.simpleName }.getOrNull()
    override fun open()=invoke("openDev")==true
    override fun tune(frequency:Int)=invoke("test_tune",if(frequency>5000)frequency/100f else frequency.toFloat())==true
    override fun stop() { invoke("test_stopScan") }
    override fun listen(generation:()->Int,callback:(Int,NativeRadioRdsEvent)->Unit)=rds?.listen(generation,callback)
    data class Reply(val status:Int,val data:Bundle)
    override fun queryReply(type:Int,input:Bundle?):Reply? {
        val target=receiver ?: return null
        failureClass=null
        val output=Bundle()
        return runCatching {
            val result=command?.invoke(target,type,input,output) as? Int
            result?.let { Reply(it,output) }
        }.onFailure { failureClass=root(it).javaClass.simpleName }.getOrNull()
    }
}
