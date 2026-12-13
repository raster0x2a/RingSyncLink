package android.app

import android.content.*

class PendingIntent(val intent:Intent){
    companion object{
        const val FLAG_UPDATE_CURRENT=1
        const val FLAG_IMMUTABLE=2
        fun getBroadcast(c:Context,id:Int,i:Intent,flags:Int)=PendingIntent(i)
    }
}
class AlarmManager {
    companion object{const val ELAPSED_REALTIME_WAKEUP=2}
    var scheduled:Intent?=null
    var fail=false
    fun cancel(p:PendingIntent){scheduled=null}
    fun setExactAndAllowWhileIdle(type:Int,due:Long,p:PendingIntent){
        if(fail)throw SecurityException()
        check(type==ELAPSED_REALTIME_WAKEUP && due>0)
        scheduled=p.intent
    }
}
