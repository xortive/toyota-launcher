package dev.crown.headunit.projection

import android.content.Context
import dalvik.system.InMemoryDexClassLoader
import java.nio.ByteBuffer
import java.util.function.IntConsumer

/** Hidden Android callback superclass is linked against the device, using a compile-only stub. */
object TetheringBridge {
    fun callback(context:Context,result:(Int)->Unit):Any {
        val loader=InMemoryDexClassLoader(ByteBuffer.wrap(context.assets.open("classes.dex").use { it.readBytes() }),context.classLoader)
        return Class.forName("dev.crown.auto.TetherCallback",true,loader).getConstructor(IntConsumer::class.java).newInstance(IntConsumer(result))
    }
}
