package dev.crown.headunit.projection

import android.app.ActivityManager
import android.content.Context
import android.net.TrafficStats
import android.os.Debug
import android.os.Process
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.net.NetworkInterface
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Rolling drive logs for diagnosing choppy projection audio and video.
 * Callers only timestamp and enqueue a line. One writer thread owns redaction, resource sampling and every file access.
 * Storage is capped at four 2 MiB files (current.log plus previous-1.log to previous-3.log) in projection-logs
 * under the app's external files directory, or under internal files when external storage is unavailable.
 */
object ProjectionDiagnostics {
    private const val FILE_LIMIT=2L*1024*1024
    private const val HISTORY=3
    private const val QUEUE_LINES=512
    private const val ACTIVE_SAMPLE_MS=10_000L
    private const val IDLE_SAMPLE_MS=300_000L
    private val MAC=Regex("(?i)\\b(?:[0-9a-f]{2}[:-]){5}[0-9a-f]{2}\\b")
    private val IPV4=Regex("\\b(?:\\d{1,3}\\.){3}\\d{1,3}\\b")
    private val SIZE=Regex("\\d{1,5}x\\d{1,5}")
    private val WHITESPACE=Regex("\\s+")
    private val INTERFACE_PREFIXES=listOf("wlan","swlan","softap","ap","p2p","rndis","usb","eth")
    private val SYSFS_COUNTERS=arrayOf("rx_bytes","rx_packets","rx_errors","rx_dropped","tx_bytes","tx_packets","tx_errors","tx_dropped")

    private class Snapshot(val requestedAt:Long,val complete:(Result<File>)->Unit)
    private class Session(val context:Context) {
        val queue=ArrayBlockingQueue<Any>(QUEUE_LINES)
        val dropped=AtomicLong()
        @Volatile var running=true
        @Volatile var sampleMs=IDLE_SAMPLE_MS
    }
    @Volatile private var session:Session?=null
    private var owners=0
    private val diskLock=Any()

    /** Each start needs one close. A replacement service can start before the retiring one closes. */
    @Synchronized fun start(context:Context) {
        owners++
        if(session!=null)return
        val next=Session(context.applicationContext)
        session=next
        Thread({ synchronized(diskLock) { writeLoop(next) } },"CrownProjectionLogs").apply { isDaemon=true; priority=Thread.MIN_PRIORITY; start() }
        record("diagnostics-start pid=${Process.myPid()}")
    }
    /** Mirrors the line to logcat and queues it for the log file. A full queue drops the line and counts the drop. */
    fun record(message:String) {
        val safe=message.take(2048).replace('\n',' ').replace('\r',' ')
        Log.i("CrownProjection",safe)
        val current=session ?: return
        if(!current.queue.offer(stamp(safe)))current.dropped.incrementAndGet()
    }
    /** Resource and network counters are sampled every 10 seconds during a phone session and every 5 minutes otherwise. */
    fun session(active:Boolean) { session?.sampleMs=if(active)ACTIVE_SAMPLE_MS else IDLE_SAMPLE_MS }
    /** The queue position freezes the buffer boundary; recording continues behind the snapshot. */
    fun saveSnapshot(context:Context,complete:(Result<File>)->Unit) {
        start(context)
        val main=android.os.Handler(android.os.Looper.getMainLooper())
        val request=Snapshot(System.currentTimeMillis()) { result ->
            close()
            main.post { complete(result) }
        }
        if(session?.queue?.offer(request)!=true)
            request.complete(Result.failure(IllegalStateException("Log buffer is busy")))
    }
    @Synchronized fun close() {
        if(owners==0)return
        if(--owners>0)return
        val current=session ?: return
        record("diagnostics-stop")
        session=null; current.running=false
    }
    /**
     * Event producers pass fixed text, class names, booleans and numbers. Text after ": " can be free-form
     * (exception messages, codec format dumps), so only a plain count or a decoder picture size is kept from it.
     * Example: "Video packets: 300" becomes "Video packets=300"; "Android Auto: socket closed" becomes "Android Auto".
     */
    fun safeEvent(message:String):String {
        val cut=message.indexOf(": ")
        if(cut<0)return message
        val head=message.substring(0,cut); val tail=message.substring(cut+2)
        if(tail.length in 1..18 && tail.all { it in '0'..'9' })return "$head=$tail"
        val size=tail.substringAfterLast("; visible ","")
        return if(SIZE.matches(size))"$head visible=$size" else head
    }

    private fun stamp(text:String)="wallMs=${System.currentTimeMillis()} elapsedMs=${SystemClock.elapsedRealtime()} $text\n"
    /** Last line of defence for hardware and network addresses that a producer should never have passed. */
    private fun redact(line:String)=IPV4.replace(MAC.replace(line,"<mac>"),"<ip>")
    private fun directory(context:Context):Pair<File,Boolean> {
        val external=runCatching { context.getExternalFilesDir(null) }.getOrNull()?.let { File(it,"projection-logs") }
        if(external!=null && (external.isDirectory || external.mkdirs()))return external to true
        val internal=File(context.filesDir,"projection-logs")
        check(internal.isDirectory || internal.mkdirs()) { "No writable log directory" }
        return internal to false
    }
    private fun writeLoop(current:Session) {
        var file:LogFile?=null
        val batch=ArrayList<Any>(64)
        var processed=0
        try {
            val (directory,external)=directory(current.context)
            val log=LogFile(directory); file=log
            log.append(stamp("diagnostics-storage external=$external fileLimitBytes=$FILE_LIMIT files=${HISTORY+1}"))
            val sampler=Sampler(current.context) { log.append(stamp(it)) }
            var lastSample=0L
            while(true) {
                val first=current.queue.poll(1,TimeUnit.SECONDS)
                if(first!=null) {
                    batch.add(first); current.queue.drainTo(batch,63)
                    processed=0
                    batch.forEach { entry ->
                        when(entry) {
                            is String -> log.append(redact(entry))
                            is Snapshot -> entry.complete(runCatching {
                                log.flush()
                                snapshotFiles(directory,entry.requestedAt)
                            })
                        }
                        processed++
                    }
                    batch.clear()
                }
                val dropped=current.dropped.getAndSet(0)
                if(dropped>0)log.append(stamp("diagnostics-dropped count=$dropped"))
                if(!current.running) { if(current.queue.isEmpty())break else continue }
                val now=SystemClock.elapsedRealtime()
                if(lastSample==0L || now-lastSample>=current.sampleMs) { lastSample=now; sampler.sample(now) }
                if(current.queue.isEmpty())log.flush()
            }
        } catch(e:Exception) {
            Log.w("CrownProjection","Persistent diagnostics stopped (${e.javaClass.simpleName})")
            // The next service start opens a fresh writer; until then lines only reach logcat.
            synchronized(this) { if(session===current)session=null }
            for(index in processed until batch.size) {
                (batch[index] as? Snapshot)?.complete?.invoke(Result.failure(e))
            }
            while(true) {
                val entry=current.queue.poll() ?: break
                if(entry is Snapshot)entry.complete(Result.failure(e))
            }
        } finally {
            runCatching { file?.close() }
        }
    }

    internal fun snapshotFiles(directory:File,requestedAt:Long):File {
        val sources=(HISTORY downTo 1).map { File(directory,"previous-$it.log") }+File(directory,"current.log")
        check(sources.any { it.isFile }) { "No recorded logs are available" }
        val snapshots=File(directory,"snapshots")
        check(snapshots.isDirectory || snapshots.mkdirs()) { "Cannot create snapshot directory" }
        val name=java.text.SimpleDateFormat("yyyyMMdd-HHmmss-SSS",java.util.Locale.US).format(java.util.Date(requestedAt))
        var suffix=0
        var destination=File(snapshots,name)
        while(destination.exists() || File(snapshots,".${destination.name}.pending").exists()) {
            destination=File(snapshots,"$name-${++suffix}")
        }
        val pending=File(snapshots,".${destination.name}.pending")
        check(pending.mkdir()) { "Cannot create log snapshot" }
        try {
            sources.filter { it.isFile }.forEach { it.copyTo(File(pending,it.name)) }
            check(pending.renameTo(destination)) { "Cannot finish log snapshot" }
            return destination
        } catch(error:Exception) {
            pending.deleteRecursively()
            throw error
        }
    }

    private class LogFile(private val directory:File) {
        private val active=File(directory,"current.log")
        private var size=active.length()
        private var output=FileOutputStream(active,true).buffered()
        fun append(line:String) {
            val bytes=line.toByteArray(Charsets.UTF_8)
            if(size+bytes.size>FILE_LIMIT) {
                output.close()
                File(directory,"previous-$HISTORY.log").delete()
                for(index in HISTORY-1 downTo 1) {
                    val source=File(directory,"previous-$index.log")
                    if(source.exists())check(source.renameTo(File(directory,"previous-${index+1}.log")))
                }
                check(active.renameTo(File(directory,"previous-1.log")))
                output=FileOutputStream(active,true).buffered(); size=0
            }
            output.write(bytes); size+=bytes.size
        }
        fun flush()=output.flush()
        fun close()=output.close()
    }

    /**
     * Reads only numeric counters from this process, /proc and /sys. A source the platform denies is reported once
     * as unsupported. Network values are differences since the previous sample.
     */
    private class Sampler(private val context:Context,private val log:(String)->Unit) {
        private var lastAt=0L
        private var lastCpu=0L
        private var lastSystem:LongArray?=null
        private var systemUnsupported=false
        private var networkSource:String?=null
        private var networkNames:Set<String>?=null
        private var lastNetwork=emptyMap<String,LongArray>()
        fun sample(now:Long) {
            val window=if(lastAt==0L)0 else now-lastAt
            process(window); system(); network(window)
            lastAt=now
        }
        private fun process(window:Long) {
            val cpu=Process.getElapsedCpuTime()
            val runtime=Runtime.getRuntime()
            val status=runCatching { File("/proc/self/status").readLines() }.getOrNull()
            fun field(name:String)=status?.firstOrNull { it.startsWith(name) }?.substring(name.length)?.trim()
                ?.substringBefore(' ')?.toLongOrNull()?.toString() ?: "unsupported"
            val memory=runCatching {
                ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
            }.getOrNull()
            log("process windowMs=$window cpuMs=${if(lastAt==0L)0 else cpu-lastCpu} cpuTotalMs=$cpu threads=${field("Threads:")}"+
                " rssKb=${field("VmRSS:")} heapUsedKb=${(runtime.totalMemory()-runtime.freeMemory())/1024} heapMaxKb=${runtime.maxMemory()/1024}"+
                " nativeHeapKb=${Debug.getNativeHeapAllocatedSize()/1024} deviceAvailableKb=${memory?.let { it.availMem/1024 } ?: "unsupported"}"+
                " deviceLowMemory=${memory?.lowMemory ?: "unsupported"}")
            lastCpu=cpu
        }
        /** Whole-device CPU from the first /proc/stat line: user nice system idle iowait irq softirq steal, in ticks. */
        private fun system() {
            val now=runCatching {
                File("/proc/stat").useLines { it.first() }.trim().split(WHITESPACE).drop(1).take(8).map(String::toLong).toLongArray()
            }.getOrNull()?.takeIf { it.size>=5 }
            if(now==null) {
                if(!systemUnsupported) { systemUnsupported=true; log("system-cpu unsupported reason=proc-stat-unreadable") }
                return
            }
            systemUnsupported=false
            val before=lastSystem; lastSystem=now
            if(before==null || before.size!=now.size)return
            val total=now.sum()-before.sum()
            if(total<=0)return
            val idle=now[3]-before[3]; val iowait=now[4]-before[4]
            log("system-cpu busyPct=${(total-idle-iowait)*100/total} iowaitPct=${iowait*100/total}")
        }
        private fun wanted(name:String)=INTERFACE_PREFIXES.any { name.startsWith(it) }
        /** Counter order everywhere: rx bytes, packets, errors, dropped, then tx bytes, packets, errors, dropped. */
        private fun procCounters():Map<String,LongArray>?=runCatching {
            File("/proc/net/dev").readLines().mapNotNull { line ->
                val cut=line.indexOf(':')
                if(cut<0)return@mapNotNull null
                val name=line.substring(0,cut).trim(); val fields=line.substring(cut+1).trim().split(WHITESPACE)
                if(!wanted(name) || fields.size<12)null
                else name to longArrayOf(fields[0].toLong(),fields[1].toLong(),fields[2].toLong(),fields[3].toLong(),
                    fields[8].toLong(),fields[9].toLong(),fields[10].toLong(),fields[11].toLong())
            }.toMap()
        }.getOrNull()
        private fun sysfsCounters():Map<String,LongArray>? {
            val names=(File("/sys/class/net").list()?.toList()
                ?: runCatching { NetworkInterface.getNetworkInterfaces()?.toList()?.map { it.name } }.getOrNull()
                ?: return null).filter(::wanted)
            val read=names.mapNotNull { name ->
                runCatching { name to LongArray(8) { File("/sys/class/net/$name/statistics/${SYSFS_COUNTERS[it]}").readText().trim().toLong() } }.getOrNull()
            }.toMap()
            return if(names.isNotEmpty() && read.isEmpty())null else read
        }
        /** Covers traffic of this app only. The factory CarPlay receiver runs in another process and is excluded. */
        private fun uidCounters():Map<String,LongArray>? {
            val uid=Process.myUid()
            val values=longArrayOf(TrafficStats.getUidRxBytes(uid),TrafficStats.getUidRxPackets(uid),-1,-1,
                TrafficStats.getUidTxBytes(uid),TrafficStats.getUidTxPackets(uid),-1,-1)
            return if(values[0]<0 && values[4]<0)null else mapOf("app-uid" to values)
        }
        private fun network(window:Long) {
            val proc=procCounters()
            val sysfs=if(proc==null)sysfsCounters() else null
            val uid=if(proc==null && sysfs==null)uidCounters() else null
            val source=when {
                proc!=null -> "proc-net-dev"
                sysfs!=null -> "sysfs-statistics"
                uid!=null -> "traffic-stats-app-uid scope=this-app-only errors=unsupported dropped=unsupported"
                else -> "unsupported reason=no-readable-counters"
            }
            val counters=proc ?: sysfs ?: uid ?: emptyMap()
            if(source!=networkSource) { networkSource=source; lastNetwork=emptyMap(); networkNames=null; log("network-counters source=$source") }
            if(counters.keys!=networkNames) {
                networkNames=counters.keys.toSet()
                if(proc!=null || sysfs!=null)log("network-interfaces count=${counters.size} names=${counters.keys.take(6).joinToString(",").ifEmpty { "none" }}")
            }
            counters.entries.take(6).forEach { (name,now) ->
                val before=lastNetwork[name] ?: return@forEach
                fun delta(index:Int)=when {
                    now[index]<0 || before[index]<0 -> "unsupported"
                    now[index]<before[index] -> "reset"
                    else -> (now[index]-before[index]).toString()
                }
                log("network interface=$name windowMs=$window rxBytes=${delta(0)} rxPackets=${delta(1)} rxErrors=${delta(2)} rxDropped=${delta(3)}"+
                    " txBytes=${delta(4)} txPackets=${delta(5)} txErrors=${delta(6)} txDropped=${delta(7)}")
            }
            lastNetwork=counters
        }
    }
}
