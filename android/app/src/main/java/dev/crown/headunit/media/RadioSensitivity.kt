package dev.crown.headunit.media

data class RadioSensitivity(val fm:Int=18,val fmMin:Int=0,val fmMax:Int=100,val am:Int=22,val amMin:Int=0,val amMax:Int=100) {
    companion object {
        fun parse(value:String):RadioSensitivity {
            val numbers=value.trim().split(Regex("\\s+")).mapNotNull { it.toIntOrNull() }
            if(numbers.size!=6 || numbers[1]>numbers[0] || numbers[0]>numbers[2] || numbers[4]>numbers[3] || numbers[3]>numbers[5]) return RadioSensitivity()
            return RadioSensitivity(numbers[0],numbers[1],numbers[2],numbers[3],numbers[4],numbers[5])
        }
    }
}
