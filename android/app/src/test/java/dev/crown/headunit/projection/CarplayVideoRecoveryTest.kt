package dev.crown.headunit.projection

import org.junit.Assert.*
import org.junit.Test

class CarplayVideoRecoveryTest {
    private class Fixture {
        val scheduled=mutableListOf<Pair<Long,Long>>(); val failures=mutableListOf<Pair<Long,String>>(); var canceled=0
        val recovery=CarplayVideoRecovery({ epoch,delay -> scheduled.add(epoch to delay) },{ canceled++ },{ id,message -> failures.add(id to message) })
    }
    @Test fun eofWithReplacementWithinGraceKeepsSessionAlive() {
        val f=Fixture(); val old=f.recovery.connected(); f.recovery.lost(old,7,"EOF")
        assertEquals(listOf(old to 2000L),f.scheduled)
        f.recovery.connected(); f.recovery.timeout(old)
        assertTrue(f.failures.isEmpty())
    }
    @Test fun unreplacedSocketLossReportsOriginalAttemptExactlyOnce() {
        val f=Fixture(); val connection=f.recovery.connected(); f.recovery.lost(connection,7,"EOF")
        f.recovery.timeout(connection); f.recovery.timeout(connection)
        assertEquals(listOf(7L to "EOF"),f.failures)
    }
    @Test fun normalTeardownAndIdleSocketsDoNotReportPhoneLoss() {
        val f=Fixture(); val connection=f.recovery.connected()
        f.recovery.lost(connection,null,"EOF"); assertTrue(f.scheduled.isEmpty())
        f.recovery.lost(connection,7,"EOF"); f.recovery.close(); f.recovery.timeout(connection)
        f.recovery.lost(connection,7,"late EOF"); assertTrue(f.failures.isEmpty())
    }
    @Test fun oldConnectionCannotFailNewConnectionOrReplacementAttempt() {
        val f=Fixture(); val old=f.recovery.connected(); val current=f.recovery.connected()
        f.recovery.lost(old,7,"old EOF"); assertTrue(f.scheduled.isEmpty())
        f.recovery.lost(current,8,"new EOF"); f.recovery.timeout(old); assertTrue(f.failures.isEmpty())
        f.recovery.timeout(current); assertEquals(listOf(8L to "new EOF"),f.failures)
    }
}
