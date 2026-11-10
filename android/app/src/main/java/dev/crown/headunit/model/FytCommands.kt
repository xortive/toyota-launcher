package dev.crown.headunit.model

data class FytCommand(val command: Int, val values: IntArray, val release: IntArray? = null)

/** Profile-specific event mappings recovered in the handoff; no profile changes or serial guesses. */
object FytCommands {
    val isProfiles = setOf(3080631, 3146167)
    val alphardProfiles = setOf(4063687, 4129223, 4719047)
    fun supportsStandard(profile: Int?) = profile in isProfiles
    fun supportsDirectAirflow(profile: Int?) = profile in alphardProfiles
    fun key(key: Int, command: Int = 0) = FytCommand(command, intArrayOf(key, 1), intArrayOf(key, 0))
    fun alphardFrame(key: Int, pressed: Int): IntArray {
        require(key in 26..29 && pressed in 0..1)
        val frame=intArrayOf(0x5a,0xa5,0x02,0x3d,key,pressed,0)
        frame[6]=frame.take(6).sum() and 0xff
        return frame
    }
    fun amplifier(setting: AmpSetting, value: Int): FytCommand {
        require(value in setting.minimum..setting.maximum)
        val parameter = when(setting) {
            AmpSetting.FADE -> 1; AmpSetting.BALANCE -> 2; AmpSetting.BASS -> 4
            AmpSetting.TREBLE -> 5; AmpSetting.MID -> 6; AmpSetting.VOLUME -> 7
        }
        return FytCommand(2, intArrayOf(parameter,value))
    }
    fun action(state: VehicleState, action: VehicleAction, reverseSides: Boolean): FytCommand? {
        if (action is VehicleAction.SelectAirflow) {
            val modeKey=when(action.mode) { Airflow.FACE -> 26; Airflow.FACE_FEET -> 27; Airflow.FEET_WINDSHIELD -> 28; Airflow.FEET -> 29 }
            if (supportsDirectAirflow(state.profileId)) return key(modeKey,33)
            if (supportsStandard(state.profileId)) return null // AirflowSelection sequences confirmed MODE key 36.
            return null
        }
        if (!supportsStandard(state.profileId)) return null
        return when(action) {
            is VehicleAction.TemperatureStep -> {
                require(action.delta == -1 || action.delta == 1)
                val temp=if(action.passenger) state.passenger else state.driver
                if(temp==Temperature.Unknown || (temp==Temperature.Low && action.delta<0) || (temp==Temperature.High && action.delta>0)) null
                else {
                    // FYT zone 1 is the driver/master zone, on the right in this car.
                    val driver=action.passenger == reverseSides
                    key(if(driver) { if(action.delta<0) 2 else 3 } else { if(action.delta<0) 4 else 5 })
                }
            }
            is VehicleAction.FanStep -> {
                require(action.delta == -1 || action.delta == 1)
                state.fan?.let { if(it+action.delta in 0..7) key(if(action.delta<0) 9 else 10) else null }
            }
            is VehicleAction.Toggle -> key(when(action.control) {
                ToggleControl.POWER -> 1; ToggleControl.DUAL -> 16; ToggleControl.FRONT -> 18
                ToggleControl.REAR -> 20; ToggleControl.AUTO -> 21; ToggleControl.AC -> 23; ToggleControl.RECIRCULATION -> 25
            })
            is VehicleAction.AmplifierStep -> state.amplifier.getValue(action.setting).adjusted(action.delta,action.setting)?.let { amplifier(action.setting,it) }
            is VehicleAction.SetAmplifier -> amplifier(action.setting,action.value)
            is VehicleAction.Asl -> FytCommand(2,intArrayOf(3,if(action.enabled) 8 else 1))
            is VehicleAction.SelectFan -> null // Sequenced against confirmed callback 21.
            is VehicleAction.SelectAirflow -> null
        }
    }
}

/** One step at a time; duplicate feedback never advances the sequence. */
class FanSelection {
    var target: Int? = null; private set
    private var sentFrom: Int? = null
    private var direction=0
    fun cancel() { target=null; sentFrom=null }
    fun start(current: Int?, requested: Int): Int? {
        require(requested in 1..7)
        cancel()
        if(current==null || current !in 0..7 || current==requested) return null
        target=requested
        return step(current)
    }
    fun feedback(current: Int?): Int? {
        if(target==null) return null
        if(current==null || current !in 0..7) { cancel(); return null }
        if(current==sentFrom) return null
        val crownHighTransition = (sentFrom == 4 && current == 7 && direction == 1) ||
            (sentFrom == 7 && current == 4 && direction == -1)
        if(current != sentFrom!!+direction && !crownHighTransition) { cancel(); return null }
        if ((current-target!!)*direction > 0) { cancel(); return null }
        if(current==target) { cancel(); return null }
        return step(current)
    }
    private fun step(current: Int): Int {
        direction=if(target!!>current) 1 else -1
        sentFrom=current
        return if(direction>0) 10 else 9
    }
}


/** Crown MODE wraps in this order. Never send another press before confirmed feedback. */
class AirflowSelection {
    var target: Airflow? = null; private set
    private var sentFrom: Airflow? = null
    private var steps = 0
    private val order = listOf(Airflow.FACE, Airflow.FACE_FEET, Airflow.FEET, Airflow.FEET_WINDSHIELD)
    fun cancel() { target = null; sentFrom = null; steps = 0 }
    fun start(current: Airflow?, requested: Airflow): Boolean {
        cancel()
        if (current == null || current == requested) return false
        target = requested; sentFrom = current; steps = 1
        return true
    }
    fun feedback(current: Airflow?): Boolean {
        if (target == null || current == null || current == sentFrom) return false
        val expected = order[(order.indexOf(sentFrom) + 1) % order.size]
        if (current != expected || current == target || steps >= 3) { cancel(); return false }
        sentFrom = current; steps++
        return true
    }
}
