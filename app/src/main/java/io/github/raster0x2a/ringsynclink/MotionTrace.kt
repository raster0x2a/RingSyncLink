package io.github.raster0x2a.ringsynclink

import java.io.*
import java.util.Locale
import kotlin.math.abs

// Times are relative to the stream request, measured on the receiving phone.
class MotionTrace(val label:String,val created:Long){
    data class Point(val ms:Int,val values:IntArray)
    val points=ArrayList<Point>()
    var interrupted=false
    var invalid=0;private set
    init{require(label in labels)}
    fun add(ms:Long,p:ByteArray){
        if(ms !in 0L until 12000L)return
        if(p.size!=6 || points.size>=LIMIT || ms<(points.lastOrNull()?.ms?:0)){invalid++;return}
        points.add(Point(ms.toInt(),IntArray(3){i->
            (p[i*2].toInt() and 255) or (p[i*2+1].toInt() shl 8)
        }))
    }
    fun rate():String{
        if(points.size<2)return "—"
        val span=points.last().ms-points.first().ms
        return if(span<=0)"—" else "%.1f".format(Locale.US,(points.size-1)*1000.0/span)
    }
    fun stats():String{
        val sum=LongArray(4)
        val n=IntArray(4)
        var gaps=0
        for(i in 1 until points.size){
            val a=points[i-1];val b=points[i]
            if(b.ms-a.ms>200){gaps++;continue}
            val t=trial(b.ms)
            if(t<0 || trial(a.ms)!=t)continue
            for(k in 0..2)sum[t]+=abs(b.values[k]-a.values[k])
            n[t]++
        }
        val means=(0..3).joinToString("  /  "){
            if(n[it]<4)"—" else "%.1f".format(Locale.US,sum[it].toDouble()/n[it])
        }
        return "平均変化量  ·  静止 / 1 / 2 / 3\n$means\n200 ms超の受信間隔 $gaps 件  ·  除外 $invalid 件"
    }
    fun bytes():ByteArray{
        val buffer=ByteArrayOutputStream()
        DataOutputStream(buffer).use{d->
            d.writeUTF(label);d.writeLong(created);d.writeBoolean(interrupted)
            d.writeInt(invalid);d.writeInt(points.size)
            for(p in points){d.writeShort(p.ms);for(v in p.values)d.writeShort(v)}
        }
        return buffer.toByteArray()
    }
    fun csv(out:Writer,id:Int){
        if(id==1)out.write("session,gesture,interrupted,elapsed_ms,phase,trial,speed,x,y\r\n")
        for(p in points){
            val t=trial(p.ms)
            val phase=when{t<0->"rest";t==0->"baseline";else->"cue"}
            out.write("$id,$label,$interrupted,${p.ms},$phase,${t.coerceAtLeast(0)},${p.values.joinToString(",")}\r\n")
        }
    }
    companion object{
        const val LIMIT=2400
        val labels=listOf("上スワイプ","下スワイプ","左スワイプ","右スワイプ","手首をひねる","時計回り","反時計回り","指タップ","指をつまむ","手を振る","静止","歩行","その他")
        fun trial(ms:Int)=when{
            ms<3000->0
            ms>=12000 || ms%3000>=2000->-1
            else->ms/3000
        }
        fun cue(ms:Int,label:String):String{
            if(ms>=12000)return "測定終了"
            val t=trial(ms)
            val left=when{t==0->3000-ms;t<0->3000-ms%3000;else->2000-ms%3000}
            return (when{t==0->"静止";t<0->"休み";else->"$t / 3   $label"})+"   ${(left+999)/1000} 秒"
        }
        fun decode(bytes:ByteArray):MotionTrace=DataInputStream(ByteArrayInputStream(bytes)).use{d->
            val trace=MotionTrace(d.readUTF(),d.readLong())
            trace.interrupted=d.readBoolean()
            trace.invalid=d.readInt()
            val n=d.readInt()
            require(n in 1..LIMIT && d.available()==8*n)
            repeat(n){
                val ms=d.readUnsignedShort()
                require(ms<12000 && ms>=(trace.points.lastOrNull()?.ms?:0))
                trace.points.add(Point(ms,IntArray(3){d.readShort().toInt()}))
            }
            trace
        }
    }
}
