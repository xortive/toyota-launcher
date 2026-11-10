package dev.crown.headunit.projection

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ProjectionLogSnapshotTest {
    @get:Rule val temporary=TemporaryFolder()

    @Test fun snapshotPreservesCurrentAndRotatedLogsWhileRecordingContinues() {
        val directory=temporary.newFolder()
        val current=File(directory,"current.log").apply { writeText("connected\nplaying\n") }
        val previous=File(directory,"previous-1.log").apply { writeText("startup\n") }
        val oldest=File(directory,"previous-3.log").apply { writeText("earlier drive\n") }
        val saved=ProjectionDiagnostics.snapshotFiles(directory,1000)
        current.appendText("later event\n")
        previous.writeText("rotated replacement\n")
        oldest.delete()
        assertEquals("connected\nplaying\n",File(saved,"current.log").readText())
        assertEquals("startup\n",File(saved,"previous-1.log").readText())
        assertEquals("earlier drive\n",File(saved,"previous-3.log").readText())
        assertEquals(setOf("current.log","previous-1.log","previous-3.log"),saved.list()!!.toSet())
        assertEquals("connected\nplaying\nlater event\n",current.readText())
    }

    @Test fun repeatedTimestampKeepsBothSnapshotsWithoutCopyingEarlierSnapshots() {
        val directory=temporary.newFolder()
        val current=File(directory,"current.log").apply { writeText("first\n") }
        val first=ProjectionDiagnostics.snapshotFiles(directory,1000)
        current.writeText("second\n")
        val second=ProjectionDiagnostics.snapshotFiles(directory,1000)
        assertNotEquals(first,second)
        assertEquals("first\n",File(first,"current.log").readText())
        assertEquals("second\n",File(second,"current.log").readText())
        assertEquals(setOf("current.log"),second.list()!!.toSet())
    }

    @Test fun missingLogsOrUnavailableStorageDoesNotReportASavedSnapshot() {
        val directory=temporary.newFolder()
        assertThrows(IllegalStateException::class.java) { ProjectionDiagnostics.snapshotFiles(directory,1000) }
        val current=File(directory,"current.log").apply { writeText("playing\n") }
        File(directory,"snapshots").writeText("occupied")
        assertThrows(IllegalStateException::class.java) { ProjectionDiagnostics.snapshotFiles(directory,1000) }
        assertEquals("playing\n",current.readText())
    }
}
