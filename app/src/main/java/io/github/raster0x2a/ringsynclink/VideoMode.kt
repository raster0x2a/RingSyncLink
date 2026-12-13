package io.github.raster0x2a.ringsynclink

// K6 gesture and touch settings are mutually exclusive. Clear the other input first.
enum class VideoMode(val title:String,private val target:Int) {
    WRIST("手首スワイプ",44), TOUCH("タッチ",59), OFF("両方オフ",0);

    fun code(step:Int):Int {
        require(step in 0..1)
        val first=if(target==44)59 else 44
        return if(step==0)first else if(first==44)59 else 44
    }
    fun value(step:Int)=if(code(step)==target)1 else 0
    fun packet(device:Byte,seq:Byte,step:Int)=RingData.packet(device,seq,1,code(step),byteArrayOf(value(step).toByte()))
}

class VideoSession(val mode:VideoMode) {
    var step=0;private set
    var failed=false;private set
    val pending get()=!failed && step<2
    private val ack=arrayOfNulls<Int>(2)
    fun written(ok:Boolean){
        if(!pending)return
        if(ok)step++ else failed=true
    }
    fun receive(v:ByteArray):String?{
        if(v.size<11 || v[0].toInt()!=0 || (v[4].toInt() and 15)!=4 ||
            v[8].toInt()!=1 || v[9].toInt()!=0)return null
        val code=v[5].toInt() and 255
        val i=(0..minOf(step,1)).firstOrNull{mode.code(it)==code}?:return null
        if(ack[i]!=null)return null
        ack[i]=v[10].toInt() and 255
        return "%02X / %02X".format(code,ack[i])
    }
    fun status():String {
        val state=when{
            failed->"書込失敗 · 再設定してください"
            pending->"送信中"
            ack.any{it!=null && it!=1}->"応答を確認してください"
            ack.all{it==1}->"応答あり"
            else->"書込済み · 応答未確認"
        }
        val detail=(0..1).joinToString("   "){i->
            "%02X".format(mode.code(i))+" → "+mode.value(i)+"   ACK "+(ack[i]?.let{"%02X".format(it)}?:"—")
        }
        return mode.title+" · "+state+"\n"+detail
    }
}

// Automatic writes are bounded across rapid reconnects. Manual requests take priority.
class VideoRecovery {
    private val attempts=ArrayDeque<Long>()
    fun reset()=attempts.clear()
    fun cooldown(now:Long):Long{
        while(attempts.isNotEmpty() && now-attempts.first()>=120000L)attempts.removeFirst()
        return if(attempts.size<3)0L else 120000L-(now-attempts.first())
    }
    fun take(now:Long):Boolean{
        if(cooldown(now)>0L)return false
        attempts.addLast(now)
        return true
    }
    companion object {
        fun saved(raw:String?):VideoMode?=VideoMode.values().firstOrNull{it.name==raw}
    }
}
