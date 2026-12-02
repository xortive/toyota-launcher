package dev.crown.headunit

import android.app.Activity
import android.content.Intent
import android.os.*
import android.util.Log
import android.view.*
import android.widget.*
import dev.crown.headunit.projection.*
import java.io.File
import java.util.concurrent.Executors

/** Integration gate only, not a released launcher or a second native receiver. */
class ProjectionSessionProbeActivity:Activity(),SurfaceHolder.Callback {
    private val main=Handler(Looper.getMainLooper())
    private val worker=Executors.newSingleThreadScheduledExecutor()
    private var video:ProjectionVideoReceiver?=null
    private var client:NativeProjectionClient?=null
    private lateinit var status:TextView
    @Volatile private var alive=true
    private var configured=false
    private var listener:IBinder?=null
    private val viewport=ProjectionViewport()
    private val standalone get()=intent.getBooleanExtra("standalone",false)
    private fun event(message:String) {
        Log.i("CrownProjectionSession",message)
        main.post { if(alive) { status.text=message; File(filesDir,"projection-session.txt").appendText(message+"\n") } }
    }
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.systemUiVisibility=View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        File(filesDir,"projection-session.txt").writeText("Ordinary UID ${Process.myUid()} receiver test\n")
        val root=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setBackgroundColor(android.graphics.Color.BLACK) }
        val surface=SurfaceView(this); root.addView(surface,LinearLayout.LayoutParams(viewport.width,viewport.height)); surface.holder.setFixedSize(viewport.width,viewport.height)
        var pressed=false
        surface.setOnTouchListener { view,motion ->
            val action=motion.actionMasked
            if(action==MotionEvent.ACTION_DOWN) pressed=true
            if(action in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_MOVE,MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL)) {
                val down=pressed && action!=MotionEvent.ACTION_UP && action!=MotionEvent.ACTION_CANCEL
                val x=(motion.x*viewport.width/view.width).toInt().coerceIn(0,viewport.width-1)
                val y=(motion.y*viewport.height/view.height).toInt().coerceIn(0,viewport.height-1)
                worker.execute { runCatching { client?.command(202,x,y,if(down) 1 else 0) }.onFailure { event("Touch failed: ${it.message}") } }
                if(!down) pressed=false
            }
            true
        }
        status=TextView(this).apply { textSize=22f; setTextColor(android.graphics.Color.WHITE); text="Preparing ${viewport.width}×${viewport.height} receiver test…" }
        root.addView(status,LinearLayout.LayoutParams(-1,80))
        root.addView(Button(this).apply { text="End test and return to stock Car Link"; setOnClickListener { finish() } },LinearLayout.LayoutParams(-1,96))
        setContentView(root); surface.holder.addCallback(this)
    }
    override fun surfaceCreated(holder:SurfaceHolder) {
        worker.execute {
            try {
                val receiver=NativeProjectionClient(); client=receiver
                check(receiver.state()==0) { "Phone already connected; disconnect it before this test" }
                video=ProjectionVideoReceiver(holder.surface,viewport,::event).also { it.start() }
                if(standalone) {
                    check(packageManager.getApplicationEnabledSetting("com.syu.carlink")==android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER) {
                        "Disable stock Car Link before taking its native listener"
                    }
                    listener=ProjectionListener(event={ code,message -> event("Callback $code: $message") })
                    event("Listener registration: ${receiver.registerListener(listener!!)}")
                }
                receiver.configure(viewport)
                configured=true
                if(standalone) {
                    event("Wired start: ${receiver.command(200,0)}")
                    event("Video start: ${receiver.command(210,3)}")
                }
                event("Configured ${viewport.width}×${viewport.height} at ${viewport.fps} fps. ${if(standalone) "Crown owns the receiver; stock disabled." else "Connect a phone; stock background transport remains active."}")
                worker.scheduleWithFixedDelay({
                    if(alive) runCatching { event("Receiver state: ${receiver.state()}") }.onFailure { event("Receiver state failed: ${it.message}") }
                },0,2,java.util.concurrent.TimeUnit.SECONDS)
            } catch(e:Exception) { event("Receiver test failed: ${e.message}"); video?.close() }
        }
    }
    override fun surfaceChanged(holder:SurfaceHolder,format:Int,width:Int,height:Int) {}
    override fun surfaceDestroyed(holder:SurfaceHolder) { video?.close() }
    override fun onDestroy() {
        alive=false; main.removeCallbacksAndMessages(null); video?.close()
        worker.execute {
            if(configured) runCatching { client?.command(201,0) }
            main.post {
                // Stock activity reapplies its original display and listener configuration.
                if(!standalone) packageManager.getLaunchIntentForPackage("com.syu.carlink")?.let { startActivity(it) }
            }
        }
        worker.shutdown(); super.onDestroy()
    }
}
