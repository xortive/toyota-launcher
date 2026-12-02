package dev.crown.headunit.navigation

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class NavigationPathTest {
    @Test fun advancedDspAndItsConfirmationReturnThroughSubwoofer() {
        val path=NavigationPath();path.reset(Page.SUBWOOFER)
        path.open(Page.DSP_SETTINGS);path.open(Page.INTERACTION)
        assertEquals(Page.DSP_SETTINGS,path.back());assertEquals(Page.SUBWOOFER,path.back());assertEquals(Page.SETTINGS,path.back())
        path.reset(Page.DSP_SETTINGS)
        assertEquals(listOf(Page.HOME,Page.SETTINGS,Page.SUBWOOFER,Page.DSP_SETTINGS),path.snapshot)
    }
    @Test fun nowPlayingAllowsProjectionAndAnExplicitHomeReturn() {
        val path=NavigationPath(); path.open(Page.NOW_PLAYING); path.open(Page.PROJECTION)
        assertEquals(Page.NOW_PLAYING,path.back())
        path.open(Page.HOME); assertEquals(listOf(Page.HOME),path.snapshot)
        path.reset(Page.NOW_PLAYING); assertEquals(Page.HOME,path.back())
        assertTrue(Page.NOW_PLAYING in NavigationInventory.routes.getValue(Page.HOME))
        assertTrue(Page.PROJECTION in NavigationInventory.routes.getValue(Page.NOW_PLAYING))
    }
    @Test fun soundReturnsToTheCallerAfterSwitchingAudioTabs() {
        val path=NavigationPath()
        listOf(Page.PHONE_LINK,Page.BT_MUSIC,Page.EQUALIZER).forEach { path.open(it) }
        path.open(Page.VEHICLE_SETTINGS,tab=true)
        path.open(Page.SOURCE_LEVELS)
        assertEquals(Page.VEHICLE_SETTINGS,path.back())
        assertEquals(Page.BT_MUSIC,path.back())
        assertEquals(Page.PHONE_LINK,path.back())
        assertEquals(Page.HOME,path.back())
    }
    @Test fun selectPhoneDoneReturnsToItsActualEntryPoint() {
        for(origin in listOf(Page.BT_MUSIC,Page.BT_SETTINGS,Page.PHONE_LINK,Page.CONNECTIVITY)) {
            val path=NavigationPath(); path.reset(origin)
            path.open(Page.BT_DEVICES)
            assertEquals(origin,path.back())
        }
    }
    @Test fun revisitingAnAncestorTrimsRatherThanCreatingALoop() {
        val path=NavigationPath()
        listOf(Page.PHONE_LINK,Page.BT_MUSIC,Page.EQUALIZER,Page.SOURCE_LEVELS,Page.PHONE_LINK).forEach { path.open(it) }
        assertEquals(listOf(Page.HOME,Page.PHONE_LINK),path.snapshot)
        assertEquals(Page.HOME,path.back()); assertEquals(Page.HOME,path.back())
    }
    @Test fun sidebarSwitchesReplaceTheScreenAndRefreshDoesNotAddHistory() {
        val path=NavigationPath()
        listOf(Page.PHONE_LINK,Page.BT_MUSIC,Page.BT_SETTINGS).forEach { path.open(it) }
        path.open(Page.BT_CONTACTS,tab=true)
        repeat(10) { path.open(Page.BT_CONTACTS) }
        assertEquals(listOf(Page.HOME,Page.PHONE_LINK,Page.BT_MUSIC,Page.BT_CONTACTS),path.snapshot)
        assertEquals(Page.BT_MUSIC,path.back())
        path.open(Page.HOME); assertEquals(listOf(Page.HOME),path.snapshot)
    }
    @Test fun savedPathSurvivesRecreationAndInvalidPathsUseCanonicalParents() {
        val path=NavigationPath()
        listOf(Page.PHONE_LINK,Page.BT_MUSIC,Page.EQUALIZER,Page.SOURCE_LEVELS).forEach { path.open(it) }
        val restored=NavigationPath(); restored.restore(path.snapshot.map { it.name },Page.SOURCE_LEVELS)
        assertEquals(path.snapshot,restored.snapshot); assertEquals(Page.EQUALIZER,restored.back()); assertEquals(Page.BT_MUSIC,restored.back())
        restored.restore(listOf("HOME","SETTINGS","SETTINGS","SOURCE_LEVELS"),Page.SOURCE_LEVELS)
        assertEquals(listOf(Page.HOME,Page.SETTINGS,Page.EQUALIZER,Page.SOURCE_LEVELS),restored.snapshot)
    }
    @Test fun everyScreenIsReachableAndEveryFallbackTerminatesAtHome() {
        val reached=mutableSetOf(Page.HOME)
        repeat(Page.entries.size) { reached.toList().forEach { reached.addAll(NavigationInventory.routes.getValue(it)) } }
        assertEquals(Page.entries.toSet()-Page.HEADUNIT_AUDIO,reached)
        for(page in Page.entries) {
            val path=NavigationPath(); path.reset(page)
            assertEquals(path.snapshot.distinct(),path.snapshot)
            repeat(Page.entries.size) { path.back() }
            assertEquals(listOf(Page.HOME),path.snapshot)
        }
    }
    @Test fun allInventoriedRoutesAndRepeatedCyclesLeaveAFiniteUniqueBackPath() {
        val random=Random(171)
        for(start in Page.entries) {
            val path=NavigationPath(); path.reset(start)
            repeat(250) {
                val options=NavigationInventory.routes.getValue(path.current).toList()
                if(options.isNotEmpty()) {
                    val from=path.current; val to=options[random.nextInt(options.size)]
                    path.open(to,tab=from in NavigationInventory.audioTabs && to in NavigationInventory.audioTabs || from in NavigationInventory.phoneTabs && to in NavigationInventory.phoneTabs)
                }
                assertEquals(path.snapshot.distinct(),path.snapshot)
                assertEquals(Page.HOME,path.snapshot.first())
                assertTrue(path.snapshot.size<=Page.entries.size)
                val copy=NavigationPath(); copy.restore(path.snapshot.map { it.name },path.current)
                repeat(path.snapshot.size) { copy.back() }
                assertEquals(Page.HOME,copy.current)
            }
        }
    }
    @Test fun everyHeaderHasEnglishAndJapaneseTitles() {
        for(page in Page.entries.filter { it.spec.header && it!=Page.INTERACTION }) {
            val title=page.spec.title ?: error("$page has no title")
            assertTrue("$page English title",title.english.isNotBlank())
            assertTrue("$page Japanese title",title.japanese.isNotBlank())
            assertEquals(title.japanese,title.text(true)); assertEquals(title.english,title.text(false))
        }
        assertFalse(Page.HOME.spec.header); assertFalse(Page.PROJECTION.spec.header)
    }
    @Test fun routesFollowTheFramingEachPageGets() {
        assertTrue(Page.BT_MUSIC in NavigationInventory.routes.getValue(Page.APPS))
        for(page in Page.entries) {
            val spec=page.spec; val routes=NavigationInventory.routes.getValue(page)
            assertEquals("$page strip",spec.strip,Page.HOME in routes || Page.HOME in spec.links)
            spec.tabs?.let { group -> assertTrue("$page tabs",routes.containsAll(group.pages-page)) }
            if(spec.header) assertTrue("$page title opens Diagnostics",page==Page.DIAGNOSTICS || Page.DIAGNOSTICS in routes)
            assertFalse("$page links to itself",page in routes)
        }
        assertEquals(NavigationInventory.audioTabs,Page.entries.filter { it.spec.tabs==TabGroup.AUDIO }.toSet())
    }
}
