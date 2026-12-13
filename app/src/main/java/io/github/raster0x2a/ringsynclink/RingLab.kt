package io.github.raster0x2a.ringsynclink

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
    private var readAck:String?=null
    private var detector:ShakeDetector?=null
    private var history:android.content.SharedPreferences?=null
    private fun remember(code:Int,result:String){
        val time=java.text.SimpleDateFormat("MM/dd HH:mm",java.util.Locale.JAPAN).format(java.util.Date())
        val line="$result  ·  $time"
        info[code]=line
        history?.edit()?.putString(code.toString(),line)?.apply()
    }
    fun clearInfo(){
        if(busy)return
        history?.edit()?.clear()?.apply()
        info.clear()
    }
    var motionOn=false;private set
    var observing=false
    val blind get()=findTrial.running || comparison.running
    val busy get()=diagnosing || blind || motionOn || response.probe!=0 || stopPending
    val cooling get()=now()<cycle
    private fun now()=SystemClock.elapsedRealtime()
    private fun note(line:String){
        lines.addFirst(line)
        if(lines.size>100)lines.removeLast()
    }
    fun result(value:String){
        if(trialNumber>0 && value in listOf("短い","変化なし","無振動","その他"))note("#$trialNumber 体感 · $value")
    }
    fun summary()=(if(diagnosing)"機器情報を取得中…\n" else "")+RingDiagnostics.titles.map{(code,title)->"$title  ·  "+(info[code]?:"未照会")}.joinToString("\n")
    fun log()=if(blind)"比較中 · 条件は回答後に確認できます" else lines.take(8).joinToString("\n").ifEmpty{"テスト結果は接続中のみ表示します"}
    private fun guide():String{
        if(!motionOn)return ""
        if(stopping)return "停止中"
        val t=now()-motionStart
        if(detector!=null){
            if(t>=20000)return "終了"
            val cue=if(t/4000%2==0L)"静止" else "左右に振る"
            return "$cue  あと ${(4000-t%4000+999)/1000} 秒"
        }
        return if(t<5000)"静止  あと ${(5000-t+999)/1000} 秒" else "左右に動かす  あと ${(10000-t+999).coerceAtLeast(0)/1000} 秒"
    }
    fun counters()="動き 144  ·  ${motionCount}件  "+guide()+
        "\n"+motionValue+(detector?.let{"\n"+it.summary()}?:"")+(stats?.let{"\n"+it.describe()}?:"")+"\nジェスチャー 44  ·  ${events[44]?:0}件\nタッチ 59  ·  ${events[59]?:0}件\nセンサー候補 16  ·  ${events[16]?:0}件"
    fun report()=if(blind)"比較中" else "RingSyncLink 0.19.3\n"+summary()+"\n"+counters()+"\n"+findTrial.report()+"\n"+comparison.report()+"\n"+lines.joinToString("\n")
    private var diagnosing=false
    private var deadline=0L
    private val queue=ArrayDeque<Int>()
    private val nextRead=Runnable{advance()}
    private var standardId=0
    private var received=false
    private val found=mutableSetOf<Int>()
    fun diagnose(){
        if(busy || cooling)return
        diagnosing=true
        found.clear()
        queue.clear()
        queue.addAll(RingDiagnostics.standard.keys)
        queue.addAll(listOf(9,2,23,22))
        for(id in queue)info[id]="順番待ち"
        advance()
    }
    private fun advance(){
        if(!diagnosing)return
        while(queue.isNotEmpty()){
            val id=queue.first()
            if(id in found){queue.removeFirst();continue}
            if(!s.labReady()){
                if(deadline==0L)deadline=now()+12000
                if(now()<deadline){s.h.postDelayed(nextRead,200);return}
                for(key in queue)if(key !in found)remember(key,"通信中のため中断")
                queue.clear()
                break
            }
            deadline=0L
            queue.removeFirst()
            info[id]="受信待ち"
            if(id in RingDiagnostics.standard){
                val error=s.readStandard(id)
                if(error==null){standardId=id;return}
                remember(id,error)
            }else if(begin(id))return
            else remember(id,"照会開始失敗")
        }
        deadline=0L
        diagnosing=false
        note("機器情報の照会終了")
    }
    fun standardRead(id:Int,status:Int,v:ByteArray){
        if(!diagnosing || standardId==0)return
        remember(standardId,when{
            id!=standardId->"応答不一致"
            status!=0->"読取失敗 GATT $status"
            else->RingDiagnostics.standardText(v)
        })
        standardId=0
        s.h.post(nextRead)
    }
    private val readEnd=Runnable{
        val code=response.probe
        if(code!=0 && !received)remember(code,readAck?.let{"$it のみ、データなし"}?:"時間切れ")
        response.probe=0
        if(diagnosing)s.h.postDelayed(nextRead,200)
    }
    private fun begin(code:Int):Boolean{
        if(!s.labRequest(code))return false
        response=RingData();response.probe=code;readAck=null;received=false
        info[code]="受信待ち"
        s.h.postDelayed(readEnd,8000)
        return true
    }
    fun query(code:Int){
        if(code !in DeviceInfo.requests || busy || !s.labReady()){note("照会できません · 接続状態と通信中の処理を確認");return}
        if(!begin(code))note("照会を書き込めません")
    }
    var findTrial=FindTrial();private set
    fun startFind(){
        if(busy || cooling || !observing)return
        if(!sendTrial(11,findTrial.begin()))cancelFind()
    }
    fun cancelFind(){
        if(!findTrial.running)return
        findTrial.cancel()
        note("探索比較を中断 · 集計対象外")
    }
    fun findReady():Boolean{
        if(!findTrial.running || cooling)return false
        if(!findTrial.valid())cancelFind()
        return findTrial.running
    }
    var comparison=PulseComparison();private set
    private val finishPair=Runnable{comparison.complete()}
    private val secondPulse=Runnable{
        if(comparison.running && observing && now()-start in 2400L..2800L &&
            sendTrial(170,if(comparison.firstBrief)0 else 150)){
            s.h.postDelayed(finishPair,1800)
        }else cancelPair()
    }
    fun startPair(){
        if(busy || cooling || !observing)return
        comparison.begin()
        if(sendTrial(170,if(comparison.firstBrief)150 else 0)){
            s.h.postDelayed(secondPulse,2500)
        }else cancelPair()
    }
    fun cancelPair(){
        s.h.removeCallbacks(secondPulse)
        s.h.removeCallbacks(finishPair)
        comparison.cancel()
    }
    private val cut=object:Runnable{
        override fun run(){
            if(!stopPending)return
            val elapsed=now()-start
            if(elapsed>target+200 || !s.ready || s.alarm.remaining>0){
                cancelPair();cancelFind();stopPending=false;note("停止候補は未送信 · 遅延または中断");return
            }
            if(!s.labWrite(testCode,0)){
                s.h.postDelayed(this,12);return
            }
            if(comparison.running)comparison.cutMs=elapsed
            if(findTrial.running)findTrial.elapsed=elapsed
            note("#$trialNumber 停止候補 · 書込開始差 ${elapsed} ms")
            stopPending=false
        }
    }
    fun trial(code:Int,delay:Int)=!busy && sendTrial(code,delay)
    private fun sendTrial(code:Int,delay:Int):Boolean{
        if(code !in listOf(170,11) || delay !in DeviceInfo.delays)return false
        val before=now()
        if(stopPending || cooling || !s.labReady() || !s.labWrite(code,1)){
            note("試行待ち · 通信終了後に数秒空けてください");return false
        }
        testCode=code;target=delay;start=before
        cycle=start+if(code==11)6500 else 2000
        trialNumber++
        note("#$trialNumber "+(if(code==11)"探索" else "単発")+" · "+if(delay==0)"比較用（停止なし）" else "設定 $delay ms")
        if(delay>0){stopPending=true;s.h.postDelayed(cut,(delay-(now()-start)).coerceAtLeast(0))}
        return true
    }
    var trace:MotionTrace?=null;private set
    val traceMs get()=(now()-motionStart).coerceIn(0L,12000L).toInt()
    fun recordTrace(label:String):Boolean{
        if(label !in MotionTrace.labels || busy || cooling || !s.labReady() || !s.labWrite(143,1))return false
        trace=MotionTrace(label,System.currentTimeMillis())
        stats=null;detector=null;motionStart=now()
        motionOn=true;stopping=false;motionCount=0;motionValue=""
        s.prefs().edit().putBoolean(stopKey,true).apply()
        s.h.postDelayed(endMotion,12000L)
        return true
    }
    private fun finishTrace(){
        val current=trace?:return
        trace=null
        current.interrupted=traceMs<12000
        MotionArchive(s).save(current)
        s.record("波形測定 · ${current.points.size}件"+if(current.interrupted)" · 中断" else "")
    }
    private val endMotion=Runnable{stopMotion()}
    fun motion(detect:Boolean=false){
        if(busy || !s.labReady() || !s.labWrite(143,1)){note("動作テストを開始できません");return}
        detector=if(detect)ShakeDetector() else null
        stats=if(detect)null else MotionStats()
        val seconds=if(detect)20 else 10
        motionStart=now()
        motionOn=true;stopping=false;motionCount=0;motionValue=""
        s.prefs().edit().putBoolean(stopKey,true).apply()
        note("動きの配信を要求 · ${seconds}秒")
        s.h.postDelayed(endMotion,seconds*1000L)
    }
    fun stopMotion(){
        if(!motionOn || stopping)return
        s.h.removeCallbacks(endMotion)
        finishTrace()
        detector?.finish()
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
        if(code==11 && findTrial.running){
            if(status!=0)cancelFind() else findTrial.writes++
        }
        if(code==170 && comparison.running){
            if(status!=0)cancelPair() else comparison.writes++
        }
        if(code==143 && value==1 && status!=0 && trace!=null)stopMotion()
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
        history=s.getSharedPreferences("lab_"+address.replace(":",""),android.content.Context.MODE_PRIVATE)
        for(code in RingDiagnostics.titles.keys){
            history?.getString(code.toString(),null)?.let{info[code]="前回 $it"}
        }
        stopKey="motionStop."+address
        if(s.prefs().getBoolean(stopKey,false)){motionOn=true;stopMotion()}
    }
    fun disconnect(){
        finishTrace()
        for(r in listOf(cut,endMotion,retryStop,readEnd,nextRead))s.h.removeCallbacks(r)
        diagnosing=false;deadline=0L;queue.clear();found.clear()
        if(standardId!=0)remember(standardId,"読取中断")
        standardId=0
        if(response.probe!=0 && !received)remember(response.probe,readAck?.let{"$it 受信後に中断"}?:"照会中断")
        cancelPair()
        findTrial=FindTrial()
        comparison=PulseComparison()
        history=null
        detector=null
        response.probe=0;stopPending=false;testCode=0;motionOn=false;stopping=false
        stats=null;info.clear();events.clear();trialNumber=0;lines.clear();motionCount=0;motionValue="";cycle=0
    }
    fun receive(v:ByteArray){
        if(v.size>=10 && v[0].toInt()==0){
            val code=v[5].toInt() and 255
            val kind=v[4].toInt() and 15
            val n=(v[8].toInt() and 255)+256*(v[9].toInt() and 255)
            if(kind==4 && n==1 && v.size>=11){
                if(code==response.probe && code!=0 && !received){
                    readAck="ACK %02X".format(v[10])
                    info[code]="$readAck · データ待ち"
                }
                if((code==testCode && code!=0 && now()<cycle) || (code==143 && (motionOn || observing)))
                    note("ACK %02X / %02X".format(code,v[10]))
            }
            if(kind in 1..2 && (observing || motionOn)){
                if(code==44 || code==59 || code==16)events[code]=(events[code]?:0)+1
                if(code==144 && n<=v.size-10){
                    val p=v.copyOfRange(10,10+n)
                    if(motionOn && !stopping){
                        val ms=now()-motionStart
                        trace?.add(ms,p)
                        stats?.add(ms,p)
                        detector?.add(ms,p)
                    }
                    motionCount++
                    motionValue=DeviceInfo.motion(p)
                }
            }
        }
        if(response.probe==0)return
        val frame=response.accept(v)?:return
        if(response.probe==9){
            val parts=if(frame.code==9)RingDiagnostics.mixed(frame.payload) else mapOf(frame.code to frame.payload)
            if(parts==null){
                if(!received)remember(9,"形式未確認（${frame.payload.size} B）")
            }else{
                for((id,body) in parts){
                    remember(id,RingDiagnostics.describe(id,body))
                    found.add(id)
                }
                remember(9,"機器情報 ${found.size} 項目")
                // Acknowledge only known, metadata-only frames.
                if(frame.code!=9 || (parts.isNotEmpty() && parts.size==(frame.payload[2].toInt() and 255)))
                    s.labReceipt(frame)
            }
            received=true
            return
        }
        s.h.removeCallbacks(readEnd)
        response.probe=0
        remember(frame.code,RingDiagnostics.describe(frame.code,frame.payload))
        s.labReceipt(frame)
        if(diagnosing)s.h.postDelayed(nextRead,200)
    }
}
