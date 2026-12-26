package android.content

import android.app.AlarmManager

// In-memory, synchronous doubles. No Android runtime or Bluetooth calls.
class Context {
    companion object{const val MODE_PRIVATE=0}
    val stores=mutableMapOf<String,Store>()
    val manager=AlarmManager()
    val contentResolver=Any()
    val packageManager=this
    var packageName="jp.ringping.link.inspect"
    val versionName="fixture"
    val longVersionCode=33L
    fun getPackageInfo(id:String,flags:Int)=this
    fun getString(id:Int)="RingSyncLink"
    fun getSharedPreferences(name:String,mode:Int)=stores.getOrPut(name){Store()}
    fun getSystemService(type:Class<AlarmManager>)=manager
}
class Store {
    private val data=mutableMapOf<String,Any>()
    var writes=0
    fun getString(k:String,d:String)=data[k] as? String?:d
    fun getLong(k:String,d:Long)=data[k] as? Long?:d
    fun getInt(k:String,d:Int)=data[k] as? Int?:d
    fun getBoolean(k:String,d:Boolean)=data[k] as? Boolean?:d
    fun getStringSet(k:String)= (data[k] as? Set<*>)?.filterIsInstance<String>()?.toSet()?:emptySet()
    fun contains(k:String)=data.containsKey(k)
    fun edit()=Editor()
    inner class Editor {
        private val changes=data.toMutableMap()
        fun clear()=apply{changes.clear()}
        fun remove(k:String)=apply{changes.remove(k)}
        fun putString(k:String,v:String)=apply{changes[k]=v}
        fun putStringSet(k:String,v:Set<String>)=apply{changes[k]=v.toSet()}
        fun putInt(k:String,v:Int)=apply{changes[k]=v}
        fun putLong(k:String,v:Long)=apply{changes[k]=v}
        fun putBoolean(k:String,v:Boolean)=apply{changes[k]=v}
        fun apply(){data.clear();data.putAll(changes);writes++}
    }
}
abstract class BroadcastReceiver { abstract fun onReceive(c:Context,i:Intent) }
class Intent(c:Context,type:Class<*>){
    private val values=mutableMapOf<String,Long>()
    fun putExtra(k:String,v:Long)=apply{values[k]=v}
    fun getLongExtra(k:String,d:Long)=values[k]?:d
}
