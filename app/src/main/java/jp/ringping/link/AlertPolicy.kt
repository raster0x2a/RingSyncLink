package jp.ringping.link

// Times come from elapsedRealtime. Never retain a notification key or its contents.
class AlertPolicy {
    private var last=-5000L
    private val recent=linkedMapOf<Int,Long>()
    fun accept(now:Long, key:Int, selected:Boolean, interruptible:Boolean, transientAlert:Boolean):Boolean {
        if(!selected || !interruptible || !transientAlert)return false
        recent.entries.removeAll { now-it.value>=5000 }
        if(recent.containsKey(key) || now-last<2000)return false
        recent[key]=now
        last=now
        return true
    }
}
