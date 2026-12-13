package io.github.raster0x2a.ringsynclink

import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale

// Accessed on the main thread. No activity records are persisted.
class LiveSteps {
    private data class Interval(val steps:Long,val meters:Long)
    private val intervals=sortedMapOf<Long,Interval>()
    private var date:LocalDate?=null
    private var zone:ZoneId?=null
    private var updated:Instant?=null
    private var invalid=false
    private val clock=DateTimeFormatter.ofPattern("HH:mm:ss")
    fun clear(){
        intervals.clear()
        updated=null
        invalid=false
    }
    private fun rollover(now:Instant,z:ZoneId){
        val today=now.atZone(z).toLocalDate()
        if(date!=today || zone!=z){
            clear()
            date=today
            zone=z
        }
    }
    private fun ByteArray.le(i:Int,n:Int):Long{
        var result=0L
        for(k in 0 until n)result=result or ((this[i+k].toLong() and 255L) shl (8*k))
        return result
    }
    fun receive(frame:RingFrame,now:Instant=Instant.now(),z:ZoneId=ZoneId.systemDefault()){
        if(frame.code!=4)return
        rollover(now,z)
        val p=frame.payload
        val count=p.getOrNull(2)?.toInt()?.and(255)?:0
        if(count==0 || p.size!=3+20*count){invalid=true;return}
        var accepted=false
        for(i in 0 until count){
            val start=3+20*i
            val t=p.le(start,4)
            if(Instant.ofEpochSecond(t).atZone(z).toLocalDate()!=date || t>now.epochSecond+300)continue
            val steps=p.le(start+4,4)
            val meters=p.le(start+8,3)
            if(steps==0xffffffffL || meters==0xffffffL)continue
            intervals[t]=Interval(steps,meters)
            accepted=true
        }
        invalid=!accepted
        if(accepted)updated=now
    }
    fun summary(now:Instant=Instant.now(),z:ZoneId=ZoneId.systemDefault()):String{
        rollover(now,z)
        if(intervals.isEmpty())return "— 歩    ·    — m"
        return String.format(Locale.JAPAN,"%,d 歩    ·    %,d m",intervals.values.sumOf{it.steps},intervals.values.sumOf{it.meters})
    }
    fun info():String{
        if(invalid)return "データ形式またはリングの日時を確認してください"
        val at=updated?:return "今日の活動データを待っています"
        return "最終受信 "+at.atZone(zone!!).format(clock)+"  ·  "+intervals.size+" 区間"
    }
}
