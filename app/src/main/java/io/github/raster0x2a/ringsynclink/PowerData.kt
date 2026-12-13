package io.github.raster0x2a.ringsynclink

data class PowerPoint(val time:Long,val ring:Int,val charging:Boolean,val phone:Int,val plugged:Boolean)
data class Drain(val hours:Double,val loss:Int,val level:Int){
    val rate get()=loss/hours
    val remaining get()=level/rate
}

object PowerData {
    const val DAY=86400000L
    const val GAP=45*60000L
    fun read(raw:String,now:Long):List<PowerPoint> = raw.split(';').mapNotNull{
        val v=it.split(',')
        if(v.size!=5)return@mapNotNull null
        val time=v[0].toLongOrNull()?:return@mapNotNull null
        val ring=v[1].toIntOrNull()?:return@mapNotNull null
        val phone=v[3].toIntOrNull()?:return@mapNotNull null
        if(time !in (now-7*DAY)..now || ring !in 0..100 || phone !in -1..100)return@mapNotNull null
        PowerPoint(time,ring,v[2]=="1",phone,v[4]=="1")
    }.takeLast(720)
    fun append(raw:String,point:PowerPoint):String{
        val rows=read(raw,point.time).toMutableList()
        val prev=rows.lastOrNull()
        if(prev!=null && (prev.time==point.time || prev.time/300000==point.time/300000 &&
            prev.charging==point.charging && prev.plugged==point.plugged && prev.ring==point.ring))rows.removeAt(rows.lastIndex)
        rows.add(point)
        return rows.takeLast(720).joinToString(";"){
            "${it.time},${it.ring},${if(it.charging)1 else 0},${it.phone},${if(it.plugged)1 else 0}"
        }
    }
    // Use only the latest continuous discharge. Never bridge charging or a long disconnect.
    fun drain(data:List<PowerPoint>,phone:Boolean,now:Long):Drain?{
        fun value(p:PowerPoint)=if(phone)p.phone else p.ring
        val last=data.lastOrNull()?:return null
        if(now-last.time !in 0..GAP)return null
        var start=last
        for(p in data.asReversed()){
            if((if(phone)p.plugged else p.charging) || value(p)<0 || value(p)<value(start)
                || start.time-p.time !in 0..GAP || last.time-p.time>DAY)break
            start=p
        }
        val hours=(last.time-start.time)/3600000.0
        val loss=value(start)-value(last)
        if(hours<2.0 || loss<3 || value(last)<0)return null
        return Drain(hours,loss,value(last))
    }
    fun lowDue(p:PowerPoint,threshold:Int,sent:Boolean)=threshold>0 && p.ring<=threshold && !p.charging && !sent
    fun fullDue(p:PowerPoint,previous:Int,sent:Boolean)=p.ring==100 && previous in 0..99 && !sent
}
