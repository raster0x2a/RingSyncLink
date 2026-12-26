@file:Suppress("MissingPermission")
package io.github.raster0x2a.ringsynclink

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.ComponentName
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.content.pm.PackageManager
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager

const val PHONE_PERMISSION=android.Manifest.permission.READ_PHONE_STATE
fun Context.phoneAllowed()=checkSelfPermission(PHONE_PERMISSION)==PackageManager.PERMISSION_GRANTED
fun Context.selectedApps()=prefs().getStringSet("packages",emptySet()).orEmpty()

fun Context.pulseCount(pkg:String)=prefs().getInt("pulses."+pkg,1).coerceIn(1,5)
fun Context.pulseGap(pkg:String)=prefs().getInt("gap."+pkg,1300).coerceIn(1300,3000)

class RingListener:NotificationListenerService(){
    companion object {
        var bound=false
            private set
        var phase="未起動"
            private set
        private val main=Handler(Looper.getMainLooper())
        private var token=0
        var pending=false
            private set
        private fun allowed(c:Context)=c.getSystemService(NotificationManager::class.java)
            .isNotificationListenerAccessGranted(ComponentName(c,RingListener::class.java))
        fun reconnect(context:Context,repair:Boolean=false){
            val c=context.applicationContext
            if(bound || pending || !c.prefs().getBoolean("forward",false))return
            if(!allowed(c)){c.record("通知アクセス未許可");return}
            val id=++token
            pending=true
            val name=ComponentName(c,RingListener::class.java)
            if(repair){
                val pm=c.packageManager
                try{
                    try{
                        pm.setComponentEnabledSetting(name,PackageManager.COMPONENT_ENABLED_STATE_DISABLED,PackageManager.DONT_KILL_APP)
                    }finally{
                        pm.setComponentEnabledSetting(name,PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,PackageManager.DONT_KILL_APP)
                    }
                    c.record("通知サービスを再登録")
                }catch(e:Exception){c.record("通知サービス再登録失敗 "+e.javaClass.simpleName)}
            }
            main.postDelayed({
                if(id!=token || bound)return@postDelayed
                if(!c.prefs().getBoolean("forward",false)){pending=false;return@postDelayed}
                if(!allowed(c)){pending=false;c.record("通知アクセスを再確認してください");return@postDelayed}
                runCatching{requestRebind(name)}
                    .onSuccess{c.record("通知サービス再接続を要求 · "+phase)}
                    .onFailure{pending=false;c.record("再接続要求に失敗 "+it.javaClass.simpleName)}
            },if(repair)1500L else 250L)
            main.postDelayed({
                if(id==token && pending){
                    pending=false
                    if(!bound && c.prefs().getBoolean("forward",false))
                        c.record("通知サービス応答なし · "+phase+if(allowed(c))" · 許可済み" else " · 未許可")
                }
            },10000L)
        }
        fun stopWaiting(){token++;pending=false}
    }
    private val policy=AlertPolicy()
    private val window=AlertWindow()
    private var destroying=false
    private fun decision(reason:String){record("通知転送 · $reason")}
    private fun stage(value:String){
        phase=value
        record("通知サービス · $value")
    }
    override fun onCreate(){
        super.onCreate()
        stage("起動")
    }
    override fun onBind(intent:Intent):android.os.IBinder?{
        val result=super.onBind(intent)
        stage(if(result!=null)"OSから接続要求を受信" else "接続要求に応答できません")
        return result
    }
    override fun onListenerConnected(){
        super.onListenerConnected()
        bound=true
        stopWaiting()
        stage("接続済み")
    }
    override fun onListenerDisconnected(){
        super.onListenerDisconnected()
        bound=false
        if(destroying)return
        stage("切断")
        reconnect(this)
    }
    override fun onDestroy(){
        destroying=true
        bound=false
        super.onDestroy()
        stage("終了")
    }
    override fun onNotificationPosted(sbn:StatusBarNotification, rankings:RankingMap){
        if(sbn.packageName==packageName || !prefs().getBoolean("forward",false))return
        val selected=sbn.packageName in selectedApps()
        if(!selected)return
        if(nightNow())return decision("おやすみ時間")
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
        if(ranked && rank.isSuspended)return decision("停止中のアプリ")
        val mode=currentInterruptionFilter
        val modeName=when(mode){
            NotificationManager.INTERRUPTION_FILTER_ALL->"通常"
            NotificationManager.INTERRUPTION_FILTER_PRIORITY->"優先のみ"
            NotificationManager.INTERRUPTION_FILTER_NONE->"全抑制"
            NotificationManager.INTERRUPTION_FILTER_ALARMS->"アラームのみ"
            else->"不明"
        }
        val allowed=if(ranked)rank.matchesInterruptionFilter() else mode==NotificationManager.INTERRUPTION_FILTER_ALL
        val summary=n.flags and Notification.FLAG_GROUP_SUMMARY!=0
        val importance=if(ranked)rank.importance else -1
        val details="端末=$modeName 判定="+(if(!ranked)"取得不可" else if(allowed)"許可" else "制限")+
            " 重要度=$importance"+(if(summary)" 要約" else "")
        val reason=policy.exclusion(prefs().getBoolean("includeQuiet",false),summary,
            ranked,importance,allowed,prefs().getBoolean("ringWhenFiltered",false))
        if(reason!=null)return decision("$reason · $details")
        val now=SystemClock.elapsedRealtime()
        val rule=appRule(sbn.packageName)
        if(window.cooling(rule.id,now,rule.cooldown))return decision("アプリ別の休止時間中")
        if(!policy.accept(now,sbn.key.hashCode(),selected,true,true))
            return decision("連続または重複のため抑制")
        if(!s.alerts.canQueue())return decision("着信または転送処理中")
        decision("対象を受信・振動を要求 · $details")
        window.sent(rule.id,now)
        s.alerts.appEvent(rule)
    }
}

class Alerts(private val s:LinkService){
    private var watcher:Watcher?=null
    val watching get()=watcher!=null
    private var ringing=false
    private var intervals=emptyList<Int>()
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
    private fun callsAllowed()=!s.nightNow() && s.phoneAllowed() && s.prefs().getBoolean("calls",false) &&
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
    fun appEvent(rule:AppRule){if(canQueue())queue(false,rule.pulses,rule.gap,rule.custom)}
    private fun queue(phone:Boolean,count:Int=2,delay:Int=1300,custom:List<Int> = emptyList()){
        cancel();call=phone;remaining=count;intervals=custom.ifEmpty{List(count-1){delay}}
        deadline=SystemClock.elapsedRealtime()+2000
        send()
    }
    private fun send(){
        if(!s.ready || remaining==0 || s.nightNow())return cancel()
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
        val gap=intervals[intervals.size-remaining].toLong()
        deadline=SystemClock.elapsedRealtime()+gap+1300
        s.h.postDelayed(attempt,gap)
    }
}
