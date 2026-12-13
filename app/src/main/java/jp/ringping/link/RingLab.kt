package jp.ringping.link

import android.os.SystemClock

class RingLab(private val s:LinkService){
    private var response=RingData()
    private val info=linkedMapOf<Int,String>()
    private val lines=ArrayDeque<String>()
    private var trialNumber=0
    private val events=mutableMapOf<Int,Int>()
    private var start=0L
    private var testCode=0
    private var target=0
    private var stopPending=false
    private var cycle=0L
    private var stats:MotionStats?=null
    private var motionStart=0L
    private var motionCount=0
    private var motionValue=""
    private var stopping=false
    private var stopKey=""
    private var finishBy=0L
    private var readAck=false
    var motionOn=false;private set
    var observing=false
    val busy get()=motionOn || response.probe!=0 || stopPending
    val cooling get()=now()<cycle
    private fun now()=SystemClock.elapsedRealtime()
    private fun note(line:String){
        lines.addFirst(line)
        if(lines.size>100)lines.removeLast()
    }
    fun result(value:String){
        if(trialNumber>0 && value in listOf("短い","変化なし","無振動","その他"))note("#$trialNumber 体感 · $value")
    }
    fun summary()=DeviceInfo.requests.map{(code,title)->"$title  ·  "+(info[code]?:"未照会")}.joinToString("\n")
    fun log()=lines.take(8).joinToString("\n").ifEmpty{"テスト結果は接続中のみ表示します"}
    private fun guide():String{
        if(!motionOn)return ""
        if(stopping)return "停止中"
        val t=now()-motionStart
        return if(t<5000)"静止  あと ${(5000-t+999)/1000} 秒" else "左右に動かす  あと ${(10000-t+999).coerceAtLeast(0)/1000} 秒"
    }
    fun counters()="動き 144  ·  ${motionCount}件  "+guide()+
        "\n"+motionValue+(stats?.let{"\n"+it.describe()}?:"")+"\nジェスチャー 44  ·  ${events[44]?:0}件\nタッチ 59  ·  ${events[59]?:0}件\nセンサー候補 16  ·  ${events[16]?:0}件"
    fun report()="RingPing Link 0.13.0\n"+summary()+"\n"+counters()+"\n"+lines.joinToString("\n")
    private val readEnd=Runnable{
        val code=response.probe
        if(code!=0)info[code]=if(readAck)"ACKのみ、データなし" else "時間切れ"
        response.probe=0
    }
    fun query(code:Int){
        if(code !in DeviceInfo.requests || busy || !s.labReady()){note("照会できません · 接続状態と通信中の処理を確認");return}
        if(!s.labRequest(code)){note("照会を書き込めません");return}
        response=RingData();response.probe=code;readAck=false
        info[code]="受信待ち"
        s.h.postDelayed(readEnd,8000)
    }
    private val cut=object:Runnable{
        override fun run(){
            if(!stopPending)return
            val elapsed=now()-start
            if(elapsed>target+200 || !s.ready || s.alarm.remaining>0){
                stopPending=false;note("停止候補は未送信 · 遅延または中断");return
            }
            if(!s.labWrite(testCode,0)){
                s.h.postDelayed(this,12);return
            }
            note("#$trialNumber 停止候補 · 書込開始差 ${elapsed} ms")
            stopPending=false
        }
    }
    fun trial(code:Int,delay:Int):Boolean{
        if(code !in listOf(170,11) || delay !in DeviceInfo.delays)return false
        val before=now()
        if(busy || cooling || !s.labReady() || !s.labWrite(code,1)){
            note("試行待ち · 通信終了後に数秒空けてください");return false
        }
        testCode=code;target=delay;start=before
        cycle=start+if(code==11)6500 else 2000
        trialNumber++
        note("#$trialNumber "+(if(code==11)"探索" else "単発")+" · "+if(delay==0)"比較用（停止なし）" else "設定 $delay ms")
        if(delay>0){stopPending=true;s.h.postDelayed(cut,(delay-(now()-start)).coerceAtLeast(0))}
        return true
    }
    private val endMotion=Runnable{stopMotion()}
    fun motion(){
        if(busy || !s.labReady() || !s.labWrite(143,1)){note("動作テストを開始できません");return}
        stats=MotionStats();motionStart=now()
        motionOn=true;stopping=false;motionCount=0;motionValue=""
        s.prefs().edit().putBoolean(stopKey,true).apply()
        note("動きの配信を要求 · 10秒")
        s.h.postDelayed(endMotion,10000)
    }
    fun stopMotion(){
        if(!motionOn || stopping)return
        s.h.removeCallbacks(endMotion)
        stopping=true;finishBy=now()+4000
        tryStop()
    }
    private val retryStop=Runnable{tryStop()}
    private fun tryStop(){
        if(!motionOn || !stopping)return
        if(now()>=finishBy){
            stopping=false
            note("停止未確認 · 停止を再試行してください")
            return
        }
        if(!s.labWrite(143,0))s.h.postDelayed(retryStop,100)
    }
    fun written(code:Int,value:Int,status:Int){
        if(code==143 && value==0){
            if(status==0){
                s.prefs().edit().remove(stopKey).apply()
                motionOn=false;stopping=false
                note("動きの停止を書込完了")
            }else s.h.postDelayed(retryStop,100)
        }
        if(status!=0)note("書込失敗 $code · GATT $status")
    }
    fun connected(address:String){
        stopKey="motionStop."+address
        if(s.prefs().getBoolean(stopKey,false)){motionOn=true;stopMotion()}
    }
    fun disconnect(){
        for(r in listOf(cut,endMotion,retryStop,readEnd))s.h.removeCallbacks(r)
        response.probe=0;stopPending=false;testCode=0;motionOn=false;stopping=false
        stats=null;info.clear();events.clear();trialNumber=0;lines.clear();motionCount=0;motionValue="";cycle=0
    }
    fun receive(v:ByteArray){
        if(v.size>=10 && v[0].toInt()==0){
            val code=v[5].toInt() and 255
            val kind=v[4].toInt() and 15
            val n=(v[8].toInt() and 255)+256*(v[9].toInt() and 255)
            if(kind==4 && n==1 && v.size>=11){
                if(code==response.probe && code!=0)readAck=true
                if((code==testCode && code!=0 && now()<cycle) || (code==143 && (motionOn || observing)))
                    note("ACK %02X / %02X".format(code,v[10]))
            }
            if(kind in 1..2 && (observing || motionOn)){
                if(code==44 || code==59 || code==16)events[code]=(events[code]?:0)+1
                if(code==144 && n<=v.size-10){
                    val p=v.copyOfRange(10,10+n)
                    if(motionOn && !stopping)stats?.add(now()-motionStart,p)
                    motionCount++
                    motionValue=DeviceInfo.motion(p)
                }
            }
        }
        if(response.probe==0)return
        val frame=response.accept(v)?:return
        s.h.removeCallbacks(readEnd)
        response.probe=0
        info[frame.code]=DeviceInfo.describe(frame.code,frame.payload)
        s.labReceipt(frame)
    }
}
