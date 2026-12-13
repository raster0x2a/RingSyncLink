package io.github.raster0x2a.ringsynclink

// Times come from elapsedRealtime. Never retain a notification key or its contents.
class AlertPolicy {
    // Android importance 0 = blocked, 3 = default. Only an explicit opt-in can relax interruption filtering.
    @JvmOverloads
    fun exclusion(quiet:Boolean, summary:Boolean, ranked:Boolean, importance:Int, allowed:Boolean, ringWhenFiltered:Boolean=false):String? = when {
        ranked && importance==0 -> "ブロックされた通知"
        !allowed && !ringWhenFiltered -> "割り込み制限のため対象外"
        !quiet && !ranked -> "通知の重要度を取得できません"
        !quiet && summary -> "グループ要約のため対象外"
        !quiet && importance<3 -> "低重要度のため対象外"
        else -> null
    }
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
