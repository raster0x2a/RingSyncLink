package io.github.raster0x2a.ringsynclink

import android.content.Context
import android.os.SystemClock

fun Context.buildLabel():String{
    val info=packageManager.getPackageInfo(packageName,0)
    val edition=if(packageName.endsWith(".inspect"))"診断版" else "通常版"
    return "${getString(R.string.app_name)} ${info.versionName} (${info.longVersionCode}) · $edition"
}

class ConnectionJournal(context:Context){
    private val store=context.getSharedPreferences("connection_history",Context.MODE_PRIVATE)
    private var began=0L
    private var last:Long?=null
    private var best=0L
    val enabled get()=store.getBoolean("enabled",true)
    fun setEnabled(on:Boolean){
        store.edit().clear().putBoolean("enabled",on).apply()
        last=null
    }
    private fun previous()=store.getString("history","").orEmpty()
    fun begin(){
        val stale=ConnectionSample.decode(store.getString("live","").orEmpty())
        if(enabled && stale!=null){
            store.edit().putString("history",ConnectionHistory.archive(previous(),stale)).remove("live").apply()
        }
        began=System.currentTimeMillis()
        last=null
        best=0L
    }
    fun closed(duration:Long){best=maxOf(duration,best)}
    private fun snapshot(s:LinkService,now:Long,end:SessionEnd):ConnectionSample{
        val current=if(s.ready)(now-s.connectedAt).coerceAtLeast(0) else 0L
        return ConnectionHistory.sample(began,System.currentTimeMillis(),s.start,now,s.up,current,s.drops,best,end)
    }
    fun save(s:LinkService,force:Boolean=false,end:SessionEnd=SessionEnd.LIVE){
        if(!enabled || began==0L)return
        val now=SystemClock.elapsedRealtime()
        if(!force && end==SessionEnd.LIVE && last?.let{now-it<300000}==true)return
        val sample=snapshot(s,now,end)
        val edit=store.edit()
        if(end==SessionEnd.LIVE)edit.putString("live",sample.encode())
        else{
            edit.remove("live").putString("history",ConnectionHistory.archive(previous(),sample))
            began=0L
        }
        edit.apply()
        last=now
    }
    fun report(s:LinkService?)=rows(s).joinToString("\n\n"){it.summary()}
    fun rows(s:LinkService?):List<ConnectionSample>{
        if(!enabled)return emptyList()
        val live=if(s!=null && began!=0L)snapshot(s,SystemClock.elapsedRealtime(),SessionEnd.LIVE)
            else ConnectionSample.decode(store.getString("live","").orEmpty())?.copy(end=SessionEnd.LOST)
        return listOfNotNull(live)+ConnectionHistory.rows(previous())
    }
}
