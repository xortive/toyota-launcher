package dev.crown.headunit.navigation

enum class Page { HOME, APPS, PROJECTION, PHONE_LINK, NOW_PLAYING, RADIO, RADIO_SETTINGS, BT_MUSIC, BT_DEVICES, BT_PHONE, BT_CONTACTS, BT_RECENTS, BT_SETTINGS, HEADUNIT_AUDIO, EQUALIZER, SOUND_FIELD, SOURCE_LEVELS, SUBWOOFER, DSP_SETTINGS, DISPLAY_SETTINGS, CONNECTIVITY, CLIMATE, SETTINGS, LAUNCHER_SETTINGS, VEHICLE_SETTINGS, DIAGNOSTICS, INTERACTION }

/** Inventory of in-app routes. Android settings, dialogs and launched apps are external. */
object NavigationInventory {
    val audioTabs=setOf(Page.EQUALIZER,Page.SOUND_FIELD,Page.VEHICLE_SETTINGS,Page.SUBWOOFER)
    val phoneTabs=setOf(Page.BT_MUSIC,Page.BT_PHONE,Page.BT_CONTACTS,Page.BT_RECENTS,Page.BT_SETTINGS)
    private val phoneMenus=phoneTabs-Page.BT_MUSIC+Page.BT_DEVICES
    private val strips=phoneTabs+setOf(Page.APPS,Page.PROJECTION,Page.PHONE_LINK,Page.NOW_PLAYING,Page.RADIO,Page.RADIO_SETTINGS,Page.BT_DEVICES)
    private val headers=Page.entries.toSet()-setOf(Page.HOME,Page.PROJECTION,Page.HEADUNIT_AUDIO)
    val routes:Map<Page,Set<Page>> = Page.entries.associateWith { from -> buildSet {
        when(from) {
            Page.HOME->addAll(setOf(Page.APPS,Page.PHONE_LINK,Page.RADIO,Page.CLIMATE,Page.SETTINGS,Page.BT_MUSIC,Page.BT_PHONE,Page.PROJECTION,Page.NOW_PLAYING))
            Page.APPS->addAll(setOf(Page.RADIO,Page.EQUALIZER))
            Page.SETTINGS->addAll(setOf(Page.EQUALIZER,Page.DISPLAY_SETTINGS,Page.CONNECTIVITY,Page.LAUNCHER_SETTINGS))
            Page.PHONE_LINK->addAll(setOf(Page.BT_MUSIC,Page.BT_DEVICES,Page.PROJECTION,Page.NOW_PLAYING))
            Page.NOW_PLAYING->addAll(setOf(Page.HOME,Page.PROJECTION,Page.EQUALIZER))
            Page.BT_MUSIC->addAll(setOf(Page.BT_DEVICES,Page.BT_SETTINGS,Page.EQUALIZER))
            Page.BT_SETTINGS->add(Page.BT_DEVICES)
            Page.RADIO->add(Page.RADIO_SETTINGS)
            Page.CONNECTIVITY->addAll(setOf(Page.BT_DEVICES,Page.PHONE_LINK))
            Page.HEADUNIT_AUDIO->add(Page.EQUALIZER)
            Page.SUBWOOFER->add(Page.DSP_SETTINGS)
            Page.DSP_SETTINGS->add(Page.INTERACTION)
            else->Unit
        }
        if(from in setOf(Page.RADIO,Page.RADIO_SETTINGS,Page.PHONE_LINK,Page.BT_DEVICES,Page.BT_PHONE,Page.BT_CONTACTS,Page.BT_RECENTS,Page.BT_SETTINGS,Page.EQUALIZER,Page.LAUNCHER_SETTINGS)) add(Page.INTERACTION)
        if(from in audioTabs) { addAll(audioTabs); if(from!=Page.SUBWOOFER) add(Page.SOURCE_LEVELS) }
        if(from in phoneMenus) addAll(phoneTabs)
        if(from in strips) add(Page.HOME)
        if(from in headers) {
            add(Page.DIAGNOSTICS)
            if(from!=Page.PHONE_LINK && from!=Page.INTERACTION && !from.name.startsWith("BT_")) add(Page.PHONE_LINK)
        }
        remove(from)
    } }
    fun canonical(page:Page)=if(page==Page.HEADUNIT_AUDIO)Page.EQUALIZER else page
    fun parent(page:Page):Page=when(page) {
        Page.EQUALIZER,Page.SOUND_FIELD,Page.VEHICLE_SETTINGS,Page.SUBWOOFER,Page.DISPLAY_SETTINGS,Page.CONNECTIVITY,Page.LAUNCHER_SETTINGS,Page.DIAGNOSTICS->Page.SETTINGS
        Page.SOURCE_LEVELS->Page.EQUALIZER
        Page.DSP_SETTINGS->Page.SUBWOOFER
        Page.RADIO_SETTINGS->Page.RADIO
        Page.BT_SETTINGS->Page.BT_MUSIC
        Page.BT_DEVICES->Page.BT_SETTINGS
        Page.BT_CONTACTS,Page.BT_RECENTS->Page.BT_PHONE
        Page.BT_MUSIC,Page.BT_PHONE,Page.PROJECTION->Page.PHONE_LINK
        Page.NOW_PLAYING->Page.HOME
        else->Page.HOME
    }
}

/** A breadcrumb path, not a chronological visit log: each page occurs at most once. */
class NavigationPath {
    private val trail=mutableListOf(Page.HOME)
    val current get()=trail.last()
    val snapshot get()=trail.toList()
    fun open(page:Page,tab:Boolean=false):Page {
        val next=NavigationInventory.canonical(page)
        if(next==Page.HOME) { trail.clear(); trail.add(Page.HOME); return current }
        if(next==current) return current
        val existing=trail.indexOf(next)
        if(existing>=0) { while(trail.lastIndex>existing) trail.removeAt(trail.lastIndex) }
        else { if(tab && trail.size>1) trail.removeAt(trail.lastIndex); trail.add(next) }
        return current
    }
    fun back():Page { if(trail.size>1) trail.removeAt(trail.lastIndex); return current }
    fun reset(page:Page) {
        val next=NavigationInventory.canonical(page)
        val parents=mutableListOf(next)
        while(parents.last()!=Page.HOME) {
            val parent=NavigationInventory.parent(parents.last())
            check(parent !in parents) { "Loop in fallback navigation: $parents" }
            parents.add(parent)
        }
        trail.clear(); trail.addAll(parents.reversed())
    }
    fun restore(names:List<String>,page:Page) {
        val saved=names.mapNotNull { runCatching { NavigationInventory.canonical(Page.valueOf(it)) }.getOrNull() }
        if(saved.size!=names.size || saved.firstOrNull()!=Page.HOME || saved.lastOrNull()!=NavigationInventory.canonical(page) || saved.distinct().size!=saved.size) { reset(page); return }
        trail.clear(); trail.addAll(saved)
    }
}
