package dev.crown.headunit.ui

import dev.crown.headunit.R
import dev.crown.headunit.model.*
import dev.crown.headunit.navigation.Page

/** Full climate controls: both temperature zones, DUAL, A/C, airflow modes and fan speed. */
class ClimatePage(host:PageHost):CrownPage(host,Page.CLIMATE) {
    private fun act(action:VehicleAction) { host.vehicle.act(action) }
    /** A vehicle control: disabled while the vehicle connection is read-only. */
    private fun control(text:String,x:Int,y:Int,w:Int,h:Int,icon:Int?=null,indicator:Boolean=false,description:String=text,click:()->Unit)=
        button(text,x,y,w,h,icon,indicator,description=description,textSize=null,click=click).apply { isEnabled=host.vehicle.writable }
    override fun header() {
        label(if(japaneseTitles) "外気温" else "Outside",480,9,98,72,if(japaneseTitles) 28f else 26f)
        val outside=AmbientReadout(activity,fonts,210,72)
        surface.place(outside,590,9,210,72)
        renderers.add { outside.celsius=it.outsideCelsius }
    }
    override fun build() {
        temperatureGroup(true,66)
        temperatureGroup(false,726)
        val dual=control("DUAL",66,299,167,116,indicator=true) { act(VehicleAction.Toggle(ToggleControl.DUAL)) }
        val ac=control("A / C",253,299,167,116,indicator=true) { act(VehicleAction.Toggle(ToggleControl.AC)) }
        renderers.add { dual.selectedState=it.dual==true; ac.selectedState=it.ac==true; dual.actionAvailable=host.vehicle.writable && it.dual!=null; ac.actionAvailable=host.vehicle.writable && it.ac!=null }
        val modes=listOf(Airflow.FACE to R.drawable.climate_face,Airflow.FACE_FEET to R.drawable.climate_face_feet,Airflow.FEET to R.drawable.climate_feet,Airflow.FEET_WINDSHIELD to R.drawable.climate_feet_defrost)
        for ((index,entry) in modes.withIndex()) {
            val b=control("",440+index*198,299,178,116,entry.second,description="Airflow ${entry.first.name.lowercase().replace('_',' ')}") { act(VehicleAction.SelectAirflow(entry.first)) }
            renderers.add { b.airflowFeedback(it,entry.first); b.actionAvailable=host.vehicle.airflowWritable }
        }
        surface.place(FanDivider(activity),180,455,920,50)
        for ((index,level) in listOf(1,2,3,4,7).withIndex()) {
            val name=when(level) { 1 -> "LO"; 3 -> "M"; 7 -> "HI"; else -> "" }
            val b=control(name,66+index*234,545,210,105,if(name.isEmpty()) R.drawable.climate_step else null,description="Fan speed $level") { act(VehicleAction.SelectFan(level)) }
            renderers.add { b.selectedState=it.fan==level; b.actionAvailable=host.vehicle.writable && it.fan!=null }
        }
    }
    private fun temperatureGroup(passenger:Boolean,x:Int) {
        val zone=if(passenger) "Passenger" else "Driver"
        val down=control("",x,133,96,106,R.drawable.climate_temperature_down,description="Decrease $zone temperature") { act(VehicleAction.TemperatureStep(passenger,-1)) }
        val display=TemperatureReadout(activity,fonts)
        surface.place(display,x+116,133,264,114)
        val up=control("",x+392,133,96,106,R.drawable.climate_temperature_up,description="Increase $zone temperature") { act(VehicleAction.TemperatureStep(passenger,1)) }
        renderers.add {
            val temp=if(passenger) it.passenger else it.driver
            display.value=TemperatureDisplay.label(activity,temp); display.contentDescription="$zone temperature ${TemperatureDisplay.label(activity,temp)}"
            down.actionAvailable=host.vehicle.writable && temp!=Temperature.Unknown && temp!=Temperature.Low
            up.actionAvailable=host.vehicle.writable && temp!=Temperature.Unknown && temp!=Temperature.High
        }
    }
}
