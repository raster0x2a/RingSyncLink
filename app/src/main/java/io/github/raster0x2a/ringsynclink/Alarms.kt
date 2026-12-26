package io.github.raster0x2a.ringsynclink

import android.app.*
import android.content.*
import android.os.PowerManager
import android.os.SystemClock
import org.json.JSONArray
import java.time.LocalDate
import java.time.LocalTime

object Alarms {
    private const val FIRE="io.github.raster0x2a.ringsynclink.ALARM"
    private const val due="alarmDue"
    fun allowed(c:Context)=c.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
    fun list(c:Context):List<AlarmRule>{
        val a=JSONArray(c.prefs().getString("alarmRules","[]")?:"[]")
        return (0 until a.length()).mapNotNull{ i->runCatching{
            val v=a.getJSONArray(i)
            AlarmRule(v.getString(0),LocalDate.parse(v.getString(1)),LocalTime.parse(v.getString(2)),v.getInt(3),v.getInt(4),v.getBoolean(5))
        }.getOrNull()}
    }
    fun encoded(rules:List<AlarmRule>):String{
        val a=JSONArray()
        for(r in rules)a.put(JSONArray().put(r.id).put(r.date.toString()).put(r.time.toString()).put(r.days).put(r.count).put(r.enabled))
        return a.toString()
    }
    private fun store(c:Context,rules:List<AlarmRule>){
        c.prefs().edit().putString("alarmRules",encoded(rules)).apply()
    }
    fun change(c:Context,r:AlarmRule,remove:Boolean=false){
        val rules=list(c).filterNot{it.id==r.id}
        store(c,if(remove)rules else rules+r)
        schedule(c)
    }
    fun next(c:Context)=c.prefs().getLong(due,0L)
    fun schedule(c:Context){
        val am=c.getSystemService(AlarmManager::class.java)
        val now=System.currentTimeMillis()
        val rules=list(c)
        val next=rules.mapNotNull{it.next(now)}.minOrNull()
        val flags=PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val fire=PendingIntent.getBroadcast(c,901,Intent(c,AlarmReceiver::class.java).setAction(FIRE),flags)
        val edit=c.prefs().edit().remove(due)
        if(next==null || !allowed(c))am.cancel(fire)
        else try{
            val show=PendingIntent.getActivity(c,902,Intent(c,MainActivity::class.java).putExtra("alarms",true),flags)
            am.setAlarmClock(AlarmManager.AlarmClockInfo(next,show),fire)
            edit.putLong(due,next)
        }catch(e:Exception){am.cancel(fire);c.record("アラーム予約失敗 "+e.javaClass.simpleName)}
        edit.apply()
    }
    fun receive(c:Context,action:String?){
        if(action!=FIRE){schedule(c);return}
        val at=next(c)
        val age=System.currentTimeMillis()-at
        if(at<=0 || age<0){schedule(c);return}
        val rules=list(c)
        val matching=rules.filter{it.next(at-1)==at}
        if(matching.any{it.days==0})store(c,rules.map{if(it in matching&&it.days==0)it.copy(enabled=false) else it})
        c.prefs().edit().remove(due).apply()
        schedule(c)
        val count=matching.maxOfOrNull{it.count}?:return
        if(age>90000){c.record("アラーム · 期限切れ");return}
        send(c,count)
    }
    fun send(c:Context,count:Int){
        if(!c.prefs().getBoolean("enabled",false)||!c.allowed()||c.savedAddress()==null){
            c.record("アラーム · 接続管理停止中のため未送信");return
        }
        val service=LinkService.instance
        if(service!=null){service.alarm.begin(count);return}
        try{
            c.startForegroundService(Intent(c,LinkService::class.java).setAction("alarm").putExtra("count",count))
        }catch(e:Exception){c.record("アラーム起動失敗 "+e.javaClass.simpleName)}
    }
}
class AlarmReceiver:BroadcastReceiver(){
    override fun onReceive(c:Context,i:Intent){Alarms.receive(c,i.action)}
}

class AlarmRun(private val s:LinkService){
    private val lock by lazy{s.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"RingSyncLink:Alarm").apply{setReferenceCounted(false)}}
    var remaining=0;private set
    private var deadline=0L
    private var waiting=false
    private val tick=Runnable{step()}
    fun begin(n:Int){
        if(n !in 1..30)return
        remaining=Countdown.mergedCount(remaining,n)
        lock.acquire(90000L)
        deadline=SystemClock.elapsedRealtime()+30000
        s.record("アラーム開始 · ${remaining}回")
        s.refresh()
        if(!waiting)step()
    }
    private fun step(){
        s.h.removeCallbacks(tick)
        if(remaining<=0)return
        if(SystemClock.elapsedRealtime()>=deadline){stop("アラーム · 接続または書込待ち時間切れ");return}
        if(!waiting && s.sendOneWhenFree(true)){waiting=true;deadline=SystemClock.elapsedRealtime()+10000}
        s.h.postDelayed(tick,180)
    }
    fun written(ok:Boolean){
        if(!waiting)return
        waiting=false
        if(!ok){stop("アラーム · 書込失敗");return}
        remaining--
        if(remaining<=0){stop("アラーム · 全回数の書込完了");return}
        s.h.removeCallbacks(tick)
        s.h.postDelayed(tick,1300)
    }
    fun disconnected(){if(waiting)stop("アラーム · 書込中に切断")}
    fun stop(reason:String="アラーム停止"){
        if(remaining<=0 && !waiting && deadline==0L)return
        remaining=0;waiting=false;deadline=0
        s.h.removeCallbacks(tick)
        if(lock.isHeld)lock.release()
        s.record(reason);s.refresh()
    }
}
