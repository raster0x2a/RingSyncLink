package io.github.raster0x2a.ringsynclink

import android.os.SystemClock
import android.provider.Settings
import android.content.*

object R{object string{const val app_name=1}}
fun Context.prefs()=getSharedPreferences("ring",0)
fun Context.savedAddress():String?="fixture"
fun Context.allowed()=true
fun Context.record(line:String){}
object Alarms{
    fun schedule(c:Context){}
    fun encoded(rules:List<AlarmRule>)=rules.joinToString(","){it.id}
    fun list(c:Context)=emptyList<AlarmRule>()
    var permission=true
    val requests=mutableListOf<Int>()
    fun allowed(c:Context)=permission
    fun send(c:Context,n:Int){requests.add(n)}
}
class LinkService {
    companion object{var instance:LinkService?=null}
    val alerts=this
    val heartTimer=this
    fun cancelApp(){}
    fun reset(){}
    var start=SystemClock.now
    var ready=true
    var connectedAt=start
    var up=0L
    var drops=0
}
fun main(){
    settingsRoundTrip()
    val c=Context()
    check(c.buildLabel()=="RingSyncLink fixture (33) · 診断版")
    c.packageName="io.github.raster0x2a.ringsynclink"
    check(c.buildLabel().endsWith("通常版"))
    val s=LinkService()
    val journal=ConnectionJournal(c)
    val store=c.getSharedPreferences("connection_history",0)
    journal.begin()
    journal.save(s,true)
    for(minute in 1..480){
        SystemClock.now+=60000L
        when(minute){
            120->{
                s.ready=false
                s.drops++
                s.up=SystemClock.now-s.connectedAt
                journal.closed(s.up)
            }
            130->{s.connectedAt=SystemClock.now;s.ready=true}
        }
        journal.save(s,minute==120 || minute==130)
    }
    check(store.writes==97)
    val report=journal.report(s)
    check("97.92%" in report && "07:50:00" in report && "05:50:00" in report && "切断 1回" in report)
    // Unobserved time before/after process death cannot count as uptime.
    SystemClock.now+=217000
    val restarted=ConnectionJournal(c)
    check("中断" in restarted.report(null))
    restarted.begin()
    val newService=LinkService()
    restarted.save(newService,true)
    SystemClock.now+=60000
    restarted.save(newService,end=SessionEnd.STOP)
    restarted.save(newService,end=SessionEnd.DESTROY)
    val rows=ConnectionHistory.rows(store.getString("history",""))
    check(rows.map{it.elapsed}==listOf(60000L,28800000L))
    check(rows.map{it.end}==listOf(SessionEnd.STOP,SessionEnd.LOST))
    restarted.setEnabled(false)
    restarted.begin()
    restarted.save(newService,true)
    check(restarted.report(null).isEmpty() && !ConnectionJournal(c).enabled)
    println("8h simulation: 470 min connected, longest 350 min, 1 drop, 97 writes. Restart, gap, deletion OK.")
    val t=RingTimer
    val receiver=TimerReceiver()
    t.start(c,1,1)
    check(t.read(c)==null)
    c.prefs().edit().putBoolean("enabled",true).apply()
    c.manager.fail=true
    t.start(c,1,1)
    check(t.read(c)==null)
    c.manager.fail=false
    t.start(c,1,2)
    val old=c.manager.scheduled!!
    t.cancel(c)
    t.start(c,2,4)
    val active=c.manager.scheduled!!
    SystemClock.now+=60000
    receiver.onReceive(c,old)
    receiver.onReceive(c,active)
    check(Alarms.requests.isEmpty() && t.read(c)!!.count==4)
    SystemClock.now+=60000
    receiver.onReceive(c,active)
    receiver.onReceive(c,active)
    check(t.read(c)==null && Alarms.requests==listOf(4))
    t.start(c,1,3)
    SystemClock.now+=150001
    receiver.onReceive(c,c.manager.scheduled!!)
    check(t.read(c)==null && Alarms.requests==listOf(4))
    t.start(c,5,2)
    Settings.Global.boot++
    t.reconcile(c)
    check(t.read(c)==null)
    t.start(c,5,2)
    Alarms.permission=false
    t.reconcile(c)
    check(t.read(c)==null && c.manager.scheduled==null)
    println("Timer delivery, cancellation, duplicate, early, expired, reboot, scheduling failure and permission checks OK.")
}
