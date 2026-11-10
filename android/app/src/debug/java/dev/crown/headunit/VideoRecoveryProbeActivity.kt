package dev.crown.headunit

import android.app.Activity
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.os.Bundle
import dev.crown.headunit.projection.ProjectionVideoReceiver
import dev.crown.headunit.projection.ProjectionViewport
import org.json.JSONObject
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.CopyOnWriteArrayList

/** Shell-only synthetic socket test; never touches the native receiver's real socket address. */
class VideoRecoveryProbeActivity:Activity() {
    override fun onCreate(state:Bundle?) {
        super.onCreate(state)
        Thread({
            val report=JSONObject().put("requestId",intent.getStringExtra("requestId"))
                .put("scope","Synthetic LocalSocket EOF/replacement; no physical phone session")
            val sockets=mutableListOf<ProjectionVideoReceiver>()
            try {
                val name="crown-video-recovery-${android.os.Process.myPid()}"
                val failures=CopyOnWriteArrayList<Pair<Long,String>>()
                val accepted=java.util.concurrent.atomic.AtomicReference(CountDownLatch(1))
                val failed=CountDownLatch(1)
                val receiver=ProjectionVideoReceiver(null,ProjectionViewport(),{ message ->
                    if(message=="Video socket connected")accepted.get().countDown()
                },name,{ id,message -> failures.add(id to message); failed.countDown() },{ 77L })
                sockets.add(receiver); receiver.start()
                fun connect():LocalSocket=LocalSocket().apply {
                    connect(LocalSocketAddress(name,LocalSocketAddress.Namespace.ABSTRACT))
                    check(accepted.get().await(1,TimeUnit.SECONDS)) { "Synthetic video socket not accepted" }
                    outputStream.write(byteArrayOf(5,0,0,0,0,0,0,1,0x67)); outputStream.flush()
                }
                connect().close()
                accepted.set(CountDownLatch(1))
                val replacement=connect()
                check(!failed.await(2300,TimeUnit.MILLISECONDS)) { "Replacement socket caused session loss" }
                report.put("replacementWithinGrace",true)
                replacement.close()
                check(failed.await(3,TimeUnit.SECONDS)) { "Unreplaced EOF was not reported" }
                check(failures.size==1 && failures.single().first==77L)
                report.put("unreplacedEofOriginalAttempt",true)
                receiver.close(); receiver.close()
                val normalFailures=CopyOnWriteArrayList<String>()
                repeat(3) {
                    val next=ProjectionVideoReceiver(null,ProjectionViewport(),{},name,{ _,message -> normalFailures.add(message) },{ 88L })
                    sockets.add(next); next.start(); next.close()
                }
                check(normalFailures.isEmpty()) { "Intentional close reported session failure" }
                report.put("closeAndRebind",true).put("success",true)
            } catch(failure:Exception) {
                report.put("success",false).put("errorType",failure.javaClass.simpleName)
                android.util.Log.e("CrownVideoProbe","Synthetic video recovery failed",failure)
            } finally { sockets.forEach { it.close() } }
            File(filesDir,"video-recovery-probe.json").writeText(report.toString(2))
            runOnUiThread { finish() }
        },"CrownVideoProbe").start()
    }
}
