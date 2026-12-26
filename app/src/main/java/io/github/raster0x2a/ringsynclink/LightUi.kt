package io.github.raster0x2a.ringsynclink

import android.app.AlertDialog
import android.widget.*

internal fun MainActivity.lightDialog(){
    val box=LinearLayout(this).apply{
        orientation=LinearLayout.VERTICAL
        setPadding(dp(22),dp(8),dp(22),dp(8))
    }
    val p=prefs()
    fun choose(title:String,options:List<String>,key:String,initial:Int):Spinner{
        box.label(title,15,ink,true)
        return Spinner(this).apply{
            adapter=ArrayAdapter(this@lightDialog,android.R.layout.simple_spinner_dropdown_item,options)
            setSelection(p.getInt(key,initial).coerceIn(options.indices))
            minimumHeight=dp(48)
            box.add(this,0)
        }
    }
    box.label("振動なしで試します。両方を選ぶと赤→緑の順です。点灯させない色は「オフ」にします。",14)
    val times=listOf("オフ")+LightPlan.times.map{"$it ms"}
    val red=choose("赤（SpO₂）",times,"trialRed",6)
    val green=choose("緑（心拍）",times,"trialGreen",6)
    val count=choose("繰り返し",LightPlan.counts.map{"$it 周"},"trialCycles",0)
    val gap=choose("次の点灯までの消灯時間",LightPlan.gaps.map{"$it ms"},"trialGap",4)
    box.label("発光しない場合は片方をオフ、もう片方を2500 ms、1周で試してください。合計20秒まで。",14)
    box.label("0 ms は書き込み完了後すぐに次の命令を送ります。光学センサーを使うため、発光色と時間は機種によって異なります。測定値は保存しません。",14)
    val dialog=AlertDialog.Builder(this).setTitle("LEDの点滅テスト")
        .setView(ScrollView(this).apply{addView(box)})
        .setPositiveButton("開始",null).setNegativeButton("戻る",null).show()
    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{
        val r=red.selectedItemPosition
        val g=green.selectedItemPosition
        if(r==0 && g==0){toast("赤か緑を選択してください");return@setOnClickListener}
        val n=count.selectedItemPosition
        val pause=gap.selectedItemPosition
        val plan=LightPlan(LightPlan.times.getOrNull(r-1),LightPlan.times.getOrNull(g-1),
            LightPlan.counts[n],LightPlan.gaps[pause])
        if(plan.requestedMs>20000){toast("合計20秒以内になるよう回数を減らしてください");return@setOnClickListener}
        p.edit().putInt("trialRed",r).putInt("trialGreen",g)
            .putInt("trialCycles",n).putInt("trialGap",pause).apply()
        toast(LinkService.instance?.testLight(plan)?:"未接続です")
        dialog.dismiss()
        render()
    }
}
