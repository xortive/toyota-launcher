package dev.crown.headunit.media

/** Preserve first-seen order and distinguish a partial transfer from a complete one. */
class BoundedTransfer<T>(private val capacity:Int):Iterable<T> {
    init { require(capacity>0) }
    private val entries=LinkedHashSet<T>()
    var overflowed=false; private set
    val size get()=entries.size
    fun isEmpty()=entries.isEmpty()
    fun isNotEmpty()=entries.isNotEmpty()
    fun add(value:T) {
        if(value in entries)return
        if(entries.size>=capacity)overflowed=true else entries.add(value)
    }
    fun clear() { entries.clear(); overflowed=false }
    override fun iterator():Iterator<T> = entries.iterator()
}
