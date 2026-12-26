package io.github.raster0x2a.ringsynclink

import android.app.*
import android.content.Context
import android.graphics.*
import android.os.*
import android.view.View
import android.widget.*

fun Context.linkProfile()=LinkProfile.values().getOrNull(prefs().getInt("profile",0))?:LinkProfile.STANDARD

fun MainActivity.profileMenu(){
    val modes=LinkProfile.values()
    val items=modes.map{"${it.title}　電波 ${it.rssi/1000}秒 / 電池 ${it.battery/60000}分"}.toTypedArray()
    AlertDialog.Builder(this).setTitle("接続モード").setSingleChoiceItems(items,linkProfile().ordinal){d,i->
        prefs().edit().putInt("profile",i).apply()
        toast(modes[i].title+" · 次の定期処理から適用")
        d.dismiss()
    }.setNegativeButton("戻る",null).show()
}

fun MainActivity.diagnose(){
    val a=this
    val s=LinkService.instance
    val power=getSystemService(PowerManager::class.java)
    val box=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(20),0,dp(20),dp(20));setBackgroundColor(surface)}
    with(box){
        label("接続モード　"+linkProfile().title,16,ink,true)
        val checks=listOf(
            "リングの選択" to (savedAddress()!=null),
            "付近のデバイス" to allowed(),
            "接続管理" to prefs().getBoolean("enabled",false),
            "常駐サービス" to (s!=null),
            "リングの通信準備" to (s?.ready==true),
            "電池最適化の除外" to power.isIgnoringBatteryOptimizations(packageName),
            "通知へのアクセス" to accessGranted(),
            "正確なアラーム" to Alarms.allowed(a)
        )
        label(checks.joinToString("\n"){(name,ok)->(if(ok)"✓　" else "–　")+name},15,ink)
        label("「–」は未設定または停止中です。通知とアラームの権限は該当機能を使う場合のみ必要です。",13)
        s?.let{label(it.metrics.report(SystemClock.elapsedRealtime()),14,ink)}
        val rows=connectionRows().filter{it.elapsed>0}
        if(rows.isNotEmpty()){
            label("接続率　古い順 → 最新",16,ink,true)
            val plot=object:View(a){
                override fun onDraw(c:Canvas){
                    val paint=Paint(Paint.ANTI_ALIAS_FLAG)
                    val step=width.toFloat()/rows.size
                    rows.reversed().forEachIndexed{i,r->
                        val x=(i+.5f)*step
                        val w=minOf(step*.36f,dp(14).toFloat())
                        val h=(height-dp(26)).toFloat()
                        val rate=r.connected.toFloat()/r.elapsed
                        paint.color=pale
                        c.drawRoundRect(x-w,0f,x+w,h,5f,5f,paint)
                        paint.color=if(r.end==SessionEnd.LOST)muted else blue
                        c.drawRoundRect(x-w,h*(1-rate),x+w,h,5f,5f,paint)
                        paint.textSize=dp(10).toFloat();paint.textAlign=Paint.Align.CENTER
                        if(step>dp(23) || i==rows.lastIndex || i==0)c.drawText("%.0f".format(100*rate),x,height-dp(7).toFloat(),paint)
                    }
                }
            }
            plot.contentDescription=rows.reversed().joinToString{"%.1f%%".format(100.0*it.connected/it.elapsed)}
            addView(plot,-1,dp(144))
            label("各棒は1回の接続管理です。灰色は中断、数字は接続率（%）です。",13)
        }
    }
    AlertDialog.Builder(this).setTitle("接続診断").setView(ScrollView(a).apply{addView(box)})
        .setPositiveButton("閉じる",null).setNeutralButton("接続モード"){_,_->profileMenu()}.show()
}
