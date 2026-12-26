package io.github.raster0x2a.ringsynclink

import android.app.AlertDialog
import android.graphics.*
import android.os.SystemClock
import android.view.View
import android.widget.*
import java.text.SimpleDateFormat
import java.util.*

class HealthUi(private val a:MainActivity,box:LinearLayout,sleepBox:LinearLayout){
    private val timerButton:Button
    private val saving:Button
    private val history:Button
    private val sleepStatus:TextView
    private val syncSleep:Button
    private val showSleep:Button
    private val intervals=listOf(0,5,15,30,60,120)
    init{
        with(a){with(box){
            this@HealthUi.timerButton=action("心拍の定期測定"){pickInterval()}
            this@HealthUi.saving=action("履歴保存"){
                if(a.keepReadings())changeSave(false)
                else AlertDialog.Builder(a).setTitle("測定結果を端末に保存しますか？")
                    .setMessage("このリングの心拍数・SpO₂・HRVを各500件まで記録します。保存をオフにしても履歴は残ります。履歴画面から削除できます。")
                    .setNegativeButton("戻る",null).setPositiveButton("保存を開始"){_,_->changeSave(true)}.show()
            }
            this@HealthUi.history=action("履歴とグラフ"){selectMetric()}
            label("定期測定は接続中のみ。省電力制御で遅れることがあります。",14)
        }
        with(sleepBox){
            label("睡眠",18,ink,true)
            this@HealthUi.sleepStatus=label("",15)
            this@HealthUi.syncSleep=action("睡眠を取得"){
                AlertDialog.Builder(a).setTitle("リングから睡眠を取得")
                    .setMessage("受信確認を返すため、他のアプリで同じ記録を再取得できない場合があります。結果は接続中のみ表示し、端末には保存しません。")
                    .setNegativeButton("戻る",null).setPositiveButton("取得"){_,_->LinkService.instance?.requestSleep();a.render()}.show()
            }
            this@HealthUi.showSleep=action("睡眠の一覧"){
                val service=LinkService.instance?:return@action
                AlertDialog.Builder(a).setTitle("睡眠の記録 · 最大14件")
                    .setItems(service.nights.map{it.describe()}.toTypedArray(),null)
                    .setNegativeButton("閉じる",null).setNeutralButton("表示を消去"){_,_->service.forgetSleep();a.render()}.show()
            }
        }}
    }
    fun update(s:LinkService?,paired:Boolean){
        val minutes=if(paired)a.intervalMinutes() else 0
        val due=s?.heartTimer?.due?:0L
        val eta=if(due>0) ((due-SystemClock.elapsedRealtime()+59999)/60000).coerceAtLeast(0) else 0L
        timerButton.text="心拍の定期測定  ·  "+when{
            minutes==0->"オフ"
            s?.ready!=true->"$minutes 分ごと（接続待ち）"
            due==0L->"予約失敗"
            eta==0L->"$minutes 分ごと（実行待ち）"
            else->"$minutes 分ごと（約 $eta 分後）"
        }
        saving.text="履歴保存  ·  "+if(paired && a.keepReadings())"オン" else "オフ"
        timerButton.isEnabled=paired;saving.isEnabled=paired;history.isEnabled=paired
        sleepStatus.text=if(s?.ready==true)s.sleepInfo else "リングの接続待ち"
        syncSleep.isEnabled=s?.ready==true && !s.sleepBusy && !s.testingLight && !s.lab.busy && s.batteryInfo!="取得中" && s.measuring==null
        syncSleep.alpha=if(syncSleep.isEnabled)1f else .5f
        showSleep.visibility=if(s!=null && !s.sleepBusy && s.nights.isNotEmpty())View.VISIBLE else View.GONE
    }
    private fun changeSave(save:Boolean){
        a.health().edit().putBoolean("save",save).apply()
        a.render()
    }
    private fun pickInterval(){
        AlertDialog.Builder(a).setTitle("心拍の定期測定")
            .setSingleChoiceItems(intervals.map{if(it==0)"オフ" else "$it 分ごと"}.toTypedArray(),intervals.indexOf(a.intervalMinutes())){dialog,i->
                a.health().edit().putInt("interval",intervals[i]).apply()
                LinkService.instance?.heartTimer?.reset()
                dialog.dismiss();a.render()
            }.setNegativeButton("戻る",null).show()
    }
    private fun selectMetric(){
        val metrics=Metric.values()
        val store=a.health()
        AlertDialog.Builder(a).setTitle("このリングの測定履歴")
            .setItems(metrics.map{it.title+"   ·   "+History.decode(store.getString(it.name,"").orEmpty()).size+"件"}.toTypedArray()){_,i->
                display(metrics[i])
            }.setNegativeButton("閉じる",null).setNeutralButton("全件削除"){_,_->
                AlertDialog.Builder(a).setTitle("このリングの測定履歴をすべて削除しますか？")
                    .setMessage("履歴保存もオフにします。定期測定の設定は変わりません。")
                    .setPositiveButton("削除"){_,_->
                        val e=store.edit().putBoolean("save",false)
                        metrics.forEach{e.remove(it.name)}
                        e.apply();a.render()
                    }.setNegativeButton("戻る",null).show()
            }.show()
    }
    private fun display(m:Metric){
        val data=History.decode(a.health().getString(m.name,"").orEmpty())
        if(data.isEmpty()){a.toast("記録がありません。履歴保存をオンにして測定してください");return}
        val fmt=SimpleDateFormat("MM/dd HH:mm:ss",Locale.JAPAN)
        val list=ListView(a)
        val points=data.takeLast(30)
        list.addHeaderView(Trend(a,points,m.unit).apply{
            layoutParams=AbsListView.LayoutParams(-1,a.dp(180))
            contentDescription="直近"+points.size+"件の推移。測定順に表示"
        },null,false)
        val now=System.currentTimeMillis()
        val stats=listOf(1,7,30).mapNotNull{days->
            val v=summarizeReadings(data,now,days*86400000L)?:return@mapNotNull null
            "%d日間 · %d件  %d〜%d %s\n平均 %.1f　中央値 %.1f".format(days,v.count,v.min,v.max,m.unit,v.mean,v.median)
        }
        if(stats.isNotEmpty())list.addHeaderView(TextView(a).apply{
            text=stats.joinToString("\n\n")+"\n\n保存済みの測定のみ。グラフは直近30件です。"
            setPadding(a.dp(20),a.dp(10),a.dp(20),a.dp(16))
        },null,false)
        list.adapter=ArrayAdapter(a,android.R.layout.simple_list_item_1,data.asReversed().map{
            fmt.format(Date(it.time))+"     "+it.value+" "+m.unit
        })
        AlertDialog.Builder(a).setTitle(m.title+"  ·  "+data.size+"件").setView(list).setPositiveButton("閉じる",null).show()
    }
}

private class Trend(val a:MainActivity,val data:List<Reading>,val unit:String):View(a){
    private val pen=Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(c:Canvas){
        val d=resources.displayMetrics.density
        c.drawColor(a.bg)
        pen.textSize=13*d;pen.color=a.muted
        val low=data.minOf{it.value};val high=data.maxOf{it.value}
        c.drawText("直近${data.size}件  ·  測定順  ·  $unit",14*d,23*d,pen)
        val left=49*d;val top=46*d;val bottom=height-22*d
        for(v in listOf(high,low).distinct()){
            val y=if(high==low)(top+bottom)/2 else if(v==high)top else bottom
            c.drawText(v.toString(),10*d,y+4*d,pen)
            pen.color=a.pale;pen.strokeWidth=d;c.drawLine(left,y,width-16*d,y,pen);pen.color=a.muted
        }
        pen.color=a.blue;pen.strokeWidth=2*d
        var px=0f;var py=0f
        data.forEachIndexed{i,r->
            val x=if(data.size==1)(left+width-16*d)/2 else left+(width-left-16*d)*i/(data.size-1)
            val y=if(high==low)(top+bottom)/2 else bottom-(bottom-top)*(r.value-low)/(high-low)
            if(i>0)c.drawLine(px,py,x,y,pen)
            c.drawCircle(x,y,3*d,pen)
            px=x;py=y
        }
    }
}

fun MainActivity.patternPicker(){
    val ids=selectedApps().sorted()
    if(ids.isEmpty()){toast("先に通知を転送するアプリを選んでください");return}
    fun title(id:String)=runCatching{packageManager.getApplicationLabel(packageManager.getApplicationInfo(id,0)).toString()}.getOrDefault(id)
    val gaps=listOf(1300,1800,2500,3000)
    AlertDialog.Builder(this).setTitle("アプリ別の振動")
        .setItems(ids.map{title(it)+"  ·  "+pulseCount(it)+"回"+if(pulseCount(it)>1)"  /  "+pulseGap(it)+" ms" else ""}.toTypedArray()){_,i->
            val id=ids[i]
            val box=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(18),0,dp(18),0)}
            fun picker(items:List<String>,index:Int)=Spinner(this).apply{
                adapter=ArrayAdapter(this@patternPicker,android.R.layout.simple_spinner_dropdown_item,items)
                setSelection(index.coerceAtLeast(0));box.addView(this,-1,dp(56))
            }
            val count=picker((1..5).map{"振動  $it 回"},pulseCount(id)-1)
            val delay=picker(gaps.map{"間隔  $it ms"},gaps.indexOf(pulseGap(id)))
            val rule=appRule(id)
            fun entry(hintText:String,initial:String):EditText{
                box.addView(TextView(this).apply{text=hintText})
                return EditText(this).apply{setSingleLine(true);setText(initial);box.addView(this)}
            }
            val cool=entry("同じアプリの休止秒数（0〜86400）",rule.cooldown.toString())
            val pattern=entry("個別間隔 ms（例 1300,2500）。空欄は均等",rule.custom.joinToString(","))
            val d=AlertDialog.Builder(this).setTitle(title(id)).setView(ScrollView(this).apply{addView(box)})
                .setNegativeButton("戻る",null).setPositiveButton("保存",null).show()
            d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{
                val seconds=cool.text.toString().trim().toIntOrNull()?:-1
                if(seconds !in 0..86400){cool.error="0〜86400秒";return@setOnClickListener}
                val raw=pattern.text.toString().trim().replace('，',',')
                val values=if(raw.isEmpty())emptyList() else raw.split(',').map{it.trim().toIntOrNull()?:0}
                if(values.isNotEmpty() && (values.size!=count.selectedItemPosition || values.any{it !in 1300..5000})){
                    pattern.error="振動回数より1つ少ない数の間隔を1300〜5000で入力してください"
                    return@setOnClickListener
                }
                prefs().edit().putInt("pulses."+id,count.selectedItemPosition+1)
                    .putInt("gap."+id,gaps[delay.selectedItemPosition]).putInt("cooldown."+id,seconds)
                    .putString("custom."+id,values.joinToString(",")).apply()
                LinkService.instance?.alerts?.cancelApp();render();d.dismiss()
            }
        }.setNegativeButton("閉じる",null).show()
}
