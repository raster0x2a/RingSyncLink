package io.github.raster0x2a.ringsynclink

import android.content.Context
import android.util.Base64

class MotionArchive(c:Context){
    private val prefs=c.getSharedPreferences("motion_traces_v1",Context.MODE_PRIVATE)
    fun keys()=prefs.all.keys.mapNotNull{it.toLongOrNull()}.sortedDescending()
    fun read(key:Long)=runCatching{
        MotionTrace.decode(Base64.decode(requireNotNull(prefs.getString(key.toString(),null)),Base64.NO_WRAP))
    }.getOrNull()
    fun save(trace:MotionTrace){
        if(trace.points.isEmpty())return
        val old=keys()
        val key=maxOf(trace.created,(old.firstOrNull()?:0L)+1)
        val edit=prefs.edit().putString(key.toString(),Base64.encodeToString(trace.bytes(),Base64.NO_WRAP))
        old.drop(11).forEach{edit.remove(it.toString())}
        edit.apply()
    }
    fun remove(id:Long){prefs.edit().remove(id.toString()).apply()}
}
