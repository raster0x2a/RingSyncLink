package io.github.raster0x2a.ringsynclink

import java.time.*
import java.time.format.DateTimeFormatter

// Monday is bit 0. A zero mask denotes a one-off local date and time.
data class AlarmRule(val id:String,val date:LocalDate,val time:LocalTime,val days:Int,val count:Int,val enabled:Boolean=true){
    init{require(days in 0..127 && count in 1..30)}
    fun next(after:Long, zone:ZoneId=ZoneId.systemDefault()):Long?{
        if(!enabled)return null
        val today=Instant.ofEpochMilli(after).atZone(zone).toLocalDate()
        val first=maxOf(date,today)
        for(offset in 0L..7L){
            val d=first.plusDays(offset)
            if(days==0 && d!=date)return null
            if(days!=0 && days and (1 shl (d.dayOfWeek.value-1))==0)continue
            val at=d.atTime(time).atZone(zone).toInstant().toEpochMilli()
            if(at>after)return at
        }
        return null
    }
    fun describe():String{
        val whenText=when(days){
            0->date.toString()
            31->"平日"
            127->"毎日"
            96->"土日"
            else->"月火水木金土日".filterIndexed{i,_->days and (1 shl i)!=0}
        }
        return time.format(DateTimeFormatter.ofPattern("HH:mm"))+"  ·  "+whenText+"  ·  "+count+"回"
    }
}

fun alarmCountdown(remaining:Long):String{
    if(remaining<60000)return "次のアラームまで1分未満"
    val minutes=remaining/60000
    return buildString {
        append("次のアラームまであと")
        if(minutes>=1440)append("${minutes/1440}日")
        if(minutes%1440>=60)append("${minutes/60%24}時間")
        if(minutes%60!=0L)append("${minutes%60}分")
    }
}
