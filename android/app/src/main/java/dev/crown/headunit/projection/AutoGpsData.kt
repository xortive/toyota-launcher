package dev.crown.headunit.projection

/** GPS speed is not a verified vehicle driving-status source. */
object AutoGpsData {
    fun supported(permission:Boolean,providerEnabled:Boolean)=if(permission && providerEnabled)intArrayOf(1,10,21) else intArrayOf(10)
    fun fix(latitude:Double,longitude:Double,elapsedNanos:Long,nowNanos:Long,mocked:Boolean)=
        !mocked && latitude.isFinite() && latitude in -90.0..90.0 && longitude.isFinite() && longitude in -180.0..180.0 &&
            elapsedNanos>0 && nowNanos>=elapsedNanos && nowNanos-elapsedNanos<=10_000_000_000L
}
data class AutoGpsSatellite(val prn:Int,val snr:Float,val used:Boolean,val azimuth:Float,val elevation:Float)
data class AutoGpsSatellites(val prns:IntArray,val snrs:FloatArray,val used:BooleanArray,val azimuths:FloatArray,val elevations:FloatArray) {
    val count get()=prns.size
    val usedCount get()=used.count { it }
    companion object {
        fun from(values:Sequence<AutoGpsSatellite>):AutoGpsSatellites {
            val valid=values.filter { it.prn in 1..512 && it.snr.isFinite() && it.snr in 0f..100f &&
                it.azimuth.isFinite() && it.azimuth>=0 && it.azimuth<360 && it.elevation.isFinite() && it.elevation in -90f..90f }
                .distinctBy { it.prn }.take(256).toList()
            return AutoGpsSatellites(valid.map { it.prn }.toIntArray(),valid.map { it.snr }.toFloatArray(),
                valid.map { it.used }.toBooleanArray(),valid.map { it.azimuth }.toFloatArray(),valid.map { it.elevation }.toFloatArray())
        }
    }
}
