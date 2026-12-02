package dev.crown.headunit.media

import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class PhoneCacheFilesTest {
    private val directory=Files.createTempDirectory("contact-cache").toFile().also { it.deleteOnExit() }
    private val files=PhoneCacheFiles(directory)

    @Test fun migrationMovesLegacyValuesAndKeepsNewerFiles() {
        files.write("AA:BB:CC:DD:EE:02","""{"contacts":[["New","2"]],"recents":[]}""")
        val removed=files.migrate(mapOf(
            "cache:AA:BB:CC:DD:EE:01" to """{"contacts":[["Alex","1"]],"recents":[]}""",
            "cache:AA:BB:CC:DD:EE:02" to """{"contacts":[["Old","2"]],"recents":[]}""",
            "cache:AA:BB:CC:DD:EE:03" to 7,
            "mode:AA:BB:CC:DD:EE:01" to "CARPLAY"))
        assertEquals(setOf("cache:AA:BB:CC:DD:EE:01","cache:AA:BB:CC:DD:EE:02","cache:AA:BB:CC:DD:EE:03"),removed.toSet())
        assertEquals("""{"contacts":[["Alex","1"]],"recents":[]}""",files.read("AA:BB:CC:DD:EE:01"))
        assertEquals("""{"contacts":[["New","2"]],"recents":[]}""",files.read("AA:BB:CC:DD:EE:02"))
        assertNull(files.read("AA:BB:CC:DD:EE:03"))
    }
    @Test fun eachPhoneHasItsOwnFileAndForgetRemovesIt() {
        files.write("AA:BB:CC:DD:EE:01","one"); files.write("AA:BB:CC:DD:EE:10","ten")
        assertNotEquals(files.file("AA:BB:CC:DD:EE:01"),files.file("AA:BB:CC:DD:EE:10"))
        files.write("AA:BB:CC:DD:EE:01","replaced")
        assertEquals("replaced",files.read("AA:BB:CC:DD:EE:01"))
        files.remove("AA:BB:CC:DD:EE:01")
        assertNull(files.read("AA:BB:CC:DD:EE:01"))
        assertEquals("ten",files.read("AA:BB:CC:DD:EE:10"))
        assertTrue(directory.listFiles().orEmpty().none { it.name.endsWith(".tmp") })
    }
}
