package io.github.raster0x2a.ringsynclink

enum class VideoMode(val title:String,val value:Int) {
    WRIST("手首スワイプ",1), OFF("手首スワイプをオフ",0);
    fun packet(device:Byte,seq:Byte)=RingData.packet(device,seq,1,44,byteArrayOf(value.toByte()))
}

class VideoSession(val mode:VideoMode) {
    var failed=false;private set
    var pending=true;private set
    private var ack:Int?=null
    fun written(ok:Boolean){
        if(!pending)return
        pending=false
        failed=!ok
    }
    fun receive(v:ByteArray):String?{
        if(failed || ack!=null || v.size<11 || v[0].toInt()!=0 || (v[4].toInt() and 15)!=4 ||
            v[5].toInt()!=44 || v[8].toInt()!=1 || v[9].toInt()!=0)return null
        ack=v[10].toInt() and 255
        return "2C / %02X".format(ack)
    }
    fun status():String {
        val state=when{
            failed->"書込失敗 · 再設定してください"
            pending->"送信中"
            ack==null->"書込済み · 応答未確認"
            ack==1->"応答あり"
            else->"応答を確認してください"
        }
        return mode.title+" · "+state+"\\n2C → "+mode.value+"   ACK "+(ack?.let{"%02X".format(it)}?:"—")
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
