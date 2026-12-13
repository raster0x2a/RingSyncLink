@file:Suppress("DEPRECATION","MissingPermission")
package jp.ringping.link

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
    private val timeout=Runnable{retry("応答待ちタイムアウト $operation")}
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
                .setSmallIcon(R.drawable.signal).setContentTitle("RingPing Link")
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
        return Notification.Builder(this,"link").setSmallIcon(R.drawable.signal).setContentTitle("RingPing Link  ·  $state")
            .setContentText("Web ${relay.status}  ·  切断 $drops 回").setOnlyAlertOnce(true).setOngoing(true).setContentIntent(show)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .apply{if(ready)addAction(0,"1回振動",action("pulse"));addAction(0,"停止",action("stop"))}.build()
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
            closeLink();active=true;addr=target;failures=0;up=0;drops=0
            start=SystemClock.elapsedRealtime()
            prefs().edit().putBoolean("enabled",true).apply()
            record(when(cmd){"start"->"接続管理を開始";"restore"->"起動・更新通知から復帰";else->"OSによるサービス復帰"})
            connect()
        }else when(cmd){
            "pulse"->pulse(false)
            "start"->{closeLink();failures=0;connect()}
        }
        return START_STICKY
    }
    fun shutdown(){
        active=false;closeLink()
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
        alerts.stop()
        relay.pause()
        h.removeCallbacks(reconnect);h.removeCallbacks(timeout);h.removeCallbacks(checkRssi)
        if(ready){
            val duration=SystemClock.elapsedRealtime()-connectedAt
            up+=duration
            record("接続終了　${duration/1000} 秒")
            if(duration>=60000)failures=0
        }
        ready=false;rssi=null;choices=emptyList();notifyQ.clear();operation="";type=1
        val old=gatt;gatt=null
        runCatching{old?.disconnect()};runCatching{old?.close()}
    }
    private fun retry(reason:String){
        if(!active)return
        if(ready)drops++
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
        alerts.sync()
        relay.start()
        status("接続済み");record("F618 · 書込先 ${choice+1}/${choices.size}")
        h.postDelayed(checkRssi,5000)
    }
    private fun checkLink(){
        if(!ready)return
        if(operation.isNotEmpty()){h.postDelayed(checkRssi,3000);return}
        try{
            if(gatt?.readRemoteRssi()!=true){retry("電波確認失敗");return}
            operation="RSSI";arm(15000)
        }catch(e:Exception){retry(e.javaClass.simpleName)}
    }
    fun sendOneWhenFree():Boolean{
        if(!ready || operation.isNotEmpty() || SystemClock.elapsedRealtime()-last<1200)return false
        pulse(false)
        return operation=="書込"
    }
    fun pulse(find:Boolean):String{
        val g=gatt?:return "未接続です"
        if(!ready||operation.isNotEmpty())return "通信中です。少し待ってください"
        val t=SystemClock.elapsedRealtime()
        if(last!=0L&&t-last<1200)return "1.2秒以上空けてください"
        val c=choices[choice]
        val mode=if(c.properties and 4!=0)1 else 2
        return try{
            val result=g.writeCharacteristic(c,Wire.packet(type,find),mode)
            if(result==0){
                last=t;operation="書込";arm(10000)
                record(if(find)"探索を送信" else "1回振動を送信");"送信しました"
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
            if(operation=="書込"){
                h.removeCallbacks(timeout);operation=""
                if(s!=0)retry("書込 GATT $s") else {record("BLE 書込完了");relay.written()}
            }
        }
        override fun onCharacteristicChanged(g:BluetoothGatt,c:BluetoothGattCharacteristic,v:ByteArray)=event(g){
            if(v.size>=11&&v[0].toInt()==0){
                type=v[1]
                if(v[4].toInt() and 15==4 && (v[5].toInt() and 255) in listOf(11,170))record("リング応答 %02X / %02X".format(v[5],v[10]))
            }
        }
        override fun onReadRemoteRssi(g:BluetoothGatt,r:Int,s:Int)=event(g){
            if(operation=="RSSI"){
                h.removeCallbacks(timeout);operation="";rssi=if(s==0)r else null
                h.postDelayed(checkRssi,60000)
            }
        }
    }
    override fun onDestroy(){
        active=false;closeLink();instance=null;if(listening)unregisterReceiver(radio);super.onDestroy()
    }
}
