package io.github.raster0x2a.ringsynclink

object DeviceInfo {
    val requests=mapOf(2 to "ファームウェア",22 to "対応機能",106 to "アラーム A",166 to "アラーム B")
    val delays=listOf(0,150,300,500,800)
    private val features=listOf(
        1 to "SpO₂",5 to "24時間睡眠",10 to "心拍ボタン",16 to "ゲーム",
        20 to "ジェスチャー",21 to "HRV",22 to "温度",23 to "自動SpO₂",
        24 to "通知",25 to "タッチ",26 to "音楽操作",27 to "着信",28 to "左右の手")
    fun describe(code:Int,p:ByteArray):String{
        return when(code){
            2->{
                if(p.size<6 || (p[0].toInt()==12 && p.size<7))return "形式未確認（${p.size} B）"
                val high=if(p[0].toInt()==12)(p[6].toInt() and 255) shl 8 else 0
                val family=high+(p[1].toInt() and 255)
                family.toString()+"."+p.slice(2..5).joinToString("."){(it.toInt() and 255).toString()}
            }
            22->{
                if(p.size!=4 && p.size!=8)return "形式未確認（${p.size} B）"
                val names=features.filter{(bit,_)->p[bit/8].toInt() and (1 shl (bit%8))!=0}.map{it.second}
                val flags=p.take(4).joinToString(" "){"%02X".format(it)}
                flags+"\n"+names.joinToString("、").ifEmpty{"既知のフラグなし"}
            }
            106,166->"応答あり（${p.size} B）"
            else->"未対応"
        }
    }
    fun motion(p:ByteArray):String{
        if(p.size!=6)return "形式未確認（${p.size} B）"
        fun signed(i:Int)=((p[i].toInt() and 255) or (p[i+1].toInt() shl 8)).toShort().toInt()
        return "速度 ${signed(0)}   X ${signed(2)}   Y ${signed(4)}"
    }
    fun testPacket(device:Byte,code:Int,value:Int):ByteArray{
        require(code in listOf(11,170,143) && value in 0..1)
        return RingData.packet(device,0,1,code,byteArrayOf(value.toByte()))
    }
}
