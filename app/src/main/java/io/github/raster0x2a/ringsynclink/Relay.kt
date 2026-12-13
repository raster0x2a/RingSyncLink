package io.github.raster0x2a.ringsynclink

import android.content.Context
import android.os.PowerManager
import android.os.SystemClock
import org.json.JSONObject
import java.net.URL
import java.security.SecureRandom
import java.util.concurrent.Executors
import javax.net.ssl.HttpsURLConnection

// Optional developer-owned HTTPS origin. Never fall back to a shared server.
fun Context.relayOrigin():String? {
    val id=resources.getIdentifier("ringping_origin","string",packageName)
    if(id==0)return null
    val origin=getString(id).trim().trimEnd('/')
    val uri=runCatching{java.net.URI(origin)}.getOrNull() ?: return null
    return origin.takeIf { uri.scheme=="https" && !uri.host.isNullOrBlank() &&
        uri.userInfo==null && uri.rawPath.isNullOrEmpty() &&
        uri.rawQuery==null && uri.rawFragment==null }
}
private val io=Executors.newSingleThreadExecutor()
private fun randomKey()=ByteArray(32).also{SecureRandom().nextBytes(it)}.joinToString(""){"%02x".format(it)}
private data class Channel(val site:String,val owner:String,val link:String){
    fun api(op:String,id:Long=0):Long{
        val bytes=JSONObject().put("op",op).put("key",owner).put("link",link).put("id",id).toString().toByteArray()
        val c=URL("$site/api/ring").openConnection() as HttpsURLConnection
        c.connectTimeout=5000;c.readTimeout=6500;c.instanceFollowRedirects=false
        c.requestMethod="POST";c.doOutput=true;c.useCaches=false
        c.setRequestProperty("Content-Type","application/json")
        c.setFixedLengthStreamingMode(bytes.size)
        c.outputStream.use{it.write(bytes)}
        val code=c.responseCode; if(code!=200){c.disconnect();error("HTTP $code")}
        val data=JSONObject(c.inputStream.bufferedReader().use{it.readText()})
        check(!data.has("error") && (data.optBoolean("ok") || data.optLong("sent")>0))
        return data.optLong("sent")
    }
}
class Relay(private val s:LinkService){
    private val p=s.prefs()
    private val lock=s.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"RingSyncLink:Web")
    private var channel:Channel?=null
    private var running=false
    private var generation=0
    private var misses=0
    private var lastOk=0L
    private var pending=0L
    private var until=0L
    private var writing=0L
    private var message="接続待ち"
    private val tick=Runnable{request("poll")}
    private val retry=Runnable{deliver()}
    val enabled get()=p.getBoolean("web",false)
    val status get()=when{
        !enabled -> "受信オフ"
        !s.ready -> "リングの接続待ち"
        online -> "受信中"
        message=="受信中" -> "通信を確認中"
        else -> message
    }
    val online get()=running && lastOk>0 && SystemClock.elapsedRealtime()-lastOk<6500
    fun url()=channel?.takeIf{online}?.let{"${it.site}/#send="+it.link}
    fun configure(on:Boolean,rotate:Boolean=false){
        if(!on || rotate)pause()
        val edit=p.edit().putBoolean("web",on)
        if(rotate)edit.remove("sendKey")
        edit.apply()
        s.record(if(rotate)"送信用URLを変更中" else if(on)"Web受信オン" else "Web受信オフ")
        start()
        s.refresh()
    }
    fun start(){
        if(!enabled||!s.ready||running)return
        val site=s.relayOrigin()?:return
        // The first test build stored keys without an origin. Opt in to migration
        // only when the developer explicitly identifies that same HTTPS server.
        val legacy=s.resources.getIdentifier("ringping_legacy_origin","string",s.packageName)
        val previous=p.getString("webSite",null) ?: if(legacy!=0)s.getString(legacy) else null
        val same=previous==site
        val c=Channel(site,p.getString("webOwner",null)?.takeIf{same}?:randomKey(),
            p.getString("sendKey",null)?.takeIf{same}?:randomKey())
        p.edit().putString("webSite",site).putString("webOwner",c.owner).putString("sendKey",c.link).apply()
        channel=c;running=true;generation++;misses=0;message="サイトに接続中"
        // Held only during opt-in reception. Released on disconnect, disable or service teardown.
        if(!lock.isHeld)lock.acquire()
        request("start")
    }
    fun pause(){
        val c=channel
        running=false;generation++;channel=null;lastOk=0;writing=0;pending=0
        s.h.removeCallbacks(tick);s.h.removeCallbacks(retry)
        if(lock.isHeld)lock.release()
        if(c!=null)io.execute{runCatching{c.api("stop")}}
    }
    private fun request(op:String){
        val c=channel?:return
        val gen=generation
        io.execute{
            val began=SystemClock.elapsedRealtime()
            val result=runCatching{c.api(op)}
            val received=SystemClock.elapsedRealtime()
            s.h.post{
                if(gen!=generation || !running)return@post
                val id=result.getOrNull()
                if(id==null){
                    lastOk=0;misses++;message="通信を再試行中"
                    if(misses==1){s.record("Web通信失敗 "+result.exceptionOrNull()?.javaClass?.simpleName);s.refresh()}
                    s.h.postDelayed({if(gen==generation)request(op)},(1000L shl misses.coerceAtMost(4)))
                }else{
                    val first=lastOk==0L
                    misses=0;lastOk=received;message="受信中"
                    if(first){s.record("Web受信開始");s.refresh()}
                    if(id>0 && pending==0L && writing==0L){
                        pending=id;until=received+1800;s.record("Web通知を受信");deliver()
                    }
                    s.h.postDelayed(tick,if(op=="start")100L else (1600L-(received-began)).coerceAtLeast(150L))
                }
            }
        }
    }
    private fun deliver(){
        if(!running || pending==0L)return
        if(SystemClock.elapsedRealtime()>until){pending=0;s.record("Web通知は通信待ちで期限切れ");return}
        if(s.sendOneWhenFree()){
            writing=pending;pending=0
        }else if(running)s.h.postDelayed(retry,120)
    }
    fun written(){
        val c=channel?:return
        val id=writing
        if(id==0L)return
        writing=0
        val gen=generation
        io.execute{
            val ok=runCatching{c.api("done",id)}.isSuccess
            s.h.post{if(gen==generation)s.record(if(ok)"Webに書込完了を報告" else "Webへの書込完了報告に失敗")}
        }
    }
}
