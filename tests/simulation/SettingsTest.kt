package io.github.raster0x2a.ringsynclink

import android.content.Context

fun Context.powerPrefs()=getSharedPreferences("battery",0)
fun Context.health()=getSharedPreferences("health",0)
fun Context.keepReadings()=health().getBoolean("save",false)
fun Context.intervalMinutes()=health().getInt("interval",0)
fun Context.selectedApps()=prefs().getStringSet("packages")
fun Context.pulseCount(pkg:String)=prefs().getInt("pulses.$pkg",1)
fun Context.pulseGap(pkg:String)=prefs().getInt("gap.$pkg",1300)

fun settingsRoundTrip(){
    val source=Context()
    val to=Context()
    source.prefs().edit().putStringSet("packages",setOf("app.demo")).putInt("pulses.app.demo",3)
        .putInt("cooldown.app.demo",5).putString("custom.app.demo","1500,2500")
        .putInt("nightStart",1320).putInt("nightEnd",360).putString("address","excluded-address")
        .putString("sendKey","excluded-link").putString("webOwner","excluded-owner")
        .putBoolean("externalPrompt",true).putString("event.1","excluded-log").apply()
    source.health().edit().putBoolean("save",true).putInt("interval",60).putString("HEART","excluded-reading").apply()
    source.powerPrefs().edit().putInt("low",10).putString("series","excluded-power").apply()
    val text=source.portable().encode()
    check("excluded" !in text && "externalPrompt" !in text)
    val restored=Portable.decode(text)
    to.prefs().edit().putString("address","target-device").putString("webOwner","target-owner")
        .putBoolean("forward",true).putStringSet("packages",setOf("app.old")).putInt("pulses.app.old",5).apply()
    to.health().edit().putString("HEART","target-reading").apply()
    to.installConfig(restored,false)
    check(to.selectedApps()==setOf("app.demo"))
    check(!to.prefs().contains("pulses.app.old") && !to.prefs().getBoolean("forward",true))
    check(!to.keepReadings() && to.intervalMinutes()==0)
    check(to.prefs().getString("address","")=="target-device" && to.prefs().getString("webOwner","")=="target-owner")
    check(!to.prefs().contains("externalPrompt"))
    to.installConfig(restored,true)
    check(to.health().getString("HEART","")=="target-reading")
    check(to.portable()==restored)
    println("Settings migration: selective restore, app patterns, private field exclusion and destination history OK")
}
