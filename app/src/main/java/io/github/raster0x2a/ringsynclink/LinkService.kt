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
    private var missedRssi=false
    private val timeout=Runnable{
        if(operation=="RSSI")rssiMiss("電波確認タイムアウト")
        else retry("応答待ちタイムアウト $operation")
    }
    private val checkRssi=Runnable{checkLink()}
    private val reconnect=Runnable{connect()}
    private val radio=object:BroadcastReceiver(){
        override fun onReceive(c:Context,i:Intent){
            if(!active||i.action!=BluetoothAdapter.ACTION_STATE_CHANGED)return
            when(i.getIntExtra(BluetoothAdapter.EXTRA_STATE,-1)){
                BluetoothAdapter.STATE_ON->{failures=0;schedule(900)}
                BluetoothAdapter.STATE_TURNING_OFF,BluetoothAdapter.STATE_OFF->{if(ready)drops++;closeLink();status("Bluetooth オフ");schedule(30000)}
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
        val i=session.step
        val m=session.mode
        if(!ready || operation.isNotEmpty() || !writeTest(m.packet(type,nextSeq(),i),m.code(i),m.value(i))){
            session.written(false)
            record("動画操作 · 書込開始失敗")
            videoFailure()
        }
    }
    private fun videoWritten(status:Int){
        val session=video?:return
        session.written(status==0)
        if(session.pending)writeVideo(session)
        else {
            record("動画操作 · "+session.mode.title+if(session.failed)" 書込失敗 GATT $status" else " 書込完了")
            if(session.failed)videoFailure()
            else if(session.mode==VideoMode.OFF){
                prefs().edit().remove(videoKey).apply()
                videoNotice=""
            }
        }
    }
    val lab=RingLab(this)
    private var labCode=0
    private var labValue=0
    fun labReady()=ready && operation.isEmpty() && pending.isEmpty() && measuring==null &&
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
        operation=if(code==44 || code==59)"動画設定" else "実機テスト"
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
    fun refresh(){if(active)try{nm.notify(7,notification())}catch(e:Exception){record("通知更新失敗 "+e.javaClass.simpleName)}}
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
        ready=false;rssi=null;choices=emptyList();notifyQ.clear();operation="";type=1
        if(active)journal.save(this,wasReady)
        val old=gatt;gatt=null
        runCatching{old?.disconnect()};runCatching{old?.close()}
    }
    private fun retry(reason:String){
        if(!active)return
        if(ready){
            drops++
            if(videoTarget!=null)record("動画操作 · 再接続理由 $reason")
        }
        closeLink()
        if(!allowed()){record("Bluetooth 権限が必要です");shutdown();return}
        val sec=listOf(1,2,4,8,15,30)[failures.coerceAtMost(5)]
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
        notifyQ.addAll(chars.orEmpty().filter{it.properties and 16!=0})
        subscribe(g)
    }
    private fun subscribe(g:BluetoothGatt){
        h.removeCallbacks(timeout)
        while(notifyQ.isNotEmpty()){
            val c=notifyQ.removeFirst()
            val d=c.getDescriptor(Wire.ccc)?:continue
            if(g.setCharacteristicNotification(c,true)&&g.writeDescriptor(d,BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)==0){
                operation="Notify";arm(10000);return
            }
            record("Notify の設定をスキップ")
        }
        operation="";ready=true;connectedAt=SystemClock.elapsedRealtime()
        journal.save(this,true)
        lab.connected(addr)
        alerts.sync()
        relay.start()
        status("接続済み");record("F618 · 書込先 ${choice+1}/${choices.size}")
        if(videoTarget!=null){
            videoNotice="再接続 · 自動設定待ち"
            record("動画操作 · 再接続後の設定を予約")
            h.postDelayed(restoreVideo,2600)
        }
        h.postDelayed(autoBattery,800)
        h.postDelayed(requestSteps,2000)
        heartTimer.reset()
        h.postDelayed(checkRssi,5000)
    }
    val liveSteps=LiveSteps()
    private val requestSteps=Runnable{startSteps()}
    fun startSteps(){
        if(!ready || !prefs().getBoolean("liveSteps",false) || measuring!=null)return
        enqueue(RingData.packet(type,nextSeq(),1,109,byteArrayOf(1)))
    }
    val heartTimer=HeartTimer(this)
    private val sleep=SleepData()
    var sleepBusy=false;private set
    var sleepInfo="睡眠は手動で取得します";private set
    var nights=listOf<Night>();private set
    private var sleepError=false
    private val sleepEnd=Runnable{endSleep()}
    private val sleepLimit=Runnable{endSleep()}
    fun requestSleep(){
        if(!ready || measuring!=null || sleepBusy)return
        sleepBusy=true;sleepError=false;decoder.allowSleep=true
        sleepInfo="睡眠履歴を受信中…"
        measureLock.acquire(65000L)
        h.postDelayed(sleepEnd,12000)
        h.postDelayed(sleepLimit,60000)
        enqueue(RingData.packet(type,nextSeq(),3,6,byteArrayOf()))
    }
    private fun endSleep(){
        h.removeCallbacks(sleepEnd);h.removeCallbacks(sleepLimit)
        decoder.allowSleep=false
        if(!sleepBusy)return
        sleepBusy=false
        if(measureLock.isHeld)measureLock.release()
        val current=sleep.nights()
        if(current.isNotEmpty())nights=current
        sleepInfo=when{
            sleepError->"未対応の睡眠データがありました"
            current.isEmpty()->"完結した睡眠記録を取得できませんでした"
            else->current.first().describe()
        }
        sleep.clear()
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
    private val autoBattery=Runnable{requestBattery()}
    private val batteryWait=Runnable{standardBattery()}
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
        h.removeCallbacks(flush);h.removeCallbacks(autoBattery);h.removeCallbacks(batteryWait);h.removeCallbacks(measureEnd);h.removeCallbacks(startSensor)
        if(measuring!=null && measureLock.isHeld)measureLock.release()
        pending.clear();activityReceipt=null;decoder=RingData();measuring=null;readings.clear()
        measureInfo="指に装着し、測定中は手を動かさないでください。"
        level=null;charging=false;batteryInfo="未取得";batteryTime=""
    }
    private fun enqueue(frame:ByteArray){
        if(!ready)return
        if(pending.size>=16){
            if(frame[4].toInt()==4)return
            pending.removeLast()
        }
        pending.addLast(frame);pump()
    }
    private fun pump(){
        h.removeCallbacks(flush)
        if(!ready||pending.isEmpty())return
        if(operation.isNotEmpty()){h.postDelayed(flush,120);return}
        val c=choices.getOrNull(choice)?:return
        val packet=pending.first
        val result=runCatching{gatt?.writeCharacteristic(c,packet,if(c.properties and 4!=0)1 else 2)}.getOrNull()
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
    fun requestBattery(){
        if(!ready)return
        h.removeCallbacks(autoBattery)
        if(measuring!=null || batteryInfo=="取得中"){h.postDelayed(autoBattery,15000);return}
        batteryInfo="取得中"
        enqueue(RingData.battery(type,nextSeq()))
        h.removeCallbacks(batteryWait);h.postDelayed(batteryWait,6500)
        h.postDelayed(autoBattery,15*60000L)
    }
    private fun standardBattery(){
        if(!ready || batteryInfo!="取得中")return
        if(operation.isNotEmpty()){h.postDelayed(batteryWait,400);return}
        val g=gatt?:return
        val c=g.getService(UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb"))
            ?.getCharacteristic(UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb"))
        if(c!=null && c.properties and 2!=0 && runCatching{g.readCharacteristic(c)}.getOrDefault(false)){
            operation="電池読取";arm(10000)
        }else noBattery()
    }
    private fun noBattery(){
        batteryInfo="取得できませんでした"
        record("電池残量の有効な応答なし")
    }
    private fun updateBattery(value:Int,plugged:Boolean){
        if(value !in 0..100)return
        h.removeCallbacks(batteryWait)
        level=value;charging=plugged;batteryTime=clock();batteryInfo="更新済み"
        if(addr==savedAddress())runCatching{powerMonitor.sample(value,plugged)}.onFailure{record("電池管理エラー "+it.javaClass.simpleName)}
        record("リング電池 $value%"+if(plugged)" 充電中" else "")
        refresh()
    }
    fun measure(m:Metric){
        if(!ready || measuring!=null || sleepBusy)return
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
        if(SystemClock.elapsedRealtime()<videoAckUntil)video?.receive(v)?.let{record("動画操作 · ACK $it")}
        lab.receive(v)
        if(v.size>=10 && v[0].toInt()==0 && v[5].toInt()==3 && batteryInfo=="取得中"){
            record("電池応答 · 種別 ${v[4].toInt() and 15} / 長さ ${v[8].toInt() and 255}")
        }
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
        val f=decoder.accept(v)?:return
        if(f.code==6){
            if(!sleepBusy)return
            if(!sleep.accept(f.payload,System.currentTimeMillis()/1000)){sleepError=true;return}
            enqueue(f.receipt())
            h.removeCallbacks(sleepEnd);h.postDelayed(sleepEnd,3500)
            return
        }
        // A live activity frame can block subsequent sensor traffic until acknowledged.
        // Only acknowledge complete, allowlisted live frames.
        enqueue(f.receipt())
        if(f.code==4){
            if(prefs().getBoolean("liveSteps",false) && addr==savedAddress())liveSteps.receive(f)
            return
        }
        if(f.code==3){
            val percent=f.level()?:return
            updateBattery(percent,f.charging())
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
        if(operation.isNotEmpty()){h.postDelayed(checkRssi,3000);return}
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
            if(operation=="Notify"){if(s!=0)record("Notify 状態 $s");subscribe(g)}
        }
        override fun onCharacteristicWrite(g:BluetoothGatt,c:BluetoothGattCharacteristic,s:Int)=event(g){
            if(operation=="実機テスト" || operation=="動画設定"){
                h.removeCallbacks(timeout);operation=""
                if(labCode==44 || labCode==59)videoWritten(s) else lab.written(labCode,labValue,s)
                pump()
            }else if(operation=="データ書込"){
                h.removeCallbacks(timeout);operation=""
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
                val percent=v.firstOrNull()?.toInt()?.and(255)
                if(batteryInfo=="取得中"){
                    if(s==0 && percent!=null && percent in 0..100)updateBattery(percent,false) else noBattery()
                }
                pump()
            }
        }
        override fun onCharacteristicChanged(g:BluetoothGatt,c:BluetoothGattCharacteristic,v:ByteArray)=event(g){
            if(ready && c.service?.uuid==Wire.service)receiveData(v)
            if(v.size>=11&&v[0].toInt()==0){
                type=v[1]
                if(v[4].toInt() and 15==4 && (v[5].toInt() and 255) in listOf(11,170))record("リング応答 %02X / %02X".format(v[5],v[10]))
            }
        }
        override fun onReadRemoteRssi(g:BluetoothGatt,r:Int,s:Int)=event(g){
            if(operation=="RSSI"){
                h.removeCallbacks(timeout);operation="";missedRssi=false;rssi=if(s==0)r else null
                h.postDelayed(checkRssi,60000)
            }
        }
    }
    override fun onDestroy(){
        active=false;alarm.stop();closeLink();journal.save(this,end=SessionEnd.DESTROY)
        instance=null;if(listening)unregisterReceiver(radio);super.onDestroy()
    }
}
