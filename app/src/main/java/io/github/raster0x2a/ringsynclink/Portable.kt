package io.github.raster0x2a.ringsynclink

import java.security.MessageDigest
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID

data class AppRule(val id:String,val pulses:Int,val gap:Int,val cooldown:Int=0,val custom:List<Int> = emptyList()){
    init{
        require(id.length in 1..255 && id.matches(Regex("[A-Za-z][A-Za-z0-9_.]*")))
        require(pulses in 1..5 && gap in 1300..3000 && cooldown in 0..86400)
        require((custom.isEmpty() || custom.size==pulses-1) && custom.all{it in 1300..5000})
    }
}
data class DeviceConfig(val low:Int,val buzz:Boolean,val full:Boolean,val track:Boolean,val interval:Int,val save:Boolean){
    init{
        require(low in listOf(0,5,10,15,20,25,30,40,50))
        require(interval in listOf(0,5,15,30,60,120))
    }
}
data class Portable(val theme:Int,val quiet:Boolean,val filtered:Boolean,val nightStart:Int,val nightEnd:Int,
                    val profile:Int,val apps:List<AppRule>,val alarms:List<AlarmRule>,val device:DeviceConfig?){
    init{
        require(theme in 0..2 && profile in 0..2 && nightStart in 0..1439 && nightEnd in 0..1439)
        require(apps.size<=1000 && apps.distinctBy{it.id}.size==apps.size)
        require(alarms.size<=256 && alarms.distinctBy{it.id}.size==alarms.size)
        alarms.forEach{require(UUID.fromString(it.id).toString()==it.id && it.date.year in 1900..9999)}
    }
    fun encode():String{
        val body=buildString{
            appendLine("RingSyncLink|1")
            appendLine("settings|$theme|$quiet|$filtered|$nightStart|$nightEnd|$profile")
            device?.run{appendLine("device|$low|$buzz|$full|$track|$interval|$save")}
            apps.forEach{r->appendLine("app|${r.id}|${r.pulses}|${r.gap}|${r.cooldown}|${r.custom.joinToString(",")}")}
            alarms.forEach{r->appendLine("alarm|${r.id}|${r.date}|${r.time}|${r.days}|${r.count}|${r.enabled}")}
        }
        return body+"sha256|"+digest(body)+"\n"
    }
    companion object{
        const val LIMIT=524288
        private fun digest(raw:String)=MessageDigest.getInstance("SHA-256").digest(raw.toByteArray()).joinToString(""){"%02x".format(it)}
        fun decode(text:String):Portable{
            require(text.length in 1..LIMIT)
            val body=text.substringBeforeLast("sha256|")
            require(text==body+"sha256|"+digest(body)+"\n")
            val lines=body.removeSuffix("\n").split('\n')
            require(lines.size in 2..1259 && lines.first()=="RingSyncLink|1" && lines.all{it.length<=400})
            val g=lines[1].split('|')
            require(g.size==7 && g[0]=="settings")
            var device:DeviceConfig?=null
            val apps=mutableListOf<AppRule>()
            val alarms=mutableListOf<AlarmRule>()
            for(line in lines.drop(2)){
                val f=line.split('|')
                when(f.first()){
                    "device"->{require(f.size==7 && device==null)
                        device=DeviceConfig(f[1].toInt(),f[2].toBooleanStrict(),f[3].toBooleanStrict(),f[4].toBooleanStrict(),f[5].toInt(),f[6].toBooleanStrict())}
                    "app"->{require(f.size==6)
                        apps.add(AppRule(f[1],f[2].toInt(),f[3].toInt(),f[4].toInt(),if(f[5].isEmpty())emptyList() else f[5].split(',').map{it.toInt()}))}
                    "alarm"->{require(f.size==7)
                        alarms.add(AlarmRule(f[1],LocalDate.parse(f[2]),LocalTime.parse(f[3]),f[4].toInt(),f[5].toInt(),f[6].toBooleanStrict()))}
                    else->error("unknown field")
                }
            }
            return Portable(g[1].toInt(),g[2].toBooleanStrict(),g[3].toBooleanStrict(),g[4].toInt(),g[5].toInt(),g[6].toInt(),apps,alarms,device)
        }
    }
}
