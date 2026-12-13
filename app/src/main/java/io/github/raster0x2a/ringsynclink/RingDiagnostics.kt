package io.github.raster0x2a.ringsynclink

object RingDiagnostics {
    val standard=linkedMapOf(0x2a26 to "FW リビジョン",0x2a27 to "HW リビジョン",
        0x2a28 to "ソフトウェア",0x2a24 to "モデル",0x2a29 to "製造元")
    val tags=setOf(2,22,23)
    val titles=standard + mapOf(9 to "一括同期",23 to "ハードウェア情報") + DeviceInfo.requests
    private fun Byte.u()=toInt() and 255
    private fun ByteArray.word(i:Int)=this[i].u()+256*this[i+1].u()

    // Only extract device metadata. Unknown records can contain private history.
    fun mixed(p:ByteArray):Map<Int,ByteArray>? {
        if(p.size<3)return null
        var pos=3
        val result=linkedMapOf<Int,ByteArray>()
        repeat(p[2].u()){
            if(pos+3>p.size)return null
            val length=p.word(pos)
            if(length<3 || pos+length>p.size)return null
            val tag=p[pos+2].u()
            if(tag in tags && length>3)result[tag]=p.copyOfRange(pos+3,pos+length)
            pos+=length
        }
        if((pos until p.size).any{p[it].u()!=0})return null
        return result
    }
    fun describe(code:Int,p:ByteArray):String {
        if(code==23){
            if(p.size!=16)return "形式未確認（${p.size} B）"
            val size=p.word(8)
            return "16 B 受信"+if(size in 1..65534)" · OTAパケット長候補 $size B" else ""
        }
        if(code==2){
            if(p.size<6 || p[0].u() !in listOf(6,12) || (p[0].u()==12 && p.size<7))
                return "形式未確認（${p.size} B）"
            return DeviceInfo.describe(code,p)+"\nHW ID ${p[2].u()} · コード ID ${p[3].u()}"
        }
        return DeviceInfo.describe(code,p)
    }
    fun standardText(p:ByteArray):String {
        val value=p.decodeToString().trimEnd('\u0000').trim()
        if(value.isEmpty())return "空の応答"
        if(!Regex("""[\p{L}\p{N} ._()/+,-]{1,64}""").matches(value) ||
            Regex("""(?i)([a-f0-9]{2}[- ]?){6}|[0-9]{10}""").containsMatchIn(value))
            return "非表示（${p.size} B）"
        return value
    }
}
