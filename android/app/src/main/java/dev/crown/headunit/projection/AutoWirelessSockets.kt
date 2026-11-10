package dev.crown.headunit.projection

import java.net.Socket

/** Owner-serialized TCP handover. Discovery can stage a candidate without taking GAL ownership. */
class AutoWirelessSockets {
    var current:Socket?=null;private set
    var candidate:Socket?=null;private set
    var staging=false;private set
    val accepting get()=if(staging)candidate else current
    fun begin():Boolean {
        if(staging || current==null || current!!.isClosed)return false
        staging=true;return true
    }
    fun accept(socket:Socket):Boolean {
        // During handover the still-connected old peer cannot claim the new slot.
        if(socket.isClosed || accepting!=null || staging && socket.inetAddress==current?.inetAddress) {
            runCatching {socket.close()};return false
        }
        if(staging)candidate=socket else current=socket
        return true
    }
    fun commit(retired:Boolean):Boolean {
        val next=candidate ?: return false
        // A clean callback without actual old transport closure is insufficient.
        if(!staging || !retired || current?.isClosed!=true || next.isClosed)return false
        current=next;candidate=null;staging=false;return true
    }
    fun rollback():Boolean {
        val clean=runCatching {candidate?.close()}.isSuccess
        if(clean) {candidate=null;staging=false}
        return clean
    }
    fun clear():Boolean {
        val old=runCatching {current?.close()}.isSuccess
        val next=runCatching {candidate?.close()}.isSuccess
        if(old && next) {current=null;candidate=null;staging=false}
        return old && next
    }
}
