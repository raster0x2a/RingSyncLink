package io.github.raster0x2a.ringsynclink

import java.time.*
import java.time.format.DateTimeFormatter

data class Reading(val time:Long,val value:Int)
object History {
    fun decode(raw:String):List<Reading> = raw.split(';').mapNotNull{
        val time=it.substringBefore(':').toLongOrNull()?:return@mapNotNull null
        val value=it.substringAfter(':',"").toIntOrNull()?:return@mapNotNull null
        if(time>0 && value in 1..254) Reading(time,value) else null
    }.takeLast(500)
    fun append(raw:String,r:Reading)=(decode(raw)+r).takeLast(500).joinToString(";"){"${it.time}:${it.value}"}
}

data class Night(val start:Long,val end:Long,val deep:Long,val light:Long,val movement:Long){
    fun describe(zone:ZoneId=ZoneId.systemDefault()):String{
        val from=Instant.ofEpochSecond(start).atZone(zone)
        val until=Instant.ofEpochSecond(end).atZone(zone)
        val minutes=(deep+light)/60
        return from.format(DateTimeFormatter.ofPattern("M/d HH:mm"))+" 〜 "+until.format(DateTimeFormatter.ofPattern("HH:mm"))+
            "\n睡眠 "+minutes/60+"時間"+minutes%60+"分  ·  深い "+deep/60+"分  ·  浅い "+light/60+"分  ·  体動 "+movement/60+"分"
    }
}

class SleepData {
    private val changes=sortedMapOf<Long,Int>()
    var lastCount=0;private set
    fun clear(){changes.clear();lastCount=0}
    fun accept(p:ByteArray,now:Long):Boolean{
        lastCount=0
        if(p.size<3)return false
        val pages=p[2].toInt() and 255
        if(pages==0)return p.size==3
        if(p.size<4+76*(pages-1))return false
        // Only accept a compact final block when it ends precisely at the last item.
        val finalCount=p[3+76*(pages-1)].toInt() and 255
        if(p.size!=3+76*pages && p.size!=4+76*(pages-1)+5*finalCount)return false
        val incoming=mutableMapOf<Long,Int>()
        for(i in 0 until pages){
            val base=3+76*i
            val n=p[base].toInt() and 255
            if(n>15)return false
            for(j in 0 until n){
                val off=base+1+j*5
                val type=p[off].toInt()
                var time=0L
                for(k in 1..4)time=time or ((p[off+k].toLong() and 255L) shl (8*(k-1)))
                if(type !in 1..5 || time !in 946684800L..(now+300))return false
                incoming[time]=type
            }
        }
        lastCount=incoming.size
        changes.putAll(incoming)
        while(changes.size>8192)changes.remove(changes.firstKey())
        return true
    }
    fun nights():List<Night>{
        val result=mutableListOf<Night>()
        var start=0L;var prev=0L;var stage=0
        var deep=0L;var light=0L;var movement=0L
        for((t,type) in changes){
            if(type==1 || t-start>86400L){
                start=0L;stage=0
            }
            if(start==0L && type!=4){
                start=t;deep=0;light=0;movement=0
            }
            when(stage){
                1,3->light+=t-prev
                2->deep+=t-prev
                5->movement+=t-prev
            }
            if(type==4){
                if(start>0 && deep+light>=60)result.add(Night(start,t,deep,light,movement))
                start=0L
            }
            stage=type;prev=t
        }
        return result.takeLast(14).reversed()
    }
}

data class ReadingSummary(val count:Int,val min:Int,val max:Int,val mean:Double,val median:Double)
fun summarizeReadings(data:List<Reading>,now:Long,window:Long):ReadingSummary?{
    require(window>=0)
    val values=data.filter{it.time in (now-window)..now}.map{it.value}.sorted()
    if(values.isEmpty())return null
    return ReadingSummary(values.size,values.first(),values.last(),values.average(),
        (values[(values.size-1)/2]+values[values.size/2])/2.0)
}
