package dev.crown.headunit.media

enum class ContactSyncPolicy(val label:String) {
    MANUAL("Manual"), WHEN_EMPTY("When no contacts are saved"), EACH_CONNECTION("Each connection");
    companion object { fun parse(value:String?)=entries.firstOrNull { it.name==value } ?: MANUAL }
}

/** User choices belong to one phone; a transfer cannot erase saved favorites or slots. */
data class PhoneContactBook(val favorites:List<Contact> = emptyList(),val speedDial:Map<Int,Contact> = emptyMap(),
    val syncPolicy:ContactSyncPolicy=ContactSyncPolicy.MANUAL) {
    fun favorite(number:String)=favorites.any { key(it.number)==key(number) && key(number)!=null }
    fun toggle(contact:Contact):PhoneContactBook? {
        val number=key(contact.number) ?: return null
        if(favorite(number))return copy(favorites=favorites.filter { key(it.number)!=number })
        if(favorites.size>=100)return null
        return copy(favorites=favorites+contact.copy(name=contact.name.take(256),number=number))
    }
    fun assign(slot:Int,contact:Contact?):PhoneContactBook? {
        if(slot !in 1..9)return null
        if(contact==null)return copy(speedDial=speedDial-slot)
        val number=key(contact.number) ?: return null
        return copy(speedDial=speedDial+(slot to contact.copy(name=contact.name.take(256),number=number)))
    }
    fun slot(number:String)=speedDial.entries.firstOrNull { key(it.value.number)==key(number) && key(number)!=null }?.key
    fun reconcile(contacts:List<Contact>):PhoneContactBook {
        val known=contacts.mapNotNull { c -> key(c.number)?.let { it to c.name.trim().take(256) } }
            .groupBy({it.first},{it.second}).mapValues { (number,names) ->
                names.filter { it.isNotBlank() }.distinct().singleOrNull()?.let { Contact(it,number) }
            }
        fun refresh(c:Contact)=known[key(c.number)] ?: c
        return copy(favorites=favorites.map(::refresh),speedDial=speedDial.mapValues { refresh(it.value) })
    }
    companion object {
        fun key(number:String):String?=number.takeIf { it.length in 1..64 && it.all { c -> c in "0123456789+*# ()-" } }
            ?.filter { it in "0123456789+*#" }?.takeIf { it.isNotBlank() }
    }
}

/** One attempt per live phone connection. Calls and a manual transfer defer the attempt. */
class AutomaticContactSync {
    private var owner:String?=null
    private var attempted=false
    fun observe(address:String?,linked:Boolean) {
        val next=address.takeIf { linked }
        if(owner!=next) { owner=next; attempted=false }
    }
    fun request(policy:ContactSyncPolicy,hasContacts:Boolean,busy:Boolean,calling:Boolean):String? {
        if(owner==null || attempted || busy || calling || policy==ContactSyncPolicy.MANUAL ||
            policy==ContactSyncPolicy.WHEN_EMPTY && hasContacts)return null
        attempted=true
        return owner
    }
    fun forget(address:String) { if(owner==address) { owner=null; attempted=false } }
    fun started(address:String) { if(owner==address)attempted=true }
}
