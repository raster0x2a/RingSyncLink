package io.github.raster0x2a.ringsynclink

import android.app.*
import android.content.*
import android.os.SystemClock

// Separate from connection logs and relay settings. Each paired device has its own history.
fun Context.health()=getSharedPreferences("health_"+savedAddress().orEmpty().replace(":",""),Context.MODE_PRIVATE)
fun Context.keepReadings()=health().getBoolean("save",false)
fun Context.intervalMinutes()=health().getInt("interval",0).takeIf{it in listOf(5,15,30,60,120)}?:0
fun Context.saveReading(m:Metric,value:Int){
    if(!keepReadings())return
    val store=health()
    val updated=History.append(store.getString(m.name,"").orEmpty(),Reading(System.currentTimeMillis(),value))
    store.edit().putString(m.name,updated).apply()
}

class HeartTimer(private val s:LinkService){
    private val manager by lazy{s.getSystemService(AlarmManager::class.java)}
    private val trigger by lazy{PendingIntent.getBroadcast(s,903,Intent(s,HeartReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)}
    var due=0L;private set
    fun cancel(){manager.cancel(trigger);due=0L}
    fun reset(retry:Boolean=false){
        cancel()
        val minutes=s.intervalMinutes()
        if(!s.ready || minutes==0)return
        val next=SystemClock.elapsedRealtime()+if(retry)60000L else minutes*60000L
        try{
            manager.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,next,trigger)
            due=next
        }catch(e:Exception){s.record("定期測定を予約できません "+e.javaClass.simpleName)}
    }
    fun fire(){
        if(!s.ready || due==0L || SystemClock.elapsedRealtime()<due || s.intervalMinutes()==0)return
        val busy=s.batteryInfo=="取得中" || s.testingLight || s.lab.busy || s.measuring!=null || s.alarm.remaining>0 || s.sleepBusy
        reset(busy)
        if(!busy)s.measure(Metric.HEART)
    }
}
class HeartReceiver:BroadcastReceiver(){
    override fun onReceive(c:Context,i:Intent){LinkService.instance?.heartTimer?.fire()}
}
