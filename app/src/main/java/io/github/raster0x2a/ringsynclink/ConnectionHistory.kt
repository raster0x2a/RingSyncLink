package io.github.raster0x2a.ringsynclink

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class SessionEnd(val label:String){
    LIVE("計測中"), STOP("停止"), SWITCH("接続先変更"), DESTROY("サービス終了"), LOST("中断・最終記録まで")
}

// Wall time is for display only. All durations come from elapsedRealtime.
data class ConnectionSample(
    val began:Long, val saved:Long, val elapsed:Long, val connected:Long,
    val drops:Int, val longest:Long, val end:SessionEnd
){
    fun encode()=listOf(began,saved,elapsed,connected,drops,longest,end.name).joinToString(",")
    fun summary():String{
        val fmt=SimpleDateFormat("MM/dd HH:mm:ss",Locale.JAPAN)
        fun duration(ms:Long)="%02d:%02d:%02d".format(Locale.US,ms/3600000,ms/60000%60,ms/1000%60)
        val rate=if(elapsed==0L)"—" else "%.2f%%".format(Locale.US,100.0*connected/elapsed)
        return "${fmt.format(Date(began))} ～ ${fmt.format(Date(saved))}\n"+
            "${end.label}　接続率 $rate　切断 ${drops}回\n"+
            "稼働 ${duration(elapsed)}　接続 ${duration(connected)}\n"+
            "最長連続 ${duration(longest)}　未接続 ${duration(elapsed-connected)}"
    }
    companion object {
        fun decode(raw:String):ConnectionSample?=runCatching{
            val f=raw.split(',')
            require(f.size==7)
            val v=ConnectionSample(f[0].toLong(),f[1].toLong(),f[2].toLong(),f[3].toLong(),
                f[4].toInt(),f[5].toLong(),SessionEnd.valueOf(f[6]))
            require(v.began>=0 && v.saved>=0 && v.drops>=0 && v.connected in 0..v.elapsed && v.longest in 0..v.connected)
            v
        }.getOrNull()
    }
}

object ConnectionHistory {
    const val LIMIT=14
    fun rows(stored:String)=stored.lineSequence().mapNotNull{ConnectionSample.decode(it)}.take(LIMIT).toList()
    fun archive(stored:String,sample:ConnectionSample):String{
        val finished=if(sample.end==SessionEnd.LIVE)sample.copy(end=SessionEnd.LOST) else sample
        return (listOf(finished)+rows(stored)).take(LIMIT).joinToString("\n"){it.encode()}
    }
    fun sample(began:Long,wall:Long,start:Long,now:Long,up:Long,current:Long,drops:Int,best:Long,end:SessionEnd):ConnectionSample{
        val elapsed=(now-start).coerceAtLeast(0)
        val connected=(up+current).coerceIn(0,elapsed)
        return ConnectionSample(began,wall,elapsed,connected,drops,maxOf(current,best).coerceIn(0,connected),end)
    }
}
