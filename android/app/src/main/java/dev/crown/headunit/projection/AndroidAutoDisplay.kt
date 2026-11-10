package dev.crown.headunit.projection

/** AA encodes a canonical 720p frame and reserves symmetric margins for our climate strip. */
data class AndroidAutoDisplay(val width:Int=1280,val height:Int=632) {
    init { require(width==1280 && height in 480..720 && height%2==0) }
    val codedHeight=720
    val heightMargin get()=codedHeight-height
    val topMargin get()=heightMargin/2
    fun touch(x:Float,y:Float,viewWidth:Int,viewHeight:Int):Pair<Float,Float> {
        require(viewWidth>0 && viewHeight>0)
        return (x*width/viewWidth).coerceIn(0f,width-1f) to
            (y*height/viewHeight+topMargin).coerceIn(topMargin.toFloat(),(topMargin+height-1).toFloat())
    }
}
