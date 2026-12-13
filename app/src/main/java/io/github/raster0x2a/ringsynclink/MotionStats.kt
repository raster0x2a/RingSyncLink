package io.github.raster0x2a.ringsynclink

import java.util.Locale
import kotlin.math.abs

// Type 144 reports processed motion, not acceleration in calibrated units.
class MotionStats {
    private class Segment{
        var count=0
        private var previous:IntArray?=null
        private val change=LongArray(3)
        private val low=IntArray(3){Int.MAX_VALUE}
        private val high=IntArray(3){Int.MIN_VALUE}
        fun accept(v:IntArray){
            for(i in 0..2){
                low[i]=minOf(low[i],v[i]);high[i]=maxOf(high[i],v[i])
                previous?.let{change[i]+=abs(v[i]-it[i]).toLong()}
            }
            previous=v;count++
        }
        fun describe():String{
            if(count==0)return "0件"
            val ranges=(0..2).joinToString(" / "){"${low[it]}〜${high[it]}"}
            val mean=if(count<2)"—" else change.joinToString(" / "){String.format(Locale.US,"%.1f",it.toDouble()/(count-1))}
            return "${count}件\n範囲 $ranges\n平均変化 $mean"
        }
    }
    private val halves=Array(2){Segment()}
    fun add(ms:Long,payload:ByteArray){
        if(ms !in 0L..9999L || payload.size!=6)return
        val values=IntArray(3){i->(payload[2*i].toInt() and 255) or (payload[2*i+1].toInt() shl 8)}
        halves[if(ms<5000)0 else 1].accept(values)
    }
    fun describe()="速度 / X / Y\n前半  "+halves[0].describe()+"\n後半  "+halves[1].describe()
}
