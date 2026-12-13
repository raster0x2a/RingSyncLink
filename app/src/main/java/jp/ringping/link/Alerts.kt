@file:Suppress("MissingPermission")
package jp.ringping.link

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.ComponentName
import android.content.pm.PackageManager
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager

const val PHONE_PERMISSION=android.Manifest.permission.READ_PHONE_STATE
fun Context.phoneAllowed()=checkSelfPermission(PHONE_PERMISSION)==PackageManager.PERMISSION_GRANTED
fun Context.selectedApps()=prefs().getStringSet("packages",emptySet()).orEmpty()

class RingListener:NotificationListenerService(){
    companion object {
        var bound=false
            private set
    }
    private val policy=AlertPolicy()
    private fun decision(reason:String){
        record("通知転送 · $reason")
    }
    override fun onListenerConnected(){
        bound=true
        if(prefs().getBoolean("forward",false))decision("通知サービス接続済み")
    }
    override fun onListenerDisconnected(){
        bound=false
        if(prefs().getBoolean("forward",false)){
            decision("通知サービス切断")
            runCatching{requestRebind(ComponentName(this,RingListener::class.java))}
        }
    }
    override fun onDestroy(){bound=false;super.onDestroy()}
    override fun onNotificationPosted(sbn:StatusBarNotification, rankings:RankingMap){
        if(sbn.packageName==packageName || !prefs().getBoolean("forward",false))return
        val selected=sbn.packageName in selectedApps()
        if(!selected)return
        if(sbn.user!=android.os.Process.myUserHandle())return decision("別プロファイルのため対象外")
        val s=LinkService.instance
        if(s==null || !s.ready)return decision("受信・リング未接続")
        val n=sbn.notification
        if(n.category==Notification.CATEGORY_CALL && s.alerts.watching)
            return decision("通話通知・電話転送と重複")
        if(n.flags and (Notification.FLAG_ONGOING_EVENT or Notification.FLAG_FOREGROUND_SERVICE)!=0)
            return decision("常駐通知のため対象外")
        val rank=Ranking()
        val ranked=rankings.getRanking(sbn.key,rank)
        val reason=policy.exclusion(
            prefs().getBoolean("includeQuiet",false),
            n.flags and Notification.FLAG_GROUP_SUMMARY!=0,
            ranked, if(ranked)rank.importance else -1,
            if(ranked)rank.matchesInterruptionFilter() else
                currentInterruptionFilter==NotificationManager.INTERRUPTION_FILTER_ALL)
        if(reason!=null)return decision(reason)
        if(!policy.accept(SystemClock.elapsedRealtime(),sbn.key.hashCode(),selected,true,true))
            return decision("連続または重複のため抑制")
        if(!s.alerts.canQueue())return decision("着信または転送処理中")
        decision("対象を受信・振動を要求")
        s.alerts.appEvent()
    }
}

class Alerts(private val s:LinkService){
    private var watcher:Watcher?=null
    val watching get()=watcher!=null
    private var ringing=false
    private var remaining=0
    private var call=false
    private var deadline=0L
    private val attempt=Runnable { send() }
    private inner class Watcher:TelephonyCallback(),TelephonyCallback.CallStateListener{
        override fun onCallStateChanged(state:Int){
            if(watcher!==this)return
            val next=state==TelephonyManager.CALL_STATE_RINGING
            if(next==ringing)return
            ringing=next
            if(!next){if(call)cancel();return}
            if(s.ready && callsAllowed())queue(true)
        }
    }
    private fun callsAllowed()=s.phoneAllowed() && s.prefs().getBoolean("calls",false) &&
        s.getSystemService(NotificationManager::class.java).currentInterruptionFilter==NotificationManager.INTERRUPTION_FILTER_ALL
    fun sync(){
        if(!s.ready || !s.prefs().getBoolean("calls",false) || !s.phoneAllowed()){
            stopCalls()
        }else if(watcher==null){
            val w=Watcher()
            watcher=w
            try{s.getSystemService(TelephonyManager::class.java).registerTelephonyCallback(s.mainExecutor,w)}
            catch(e:Exception){watcher=null;s.record("着信監視を開始できません "+e.javaClass.simpleName)}
        }
    }
    private fun stopCalls(){
        val w=watcher
        watcher=null;ringing=false
        if(call)cancel()
        if(w!=null)runCatching{s.getSystemService(TelephonyManager::class.java).unregisterTelephonyCallback(w)}
    }
    fun stop(){cancel();stopCalls()}
    fun cancelApp(){if(!call)cancel()}
    private fun cancel(){s.h.removeCallbacks(attempt);remaining=0;call=false}
    fun canQueue()=!ringing && remaining==0
    fun appEvent(){if(canQueue())queue(false)}
    private fun queue(phone:Boolean){
        cancel();call=phone;remaining=if(phone)2 else 1
        deadline=SystemClock.elapsedRealtime()+2000
        send()
    }
    private fun send(){
        if(!s.ready || remaining==0)return cancel()
        if(SystemClock.elapsedRealtime()>deadline){
            if(!call)s.record("通知転送 · BLE待ちで期限切れ")
            return cancel()
        }
        if(call){
            if(!ringing || !callsAllowed())return cancel()
        }else if(!RingListener.bound || !s.prefs().getBoolean("forward",false)){
            s.record("通知転送 · 通知サービス停止")
            return cancel()
        }
        if(!s.sendOneWhenFree()){
            if(s.ready && remaining>0)s.h.postDelayed(attempt,130)
            return
        }
        remaining--
        if(remaining==0)return cancel()
        deadline=SystemClock.elapsedRealtime()+2600
        s.h.postDelayed(attempt,1300)
    }
}
