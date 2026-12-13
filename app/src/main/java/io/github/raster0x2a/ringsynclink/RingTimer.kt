package io.github.raster0x2a.ringsynclink

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.*
import android.os.SystemClock
import android.provider.Settings

object RingTimer {
    private const val DUE="timerDue"
    private const val COUNT="timerCount"
    private const val BOOT="timerBoot"
    private fun boot(c:Context)=Settings.Global.getInt(c.contentResolver,Settings.Global.BOOT_COUNT,-1)
    private fun pending(c:Context,due:Long)=PendingIntent.getBroadcast(c,903,
        Intent(c,TimerReceiver::class.java).putExtra(DUE,due),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    fun read(c:Context):Countdown?{
        val p=c.prefs()
        val due=p.getLong(DUE,0)
        val count=p.getInt(COUNT,0)
        return if(due>0 && count in 1..30)Countdown(due,count) else null
    }
    fun cancel(c:Context){
        if(!c.prefs().contains(DUE))return
        c.prefs().edit().remove(DUE).remove(COUNT).remove(BOOT).apply()
        c.getSystemService(AlarmManager::class.java).cancel(pending(c,0))
        c.record("タイマーを解除")
    }
    private fun schedule(c:Context,t:Countdown){
        c.getSystemService(AlarmManager::class.java).setExactAndAllowWhileIdle(
            AlarmManager.ELAPSED_REALTIME_WAKEUP,t.due,pending(c,t.due))
    }
    fun start(c:Context,minutes:Int,count:Int):String{
        if(read(c)!=null)return "実行中のタイマーを解除してください"
        if(!Alarms.allowed(c))return "アラームとリマインダーを許可してください"
        if(!c.allowed() || c.savedAddress()==null || !c.prefs().getBoolean("enabled",false))return "先に接続管理を開始してください"
        val t=Countdown.after(SystemClock.elapsedRealtime(),minutes,count)
        return try{
            val b=boot(c)
            schedule(c,t)
            c.prefs().edit().putLong(DUE,t.due).putInt(COUNT,count).putInt(BOOT,b).apply()
            c.record("タイマー開始 · ${minutes}分 · ${count}回")
            "タイマーを開始しました"
        }catch(e:Exception){
            c.record("タイマー予約失敗 "+e.javaClass.simpleName)
            "タイマーを予約できませんでした"
        }
    }
    fun reconcile(c:Context,update:Boolean=false){
        val t=read(c)?:return
        val now=SystemClock.elapsedRealtime()
        if(c.prefs().getInt(BOOT,-2)!=boot(c) || !Alarms.allowed(c) || !c.prefs().getBoolean("enabled",false) ||
            now-t.due>90000 || t.due-now>86400000)cancel(c)
        else if(update || now<t.due)runCatching{schedule(c,t)}.onFailure{cancel(c)}
    }
    fun fire(c:Context,i:Intent){
        val t=read(c)?:return
        val scheduled=i.getLongExtra(DUE,0)
        if(scheduled!=t.due)return
        val now=SystemClock.elapsedRealtime()
        if(c.prefs().getInt(BOOT,-2)!=boot(c)){cancel(c);return}
        if(now<t.due){reconcile(c);return}
        c.prefs().edit().remove(DUE).remove(COUNT).remove(BOOT).apply()
        if(!t.deliver(now,scheduled)){c.record("タイマー · 期限切れ");return}
        c.record("タイマー終了 · ${t.count}回")
        Alarms.send(c,t.count)
    }
}
class TimerReceiver:BroadcastReceiver(){
    override fun onReceive(c:Context,i:Intent)=RingTimer.fire(c,i)
}
