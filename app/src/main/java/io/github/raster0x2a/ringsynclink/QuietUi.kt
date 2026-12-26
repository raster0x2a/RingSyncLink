package io.github.raster0x2a.ringsynclink

import android.app.*
import android.content.Context
import android.widget.*
import java.time.LocalTime

fun Context.nightNow():Boolean{
    val p=prefs()
    return AlertWindow.asleep(p.getInt("nightStart",0),p.getInt("nightEnd",0),LocalTime.now().toSecondOfDay()/60)
}

fun MainActivity.quietMenu(){
    var start=prefs().getInt("nightStart",0)
    var end=prefs().getInt("nightEnd",0)
    val enabled=start!=end
    if(!enabled){start=1320;end=420}
    val box=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(18),0,dp(18),0)}
    fun fmt(m:Int)="%02d:%02d".format(m/60,m%60)
    val b=Button(this)
    val e=Button(this)
    box.addView(b);box.addView(e)
    fun show(){b.text="開始  "+fmt(start);e.text="終了  "+fmt(end)}
    show()
    b.setOnClickListener{TimePickerDialog(this,{_,h,m->start=h*60+m;show()},start/60,start%60,true).show()}
    e.setOnClickListener{TimePickerDialog(this,{_,h,m->end=h*60+m;show()},end/60,end%60,true).show()}
    fun save(x:Int,y:Int){
        prefs().edit().putInt("nightStart",x).putInt("nightEnd",y).apply()
        if(nightNow())LinkService.instance?.alerts?.cancelApp()
        toast(if(x==y)"おやすみ時間をオフにしました" else "毎日 "+fmt(x)+" ～ "+fmt(y))
    }
    AlertDialog.Builder(this).setTitle("おやすみ時間 · "+if(enabled)"オン" else "オフ")
        .setMessage("指定時間はアプリ通知・電話着信・低残量の振動を休止します。アラーム、タイマー、Web通知は対象外です。開始と終了が同じならオフです。")
        .setView(box).setPositiveButton("保存"){_,_->save(start,end)}
        .setNeutralButton("オフ"){_,_->save(0,0)}.setNegativeButton("戻る",null).show()
}
fun MainActivity.alertHistory(){
    val p=prefs()
    val n=p.logSize()
    val lines=(0 until minOf(n,LOG_CAPACITY.toLong()).toInt()).map{p.logAt(n-it-1)}
        .filter{"通知転送 · " in it}
    val accepted=lines.count{"対象を受信・振動を要求" in it}
    AlertDialog.Builder(this).setTitle("通知の判定履歴")
        .setMessage("接続ログ内の判定・処理 ${lines.size}件　振動要求 $accepted 件\n要求は振動完了を示しません。\n\n"+lines.take(50).joinToString("\n\n").ifEmpty{"判定履歴はありません"})
        .setPositiveButton("閉じる",null).show()
}
