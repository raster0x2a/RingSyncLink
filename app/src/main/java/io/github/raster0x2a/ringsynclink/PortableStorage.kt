package io.github.raster0x2a.ringsynclink

import android.content.Context

fun Context.appRule(id:String):AppRule{
    val p=prefs()
    val count=pulseCount(id)
    val custom=p.getString("custom.$id","").orEmpty().split(',').mapNotNull{it.toIntOrNull()}
        .takeIf{it.size==count-1 && it.all{gap->gap in 1300..5000}}?:emptyList()
    return AppRule(id,count,pulseGap(id),p.getInt("cooldown.$id",0),custom)
}

internal fun Context.portable():Portable{
    val p=prefs()
    val device=savedAddress()?.let{
        val b=powerPrefs()
        DeviceConfig(b.getInt("low",20),b.getBoolean("buzz",false),b.getBoolean("full",true),
            b.getBoolean("track",true),intervalMinutes(),keepReadings())
    }
    return Portable(p.getInt("appearance",0),p.getBoolean("includeQuiet",false),p.getBoolean("ringWhenFiltered",false),
        p.getInt("nightStart",0),p.getInt("nightEnd",0),p.getInt("profile",0),selectedApps().sorted().map{appRule(it)},Alarms.list(this),device)
}

internal fun Context.installConfig(v:Portable,applyDevice:Boolean){
    val p=prefs()
    val edit=p.edit().putInt("appearance",v.theme).putBoolean("includeQuiet",v.quiet)
        .putBoolean("ringWhenFiltered",v.filtered).putInt("nightStart",v.nightStart)
        .putInt("nightEnd",v.nightEnd).putInt("profile",v.profile)
        .putBoolean("forward",false).putStringSet("packages",v.apps.map{it.id}.toSet())
        .putString("alarmRules",Alarms.encoded(v.alarms))
    for(id in selectedApps())for(key in listOf("gap.","pulses.","custom.","cooldown."))edit.remove(key+id)
    for(r in v.apps){
        edit.putInt("pulses."+r.id,r.pulses).putInt("gap."+r.id,r.gap)
            .putInt("cooldown."+r.id,r.cooldown).putString("custom."+r.id,r.custom.joinToString(","))
    }
    edit.apply()
    LinkService.instance?.alerts?.cancelApp()
    if(applyDevice && savedAddress()!=null)v.device?.let{d->
        powerPrefs().edit().putInt("low",d.low).putBoolean("buzz",d.buzz).putBoolean("full",d.full)
            .putBoolean("track",d.track).remove("lowSent").remove("fullSent").apply()
        health().edit().putInt("interval",d.interval).putBoolean("save",d.save).apply()
        LinkService.instance?.heartTimer?.reset()
    }
    Alarms.schedule(this)
}
