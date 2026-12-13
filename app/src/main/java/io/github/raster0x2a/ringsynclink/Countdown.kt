package io.github.raster0x2a.ringsynclink

// Elapsed time includes deep sleep. Never carry it across a device restart.
data class Countdown(val due:Long,val count:Int){
    init{require(due>0 && count in 1..30)}
    fun remainingSeconds(now:Long)=((due-now).coerceAtLeast(0)+999)/1000
    fun deliver(now:Long,scheduled:Long)=scheduled==due && now-due in 0L..90000L
    companion object{
        fun after(now:Long,minutes:Int,count:Int):Countdown{
            require(now>=0 && minutes in 1..1440)
            return Countdown(Math.addExact(now,minutes*60000L),count)
        }
        fun mergedCount(remaining:Int,incoming:Int)=maxOf(remaining,incoming)
    }
}
