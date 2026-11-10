package dev.crown.headunit.media

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.Locale

/** FYT dates contain yyyyMMddHHmmss with optional separators; no timezone is reported. */
object PhoneHistory {
    private val format=DateTimeFormatter.ofPattern("uuuuMMddHHmmss",Locale.ROOT).withResolverStyle(ResolverStyle.STRICT)
    fun timestamp(value:String):LocalDateTime? {
        if(!value.matches(Regex("[0-9/ :\\-]{14,32}")))return null
        val digits=value.filter { it in '0'..'9' }
        if(digits.length!=14)return null
        return runCatching { LocalDateTime.parse(digits,format) }.getOrNull()
    }
    fun newestFirst(calls:List<RecentCall>)=calls.sortedWith(compareByDescending { timestamp(it.date) })
    fun callerNames(contacts:List<Contact>)=contacts.mapNotNull { c -> PhoneContactBook.key(c.number)?.let { it to c.name.trim() } }
        .groupBy({it.first},{it.second}).mapValues { (_,names) -> names.filter { it.isNotBlank() }.distinct().singleOrNull() }
}
