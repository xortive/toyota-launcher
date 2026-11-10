package dev.crown.headunit

import android.app.Activity
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.TextView
import dev.crown.headunit.media.EmulatorMedia
import dev.crown.headunit.model.command
import dev.crown.headunit.ui.PhoneOsdView
import org.json.JSONObject
import org.json.JSONArray
import java.io.File

/** Synthetic popup controls only; never submits a Bluetooth command or touches real contacts. */
class MultiCallProbeActivity:Activity() {
    override fun onCreate(state:Bundle?) {
        super.onCreate(state)
        val mock=EmulatorMedia()
        mock.scenario(when(intent.getStringExtra("scenario")) { "HELD"->EmulatorMedia.Scenario.HELD;"CONFERENCE"->EmulatorMedia.Scenario.CONFERENCE;else->EmulatorMedia.Scenario.WAITING })
        val commands=JSONArray()
        val report=JSONObject().put("requestId",intent.getStringExtra("requestId"))
            .put("scope","Synthetic popup/model; no real Bluetooth commands or calls")
        Thread({
            val updates=java.util.concurrent.atomic.AtomicInteger()
            val module=dev.crown.headunit.media.FytModule(this,2,emptyList(),{ _,_,_ -> updates.incrementAndGet() },{})
            try {
                fun field(name:String,value:Any) { module.javaClass.getDeclaredField(name).apply { isAccessible=true }.set(module,value) }
                val owner=android.os.Binder()
                field("running",true); field("generation",1); field("binder",owner)
                val factory=module.javaClass.getDeclaredMethod("callback",Int::class.javaPrimitiveType,android.os.IBinder::class.java).apply { isAccessible=true }
                fun send(epoch:Int) {
                    val callback=factory.invoke(module,epoch,owner) as android.os.IBinder
                    val data=android.os.Parcel.obtain()
                    try {
                        data.writeInterfaceToken(dev.crown.headunit.data.FytVehicleSource.CALLBACK_DESCRIPTOR)
                        data.writeInt(9); data.writeIntArray(intArrayOf(5)); data.writeFloatArray(null); data.writeStringArray(null)
                        data.setDataPosition(0); check(callback.transact(1,data,null,0))
                    } finally { data.recycle() }
                }
                send(0); send(1)
                val settled=java.util.concurrent.CountDownLatch(1)
                android.os.Handler(mainLooper).post { settled.countDown() }
                check(settled.await(3,java.util.concurrent.TimeUnit.SECONDS))
                check(updates.get()==1) { "Retired callback epoch updated the replacement connection" }
                runOnUiThread { report.put("staleBinderCallbackRejected",true); File(filesDir,"multi-call-probe.json").writeText(report.toString(2)) }
            } catch(failure:Exception) {
                runOnUiThread { report.put("staleBinderCallbackRejected",false); File(filesDir,"multi-call-probe.json").writeText(report.toString(2)) }
            } finally { module.close() }
        },"CrownCallBinderProbe").start()
        lateinit var popup:PhoneOsdView
        fun render() {
            val p=mock.bluetooth.phone.resolveCallers(mock.bluetooth.contacts.map { it.name to it.number })
            popup.update(p)
            report.put("phase",p.phase).put("active",p.active).put("multiple",p.multiple).put("commands",commands)
                .put("bothCallerNames",p.callerName!=null && p.otherCallerName!=null)
            File(filesDir,"multi-call-probe.json").writeText(report.toString(2))
        }
        popup=PhoneOsdView(this) { action ->
            mock.bluetooth.phone.command(action)?.let { command ->
                commands.put(JSONObject().put("code",command.command).put("arguments",JSONArray(command.values.toList())))
                mock.phone(action); render()
            }
        }
        val container=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            addView(TextView(this@MultiCallProbeActivity).apply { text="Synthetic Bluetooth multi-call popup" },LinearLayout.LayoutParams(-1,80))
            addView(popup,LinearLayout.LayoutParams(-1,(resources.displayMetrics.widthPixels*164f/1214f).toInt()))
        }
        setContentView(container); render()
    }
}
