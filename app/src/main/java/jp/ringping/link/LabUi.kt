package jp.ringping.link

import android.app.AlertDialog
import android.content.*
import android.os.PersistableBundle
import android.view.View
import android.widget.*

class LabUi(private val a:MainActivity,box:LinearLayout){
    private val details:TextView
    private val outcome:TextView
    private val motion:TextView
    private val actions=mutableListOf<Button>()
    private val end:Button
    private val copy:Button
    private val options=DeviceInfo.delays.map{if(it==0)"比較用 · 停止なし" else "開始 $it ms 後に停止候補を送信"}.toTypedArray()
    private fun run(block:(RingLab)->Unit){
        val s=LinkService.instance
        if(s==null || !s.ready){a.toast("先にリングを接続してください");return}
        block(s.lab);a.render()
    }
    private fun trial(code:Int){
        AlertDialog.Builder(a).setTitle(if(code==170)"単発の振動を比較" else "探索の振動を比較")
            .setItems(options){_,i->run{it.trial(code,DeviceInfo.delays[i])}}
            .setNegativeButton("戻る",null).show()
    }
    init{
        with(a){with(box){
            with(card()){
                label("機器情報",18,ink,true)
                this@LabUi.details=label("",15)
                label("機能フラグは共通SDKの解釈です。応答がなくても非対応とは限りません。アラーム設定は変更しません。",14)
                label("リングごとに最新の照会結果と日時を端末に保存します。",14)
                for((code,title) in DeviceInfo.requests){
                    actions.add(action(title+"を照会"){this@LabUi.run{it.query(code)}})
                }
                actions.add(action("照会履歴を消去"){
                    AlertDialog.Builder(a).setMessage("このリングの4項目の照会結果を消去しますか？")
                        .setPositiveButton("消去"){_,_->this@LabUi.run{it.clearInfo()}}
                        .setNegativeButton("戻る",null).show()
                })
            }
            with(card()){
                label("短い振動の実験",18,ink,true)
                label("まず停止なしを試し、次に同じ種類で150〜800 ms後に値0を送ります。停止できず通常どおり振動したり、追加で振動したりする可能性があります。",14)
                actions.add(action("単発を試す",true){trial(170)})
                actions.add(action("探索を試す（通常5回）"){trial(11)})
                actions.add(action("通常・短振動をランダム比較"){
                    this@LabUi.run{lab->
                        val delay=if(kotlin.random.Random.nextBoolean())150 else 0
                        if(lab.trial(170,delay)){
                            val answers=arrayOf("短い","変化なし","無振動","その他")
                            AlertDialog.Builder(a).setTitle("通常と比べてどうでしたか？")
                                .setItems(answers){_,i->
                                    lab.result(answers[i])
                                    a.toast(if(delay==0)"通常振動でした" else "150 ms 設定でした")
                                    a.render()
                                }.setNegativeButton("記録しない",null).show()
                        }
                    }
                })
                label("表示する時間は書込開始の差です。振動の長さは体感で比較してください。",14)
                this@LabUi.outcome=label("",14,ink)
                action("体感を記録"){
                    val answers=arrayOf("短い","変化なし","無振動","その他")
                    AlertDialog.Builder(a).setTitle("通常の振動と比べて").setItems(answers){_,i->
                        this@LabUi.run{it.result(answers[i])}
                    }.show()
                }
            }
            with(card()){
                label("モーションとジェスチャー",18,ink,true)
                label("10秒間、ゲーム用の動きデータを要求します。前半は手を静止し、後半は左右に動かしてください。速度と移動量は単位未確認です。",14)
                this@LabUi.motion=label("",15,ink)
                actions.add(action("10秒間テスト"){this@LabUi.run{it.motion()}})
                label("20秒テストは最初の4秒間は静止。その後は4秒ずつ、左右に振る → 静止 → 振る → 静止。強い動きのまとまりを数えます。",14)
                actions.add(action("手振り判定 · 20秒（実験）"){this@LabUi.run{it.motion(true)}})
                this@LabUi.end=action("配信を停止"){this@LabUi.run{it.stopMotion()}}
                label("画面を離れると停止を要求します。通信が切れると停止に失敗することがあり、再接続時にも停止を試みます。",14)
            }
            with(card()){
                label("実験レポート",18,ink,true)
                label("機能フラグ、バージョン、振動試行と動きの結果のみ。アドレス・アラーム内容・測定履歴は含みません。照会結果以外は切断すると消えます。",14)
                this@LabUi.copy=action("結果をコピー"){
                    this@LabUi.run{
                        val clip=ClipData.newPlainText("RingPing Link",it.report())
                        clip.description.extras=PersistableBundle().apply{putBoolean(ClipDescription.EXTRA_IS_SENSITIVE,true)}
                        a.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
                        a.toast("実験結果をコピーしました")
                    }
                }
            }
        }}
    }
    fun update(s:LinkService?){
        val lab=s?.takeIf{it.ready}?.lab
        details.text=lab?.summary()?:"リングの接続待ち"
        motion.keepScreenOn=lab?.motionOn==true
        motion.text=lab?.counters()?:"未接続"
        outcome.text=lab?.log()?:"未接続"
        for(btn in actions){
            btn.isEnabled=lab!=null && !lab.busy && !lab.cooling
            btn.alpha=if(btn.isEnabled)1f else .45f
        }
        end.visibility=if(lab?.motionOn==true)View.VISIBLE else View.GONE
        copy.isEnabled=lab!=null
    }
}
