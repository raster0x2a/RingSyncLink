package io.github.raster0x2a.ringsynclink

enum class Metric(val title:String,val unit:String,val control:Int,val data:Int){
    HEART("心拍数","bpm",24,7),
    OXYGEN("SpO₂","%",20,20),
    HRV("HRV","ms",45,45)
}

private fun Byte.u()=toInt() and 255
data class RingFrame(val device:Byte,val seq:Byte,val code:Int,val payload:ByteArray){
    fun receipt()=RingData.packet(device,seq,4,code,byteArrayOf(1))
    fun level():Int?=if(code==3)payload.firstOrNull()?.u()?.takeIf{it<=100} else null
    fun charging()=code==3 && payload.getOrNull(1)?.u()==1
    fun sample(metric:Metric):Int?{
        if(code!=metric.data||payload.size<8)return null
        val count=payload[2].u()
        if(count==0||payload.size<3+5*count)return null
        if(metric==Metric.OXYGEN){
            if(payload.size!=3+5*count)return null
            for(i in count downTo 1){
                val oxygen=payload[2+5*i].u()
                if(oxygen in 1..100)return oxygen
            }
            return null
        }
        val value=payload[2+5*count].u()
        return value.takeIf{it in 1..254}
    }
}

// F618 short requests and paged live measurements. Only handle the live data
// types used here. Never acknowledge unrelated history, settings or commands.
class RingData {
    companion object {
        fun packet(device:Byte,seq:Byte,cmd:Int,code:Int,body:ByteArray):ByteArray{
            require(body.size<=10)
            return ByteArray(20).apply{
                this[1]=device;this[3]=seq;this[4]=cmd.toByte();this[5]=code.toByte()
                this[8]=body.size.toByte();body.copyInto(this,10)
            }
        }
        fun battery(device:Byte,seq:Byte)=packet(device,seq,3,3,byteArrayOf())
        fun sensor(device:Byte,seq:Byte,m:Metric,on:Boolean):ByteArray{
            val data=ByteArray(if(m==Metric.OXYGEN)5 else 1)
            if(on)data[0]=1
            return packet(device,seq,1,m.control,data)
        }
    }
    val receivingSleep get()=frame?.code==6
    var allowSleep=false
        set(value){
            if(!value && receivingSleep)frame=null
            field=value
        }
    var probe=0
    private var frame:RingFrame?=null
    private var offset=0
    private var page=1
    fun accept(v:ByteArray):RingFrame?{
        if(v.isEmpty())return null
        val start=if(v[0].u()==0){
            if(v.size<10 || (v[4].u() and 15) !in 1..2)return null
            // Single-packet reports and ACKs can arrive between history fragments.
            if(receivingSleep && v[5].u()!=6 && v[2].u()==0)
                return RingData().accept(v)
            frame=null
            val code=v[5].u()
            if(probe!=0){if(code!=probe && !(probe==9 && code in RingDiagnostics.tags))return null}
            else if(code!=3 && code!=4 && !(allowSleep && code==6) && code!=7 && code!=20 && code!=45)return null
            val size=v[8].u()+256*v[9].u()
            val limit=if(probe!=0)4855 else if(code==6)4855 else 128
            if(size !in 1..limit || v[2].u()!=(size+8)/19)return null
            frame=RingFrame(v[1],v[3],code,ByteArray(size))
            page=1;offset=0
            10
        }else{
            if(v[0].u()!=page++){frame=null;return null}
            1
        }
        val f=frame?:return null
        val take=minOf(f.payload.size-offset,20-start)
        if(v.size<start+take){frame=null;return null}
        v.copyInto(f.payload,offset,start,start+take)
        offset+=take
        if(offset!=f.payload.size)return null
        frame=null
        return f
    }
}
