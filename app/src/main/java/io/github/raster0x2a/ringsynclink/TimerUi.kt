package io.github.raster0x2a.ringsynclink

import android.app.AlertDialog
import android.os.SystemClock
import android.text.InputType
import android.widget.*

class TimerUi(private val a:MainActivity,parent:LinearLayout){
    private val status:TextView
    private val button:Button
    init{
        with(a){with(parent){
            label(a.getString(R.string.timer),18,ink,true)
            status=label("",16,green,true)
            button=action(a.getString(R.string.timer_start)){
                if(RingTimer.read(a)==null)edit() else{
                    RingTimer.cancel(a)
                    a.render()
                }
            }
            label(a.getString(R.string.timer_info),14)
        }}
    }
    fun render():String?{
        val t=RingTimer.read(a)
        val text=t?.let{
            val left=it.remainingSeconds(SystemClock.elapsedRealtime())
            if(left>0)"残り "+a.time(left*1000)+"  ·  ${it.count}回"
            else if(SystemClock.elapsedRealtime()-it.due>90000)"期限切れ" else "実行待ち"
        }
        status.text=text?:a.getString(R.string.timer_idle)
        button.text=if(t==null)a.getString(R.string.timer_start) else a.getString(R.string.timer_cancel)
        return text
    }
    private fun edit(){
        val box=LinearLayout(a).apply{orientation=LinearLayout.VERTICAL;setPadding(a.dp(22),0,a.dp(22),0)}
        fun field(name:String,value:Int):EditText{
            val field=EditText(a).apply{
                id=android.view.View.generateViewId()
                inputType=InputType.TYPE_CLASS_NUMBER
                setText(value.toString())
                setSelectAllOnFocus(true)
            }
            box.addView(TextView(a).apply{text=name;labelFor=field.id})
            box.addView(field)
            return field
        }
        val minutes=field(a.getString(R.string.timer_min),5)
        val count=field(a.getString(R.string.timer_buzz),3)
        val dialog=AlertDialog.Builder(a).setTitle(a.getString(R.string.timer)).setView(ScrollView(a).apply{addView(box)})
            .setNegativeButton(a.getString(R.string.cancel),null).setPositiveButton(a.getString(R.string.start),null).show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{
            val m=minutes.text.toString().toIntOrNull()?:0
            val n=count.text.toString().toIntOrNull()?:0
            when{
                m !in 1..1440->minutes.error="1〜1440分で指定してください"
                n !in 1..30->count.error="1〜30回で指定してください"
                else->{a.toast(RingTimer.start(a,m,n));dialog.dismiss();a.render()}
            }
        }
    }
}
