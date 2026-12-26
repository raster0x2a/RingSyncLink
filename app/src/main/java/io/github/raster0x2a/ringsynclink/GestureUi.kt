package io.github.raster0x2a.ringsynclink

import android.app.AlertDialog
import android.content.Context
import android.os.SystemClock
import android.widget.*

class GestureUi(private val a:MainActivity){
    private val store=a.getSharedPreferences("gesture_templates",Context.MODE_PRIVATE)
    private val actions=listOf("判定のみ","電池管理を開く","アラームを開く","健康を開く","通知を開く")
    private val threshold get()=store.getInt("threshold",85)
    private val cooldown get()=store.getInt("cooldown",15)
    private var last=-600000L
    var pending:MotionTrace?=null
    private fun all()=store.all.filterKeys{it.startsWith("tpl.")}.values.mapNotNull{GestureTemplate.decode(it as? String ?:"")}.sortedBy{it.name}
    fun train(t:MotionTrace?){
        if(t==null || t.interrupted){a.toast("完了した測定を選んでください");return}
        val examples=(1..3).mapNotNull{GestureModel.features(t,it)}
        if(examples.size<2){a.toast("静止区間との差が明確な動作が2回以上必要です");return}
        val box=LinearLayout(a).apply{orientation=LinearLayout.VERTICAL;setPadding(a.dp(18),0,a.dp(18),0)}
        val name=EditText(a).apply{setSingleLine(true);setText(t.label);selectAll()}
        val action=Spinner(a).apply{adapter=ArrayAdapter(a,android.R.layout.simple_spinner_dropdown_item,actions)}
        box.addView(name);box.addView(action,-1,a.dp(52))
        val dialog=AlertDialog.Builder(a).setTitle("動作の登録").setView(box)
            .setMessage("特徴量を端末内に保存します。同じ名前は上書きします。元の波形を削除しても登録は残ります。")
            .setNegativeButton("戻る",null).setPositiveButton("登録",null).show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{
            val key=name.text.toString().trim()
            if(all().size>=12 && !store.contains("tpl.$key")){name.error="登録は12件までです";return@setOnClickListener}
            val item=runCatching{GestureTemplate(key,action.selectedItemPosition,t.created,examples)}.getOrNull()
            if(item==null){name.error="縦線を除く1〜24文字";return@setOnClickListener}
            store.edit().putString("tpl.$key",item.encode()).apply()
            dialog.dismiss();a.toast("動作を登録しました")
        }
    }
    fun manage(){
        val templates=all()
        val entries=listOf("一致のしきい値　$threshold%","操作の休止時間　$cooldown 秒")+templates.map{it.name+" · "+actions[it.action]}
        AlertDialog.Builder(a).setTitle("判定設定・登録の削除").setItems(entries.toTypedArray()){_,i->
            if(i<2){
                val options=if(i==0)listOf(75,80,85,90,95) else listOf(0,5,15,30,60)
                AlertDialog.Builder(a).setTitle(if(i==0)"高いほど厳しく判定" else "操作を休止する秒数")
                    .setItems(options.map{it.toString()}.toTypedArray()){_,j->
                        store.edit().putInt(if(i==0)"threshold" else "cooldown",options[j]).apply()
                    }.show()
            }else{
                val name=templates[i-2].name
                AlertDialog.Builder(a).setTitle("「$name」の登録を削除しますか？")
                    .setNegativeButton("戻る",null).setPositiveButton("削除"){_,_->store.edit().remove("tpl.$name").apply()}.show()
            }
        }.setNegativeButton("閉じる",null).show()
    }
    fun trial(){
        if(all().isEmpty()){a.toast("先に動作を登録してください");return}
        val lab=LinkService.instance?.lab
        if(lab==null || !lab.recordTrace("その他")){a.toast("接続と通信状態を確認してください");return}
        pending=lab.trace
    }
    fun evaluate(t:MotionTrace,execute:Boolean){
        val list=all()
        if(t.interrupted || list.isEmpty()){a.toast("中断されたか、登録がありません");return}
        if(list.any{it.source==t.created}){a.toast("登録に使っていない別の記録を選んでください");return}
        val votes=(1..3).map{GestureModel.classify(t,it,list,threshold)}
        val idle=GestureModel.classify(t,0,list,threshold)
        val choice=GestureModel.winner(votes)
        val now=SystemClock.elapsedRealtime()
        val outcome=when{
            idle!=null->"静止区間で誤検出 · 操作を中止"
            choice==null->"2回以上の一致なし"
            !execute || choice.action==0->"判定　"+choice.name
            now-last<cooldown*1000L->"休止時間中"
            else->{
                last=now
                a.gesturePage(choice.action)
                a.toast(choice.name+" · "+actions[choice.action])
                return
            }
        }
        AlertDialog.Builder(a).setTitle(outcome)
            .setMessage("各回の判定\n"+votes.mapIndexed{i,v->"${i+1}　"+(v?.name?:"該当なし")}.joinToString("\n")+
                "\n静止区間　"+(idle?.name?:"検出なし")+"\n\n未判定にはデータ不足を含みます。")
            .setPositiveButton("閉じる",null).show()
    }
    fun audit(){
        val list=all()
        val archive=MotionArchive(a)
        val data=archive.keys().mapNotNull{archive.read(it)}.filter{t->!t.interrupted && list.none{it.source==t.created}}
        val idle=data.filter{GestureModel.features(it,0)!=null}
        val hits=idle.count{GestureModel.classify(it,0,list,threshold)!=null}
        val controls=data.filter{it.label=="静止" || it.label=="歩行"}
        val falseHits=controls.count{t->GestureModel.winner((1..3).map{GestureModel.classify(t,it,list,threshold)})!=null}
        AlertDialog.Builder(a).setTitle("誤検出の目安")
            .setMessage("登録に使った記録と中断分を除外します。\n静止区間の一致　$hits / ${idle.size}\n静止・歩行記録で2回以上一致　$falseHits / ${controls.size}\n\n静止・歩行を非対象動作と仮定します。分母が0の項目は未評価です。")
            .setPositiveButton("閉じる",null).show()
    }
}
