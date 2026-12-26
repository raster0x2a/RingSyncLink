package io.github.raster0x2a.ringsynclink

import android.app.*
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.View
import android.widget.*
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.UUID

class AlarmUi(private val a:MainActivity,parent:LinearLayout){
    private val alarmStatus:TextView
    private val permission:Button
    private val silence:Button
    private val rows:LinearLayout
    private var cached:String?=null
    private val format=DateTimeFormatter.ofPattern("M/d (E) HH:mm",java.util.Locale.JAPAN)
    init {
        with(a){
            with(parent){
                label(a.getString(R.string.alarm_title),18,ink,true)
                this@AlarmUi.alarmStatus=label("",15,green,true)
                this@AlarmUi.silence=action(a.getString(R.string.stop_alarm)){LinkService.instance?.alarm?.stop();this@AlarmUi.render()}
                this@AlarmUi.permission=action(a.getString(R.string.alarm_permission)){
                    settings(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,Uri.parse("package:$packageName")))
                }
                this@AlarmUi.rows=LinearLayout(a).apply{orientation=LinearLayout.VERTICAL}
                add(rows,0)
                action(a.getString(R.string.add_alarm),true){edit(null)}
                label("スマホからリングに送信します。接続管理をオンにしてください。各設定をタップすると編集・削除できます。",14)
            }
        }
    }
    fun render(){
        val s=LinkService.instance
        val left=s?.alarm?.remaining?:0
        val allowed=Alarms.allowed(a)
        val at=Alarms.next(a)
        permission.visibility=if(allowed)View.GONE else View.VISIBLE
        silence.visibility=if(left>0)View.VISIBLE else View.GONE
        alarmStatus.text=when{
            left>0->"送信中 · 残り "+left+"回"
            !allowed->"予約には権限が必要です"
            at==0L->a.getString(R.string.empty_alarm)
            else->"次回  "+Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).format(format)+
                (if(s?.ready==true)"" else "  ·  未接続")
        }
        val raw=a.prefs().getString("alarmRules","[]")
        if(cached==raw)return
        cached=raw
        rows.removeAllViews()
        with(a){with(rows){
            for(r in Alarms.list(a).sortedBy{it.next(System.currentTimeMillis())?:Long.MAX_VALUE}){
                val prefix=when{
                    !r.enabled->"オフ  "
                    r.next(System.currentTimeMillis())==null->"終了  "
                    else->""
                }
                action(prefix+r.describe()){edit(r)}
            }
        }}
    }
    private fun edit(old:AlarmRule?){
        val soon=LocalDateTime.now().plusMinutes(2).withSecond(0).withNano(0)
        var date=old?.date?:soon.toLocalDate()
        var time=old?.time?:soon.toLocalTime()
        var mask=old?.days?:0
        val box=LinearLayout(a).apply{orientation=LinearLayout.VERTICAL;setPadding(a.dp(20),0,a.dp(20),a.dp(10))}
        val enabled=CheckBox(a).apply{text="有効";isChecked=old?.enabled?:true}
        val dateButton=Button(a)
        val timeButton=Button(a)
        val repeat=Button(a)
        val days="月火水木金土日".map{it.toString()}.toTypedArray()
        fun update(){
            dateButton.text=(if(mask==0)"日付  " else "開始日  ")+date
            timeButton.text="時刻  "+time.format(DateTimeFormatter.ofPattern("HH:mm"))
            repeat.text="繰り返し  ·  "+when(mask){
                0->"1回のみ"
                31->"平日（月〜金）"
                96->"土日"
                127->"毎日"
                else->days.filterIndexed{i,_->mask and (1 shl i)!=0}.joinToString("・")
            }
        }
        update()
        dateButton.setOnClickListener{
            DatePickerDialog(a,{_,y,m,d->date=LocalDate.of(y,m+1,d);update()},date.year,date.monthValue-1,date.dayOfMonth).show()
        }
        timeButton.setOnClickListener{
            TimePickerDialog(a,{_,h,m->time=LocalTime.of(h,m);update()},time.hour,time.minute,true).show()
        }
        repeat.setOnClickListener{
            AlertDialog.Builder(a).setTitle("繰り返し").setItems(arrayOf("1回のみ","平日（月〜金・祝日含む）","土日","毎日","曜日を選ぶ")){_,index->
                if(index!=4){mask=intArrayOf(0,31,96,127)[index];update()}
                else{
                    var bits=mask
                    AlertDialog.Builder(a).setTitle("曜日を選ぶ").setMultiChoiceItems(days,BooleanArray(7){mask and (1 shl it)!=0}){_,i,on->
                        val b=1 shl i
                        bits=if(on)bits or b else bits and b.inv()
                    }.setPositiveButton("決定"){_,_->mask=bits;update()}.setNegativeButton(a.getString(R.string.cancel),null).show()
                }
            }.show()
        }
        val count=Spinner(a).apply{
            adapter=ArrayAdapter(a,android.R.layout.simple_spinner_dropdown_item,(1..30).map{"振動  $it 回"})
            setSelection((old?.count?:3)-1)
            minimumHeight=a.dp(50)
        }
        for(v in listOf(enabled,timeButton,dateButton,repeat,count))box.addView(v,-1,-2)
        val builder=AlertDialog.Builder(a).setTitle(if(old==null)"新しいアラーム" else "アラームを編集")
            .setView(ScrollView(a).apply{addView(box)}).setPositiveButton(a.getString(R.string.save),null).setNegativeButton(a.getString(R.string.cancel),null)
        if(old!=null)builder.setNeutralButton("削除"){_,_->
            AlertDialog.Builder(a).setMessage(old.describe()+" を削除しますか？")
                .setPositiveButton("削除"){_,_->Alarms.change(a,old,true);this@AlarmUi.render()}.setNegativeButton(a.getString(R.string.cancel),null).show()
        }
        val dialog=builder.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{
            val r=AlarmRule(old?.id?:UUID.randomUUID().toString(),date,time,mask,count.selectedItemPosition+1,enabled.isChecked)
            if(r.enabled && r.next(System.currentTimeMillis())==null){a.toast("未来の日時を選んでください");return@setOnClickListener}
            Alarms.change(a,r)
            dialog.dismiss();render()
            if(r.enabled){
                val remaining=Alarms.next(a)-System.currentTimeMillis()
                a.toast(when{
                    !Alarms.allowed(a)->"保存しました。予約にはアラームの権限が必要です"
                    remaining<=0->"保存しましたが、次の予約を確認できませんでした"
                    else->alarmCountdown(remaining)
                })
            }
        }
    }
}
