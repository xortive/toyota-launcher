package dev.crown.headunit.navigation

enum class Page { HOME, APPS, PROJECTION, PHONE_LINK, NOW_PLAYING, RADIO, RADIO_SETTINGS, BT_MUSIC, BT_DEVICES, BT_PHONE, BT_CONTACTS, BT_RECENTS, BT_SETTINGS, HEADUNIT_AUDIO, EQUALIZER, SOUND_FIELD, SOURCE_LEVELS, SUBWOOFER, DSP_SETTINGS, DISPLAY_SETTINGS, CONNECTIVITY, CLIMATE, SETTINGS, LAUNCHER_SETTINGS, VEHICLE_SETTINGS, DIAGNOSTICS, INTERACTION }

/** A row of tab buttons; switching between its [pages] replaces the current page in the navigation path. */
enum class TabGroup(vararg pages:Page) {
    AUDIO(Page.EQUALIZER,Page.SOUND_FIELD,Page.VEHICLE_SETTINGS,Page.SUBWOOFER),
    PHONE(Page.BT_MUSIC,Page.BT_PHONE,Page.BT_CONTACTS,Page.BT_RECENTS,Page.BT_SETTINGS);
    val pages=pages.toList()
}

/** A page heading in both title languages; Launcher settings chooses which one shows. */
class Title(val english:String,val japanese:String) {
    fun text(japaneseTitles:Boolean)=if(japaneseTitles) japanese else english
}

/**
 * How the router frames a page.
 * - [header]: Back button and title at the top, with [title] (null when the page supplies it).
 *   A long press on the title opens Diagnostics; [phoneButton] adds the phone-connection button at the right.
 * - [strip]: the climate strip along the bottom, whose menu button returns Home.
 * - [tabs]: the tab row shown above the content.
 * - [links]: pages this page's own buttons and action screens open.
 */
class PageSpec(val title:Title?,val header:Boolean=true,val strip:Boolean=false,val tabs:TabGroup?=null,val links:Set<Page> = emptySet(),
    val upperCaseTitle:Boolean=false,val titleWidth:Int=330,val titleSize:Float=40f,val phoneButton:Boolean=header)

private val audio=Title("Audio","オーディオ")
private fun phone(title:Title,tabs:TabGroup?,vararg links:Page)=
    PageSpec(title,strip=true,tabs=tabs,links=links.toSet(),upperCaseTitle=true,titleWidth=1000,phoneButton=false)
private val specs:Map<Page,PageSpec> = Page.entries.associateWith { page -> when(page) {
    // The projection service also opens PROJECTION from Home through the openProjection intent extra.
    Page.HOME->PageSpec(null,header=false,links=setOf(Page.APPS,Page.PHONE_LINK,Page.RADIO,Page.CLIMATE,Page.SETTINGS,Page.BT_MUSIC,Page.BT_PHONE,Page.NOW_PLAYING,Page.PROJECTION))
    Page.APPS->PageSpec(Title("Apps","アプリ"),strip=true,links=setOf(Page.RADIO,Page.EQUALIZER,Page.BT_MUSIC))
    Page.PROJECTION->PageSpec(null,header=false,strip=true)
    Page.PHONE_LINK->PageSpec(Title("Link Phone","スマートフォン"),strip=true,links=setOf(Page.BT_MUSIC,Page.BT_DEVICES,Page.PROJECTION,Page.INTERACTION),upperCaseTitle=true,phoneButton=false)
    Page.NOW_PLAYING->PageSpec(Title("CarPlay Now Playing","CarPlay Now Playing"),strip=true,links=setOf(Page.PROJECTION,Page.HOME,Page.EQUALIZER),titleWidth=1000)
    Page.RADIO->PageSpec(Title("Radio","ラジオ"),strip=true,links=setOf(Page.RADIO_SETTINGS,Page.INTERACTION))
    Page.RADIO_SETTINGS->PageSpec(Title("Radio settings","ラジオ設定"),strip=true,links=setOf(Page.INTERACTION))
    Page.BT_MUSIC->phone(Title("Bluetooth audio","Bluetoothオーディオ"),null,Page.BT_DEVICES,Page.BT_SETTINGS,Page.EQUALIZER)
    Page.BT_DEVICES->phone(Title("Select phone","電話機選択"),TabGroup.PHONE,Page.INTERACTION)
    Page.BT_PHONE->phone(Title("Telephone","電話"),TabGroup.PHONE,Page.INTERACTION)
    Page.BT_CONTACTS->phone(Title("Phone book","電話帳"),TabGroup.PHONE,Page.INTERACTION)
    Page.BT_RECENTS->phone(Title("Call log","履歴"),TabGroup.PHONE,Page.INTERACTION)
    Page.BT_SETTINGS->phone(Title("Phone settings","電話設定"),TabGroup.PHONE,Page.BT_DEVICES,Page.INTERACTION)
    // Another name for EQUALIZER that is never shown itself.
    Page.HEADUNIT_AUDIO->PageSpec(null,header=false,links=setOf(Page.EQUALIZER))
    Page.EQUALIZER->PageSpec(audio,tabs=TabGroup.AUDIO,links=setOf(Page.SOURCE_LEVELS,Page.INTERACTION))
    Page.SOUND_FIELD->PageSpec(audio,tabs=TabGroup.AUDIO,links=setOf(Page.SOURCE_LEVELS))
    Page.SOURCE_LEVELS->PageSpec(Title("Source levels","音量バランス"))
    Page.SUBWOOFER->PageSpec(audio,tabs=TabGroup.AUDIO,links=setOf(Page.DSP_SETTINGS))
    Page.DSP_SETTINGS->PageSpec(Title("DSP controls","DSP設定"),links=setOf(Page.INTERACTION))
    Page.DISPLAY_SETTINGS->PageSpec(Title("Display","ディスプレイ"))
    Page.CONNECTIVITY->PageSpec(Title("Connectivity","接続"),links=setOf(Page.BT_DEVICES,Page.PHONE_LINK))
    Page.CLIMATE->PageSpec(Title("Climate","エアコン"))
    Page.SETTINGS->PageSpec(Title("Settings","設定"),links=setOf(Page.EQUALIZER,Page.DISPLAY_SETTINGS,Page.CONNECTIVITY,Page.LAUNCHER_SETTINGS))
    Page.LAUNCHER_SETTINGS->PageSpec(Title("Launcher settings","ランチャー設定"),links=setOf(Page.DIAGNOSTICS,Page.INTERACTION),titleSize=36f)
    Page.VEHICLE_SETTINGS->PageSpec(audio,tabs=TabGroup.AUDIO,links=setOf(Page.SOURCE_LEVELS))
    Page.DIAGNOSTICS->PageSpec(Title("Diagnostics","診断"))
    // The action screen supplies its own title.
    Page.INTERACTION->PageSpec(null,upperCaseTitle=true,titleWidth=1000,titleSize=36f,phoneButton=false)
} }

val Page.spec:PageSpec get()=specs.getValue(this)

/** Inventory of in-app routes, derived from each page's [PageSpec]. Android settings, dialogs and launched apps are external. */
object NavigationInventory {
    val audioTabs=TabGroup.AUDIO.pages.toSet()
    val phoneTabs=TabGroup.PHONE.pages.toSet()
    val routes:Map<Page,Set<Page>> = Page.entries.associateWith { from -> buildSet {
        val spec=from.spec
        spec.links.forEach { add(canonical(it)) }
        spec.tabs?.let { addAll(it.pages) }
        if(spec.strip) add(Page.HOME)
        if(spec.header) { add(Page.DIAGNOSTICS); if(spec.phoneButton) add(Page.PHONE_LINK) }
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
