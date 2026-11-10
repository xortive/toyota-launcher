package dev.crown.headunit.projection

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import dalvik.system.DexClassLoader
import dalvik.system.InMemoryDexClassLoader
import java.io.File
import java.lang.reflect.Proxy
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.zip.ZipFile

/** Uses the user's installed CarLink receiver; proprietary binaries and keys are never redistributed. */
class OemAutoRuntime(context:Context,apkOverride:String?=null) {
    private val apk=apkOverride ?: context.packageManager.getApplicationInfo("com.syu.carlink",PackageManager.MATCH_DISABLED_COMPONENTS).sourceDir
    private val loaded=synchronized(cache) {
        cache.getOrPut("$apk:${File(apk).length()}:${File(apk).lastModified()}") { load(context,apk) }
    }
    private val loader get()=loaded.first
    val credentials get()=loaded.second
    companion object {
        // JNI libraries can belong to only one class loader per process. Reuse it across reconnects/services/probes.
        private val cache=mutableMapOf<String,Pair<ClassLoader,List<String>>>()
        private val receiverLease=AutoReceiverLease()
        private fun load(context:Context,apk:String):Pair<ClassLoader,List<String>> {
            val directory=File(context.codeCacheDir,"android-auto/${File(apk).length()}-${File(apk).lastModified()}").apply { mkdirs() }
            val credentials=ZipFile(apk).use { zip ->
                val abi=Build.SUPPORTED_ABIS.firstOrNull { zip.getEntry("lib/$it/libgalreceiver_jni.so")!=null }
                    ?: error("Installed CarLink has no compatible Android Auto receiver")
                zip.entries().asSequence().filter { it.name.startsWith("lib/$abi/") && it.name.endsWith(".so") }.forEach { entry ->
                    val file=File(directory,entry.name.substringAfterLast('/'))
                    if(!file.exists() || file.length()!=entry.size) {
                        val pending=File(directory,file.name+".pending")
                        zip.getInputStream(entry).use { input -> pending.outputStream().use(input::copyTo) }
                        check(pending.setReadOnly() && pending.renameTo(file)) { "Cannot prepare receiver library" }
                    }
                }
                val wanted=listOf("69550db8421dcd8c71d100fa4deabf8cc9effc0633f2b51e0101e8593a4a0cb5",
                    "284601fe822ed15bc0f58f7e27133a804a5d55dca092d31b17ea68889f113908",
                    "3cb56e58835a7285b98e8ece82bb8f5e19c58ce45de294cec2788e9005b86214")
                val found=mutableMapOf<String,String>()
                zip.entries().asSequence().filter { it.name.matches(Regex("classes[0-9]*\\.dex")) }.forEach { entry ->
                    val strings=zip.getInputStream(entry).use { DexStrings.read(it.readBytes()) }
                    strings.filter { it.startsWith("-----BEGIN ") }.forEach { value ->
                        val hash=MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).joinToString("") { "%02x".format(it) }
                        if(hash in wanted) found[hash]=value
                    }
                }
                wanted.map { found[it] ?: error("Unsupported CarLink Android Auto credentials/version") }
            }
            val factory=DexClassLoader(apk,directory.absolutePath,directory.absolutePath,context.classLoader)
            val loader=InMemoryDexClassLoader(ByteBuffer.wrap(context.assets.open("classes.dex").use { it.readBytes() }),factory)
            Class.forName("com.google.android.projection.protocol.GalReceiver",true,loader)
            return loader to credentials
        }
    }
    fun type(name:String)=Class.forName(name,true,loader)
    fun acquireReceiver():Any=receiverLease.acquire() ?: error("Previous Android Auto receiver has not retired")
    fun releaseReceiver(lease:Any,clean:Boolean)=receiverLease.release(lease,clean)
    fun new(name:String,vararg args:Any?):Any {
        val c=type(name)
        val constructor=c.constructors.singleOrNull { compatible(it.parameterTypes,args) } ?: error("Unsupported receiver constructor: $name")
        // Captured nested adapters can have public constructors on non-public classes.
        constructor.isAccessible=true
        return constructor.newInstance(*args)
    }
    fun call(target:Any,name:String,vararg args:Any?):Any? {
        val c=if(target is Class<*>) target else target.javaClass
        val method=c.methods.filterNot { it.isBridge }.singleOrNull { it.name==name && compatible(it.parameterTypes,args) } ?: error("Unsupported receiver method: ${c.name}.$name")
        return method.invoke(if(target is Class<*>)null else target,*args)
    }
    fun field(target:Any,name:String):Any=target.javaClass.getField(name).get(target) ?: error("Missing receiver field $name")
    /** Captured GAL layout only. Failure remains unknown, never an idle transport. */
    fun ioSnapshot(receiver:Any):AutoIoSnapshot = runCatching {
        val io=type("com.google.android.projection.protocol.GalReceiver").getDeclaredField("mGalio")
            .apply {isAccessible=true}.get(receiver) ?: return AutoIoSnapshot()
        fun read(name:String)=io.javaClass.getDeclaredField(name).apply {isAccessible=true}.get(io)
        val reader=read("mReaderThread")
        val writer=read("mWriterThread")
        if(reader!=null && reader !is Thread || writer!=null && writer !is Thread)return AutoIoSnapshot()
        val remaining=(read("mStopProgress") as java.util.concurrent.CountDownLatch).count
        val notified=(read("mThreadsTerminatedCalled") as java.util.concurrent.atomic.AtomicBoolean).get()
        AutoIoSnapshot(true,(reader as? Thread)?.state,(writer as? Thread)?.state,remaining,notified)
    }.getOrDefault(AutoIoSnapshot())
    /** Explicit bootstrap fields on the captured GalIntegration; no mutation of installed APK bytes. */
    fun setField(target:Any,name:String,value:Any) {
        target.javaClass.getDeclaredField(name).apply { isAccessible=true }.set(target,value)
    }
    fun constant(name:String,field:String):Any=type(name).getField(field).get(null)
    fun enum(name:String,value:String):Any=type(name).enumConstants.single { (it as Enum<*>).name==value }
    fun proxy(name:String,callback:(String,Array<out Any?>)->Any?):Any=Proxy.newProxyInstance(loader,arrayOf(type(name))) { proxy,method,args ->
        when(method.name) {
            "toString" -> "Toyota ${name.substringAfterLast('.')}"
            "hashCode" -> System.identityHashCode(proxy)
            "equals" -> proxy===args?.firstOrNull()
            else -> callback(method.name,args ?: emptyArray())
        }
    }
    private fun compatible(types:Array<Class<*>>,args:Array<out Any?>)=types.size==args.size && types.zip(args).all { (t,a) ->
        if(a==null) !t.isPrimitive else (if(t.isPrimitive) when(t) { java.lang.Integer.TYPE -> Integer::class.java; java.lang.Boolean.TYPE -> java.lang.Boolean::class.java; java.lang.Long.TYPE -> java.lang.Long::class.java; else -> t } else t).isInstance(a)
    }
}
