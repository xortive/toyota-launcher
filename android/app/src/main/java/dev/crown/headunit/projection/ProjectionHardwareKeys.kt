package dev.crown.headunit.projection

/** Recovered from OEM f.c.a and CarLinkService system module 0 / field 133. */
object ProjectionHardwareKeys {
    data class Command(val code:Int,val values:List<Int>)
    data class Action(val commands:List<Command>,val showProjection:Boolean=false)

    fun fromAndroid(key:Int):Int?=when(key) {
        87->4097; 88->4098; 5->4099; 6->4100; 576,231->4101
        126->4102; 127->4103; 85->4104; 550->4105; 551->4106
        547->4107; 575->4108; 574->4109; 588->4110; 587->4111
        else->null // Volume, power, Home and Back remain Android/headunit controls.
    }

    fun action(key:Int,calling:Boolean=false,voiceActive:Boolean=false,showingProjection:Boolean=true):Action? {
        if(calling && key !in setOf(4099,4100,4108,4109,4110,4111))return null
        fun single(code:Int,vararg values:Int)=Action(listOf(Command(code,values.toList())))
        fun pulse(code:Int,value:Int)=Action(listOf(Command(code,listOf(value)),Command(code,listOf(0))))
        return when(key) {
            4097->single(207,4); 4098->single(207,5)
            4099->pulse(208,1); 4100->if(calling)pulse(208,3) else null
            4101->Action(listOf(Command(205,listOf(if(voiceActive)1 else 0))),!showingProjection)
            4102->single(207,1); 4103->single(207,2); 4104->single(207,3)
            4105->single(203,3,-1); 4106->single(203,3,1)
            4107->Action(listOf(Command(203,listOf(2,1)),Command(203,listOf(2,0))))
            4108,4110->if(calling)pulse(208,1) else single(207,if(key==4108)5 else 4)
            4109,4111->if(calling)pulse(208,3) else single(207,if(key==4109)4 else 5)
            4112->Action(listOf(Command(203,listOf(0,1)),Command(203,listOf(0,0))))
            else->null
        }
    }
}
