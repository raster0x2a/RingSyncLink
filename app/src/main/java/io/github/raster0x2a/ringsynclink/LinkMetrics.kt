package io.github.raster0x2a.ringsynclink

enum class LinkProfile(val title:String,val rssi:Long,val battery:Long,val retryLimit:Int){
    STANDARD("標準",60000,900000,30),
    ECO("省電力",180000,1800000,60),
    FAST("高応答",30000,600000,15)
}

class LinkMetrics{
    private var downAt:Long?=null
    private val reasons=linkedMapOf<String,Int>()
    private val samples=ArrayDeque<Long>()
    fun reset(){downAt=null;reasons.clear();samples.clear()}
    fun failed(reason:String,ready:Boolean,now:Long){
        val group=when{
            "Bluetooth" in reason->"Bluetoothオフ"
            "電波" in reason || "RSSI" in reason->"電波確認"
            "書込" in reason->"書き込み"
            "F618" in reason || "サービス" in reason->"サービス検出"
            "タイムアウト" in reason->"応答待ち"
            "GATT" in reason->"GATT切断・接続失敗"
            else->"その他"
        }
        reasons[group]=(reasons[group]?:0)+1
        if(ready && downAt==null)downAt=now
    }
    fun recovered(now:Long):Long?{
        val elapsed=now-(downAt?:return null)
        downAt=null
        if(elapsed<0)return null
        if(samples.size>=100)samples.removeFirst()
        samples.addLast(elapsed)
        return elapsed
    }
    fun report(now:Long)=buildString{
        appendLine("今回の接続管理 · 再試行のきっかけ")
        appendLine(reasons.entries.joinToString("　"){"${it.key} ${it.value}件"}.ifEmpty{"なし"})
        downAt?.let{appendLine("再接続待ち ${(now-it)/1000}秒")}
        if(samples.isNotEmpty()){
            val sorted=samples.sorted()
            appendLine("復帰 ${sorted.size}回（直近100回まで）")
            append("平均 %.1f秒　最長 %.1f秒".format(sorted.average()/1000,sorted.last()/1000.0))
        }
    }
}
