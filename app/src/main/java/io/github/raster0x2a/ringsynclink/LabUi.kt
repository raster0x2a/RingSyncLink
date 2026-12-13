package io.github.raster0x2a.ringsynclink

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
    private val findStatus:TextView
    private val answerFind:Button
    private val pairStatus:TextView
    private val answerPair:Button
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
    private fun recordFind(){
        val lab=LinkService.instance?.lab?:return
        val trial=lab.findTrial
        if(!lab.findReady())return
        fun save(n:Int,length:Int){
            if(trial===lab.findTrial && lab.findReady()){
                trial.answer(n,length)
                a.render()
            }
        }
        AlertDialog.Builder(a).setTitle("何回振動しましたか？")
            .setItems(arrayOf("0回","1回","2回","3回","4回","5回","6回以上")){_,n->
                if(n==0)save(0,0)
                else AlertDialog.Builder(a).setTitle("普段の探索と比べて最初の1回は？")
                    .setItems(FindTrial.choices){_,i->save(n,i)}.setNegativeButton("戻る",null).show()
            }.setNegativeButton("この試行を除外"){_,_->lab.cancelFind();a.render()}.show()
    }
    init{
        with(a){with(box){
            with(card()){
                label("機器情報",18,ink,true)
                label("Bluetooth標準情報とリング独自の機器情報を順に読み取ります。更新は行いません。",14)
                actions.add(action("ファームウェア・ハードウェアを取得",true){this@LabUi.run{it.diagnose()}})
                actions.add(action("機器情報だけコピー"){
                    this@LabUi.run{
                        val clip=ClipData.newPlainText("RingSyncLink",it.summary())
                        clip.description.extras=PersistableBundle().apply{putBoolean(ClipDescription.EXTRA_IS_SENSITIVE,true)}
                        a.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
                    }
                })
                this@LabUi.details=label("",15)
                label("機能フラグは共通SDKの解釈です。応答がなくても非対応とは限りません。アラーム設定は変更しません。",14)
                label("リングごとに最新の照会結果と日時を端末に保存します。",14)
                for((code,title) in DeviceInfo.requests){
                    actions.add(action(title+"を照会"){this@LabUi.run{it.query(code)}})
                }
                actions.add(action("照会履歴を消去"){
                    AlertDialog.Builder(a).setMessage("このリングのすべての照会結果を消去しますか？")
                        .setPositiveButton("消去"){_,_->this@LabUi.run{it.clearInfo()}}
                        .setNegativeButton("戻る",null).show()
                })
            }
            with(card()){
                label("短い振動の実験",18,ink,true)
                label("探索を3回試します。停止なし・150 ms・800 msの順番はランダムです。ボタンを押すたびに1試行、通常は最大5回振動します。",14)
                actions.add(action("探索を比較 · 1試行"){this@LabUi.run{it.startFind()}})
                this@LabUi.findStatus=label("",15,ink)
                this@LabUi.answerFind=action("回数と最初の長さを回答",true){recordFind()}
                label("単発の150 ms設定では体感差が確認できていません。以下は個別の再検証用です。",14)
                actions.add(action("単発を試す",true){trial(170)})
                actions.add(action("探索を試す（通常5回）"){trial(11)})
                label("通常と150 ms設定をランダムな順に約2.5秒間隔で送ります。2回とも感じてから回答してください。",14)
                actions.add(action("2回の振動を比較"){this@LabUi.run{it.startPair()}})
                this@LabUi.pairStatus=label("",15,ink)
                this@LabUi.answerPair=action("比較結果を回答",true){
                    this@LabUi.run{lab->
                        val test=lab.comparison
                        AlertDialog.Builder(a).setTitle("どちらが短く感じましたか？")
                            .setItems(PulseComparison.options){_,i->
                                if(test===lab.comparison && test.ready){
                                    test.answer(i)
                                    a.render()
                                }
                            }.setNegativeButton("戻る",null).show()
                    }
                }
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
                        val clip=ClipData.newPlainText("RingSyncLink",it.report())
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
        val canAnswer=lab?.findReady()==true
        val find=lab?.findTrial
        findStatus.keepScreenOn=find?.running==true
        findStatus.text=when{
            find==null->"未接続"
            canAnswer->"振動が終わったら回答してください"
            find.running->"振動回数と最初の長さを確認してください"
            else->"記録 ${find.completed} 件 · 次は ${find.completed%3+1} / 3"
        }
        answerFind.visibility=if(canAnswer)View.VISIBLE else View.GONE
        for(btn in actions){
            btn.isEnabled=lab!=null && !lab.busy && !lab.cooling
            btn.alpha=if(btn.isEnabled)1f else .45f
        }
        end.visibility=if(lab?.motionOn==true)View.VISIBLE else View.GONE
        val pair=lab?.comparison
        pairStatus.keepScreenOn=pair?.running==true
        pairStatus.text=when{
            pair==null->"未接続"
            pair.ready->"2回の体感を回答してください"
            pair.running->"比較中 · 2回目までお待ちください"
            else->pair.summary()
        }
        answerPair.visibility=if(pair?.ready==true)View.VISIBLE else View.GONE
        copy.isEnabled=lab!=null && !lab.blind
    }
}
