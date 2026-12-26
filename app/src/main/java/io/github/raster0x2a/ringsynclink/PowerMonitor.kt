@file:Suppress("MissingPermission")
package io.github.raster0x2a.ringsynclink

import android.app.*
import android.content.*
import android.os.BatteryManager

fun Context.powerPrefs()=getSharedPreferences("power_"+savedAddress().orEmpty().replace(":",""),Context.MODE_PRIVATE)
const val POWER_CHANNEL="ring_power"
fun Context.powerAllowed():Boolean{
    val nm=getSystemService(NotificationManager::class.java)
    return nm.areNotificationsEnabled() && nm.getNotificationChannel(POWER_CHANNEL)?.importance!=NotificationManager.IMPORTANCE_NONE
}

class PowerMonitor(private val s:LinkService){
    private val nm get()=s.getSystemService(NotificationManager::class.java)
    private var attempts=0
    private val vibrate=object:Runnable{
        override fun run(){
            if(s.nightNow() || !s.ready || s.alarm.remaining>0 || !s.alerts.canQueue() || !s.powerPrefs().getBoolean("buzz",false)
                || nm.currentInterruptionFilter!=NotificationManager.INTERRUPTION_FILTER_ALL)return
            if(!s.sendOneWhenFree() && ++attempts<10)s.h.postDelayed(this,200)
        }
    }
    fun stop(){s.h.removeCallbacks(vibrate)}
    private fun notifyUser(low:Boolean,percent:Int):Boolean{
        if(!s.powerAllowed())return false
        return runCatching{
            nm.createNotificationChannel(NotificationChannel(POWER_CHANNEL,"リングの電池",NotificationManager.IMPORTANCE_DEFAULT))
            val open=PendingIntent.getActivity(s,904,Intent(s,MainActivity::class.java).putExtra("battery",true),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val alert=Notification.Builder(s,POWER_CHANNEL).setSmallIcon(R.drawable.signal)
                .setContentTitle(if(low)"リングの電池残量が少なくなりました" else "リングの電池残量が100%になりました")
                .setContentText(if(low)"残り $percent%  ·  充電してください" else "タップして電池の推移を確認")
                .setContentIntent(open).setAutoCancel(true).setTimeoutAfter(6*3600000L).build()
            nm.notify(if(low)81 else 82,alert)
            true
        }.getOrElse{ s.record("電池通知に失敗 "+it.javaClass.simpleName);false }
    }
    fun sample(level:Int,charging:Boolean){
        val store=s.powerPrefs()
        val bm=s.getSystemService(BatteryManager::class.java)
        val phone=runCatching{bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)}.getOrDefault(-1)
        val point=PowerPoint(System.currentTimeMillis(),level,charging,if(phone in 0..100)phone else -1,bm.isCharging)
        val edit=store.edit()
        if(store.getBoolean("track",true)){
            edit.putString("series",PowerData.append(store.getString("series","").orEmpty(),point))
        }
        val threshold=store.getInt("low",20)
        val previous=store.getInt("last",-1)
        var low=store.getBoolean("lowSent",false)
        var full=store.getBoolean("fullSent",false)
        if(level>=threshold+5 || threshold==0){
            if(low)nm.cancel(81)
            low=false
        }
        if(level<=95){
            if(full)nm.cancel(82)
            full=false
        }
        if(charging || level>threshold)stop()
        if(PowerData.lowDue(point,threshold,low) && notifyUser(true,level)){
            low=true
            if(store.getBoolean("buzz",false)){
                stop();attempts=0;s.h.postDelayed(vibrate,350)
            }
        }
        if(store.getBoolean("full",true) && PowerData.fullDue(point,previous,full))
            full=notifyUser(false,level)
        edit.putInt("last",level).putBoolean("lowSent",low).putBoolean("fullSent",full).apply()
    }
}
