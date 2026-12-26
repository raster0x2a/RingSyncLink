package io.github.raster0x2a.ringsynclink

import java.util.UUID

object BatterySync {
    val service=UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb")
    val characteristic=UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb")
    fun standard(v:ByteArray):Int?=v.singleOrNull()?.toInt()?.and(255)?.takeIf{it<=100}
    fun subscription(properties:Int):Int=when{
        properties and 16!=0->1
        properties and 32!=0->2
        else->0
    }
    // The SDK sends this single foreground indication when the app opens.
    fun appOpening(device:Byte,seq:Byte)=RingData.packet(device,seq,1,165,byteArrayOf(1))
    fun pendingRequest(v:ByteArray)=v.size>=10 && when(v[4].toInt()){
        3->v[5].toInt()==3
        1->(v[5].toInt() and 255)==165
        else->false
    }
    fun summary(v:ByteArray):String?{
        if(v.size<10 || v[0].toInt()!=0 || v[5].toInt()!=3)return null
        val kind=v[4].toInt() and 15
        val length=(v[8].toInt() and 255)+256*(v[9].toInt() and 255)
        val label=when{
            kind==4->"ACK（残量なし）"
            kind !in 1..2->"未対応の種別"
            length==0->"空の応答"
            length>128 || (v[2].toInt() and 255)!=(length+8)/19->"分割情報不一致"
            v.size<10+minOf(10,length)->"データ不足"
            else->"データ"
        }
        return "$label · 種別 $kind / 長さ $length / 通番 ${v[3].toInt() and 255}"
    }
}
