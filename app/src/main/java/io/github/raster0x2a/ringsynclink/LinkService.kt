@file:Suppress("DEPRECATION","MissingPermission")
package io.github.raster0x2a.ringsynclink

import android.app.*
import android.bluetooth.*
import android.content.*
import android.content.pm.*
import android.os.*
import java.util.*
import java.text.SimpleDateFormat

fun Context.prefs() = getSharedPreferences("ring", Context.MODE_PRIVATE)
fun Context.savedAddress():String? {
    val p=prefs()
    val raw=p.getString("address",null) ?: return null
    val mac=canonicalAddress(raw)
    if(mac!=null && raw!=mac){
        val edit=p.edit().putString("address",mac)
        if(p.contains("tx"+raw) && !p.contains("tx"+mac))
            edit.putInt("tx"+mac,p.getInt("tx"+raw,0))
        edit.apply()
        record("保存済みのBLEアドレスの表記を修正しました")
    }
    return mac
}
fun Context.allowed()=checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT)==PackageManager.PERMISSION_GRANTED
fun Context.command(action:String) {
    startForegroundService(Intent(this,LinkService::class.java).setAction(action))
}
private fun slot(i:Long)="event."+(i%LOG_CAPACITY)
fun SharedPreferences.logSize():Long{
    if(!contains("eventCount")){
        val old=getString("log","").orEmpty().lineSequence().filter{it.isNotBlank()}.take(LOG_CAPACITY).toList()
        val edit=edit().remove("log")
        old.asReversed().forEachIndexed{i,line->edit.putString(slot(i.toLong()),line)}
        edit.putLong("eventCount",old.size.toLong()).apply()
    }
    return getLong("eventCount",0)
}
fun SharedPreferences.logAt(i:Long)=getString(slot(i),"").orEmpty()
fun Context.record(line:String){
    val time=SimpleDateFormat("MM/dd HH:mm:ss", Locale.US).format(Date())
    val p=prefs()
    synchronized(p){
        val i=p.logSize()
        p.edit().putString(slot(i),"$time  "+line.replace('\n',' ')).putLong("eventCount",i+1).apply()
    }
}
class Boot:BroadcastReceiver(){
    override fun onReceive(c:Context,i:Intent){
        if(i.action !in listOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED))return
        val source=if(i.action==Intent.ACTION_BOOT_COMPLETED)"端末起動" else "アプリ更新"
        if(i.action==Intent.ACTION_BOOT_COMPLETED)RingTimer.cancel(c) else RingTimer.reconcile(c,true)
        val enabled=c.prefs().getBoolean("enabled",false)
        c.record("$source を受信 起動後 ${SystemClock.elapsedRealtime()/1000}秒 接続管理=$enabled")
        if(enabled&&c.allowed())try{c.command("restore")}catch(e:Exception){c.record("起動時の復帰失敗 "+e.javaClass.simpleName)}
    }
}
object Wire {
    val service=UUID.fromString("0000f618-0000-1000-8000-00805f9b34fb")
    val ccc=UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    fun packet(type:Byte,find:Boolean)=ByteArray(20).apply{
        this[1]=type;this[4]=1;this[5]=if(find)11 else 0xaa.toByte();this[8]=1;this[10]=1
    }
}
class LinkService:Service(){
    companion object{
        var instance:LinkService?=null
            private set
    }
    val h=Handler(Looper.getMainLooper())
    private val manager by lazy {getSystemService(BluetoothManager::class.java)!!}
    private val nm by lazy {getSystemService(NotificationManager::class.java)!!}
    var state="待機中";private set
    var ready=false;private set
    var connectedAt=0L
    val metrics=LinkMetrics()
    val journal by lazy { ConnectionJournal(this) }
    var start=0L
    var up=0L
    var drops=0
    var rssi:Int?=null
    var choices=listOf<BluetoothGattCharacteristic>()
    var choice=0
    private var gatt:BluetoothGatt?=null
    private var addr=""
    private var active=false
    private var failures=0
    private var type:Byte=1
    private var last=0L
    private var operation=""
    private val notifyQ=ArrayDeque<BluetoothGattCharacteristic>()
    private val notifyRetried=mutableSetOf<BluetoothGattCharacteristic>()
    private val earlyBattery=ArrayDeque<ByteArray>()
    private var earlyStandard:Int?=null
    private var f618Subscriptions=0
    private var missedRssi=false
    private val timeout=Runnable{
        if(operation=="RSSI")rssiMiss("電波確認タイムアウト")
        else retry("応答待ちタイムアウト $operation")
    }
    private val checkRssi=Runnable{checkLink()}
    private var trial:LightTrial?=null
    private val lightLines=ArrayDeque<String>()
    private var lightEpoch=0L
    private fun traceLight(line:String){
        if(lightLines.size>=300)lightLines.removeFirst()
        lightLines.addLast("+${SystemClock.elapsedRealtime()-lightEpoch}ms $line")
    }
    fun lightReport()=if(lightLines.isEmpty())"" else
        "RingSyncLink LED "+packageManager.getPackageInfo(packageName,0).versionName+"\n"+lightLines.joinToString("\n")

    val testingLight get()=trial!=null
    private val stopKey get()="opticalStop$addr"
    private val lightNext=Runnable{writeLight()}
    private var opticalReply=OpticalReply()
    private val stopWait=Runnable{resolveStop(true)}
    private var onTime=0L
    private var offDelta=0L
    var lightInfo="";private set
    private val lightLimit=Runnable{cancelLight()}
    fun cancelLight(){
        val t=trial?:return
        if(t.recovery!=null || t.cancelled)return
        val inFlight=operation=="発光テスト"
        t.cancel(inFlight)
        if(inFlight || opticalReply.awaiting())return
        h.removeCallbacks(lightNext)
        if(t.step==LightTrial.Step.DONE)endLight(t) else writeLight()
    }
    fun testLight(plan:LightPlan?=null):String{
        if(!labReady() || lab.busy || batteryInfo=="取得中")return "通信中です。少し待ってください"
        if(recoverLight())return "前回のセンサー停止を再送します"
        if(plan!=null && plan.requestedMs>20000)return "合計20秒以内にしてください"
        beginLight(LightTrial(plan=plan))
        if(plan!=null)return plan.describe()
        return "振動 → 赤・緑・赤・緑 → 振動"
    }
    private fun recoverLight():Boolean{
        val old=prefs().getString(stopKey,null)?:return false
        val m=Metric.values().firstOrNull{it.name==old}?:return false
        beginLight(LightTrial(m))
        return true
    }
    private fun beginLight(t:LightTrial){
        trial=t
        if(t.recovery==null)lightLines.clear()
        lightEpoch=SystemClock.elapsedRealtime()
        traceLight(t.plan?.describe()?:if(t.recovery!=null)"停止再送" else "振動 → 赤緑赤緑 1000ms / 500ms → 振動")
        opticalReply=OpticalReply()
        onTime=0L
        lightInfo=t.plan?.describe()?:if(t.recovery!=null)"センサーを停止中" else "振動と発光をテスト中"
        record("発光テスト · $lightInfo")
        h.postDelayed(lightLimit,28000)
        measureLock.acquire(35000L)
        writeLight()
    }
    private fun writeLight(){
        val t=trial?:return
        if(!ready)return
        if(operation.isNotEmpty()){h.postDelayed(lightNext,15);return}
        if(t.step==LightTrial.Step.ON)prefs().edit().putString(stopKey,t.sensor.name).apply()
        val c=choices[choice]
        val frame=t.frame(type,nextSeq())
        traceLight("送信 ${t.step} 指令 ${frame[5].toInt() and 255} 通番 ${frame[3].toInt() and 255}")
        if(t.step!=LightTrial.Step.BUZZ)opticalReply.start(frame)
        val now=SystemClock.elapsedRealtimeNanos()
        if(t.step==LightTrial.Step.ON)onTime=now
        if(t.step==LightTrial.Step.OFF)offDelta=now-onTime
        val result=runCatching{gatt?.writeCharacteristic(c,frame,if(c.properties and 4!=0)1 else 2)}.getOrNull()
        if(result!=0){traceLight("書込開始失敗 $result");lightWritten(false);return}
        if(t.step==LightTrial.Step.BUZZ)last=SystemClock.elapsedRealtime()
        operation="発光テスト";arm(3000)
    }
    private fun lightWritten(ok:Boolean){
        val t=trial?:return
        val detail=if(t.step==LightTrial.Step.OFF && t.recovery==null)
            " · 設定 ${t.duration}ms / 書込開始差 "+String.format(Locale.US,"%.1fms",offDelta/1e6) else ""
        val label=if(t.step==LightTrial.Step.BUZZ)"振動 ${if(t.index==0)1 else 2}/2"
            else "${t.index+1}/${t.total} · ${t.color} ${t.step}"
        lightInfo=label+" "+(if(ok)"書込完了" else "書込失敗")+detail
        traceLight(lightInfo)
        record("発光テスト · $lightInfo")
        if(ok && t.step==LightTrial.Step.OFF)resolveStop(false)
        else advanceLight(t,ok)
        if(testingLight)pump()
    }
    private fun resolveStop(expired:Boolean){
        val t=trial?:return
        h.removeCallbacks(stopWait)
        val result=opticalReply.finish(expired)
        traceLight("停止判定 $result")
        when(result){
            OpticalReply.Result.WAIT->{h.postDelayed(stopWait,180);return}
            OpticalReply.Result.RETRY->{
                record("発光テスト · ${t.color} 停止応答なし、または異常 · 再送")
                h.postDelayed(lightNext,50)
                return
            }
            OpticalReply.Result.REJECT->{
                record("発光テスト · ${t.color} 停止応答異常 · 中断")
                endLight(t)
                return
            }
            OpticalReply.Result.UNKNOWN->record("発光テスト · ${t.color} 停止応答未確認")
            OpticalReply.Result.ACCEPT->Unit
        }
        prefs().edit().remove(stopKey).apply()
        advanceLight(t,true)
    }
    private fun advanceLight(t:LightTrial,ok:Boolean){
        val delay=t.written(ok,SystemClock.elapsedRealtime()-last)
        if(t.step!=LightTrial.Step.DONE){h.postDelayed(lightNext,delay);return}
        endLight(t)
    }
    private fun endLight(t:LightTrial){
        h.removeCallbacks(stopWait);h.removeCallbacks(lightNext)
        h.removeCallbacks(lightLimit)
        trial=null
        if(measureLock.isHeld)measureLock.release()
        val status=when{
            prefs().contains(stopKey)->"停止未確認 · 再接続時に再送"
            t.failed->"書込失敗で終了"
            t.cancelled->"中止"
            opticalReply.unconfirmed>0->"送信完了 · 停止応答未確認 ${opticalReply.unconfirmed}件"
            else->"送信完了"
        }
        lightInfo=status+" · "+lightInfo
        traceLight(status)
        record("発光テスト · $status")
        if(prefs().contains(stopKey))record("センサー停止未確認 · 再接続時に再送")
        pump()
    }
    private val reconnect=Runnable{connect()}
    private val radio=object:BroadcastReceiver(){
        override fun onReceive(c:Context,i:Intent){
            if(!active||i.action!=BluetoothAdapter.ACTION_STATE_CHANGED)return
            when(i.getIntExtra(BluetoothAdapter.EXTRA_STATE,-1)){
                BluetoothAdapter.STATE_ON->{failures=0;schedule(900)}
                BluetoothAdapter.STATE_TURNING_OFF,BluetoothAdapter.STATE_OFF->{if(ready){drops++;metrics.failed("Bluetooth",true,SystemClock.elapsedRealtime())};closeLink();status("Bluetooth オフ");schedule(30000)}
            }
        }
    }
    var video:VideoSession?=null;private set
    private var videoAckUntil=0L
    fun videoBond()=runCatching{gatt?.device?.bondState}.getOrNull()
    fun pairVideo():String{
        if(!ready || gatt==null)return "未接続です"
        if(videoBond()==BluetoothDevice.BOND_BONDED)return "ペアリング済みです"
        return if(runCatching{gatt?.device?.createBond()}.getOrNull()==true)"Androidの確認画面に従ってください"
            else "ペアリングを開始できません。Bluetooth設定を確認してください"
    }
    private val videoKey get()="videoMode."+addr
    private val recovery=VideoRecovery()
    val videoTarget get()=VideoRecovery.saved(prefs().getString(videoKey,null))
    var videoNotice="";private set
    private var restoreCount=0
    private val restoreVideo=Runnable{resumeVideo()}
    private fun resumeVideo(){
        val mode=videoTarget?:return
        if(!ready || !active || addr!=savedAddress() || video?.pending==true)return
        val now=SystemClock.elapsedRealtime()
        val delay=recovery.cooldown(now)
        if(delay>0){
            videoNotice="再接続が続いたため自動設定を一時保留"
            record("動画操作 · 自動設定を ${delay/1000+1}秒保留")
            h.postDelayed(restoreVideo,delay+100)
            return
        }
        val bond=videoBond()
        if(mode!=VideoMode.OFF && bond!=BluetoothDevice.BOND_BONDED){
            videoNotice="ペアリング待ち"
            if(now-connectedAt<30000)h.postDelayed(restoreVideo,1500)
            else record("動画操作 · ペアリング未確認、復元を保留")
            return
        }
        if(!labReady() || lab.busy || batteryInfo=="取得中"){
            videoNotice="通信終了後に設定を復元"
            h.postDelayed(restoreVideo,1000)
            return
        }
        if(!recovery.take(now))return
        restoreCount++
        videoNotice="自動設定 ${restoreCount}回目"
        record("動画操作 · $videoNotice")
        applyVideo(mode)
    }
    fun configureVideo(mode:VideoMode):String{
        if(addr.isEmpty() || addr!=savedAddress())return "リングを接続してください"
        if(video?.pending==true)return "設定を送信中です"
        if(mode!=VideoMode.OFF){
            if(!ready || videoBond()!=BluetoothDevice.BOND_BONDED)return "ペアリングが必要です"
            if(!labReady() || lab.busy)return "通信中です。少し待ってください"
        }
        h.removeCallbacks(restoreVideo)
        recovery.reset()
        restoreCount=0
        prefs().edit().putString(videoKey,mode.name).apply()
        videoNotice=""
        if(mode==VideoMode.OFF && (!labReady() || lab.busy)){
            videoNotice="オフ送信待ち"
            record("動画操作 · 自動復元を解除、オフ送信待ち")
            if(ready)h.postDelayed(restoreVideo,500)
            return "次に通信できるときにオフにします"
        }
        return applyVideo(mode)
    }
    private fun videoFailure(){
        videoNotice="書込失敗"
        if(restoreCount<3 && ready && videoTarget!=null){
            videoNotice+=" · 再試行待ち"
            h.removeCallbacks(restoreVideo)
            h.postDelayed(restoreVideo,2500)
        }
    }
    private fun applyVideo(mode:VideoMode):String{
        val session=VideoSession(mode)
        video=session
        videoAckUntil=SystemClock.elapsedRealtime()+8000
        record("動画操作 · "+mode.title+"を要求")
        writeVideo(session)
        return if(session.failed)"書込に失敗しました" else "設定を送信中です"
    }
    private fun writeVideo(session:VideoSession){
        val m=session.mode
        if(!ready || operation.isNotEmpty() || !writeTest(m.packet(type,nextSeq()),44,m.value)){
            session.written(false)
            record("動画操作 · 書込開始失敗")
            videoFailure()
        }
    }
    private fun videoWritten(status:Int){
        val session=video?:return
        session.written(status==0)
        record("動画操作 · "+session.mode.title+if(session.failed)" 書込失敗 GATT $status" else " 書込完了")
        if(session.failed)videoFailure()
        else if(session.mode==VideoMode.OFF){
            prefs().edit().remove(videoKey).apply()
            videoNotice=""
        }
    }
    val lab=RingLab(this)
    private var labCode=0
    private var labValue=0
    fun labReady()=!testingLight && ready && operation.isEmpty() && pending.isEmpty() && measuring==null &&
        !sleepBusy && alarm.remaining==0 && alerts.canQueue() && SystemClock.elapsedRealtime()-last>=1200
    fun readStandard(id:Int):String?{
        if(id !in RingDiagnostics.standard || !labReady())return "読取不可"
        val g=gatt?:return "未接続"
        fun uuid(n:Int)=UUID.fromString("0000%04x-0000-1000-8000-00805f9b34fb".format(Locale.US,n))
        val service=g.getService(uuid(0x180a))?:return "標準サービスなし"
        val c=service.getCharacteristic(uuid(id))?:return "項目なし"
        if(c.properties and BluetoothGattCharacteristic.PROPERTY_READ==0)return "読取不可"
        if(!runCatching{g.readCharacteristic(c)}.getOrDefault(false))return "読取開始失敗"
        operation="機器情報読取"
        arm(10000)
        return null
    }
    fun labRequest(code:Int):Boolean{
        if(code !in RingDiagnostics.titles || code>=256 || !labReady())return false
        return writeTest(RingData.packet(type,nextSeq(),3,code,byteArrayOf()),code,-1)
    }
    fun labReceipt(frame:RingFrame){
        if(frame.code in RingDiagnostics.titles && frame.code<256)enqueue(frame.receipt())
    }
    fun labWrite(code:Int,value:Int):Boolean{
        if(!ready || operation.isNotEmpty() || (value==1 && !labReady()))return false
        val sent=writeTest(DeviceInfo.testPacket(type,code,value),code,value)
        if(sent && code!=143 && value==1)last=SystemClock.elapsedRealtime()
        return sent
    }
    private fun writeTest(frame:ByteArray,code:Int,value:Int):Boolean{
        val c=choices.getOrNull(choice)?:return false
        val result=runCatching{gatt?.writeCharacteristic(c,frame,if(c.properties and 4!=0)1 else 2)}.getOrNull()
        if(result!=0)return false
        labCode=code;labValue=value
        operation=if(code==44)"動画設定" else "実機テスト"
        arm(10000)
        return true
    }
    val alarm=AlarmRun(this)
    private val powerMonitor=PowerMonitor(this)
    val alerts=Alerts(this)
    val relay by lazy {Relay(this)}
    private var promoted=false
    private var listening=false
    override fun onCreate(){
        super.onCreate()
        val t=SystemClock.elapsedRealtime()
        try{
            nm.createNotificationChannel(NotificationChannel("link","リング接続",NotificationManager.IMPORTANCE_LOW).apply{setSound(null,null);enableVibration(false)})
            val initial=Notification.Builder(this,"link")
                .setSmallIcon(R.drawable.signal).setContentTitle(getString(R.string.app_name))
                .setContentText("接続を準備中").setOngoing(true).setOnlyAlertOnce(true)
                .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE).build()
            startForeground(7,initial,ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            promoted=true
        }catch(e:Exception){
            record("常駐開始失敗 ${e.javaClass.simpleName} ${e.message?.take(180)}")
            prefs().edit().putBoolean("enabled",false).apply()
            stopSelf()
            return
        }
        instance=this
        record("常駐開始 ${SystemClock.elapsedRealtime()-t} ms")
        try{
            registerReceiver(radio,IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),Context.RECEIVER_EXPORTED)
            listening=true
        }catch(e:Exception){record("Bluetooth状態監視の登録失敗 "+e.javaClass.simpleName)}
    }
    private fun notification():Notification{
        val flags=PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val show=PendingIntent.getActivity(this,0,Intent(this,MainActivity::class.java),flags)
        fun action(cmd:String)=PendingIntent.getService(this,cmd.hashCode(),Intent(this,LinkService::class.java).setAction(cmd),flags)
        return Notification.Builder(this,"link").setSmallIcon(R.drawable.signal).setContentTitle(getString(R.string.app_name)+"  ·  $state")
            .setContentText((level?.let{"電池 $it%  ·  "}?:"")+"Web ${relay.status}  ·  切断 $drops 回").setOnlyAlertOnce(true).setOngoing(true).setContentIntent(show)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .apply{if(alarm.remaining>0)addAction(0,"アラーム停止",action("silence")) else if(ready)addAction(0,"1回振動",action("pulse"));addAction(0,"接続停止",action("stop"))}.build()
    }
    fun refresh(){RingWidget.refresh(this);if(active)try{nm.notify(7,notification())}catch(e:Exception){record("通知更新失敗 "+e.javaClass.simpleName)}}
    private fun status(s:String){if(s!=state){state=s;record(s);refresh()}}
    override fun onBind(i:Intent?):IBinder?=null
    override fun onStartCommand(i:Intent?,flags:Int,startId:Int):Int{
        if(!promoted){stopSelf(startId);return START_NOT_STICKY}
        val cmd=i?.action
        val target=savedAddress().orEmpty()
        val reason=when{
            cmd=="stop" -> "通知から停止"
            !allowed() -> "付近のデバイスの権限がありません"
            cmd!="start"&&!prefs().getBoolean("enabled",false) -> "自動復帰は無効です"
            !BluetoothAdapter.checkBluetoothAddress(target) -> "リングのアドレスを再選択してください"
            else -> null
        }
        if(reason!=null){record(reason);shutdown();return START_NOT_STICKY}
        if(!active||addr!=target){
            if(addr!=target){liveSteps.clear();recovery.reset();restoreCount=0}
            closeLink()
            if(active)journal.save(this,end=SessionEnd.SWITCH)
            active=true;addr=target;failures=0;up=0;drops=0
            start=SystemClock.elapsedRealtime()
            metrics.reset()
            journal.begin()
            journal.save(this,true)
            prefs().edit().putBoolean("enabled",true).apply()
            record(when(cmd){"start"->"接続管理を開始";"restore"->"起動・更新通知から復帰";else->"OSによるサービス復帰"})
            connect()
        }else when(cmd){
            "silence"->alarm.stop()
            "pulse"->pulse(false)
            "start"->{closeLink();failures=0;connect()}
        }
        if(cmd=="alarm")alarm.begin(i?.getIntExtra("count",0)?:0)
        return START_STICKY
    }
    fun shutdown(){
        RingTimer.cancel(this)
        active=false;alarm.stop();closeLink()
        journal.save(this,end=SessionEnd.STOP)
        if(start>0){
            val total=(SystemClock.elapsedRealtime()-start).coerceAtLeast(1)
            record("集計　稼働 ${total/1000}秒　接続率 %.1f%%　切断 ${drops}回".format(up*100.0/total))
        }
        prefs().edit().putBoolean("enabled",false).apply()
        status("停止中");stopForeground(STOP_FOREGROUND_REMOVE);stopSelf()
    }
    private fun schedule(delay:Long){h.removeCallbacks(reconnect);if(active)h.postDelayed(reconnect,delay)}
    private fun arm(ms:Long){h.removeCallbacks(timeout);h.postDelayed(timeout,ms)}
    private fun closeLink(){
        h.removeCallbacks(stopWait)
        h.removeCallbacks(lightNext)
        h.removeCallbacks(lightLimit)
        lightInfo=""
        if(testingLight){
            traceLight("接続終了")
            if(ready && operation.isEmpty() && prefs().contains(stopKey)){
                val c=choices[choice]
                runCatching{gatt?.writeCharacteristic(c,RingData.sensor(type,nextSeq(),trial!!.sensor,false),if(c.properties and 4!=0)1 else 2)}
            }
            trial=null
            if(measureLock.isHeld)measureLock.release()
        }
        h.removeCallbacks(restoreVideo)
        videoNotice=""
        if(ready && videoTarget!=null)record("動画操作 · 接続終了 ${(SystemClock.elapsedRealtime()-connectedAt)/1000}秒 · 処理 ${operation.ifEmpty{"待機"}}")
        missedRssi=false
        video=null
        videoAckUntil=0
        if(lab.motionOn)lab.stopMotion()
        lab.disconnect()
        if(ready && measuring!=null && operation.isEmpty() && pending.isEmpty())finishMeasure()
        clearData()
        alarm.disconnected()
        alerts.stop()
        relay.pause()
        h.removeCallbacks(reconnect);h.removeCallbacks(timeout);h.removeCallbacks(checkRssi)
        if(ready){
            val duration=SystemClock.elapsedRealtime()-connectedAt
            journal.closed(duration)
            up+=duration
            record("接続終了　${duration/1000} 秒")
            if(duration>=60000)failures=0
        }
        val wasReady=ready
        earlyBattery.clear();earlyStandard=null;notifyRetried.clear();f618Subscriptions=0
        ready=false;rssi=null;choices=emptyList();notifyQ.clear();operation="";type=1
        if(active)journal.save(this,wasReady)
        val old=gatt;gatt=null
        runCatching{old?.disconnect()};runCatching{old?.close()}
    }
    private fun retry(reason:String){
        if(!active)return
        metrics.failed(reason,ready,SystemClock.elapsedRealtime())
        if(ready){
            drops++
            if(videoTarget!=null)record("動画操作 · 再接続理由 $reason")
        }
        closeLink()
        if(!allowed()){record("Bluetooth 権限が必要です");shutdown();return}
        val sec=listOf(1,2,4,8,15,30,60)[failures.coerceAtMost(6)].coerceAtMost(linkProfile().retryLimit)
        failures++
        status("$reason · ${sec}秒後に再接続")
        schedule(sec*1000L)
    }
    private fun connect(){
        if(!active)return
        closeLink()
        try{
            val a=manager.adapter
            if(a==null||!a.isEnabled){status("Bluetooth オフ");schedule(30000);return}
            val auto=failures>=3 && failures%3!=2
            status(if(auto)"圏内への復帰待ち" else "接続中")
            operation="接続"
            gatt=a.getRemoteDevice(addr).connectGatt(this,auto,cb,BluetoothDevice.TRANSPORT_LE)
            if(gatt==null)retry("接続開始失敗") else arm(if(auto)90000 else 15000)
        }catch(e:Exception){retry(e.javaClass.simpleName)}
    }
    private fun event(g:BluetoothGatt,task:()->Unit){
        h.post{if(g===gatt&&active)try{task()}catch(e:Exception){retry(e.javaClass.simpleName)}}
    }
    private fun discover(g:BluetoothGatt){
        val chars=g.getService(Wire.service)?.characteristics
        choices=chars.orEmpty().filter{it.properties and 12 != 0}
        if(choices.isEmpty()){
            if(failures<2){retry("F618 未検出");return}
            record("F618 の書込先がありません。機器を選び直してください")
            shutdown();return
        }
        choice=prefs().getInt("tx$addr",0).coerceIn(0,choices.lastIndex)
        notifyQ.addAll(chars.orEmpty().filter{BatterySync.subscription(it.properties)!=0})
        val bas=g.getService(BatterySync.service)?.getCharacteristic(BatterySync.characteristic)
        if(bas!=null && BatterySync.subscription(bas.properties)!=0)notifyQ.addLast(bas)
        batteryTrace("標準サービス "+(bas?.let{"属性 ${it.properties}"}?:"なし"))
        subscribe(g)
    }
    private fun subscribeFailed(c:BluetoothGattCharacteristic,reason:String){
        val again=notifyRetried.add(c)
        if(again)notifyQ.addLast(c)
        batteryTrace("通知登録 $reason · "+if(again)"再試行" else "失敗")
    }
    private fun subscribe(g:BluetoothGatt){
        h.removeCallbacks(timeout)
        while(notifyQ.isNotEmpty()){
            val c=notifyQ.removeFirst()
            val d=c.getDescriptor(Wire.ccc)?:continue
            val enable=if(BatterySync.subscription(c.properties)==2)BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
                else BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            if(runCatching{g.setCharacteristicNotification(c,true)&&g.writeDescriptor(d,enable)==0}.getOrDefault(false)){
                operation="Notify";arm(10000);return
            }
            subscribeFailed(c,"開始不可")
        }
        operation="";ready=true;connectedAt=SystemClock.elapsedRealtime()
        if(videoTarget==null && prefs().contains(videoKey))prefs().edit().remove(videoKey).apply()
        recoverLight()
        journal.save(this,true)
        metrics.recovered(connectedAt)?.let{record("再接続完了 · ${it} ms")}
        lab.connected(addr)
        alerts.sync()
        relay.start()
        status("接続済み");record("F618 · 書込先 ${choice+1}/${choices.size}")
        if(videoTarget!=null){
            videoNotice="再接続 · 自動設定待ち"
            record("動画操作 · 再接続後の設定を予約")
            h.postDelayed(restoreVideo,2600)
        }
        batteryTrace("F618 通知登録 $f618Subscriptions 件")
        earlyStandard?.let{updateBattery(it,false,"標準通知")}
        earlyStandard=null
        while(earlyBattery.isNotEmpty())receiveData(earlyBattery.removeFirst())
        h.postDelayed(autoBattery,if(level==null)800L else linkProfile().battery)
        h.postDelayed(requestSteps,2000)
        heartTimer.reset()
        h.postDelayed(checkRssi,5000)
    }
    val liveSteps=LiveSteps()
    private val requestSteps=Runnable{startSteps()}
    fun startSteps(){
        if(!ready || !prefs().getBoolean("liveSteps",false) || measuring!=null)return
        if(sleepBusy || testingLight){h.removeCallbacks(requestSteps);h.postDelayed(requestSteps,2000);return}
        enqueue(RingData.packet(type,nextSeq(),1,109,byteArrayOf(1)))
    }
    val heartTimer=HeartTimer(this)
    private val sleep=SleepData()
    var sleepBusy=false;private set
    var sleepInfo="睡眠は手動で取得します";private set
    var nights=listOf<Night>();private set
    private var sleepError=false
    private var sleepFrames=0
    private var sleepEntries=0
    private var sleepAttempts=0
    private var sleepHeader=false
    private val sleepEnd=Runnable{
        if(sleepBusy && sleepFrames==0 && sleepAttempts<2 && !sleepError)sendSleep()
        else endSleep()
    }
    private val sleepLimit=Runnable{endSleep()}
    fun requestSleep(){
        if(!ready || testingLight || measuring!=null || sleepBusy || lab.busy || batteryInfo=="取得中"){
            record("睡眠 · 通信中のため開始できません");return
        }
        sleepBusy=true;sleepError=false;decoder.allowSleep=true
        sleepFrames=0;sleepEntries=0;sleepAttempts=0;sleepHeader=false
        measureLock.acquire(65000L)
        h.postDelayed(sleepLimit,60000)
        sendSleep()
    }
    private fun sendSleep(){
        sleepAttempts++
        sleepInfo=if(sleepAttempts==1)"睡眠履歴を受信中…" else "睡眠履歴を再要求中…"
        record("睡眠 · 取得要求 $sleepAttempts/2")
        enqueue(RingData.packet(type,nextSeq(),3,6,byteArrayOf()))
    }
    private fun endSleep(){
        h.removeCallbacks(sleepEnd);h.removeCallbacks(sleepLimit)
        val partial=decoder.receivingSleep
        decoder.allowSleep=false
        if(!sleepBusy)return
        sleepBusy=false
        pending.removeAll{it[4].toInt()==3 && it[5].toInt()==6}
        if(measureLock.isHeld)measureLock.release()
        val previous=nights
        nights=sleep.nights()
        val reason=when{
            sleepError->"睡眠データの形式または時刻を確認できません"
            partial || (sleepFrames==0 && sleepHeader)->"睡眠データの受信が途中で止まりました"
            sleepFrames==0->"睡眠データの応答がありません"
            sleepEntries==0->"リングに新しい睡眠記録がありません"
            nights.isEmpty()->"新しい睡眠区間は未完結です。接続したまま再取得できます"
            previous==nights->"新しい完結済みの睡眠区間はありません"
            else->""
        }
        sleepInfo=listOf(reason,nights.firstOrNull()?.describe().orEmpty()).filter{it.isNotEmpty()}.joinToString("\n")
        record("睡眠 · 受信 $sleepFrames 件 · "+reason.ifEmpty{"集計完了"})
    }
    fun forgetSleep(){
        endSleep();nights=emptyList();sleep.clear();sleepInfo="睡眠は手動で取得します"
    }
    private var decoder=RingData()
    private var seq=0
    private fun nextSeq()=(++seq).toByte()
    var level:Int?=null;private set
    var charging=false;private set
    var batteryInfo="未取得";private set
    var batteryTime="";private set
    var measuring:Metric?=null;private set
    var measureInfo="指に装着し、測定中は手を動かさないでください。";private set
    val readings=mutableMapOf<Metric,String>()
    private fun clock()=SimpleDateFormat("HH:mm",Locale.US).format(Date())
    private val pending=ArrayDeque<ByteArray>()
    private var activityReceipt:Int?=null
    private var activityWrites=0
    private val flush=Runnable{pump()}
    private val batteryLines=ArrayDeque<String>()
    private fun batteryTrace(line:String){
        if(batteryLines.size>=40)batteryLines.removeFirst()
        batteryLines.addLast("${SystemClock.elapsedRealtime()/1000}s $line")
        record("電池 · $line")
    }
    fun batteryReport()="RingSyncLink "+packageManager.getPackageInfo(packageName,0).versionName+" 電池\n"+batteryLines.joinToString("\n")
    private var manualBattery=false
    private var batteryFailures=0
    private var writingBattery=false
    private val autoBattery=Runnable{requestBattery(false)}
    private val retryBattery=Runnable{if(ready && batteryInfo=="取得中")sendBattery()}
    private var batteryAttempts=0
    private val batteryWait=Runnable{
        if(ready && batteryInfo=="取得中"){
            if(batteryAttempts<2)standardBattery() else noBattery()
        }
    }
    private val batteryLimit=Runnable{if(batteryInfo=="取得中")noBattery()}
    private val measureLock by lazy {
        getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"RingSyncLink:Measure").apply{setReferenceCounted(false)}
    }
    private var dataSeen=false
    private var acknowledged=false
    private var oxygenReports=0
    private var reports=0
    private var startedSensor=false
    private val startSensor=Runnable{
        measuring?.let{m->
            startedSensor=true
            measureInfo=m.title+"を測定中 · 最大90秒"
            record("測定開始 · 指令 "+m.control)
            enqueue(RingData.sensor(type,nextSeq(),m,true))
        }
    }
    private val measureEnd=Runnable{
        finishMeasure("時間切れ · "+when{
            dataSeen->"データ受信・有効値なし"
            acknowledged->"開始応答あり・データ未受信"
            else->"開始応答なし"
        })
    }
    private fun clearData(){
        powerMonitor.stop()
        heartTimer.cancel();forgetSleep()
        h.removeCallbacks(requestSteps)
        h.removeCallbacks(batteryLimit);h.removeCallbacks(flush);h.removeCallbacks(autoBattery);h.removeCallbacks(batteryWait);h.removeCallbacks(measureEnd);h.removeCallbacks(startSensor)
        if(measuring!=null && measureLock.isHeld)measureLock.release()
        pending.clear();activityReceipt=null;decoder=RingData();measuring=null;readings.clear()
        measureInfo="指に装着し、測定中は手を動かさないでください。"
        h.removeCallbacks(retryBattery);batteryFailures=0;writingBattery=false
        level=null;charging=false;batteryInfo="未取得";batteryTime=""
    }
    private fun enqueue(frame:ByteArray){
        if(!ready)return
        if(pending.size>=16){
            if(frame[4].toInt()==4)return
            pending.removeLast()
        }
        if(testingLight && frame[4].toInt()==4)pending.addFirst(frame)
        else pending.addLast(frame)
        pump()
    }
    private fun pump(){
        h.removeCallbacks(flush)
        if(!ready||pending.isEmpty())return
        // A blocked live report can stall the next optical measurement.
        if(testingLight && pending.first[4].toInt()!=4)return
        if(operation.isNotEmpty()){h.postDelayed(flush,120);return}
        val c=choices.getOrNull(choice)?:return
        val packet=pending.first
        val result=runCatching{gatt?.writeCharacteristic(c,packet,if(c.properties and 4!=0)1 else 2)}.getOrNull()
        writingBattery=BatterySync.pendingRequest(packet) && result==0
        if(BatterySync.pendingRequest(packet))batteryTrace("送信 指令 ${packet[5].toInt() and 255} 通番 ${packet[3].toInt() and 255} 結果 $result")
        // Start the response timer only when this request reaches the GATT writer.
        if(packet[4].toInt()==3){
            val wait=if(packet[5].toInt()==6)sleepEnd else batteryWait
            h.removeCallbacks(wait)
            h.postDelayed(wait,when{
                result!=0->500L
                packet[5].toInt()==6->12000L
                else->5000L
            })
        }
        if(result==0){
            pending.removeFirst()
            activityReceipt=if(packet[4].toInt()==4 && packet[5].toInt()==4)packet[3].toInt() and 255 else null
            operation="データ書込";arm(10000)
        }else{
            pending.removeFirst()
            record("データ要求の送信失敗 "+(result?:"-"))
            if(pending.isNotEmpty())h.postDelayed(flush,150)
        }
    }
    fun requestBattery(manual:Boolean=true){
        if(!ready)return
        if(batteryInfo=="取得中")return
        h.removeCallbacks(autoBattery)
        if(testingLight || sleepBusy || lab.busy || measuring!=null){h.postDelayed(autoBattery,15000);return}
        batteryInfo="取得中"
        manualBattery=manual
        batteryTrace(if(manual)"手動更新" else "自動更新")
        batteryAttempts=0
        h.postDelayed(batteryLimit,25000)
        h.postDelayed(autoBattery,linkProfile().battery)
        sendBattery()
    }
    private fun sendBattery(){
        batteryAttempts++
        if(batteryAttempts==2)batteryTrace("再要求")
        enqueue(RingData.battery(type,nextSeq()))
    }
    private fun batteryFallback(){
        if(!ready || batteryInfo!="取得中")return
        if(manualBattery){
            enqueue(BatterySync.appOpening(type,nextSeq()))
            h.postDelayed(retryBattery,800)
        }else sendBattery()
    }
    private fun standardBattery(){
        if(!ready || batteryInfo!="取得中")return
        if(operation.isNotEmpty()){h.postDelayed(batteryWait,400);return}
        val g=gatt?:return
        val c=g.getService(BatterySync.service)?.getCharacteristic(BatterySync.characteristic)
        if(c!=null && c.properties and 2!=0 && runCatching{g.readCharacteristic(c)}.getOrDefault(false)){
            operation="電池読取";arm(10000)
            batteryTrace("標準読取開始")
        }else batteryFallback()
    }
    private fun finishBattery(){
        h.removeCallbacks(batteryWait);h.removeCallbacks(batteryLimit);h.removeCallbacks(retryBattery)
        pending.removeAll{BatterySync.pendingRequest(it)}
    }
    private fun noBattery(){
        finishBattery()
        batteryInfo="取得できませんでした"
        batteryTrace("有効な応答なし")
        if(batteryFailures++==0){
            h.removeCallbacks(autoBattery)
            h.postDelayed(autoBattery,60000)
        }
    }
    private fun updateBattery(value:Int,plugged:Boolean,source:String="F618"){
        if(value !in 0..100)return
        finishBattery()
        batteryFailures=0
        batteryTrace("$source 取得成功")
        level=value;charging=plugged;batteryTime=clock();batteryInfo="更新済み"
        if(addr==savedAddress())runCatching{powerMonitor.sample(value,plugged)}.onFailure{record("電池管理エラー "+it.javaClass.simpleName)}
        record("リング電池 $value%"+if(plugged)" 充電中" else "")
        refresh()
    }
    fun measure(m:Metric){
        if(!ready || testingLight || measuring!=null || sleepBusy || batteryInfo=="取得中")return
        measureLock.acquire(105000L)
        measuring=m;readings.remove(m)
        dataSeen=false;acknowledged=false;reports=0;oxygenReports=0;activityWrites=0;startedSensor=false
        measureInfo="測定の準備中"
        record("測定準備 · データ配信を要求")
        enqueue(RingData.packet(type,nextSeq(),1,109,byteArrayOf(1)))
        h.postDelayed(startSensor,700)
        h.postDelayed(measureEnd,90700)
    }
    fun finishMeasure(message:String="測定を中止しました"){
        val m=measuring?:return
        measuring=null;h.removeCallbacks(measureEnd);h.removeCallbacks(startSensor)
        if(measureLock.isHeld)measureLock.release()
        measureInfo=message
        record("測定終了 · "+message)
        if(startedSensor)enqueue(RingData.sensor(type,nextSeq(),m,false))
    }
    private fun receiveData(v:ByteArray){
        trial?.let{t->
            if(v.size>=10 && v[0].toInt()==0){
                val code=v[5].toInt() and 255
                val kind=v[4].toInt() and 15
                val len=(v[8].toInt() and 255)+256*(v[9].toInt() and 255)
                if(code in listOf(7,20,24,170)){
                    val ack=if(kind==4 && len==1 && v.size>10)" ACK %02X".format(v[10]) else ""
                    traceLight("受信 種別 $kind 指令 $code 通番 ${v[3].toInt() and 255} 長さ $len$ack")
                }
            }
            opticalReply.receive(v)?.let{ack->
                record("発光テスト · ${t.color} 指令 ${v[5]} 通番 ${v[3].toInt() and 255} ACK %02X".format(ack))
                if(opticalReply.awaiting())resolveStop(false)
            }
        }
        if(SystemClock.elapsedRealtime()<videoAckUntil)video?.receive(v)?.let{record("動画操作 · ACK $it")}
        lab.receive(v)
        BatterySync.summary(v)?.let{batteryTrace(it)}
        measuring?.let{m->
            if(v.size>=10 && v[0].toInt()==0){
                val kind=v[4].toInt() and 15
                val code=v[5].toInt() and 255
                val size=(v[8].toInt() and 255)+256*(v[9].toInt() and 255)
                if(startedSensor && kind==4 && code==m.control)acknowledged=true
                if(startedSensor && kind in 1..2 && code==m.data)dataSeen=true
                if(reports++<12){
                    val ack=if(kind==4 && (code==109||code==m.control) && size==1 && v.size>10)" · ACK %02X".format(v[10]) else ""
                    record("測定応答 · 種別 $kind / 番号 $code / 長さ $size / 通番 ${v[3].toInt() and 255}$ack")
                }
            }
        }
        if(sleepBusy && v.size>=10 && v[0].toInt()==0 && v[5].toInt()==6){
            val kind=v[4].toInt() and 15
            val size=(v[8].toInt() and 255)+256*(v[9].toInt() and 255)
            if(kind in 1..2)sleepHeader=true
            if(sleepFrames<3)record("睡眠応答 · 種別 $kind / 長さ $size / 分割 ${v[2].toInt() and 255}")
        }
        val f=decoder.accept(v)
        if(sleepBusy && decoder.receivingSleep){
            h.removeCallbacks(sleepEnd);h.postDelayed(sleepEnd,12000)
        }
        if(f==null)return
        if(f.code==6){
            if(!sleepBusy)return
            if(!sleep.accept(f.payload,System.currentTimeMillis()/1000)){sleepError=true;return}
            sleepFrames++
            sleepEntries+=sleep.lastCount
            enqueue(f.receipt())
            h.removeCallbacks(sleepEnd);h.postDelayed(sleepEnd,5000)
            return
        }
        if(f.code==3){
            val percent=f.level()
            if(percent==null){batteryTrace("残量が範囲外");return}
            enqueue(f.receipt())
            updateBattery(percent,f.charging())
            return
        }
        // A live activity frame can block subsequent sensor traffic until acknowledged.
        // Only acknowledge complete, allowlisted live frames.
        enqueue(f.receipt())
        if(f.code==4){
            if(prefs().getBoolean("liveSteps",false) && addr==savedAddress())liveSteps.receive(f)
            return
        }

        val m=measuring?:return
        if(!startedSensor || f.code!=m.data)return
        val value=f.sample(m)
        if(value==null){
            if(m==Metric.OXYGEN && oxygenReports++<3){
                val reason=when{
                    f.payload.size<3->"ヘッダー不足"
                    f.payload[2].toInt()==0->"測定件数ゼロ"
                    f.payload.size!=3+5*(f.payload[2].toInt() and 255)->"形式不一致"
                    else->"有効値なし"
                }
                record("SpO₂ · "+reason)
            }
            return
        }
        if(addr==savedAddress())saveReading(m,value)
        readings[m]="$value ${m.unit}  ·  ${clock()}"
        finishMeasure(m.title+"を取得しました")
    }
    private fun rssiMiss(reason:String){
        if(videoTarget==null || missedRssi){retry(reason);return}
        missedRssi=true
        operation=""
        rssi=null
        record("動画操作 · $reason · 接続を維持して再確認")
        h.postDelayed(checkRssi,15000)
        pump()
    }
    private fun checkLink(){
        if(!ready)return
        journal.save(this)
        if(testingLight || operation.isNotEmpty()){h.postDelayed(checkRssi,3000);return}
        try{
            if(gatt?.readRemoteRssi()!=true){rssiMiss("電波確認失敗");return}
            operation="RSSI";arm(15000)
        }catch(e:Exception){retry(e.javaClass.simpleName)}
    }
    fun sendOneWhenFree(fromAlarm:Boolean=false):Boolean{
        if(!fromAlarm && alarm.remaining>0)return false
        if(!ready || operation.isNotEmpty() || SystemClock.elapsedRealtime()-last<1200)return false
        pulse(false,fromAlarm)
        return operation==(if(fromAlarm)"アラーム書込" else "書込")
    }
    fun pulse(find:Boolean,fromAlarm:Boolean=false):String{
        if(testingLight)return "発光テスト中です"
        if(!fromAlarm && alarm.remaining>0)return "アラーム中です"
        val g=gatt?:return "未接続です"
        if(!ready||operation.isNotEmpty())return "通信中です。少し待ってください"
        val t=SystemClock.elapsedRealtime()
        if(last!=0L&&t-last<1200)return "1.2秒以上空けてください"
        val c=choices[choice]
        val mode=if(c.properties and 4!=0)1 else 2
        return try{
            val result=g.writeCharacteristic(c,Wire.packet(type,find),mode)
            if(result==0){
                lab.cancelPair();lab.cancelFind();last=t;operation=if(fromAlarm)"アラーム書込" else "書込";arm(10000)
                record(if(find)"探索を送信" else "1回振動を送信")
                "送信しました"
            }else{"書込失敗 $result".also{record(it)}}
        }catch(e:Exception){retry("書込エラー");"送信できませんでした"}
    }
    private val cb=object:BluetoothGattCallback(){
        override fun onConnectionStateChange(g:BluetoothGatt,s:Int,n:Int)=event(g){
            if(s!=0||n==0)retry("切断 GATT $s")
            else if(n==2&&operation=="接続"){
                status("サービス確認中");operation="F618"
                if(!g.discoverServices())retry("サービス確認失敗") else arm(15000)
            }
        }
        override fun onServicesDiscovered(g:BluetoothGatt,s:Int)=event(g){
            if(operation=="F618"){if(s==0)discover(g) else retry("サービス確認 $s")}
        }
        override fun onDescriptorWrite(g:BluetoothGatt,d:BluetoothGattDescriptor,s:Int)=event(g){
            if(operation=="Notify"){
                if(s!=0)subscribeFailed(d.characteristic,"GATT $s")
                else if(d.characteristic.service?.uuid==Wire.service)f618Subscriptions++
                else batteryTrace("標準通知登録済み")
                subscribe(g)
            }
        }
        override fun onCharacteristicWrite(g:BluetoothGatt,c:BluetoothGattCharacteristic,s:Int)=event(g){
            if(operation=="発光テスト"){
                h.removeCallbacks(timeout);operation=""
                if(s!=0)traceLight("GATT $s")
                lightWritten(s==0)
            }else if(operation=="実機テスト" || operation=="動画設定"){
                h.removeCallbacks(timeout);operation=""
                if(labCode==44)videoWritten(s) else lab.written(labCode,labValue,s)
                pump()
            }else if(operation=="データ書込"){
                h.removeCallbacks(timeout);operation=""
                if(writingBattery){batteryTrace("書込完了 GATT $s");writingBattery=false}
                val receipt=activityReceipt
                activityReceipt=null
                if(s!=0)record("データ書込 GATT $s")
                else if(receipt!=null && measuring!=null && activityWrites++<3)
                    record("活動データ · ACK書込完了 · 通番 $receipt")
                pump()
            }else if(operation=="アラーム書込"){
                h.removeCallbacks(timeout);operation=""
                alarm.written(s==0);pump()
            }else if(operation=="書込"){
                h.removeCallbacks(timeout);operation=""
                if(s!=0)retry("書込 GATT $s") else {record("BLE 書込完了");relay.written()}
            }
        }
        override fun onCharacteristicRead(g:BluetoothGatt,c:BluetoothGattCharacteristic,v:ByteArray,s:Int)=event(g){
            if(operation=="機器情報読取"){
                h.removeCallbacks(timeout);operation=""
                lab.standardRead(c.uuid.toString().substring(4,8).toInt(16),s,v)
                pump()
            }else if(operation=="電池読取"){
                h.removeCallbacks(timeout);operation=""
                val percent=BatterySync.standard(v)
                if(batteryInfo=="取得中"){
                    if(s==0 && percent!=null)updateBattery(percent,false,"標準読取")
                    else {batteryTrace("標準読取失敗 GATT $s");batteryFallback()}
                }
                pump()
            }
        }
        override fun onCharacteristicChanged(g:BluetoothGatt,c:BluetoothGattCharacteristic,v:ByteArray)=event(g){
            if(c.service?.uuid==BatterySync.service && c.uuid==BatterySync.characteristic){
                BatterySync.standard(v)?.let{if(ready)updateBattery(it,false,"標準通知") else earlyStandard=it}
            }
            if(c.service?.uuid!=Wire.service)return@event
            if(ready)receiveData(v)
            else if(BatterySync.summary(v)!=null && earlyBattery.size<4)earlyBattery.addLast(v.copyOf())
            if(v.size>=11&&v[0].toInt()==0){
                type=v[1]
                if(v[4].toInt() and 15==4 && (v[5].toInt() and 255) in listOf(11,170))record("リング応答 %02X / %02X".format(v[5],v[10]))
            }
        }
        override fun onReadRemoteRssi(g:BluetoothGatt,r:Int,s:Int)=event(g){
            if(operation=="RSSI"){
                h.removeCallbacks(timeout);operation="";missedRssi=false;rssi=if(s==0)r else null
                h.postDelayed(checkRssi,linkProfile().rssi)
            }
        }
    }
    override fun onDestroy(){
        active=false;alarm.stop();closeLink();journal.save(this,end=SessionEnd.DESTROY)
        instance=null;RingWidget.refresh(this);if(listening)unregisterReceiver(radio);super.onDestroy()
    }
}
