package dev.crown.headunit.toolkit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Executor

class FytToolkitTest {
    /** A queue run by hand, with virtual time for scheduled tasks. */
    private class ManualLoop : ToolkitLoop {
        private var now = 0L
        private val queue = ArrayDeque<Runnable>()
        private val timers = mutableListOf<Pair<Long, Runnable>>()
        val delays = mutableListOf<Long>()
        override fun execute(task: Runnable) { queue.add(task) }
        override fun schedule(delayMillis: Long, task: Runnable) { delays += delayMillis; timers += now + delayMillis to task }
        override fun cancel(task: Runnable) { timers.removeAll { it.second === task } }
        override fun quit() {}
        fun run(): Boolean { var ran = false; while (queue.isNotEmpty()) { queue.removeFirst().run(); ran = true }; return ran }
        fun advance(millis: Long) {
            now += millis
            val due = timers.filter { it.first <= now }.sortedBy { it.first }
            timers.removeAll(due)
            due.forEach { queue.add(it.second) }
        }
    }

    private class Lane : Executor {
        val queue = ArrayDeque<Runnable>()
        override fun execute(task: Runnable) { queue.add(task) }
        fun run(): Boolean { var ran = false; while (queue.isNotEmpty()) { queue.removeFirst().run(); ran = true }; return ran }
    }

    private class FakePort : ToolkitPort {
        val events = mutableListOf<ToolkitPort.Events>()
        var accept = true
        var unbinds = 0
        override fun bind(events: ToolkitPort.Events): Boolean { this.events += events; return accept }
        override fun unbind() { unbinds++ }
    }

    private class FakeModule(val sink: (Int, ToolkitValue) -> Unit) : ToolkitModule {
        val registers = mutableListOf<Pair<Int, Boolean>>()
        val unregisters = mutableListOf<Int>()
        val gets = mutableListOf<Int>()
        val sent = mutableListOf<Pair<Int, List<Int>?>>()
        val values = mutableMapOf<Int, ToolkitValue>()
        override fun register(code: Int, initial: Boolean) { registers += code to initial }
        override fun unregister(code: Int) { unregisters += code }
        override fun get(code: Int): ToolkitValue? { gets += code; return values[code] }
        override fun send(command: Int, ints: IntArray?, strings: Array<String>?) { sent += command to ints?.toList() }
    }

    private class FakeService(private val values: Map<Int, ToolkitValue> = emptyMap(), private val absent: Set<Int> = emptySet()) : ToolkitService {
        val modules = mutableMapOf<Int, FakeModule>()
        var fetches = 0
        override fun module(id: Int, sink: (Int, ToolkitValue) -> Unit): ToolkitModule? {
            fetches++
            if (id in absent) return null
            return FakeModule(sink).also { it.values += values; modules[id] = it }
        }
        override fun watchDeath(died: () -> Unit) {}
        override fun unwatchDeath() {}
    }

    /** Everything a client was told, in order: "up", "down" or "code=value". */
    private class Recorder {
        val seen = mutableListOf<String>()
        val update: (Int, IntArray?, Array<String>?) -> Unit = { code, ints, _ -> seen += "$code=${ints?.joinToString()}" }
        val connection: (Boolean) -> Unit = { seen += if (it) "up" else "down" }
    }

    private val loop = ManualLoop()
    private val lanes = mutableMapOf<Int, Lane>()
    private val port = FakePort()
    private val direct = Executor { it.run() }
    private val toolkit = FytToolkit(port, loop, { id -> lanes.getOrPut(id) { Lane() } })

    private fun settle() {
        do {
            var ran = loop.run()
            lanes.values.toList().forEach { ran = it.run() || ran }
        } while (ran)
    }
    private fun value(vararg ints: Int) = ToolkitValue(ints, null)
    private fun open(module: Int, vararg codes: Int) = Recorder().let { it to toolkit.open(module, codes.toList(), direct, it.update, it.connection) }

    @Test fun callbacksFromAnOldConnectionAttemptAreIgnored() {
        val (seen, _) = open(0, 3)
        settle()
        val first = FakeService(mapOf(3 to value(1)))
        port.events[0].connected(first); settle()
        assertEquals(listOf("up", "3=1"), seen.seen)

        port.events[0].lost("FYT service restarted"); settle()
        loop.advance(1000); settle()
        assertEquals(2, port.events.size)
        val second = FakeService(mapOf(3 to value(2)))
        port.events[1].connected(second); settle()
        assertEquals(listOf("up", "3=1", "down", "up", "3=2"), seen.seen)

        first.modules.getValue(0).sink(3, value(7)); settle()
        val late = FakeService()
        port.events[0].connected(late); settle()
        second.modules.getValue(0).sink(3, value(8)); settle()
        assertEquals(listOf("up", "3=1", "down", "up", "3=2", "3=8"), seen.seen)
        assertEquals(0, late.fetches)
    }

    @Test fun closeBeforeConnectLeavesNothingBound() {
        val (seen, client) = open(4, 2)
        settle()
        assertEquals(ToolkitState.Binding, toolkit.state)
        toolkit.close(client); settle()
        assertEquals(1, port.unbinds)
        assertEquals(ToolkitState.Idle, toolkit.state)

        val service = FakeService()
        port.events[0].connected(service); settle()
        assertEquals(0, service.fetches)
        assertTrue(seen.seen.isEmpty())
    }

    @Test fun eventCodesAreNeverReadCachedOrReplayed() {
        val (a, clientA) = open(0, 133, 3)
        settle()
        val service = FakeService(mapOf(3 to value(0)))
        port.events[0].connected(service); settle()
        val module = service.modules.getValue(0)
        assertEquals(listOf(133 to false, 3 to true), module.registers)
        assertEquals(listOf(3), module.gets)

        module.sink(133, value(24)); module.sink(3, value(1)); settle()
        assertEquals(listOf("up", "3=0", "133=24", "3=1"), a.seen)

        val (b, _) = open(0, 133, 3)
        settle()
        assertEquals(listOf("up", "3=1"), b.seen)
        assertEquals(listOf(3), module.gets)
        assertEquals(2, module.registers.size)

        toolkit.refresh(clientA, listOf(133, 3)); settle()
        assertEquals(listOf(3, 3), module.gets)
    }

    @Test fun unregisterIsReferenceCounted() {
        val (a, clientA) = open(0, 3)
        val (b, clientB) = open(0, 3)
        settle()
        val service = FakeService()
        port.events[0].connected(service); settle()
        val module = service.modules.getValue(0)
        assertEquals(listOf(3 to true), module.registers)

        toolkit.close(clientA); settle()
        assertTrue(module.unregisters.isEmpty())
        module.sink(3, value(1)); settle()
        assertEquals(listOf("up"), a.seen)
        assertEquals(listOf("up", "3=1"), b.seen)

        toolkit.close(clientB); settle()
        assertEquals(listOf(3), module.unregisters)
        assertEquals(1, port.unbinds)
    }

    @Test fun rebindBacksOffOneTwoThenFiveSecondsAndResetsAfterConnecting() {
        port.accept = false
        open(7, 1000)
        settle()
        for (delay in listOf(1000L, 2000L, 5000L, 5000L)) { loop.advance(delay); settle() }
        assertEquals(listOf(1000L, 2000L, 5000L, 5000L, 5000L), loop.delays)

        port.accept = true
        loop.advance(5000); settle()
        port.events.last().connected(FakeService()); settle()
        port.events.last().lost("FYT disconnected"); settle()
        assertEquals(1000L, loop.delays.last())
        assertEquals(ToolkitState.Retrying("FYT disconnected", 1000), toolkit.state)
    }

    @Test fun commandsQueuedBeforeAReconnectAreDropped() {
        val (_, client) = open(4)
        settle()
        val service = FakeService()
        port.events[0].connected(service); settle()
        toolkit.send(client, 0, intArrayOf(-5), null)
        port.events[0].lost("FYT disconnected")
        settle()
        assertTrue(service.modules.getValue(4).sent.isEmpty())
    }

    @Test fun keyPressIsFollowedByItsRelease() {
        val (_, client) = open(7)
        settle()
        val service = FakeService()
        port.events[0].connected(service); settle()
        toolkit.send(client, 0, intArrayOf(9, 1), null, release = intArrayOf(9, 0)); settle()
        assertEquals(listOf(0 to listOf(9, 1), 0 to listOf(9, 0)), service.modules.getValue(7).sent)
    }

    @Test fun aMissingModuleIsRetriedWithoutDisturbingOthers() {
        val (system, _) = open(0, 3)
        val (can, _) = open(7, 1000)
        settle()
        val service = FakeService(mapOf(3 to value(1), 1000 to value(5)), absent = setOf(7))
        port.events[0].connected(service); settle()
        assertEquals(listOf("up", "3=1"), system.seen)
        assertTrue(can.seen.isEmpty())
        assertEquals(listOf(1000L), loop.delays)
    }
}
