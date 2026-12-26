package io.github.raster0x2a.ringsynclink

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.*
import java.text.SimpleDateFormat
import java.util.*

class WaveUi(private val a:MainActivity,box:LinearLayout,saved:Bundle?){
    companion object{const val SAVE=418}
    private val gestures=GestureUi(a)
    private val archive=MotionArchive(a)
    private var key=saved?.getLong("traceKey")?:0L
    private var exportKeys=saved?.getLongArray("traceExport")
    private var current:MotionTrace?=null
    private var label=saved?.getString("traceLabel")?:MotionTrace.labels.first()
    private val chart=WaveChart(a)
    private val title:TextView
    private val numbers:TextView
    private val summary:TextView
    private val legend:TextView
    private val choose:Button
    private val start:Button
    private val overlay:Button
    private val history:Button
    private val export:Button
    private val delete:Button
    private var live:MotionTrace?=null
    private val tick=Runnable{update()}
    private val time=SimpleDateFormat("MM/dd HH:mm:ss",Locale.JAPAN)
    private fun name(t:MotionTrace)=t.label+"  ·  "+time.format(Date(t.created))+if(t.interrupted)"  中断" else ""
    private fun select(id:Long){
        key=id
        current=archive.read(id)
        chart.overlay=false
    }
    init{
        select(if(key in archive.keys())key else archive.keys().firstOrNull()?:0L)
        with(a){with(box){
            with(card()){
                this@WaveUi.choose=action("動作を選ぶ"){
                    AlertDialog.Builder(a).setTitle("何を記録しますか？")
                        .setItems(MotionTrace.labels.toTypedArray()){_,i->
                            this@WaveUi.label=MotionTrace.labels[i]
                            this@WaveUi.update()
                        }.setNegativeButton("戻る",null).show()
                }
                this@WaveUi.start=action("12秒間測定",true){toggle()}
                this@WaveUi.title=label("",17,ink,true)
                this@WaveUi.numbers=label("",14)
                addView(chart,-1,dp(276))
                this@WaveUi.legend=label("",13)
                this@WaveUi.overlay=action("3回分を重ねる"){
                    chart.overlay=!chart.overlay
                    this@WaveUi.update()
                }
                this@WaveUi.summary=label("",14,ink)
            }
            with(card()){
                label("記録と書き出し",18,ink,true)
                this@WaveUi.history=action("記録を選ぶ"){pick()}
                this@WaveUi.export=action("CSVに保存"){exportMenu()}
                this@WaveUi.delete=action("表示中の記録を削除"){
                    val id=key
                    AlertDialog.Builder(a).setMessage("表示中の波形を削除しますか？")
                        .setPositiveButton("削除"){_,_->
                            archive.remove(id)
                            select(archive.keys().firstOrNull()?:0L)
                            this@WaveUi.update()
                        }.setNegativeButton("戻る",null).show()
                }
                label("直近12件を端末内に保存。画面を離れると測定を中断し、受信分を残します。CSVに機器アドレスや日時は含みません。",14)
            }
            with(card()){
                label("動作の登録と判定 · 実験",18,ink,true)
                label("登録した動作を12秒間で3回試します。2回以上一致すると割り当てた画面を開きます。常時監視はしません。",14)
                action("表示中の動作を登録"){gestures.train(current)}
                action("12秒間の判定と操作"){gestures.trial();this@WaveUi.update()}
                action("表示中の別記録を判定"){current?.let{gestures.evaluate(it,false)}?:a.toast("測定履歴を選んでください")}
                action("誤検出を集計"){gestures.audit()}
                action("判定設定・登録の削除"){gestures.manage()}
            }
            with(card()){
                label("測り方",18,ink,true)
                label("最初の3秒は静止。合図ごとに2秒以内で同じ動作を1回行い、1秒休みます。合計3回。動画操作は先にオフにしてください。",14)
                label("速度・X・Yはリングの加工値で単位は未確認です。各段は自動縮尺。変化量は隣り合う値の差の絶対値を3項目で合計した平均です。200 msを超える間隔は線を切り、計算から除きます。",14)
            }
        }}
    }
    private fun toggle(){
        val lab=LinkService.instance?.lab?:return
        if(lab.motionOn)lab.stopMotion()
        else if(!lab.recordTrace(label))a.toast("通信中です。少し待ってから再試行してください")
        update()
    }
    fun update(){
        a.handler.removeCallbacks(tick)
        val service=LinkService.instance
        val lab=service?.lab
        val t=lab?.trace
        val running=t!=null
        val streaming=lab?.motionOn==true
        if(live!=null && !running){
            val previous=live!!
            if(gestures.pending===previous){
                gestures.pending=null
                if(!previous.interrupted)gestures.evaluate(previous,true)
            }
            if(previous.points.isEmpty())a.toast("有効なデータを受信できませんでした")
            else select(archive.keys().firstOrNull()?:0L)
        }
        live=t
        val shown=t?:current
        if(running)chart.overlay=false
        chart.keepScreenOn=running
        val ms=if(running)lab!!.traceMs else -1
        chart.show(shown,ms)
        choose.text="動作を選ぶ  ·  $label"
        choose.isEnabled=!streaming
        start.text=when{running->"測定を中断";streaming->"配信を停止";service?.ready!=true->"リングの接続待ち";else->"12秒間測定"}
        start.isEnabled=service?.ready==true && (streaming || !service.lab.busy)
        title.text=when{
            t!=null->MotionTrace.cue(ms,t.label)
            shown!=null->name(shown)
            else->"3秒静止 → 動作2秒・休み1秒 × 3"
        }
        title.setTextColor(if(running && MotionTrace.trial(ms)>0)a.green else a.ink)
        numbers.text=if(shown==null)"速度・X・Y をリアルタイム表示" else
            "${shown.points.size} 件  ·  ${shown.rate()} Hz"+if(running)"  ·  ${ms/1000} / 12 秒" else ""
        legend.text=if(chart.overlay)"1回目 青   /   2回目 緑   /   3回目 橙" else "色付きの区間が動作の合図です"
        overlay.text=if(chart.overlay)"12秒全体に戻す" else "3回分を重ねる"
        overlay.visibility=if(!running && current!=null)View.VISIBLE else View.GONE
        summary.text=if(running || shown==null)"" else shown.stats()
        summary.visibility=if(summary.text.isEmpty())View.GONE else View.VISIBLE
        if(!running)history.text="記録を選ぶ  ·  ${archive.keys().size} / 12"
        for(b in listOf(history,export,delete))b.isEnabled=!streaming && current!=null
        if(running)a.handler.postDelayed(tick,66)
    }
    fun pause(){
        gestures.pending=null
        a.handler.removeCallbacks(tick)
        chart.keepScreenOn=false
        LinkService.instance?.lab?.let{if(it.trace!=null)it.stopMotion()}
    }
    private fun pick(){
        val items=archive.keys().mapNotNull{id->archive.read(id)?.let{id to name(it)}}
        AlertDialog.Builder(a).setTitle("測定履歴")
            .setItems(items.map{it.second}.toTypedArray()){_,i->select(items[i].first);update()}
            .setNegativeButton("戻る",null).show()
    }
    private fun exportMenu(){
        AlertDialog.Builder(a).setTitle("CSVの対象")
            .setItems(arrayOf("表示中の記録","すべての記録")){_,i->
                exportKeys=if(i==0)longArrayOf(key) else archive.keys().reversed().toLongArray()
                val intent=Intent(Intent.ACTION_CREATE_DOCUMENT).apply{
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type="text/csv"
                    putExtra(Intent.EXTRA_TITLE,"RingSyncLink-motion.csv")
                }
                runCatching{a.startActivityForResult(intent,SAVE)}.onFailure{exportKeys=null;a.toast("保存画面を開けませんでした")}
            }.show()
    }
    fun save(out:Bundle){
        out.putLong("traceKey",key);out.putString("traceLabel",label)
        out.putLongArray("traceExport",exportKeys)
    }
    fun exportResult(uri:Uri?){
        val keys=exportKeys?:return
        exportKeys=null
        if(uri==null)return
        Thread{
            val ok=runCatching{
                val rows=keys.map{requireNotNull(archive.read(it))}
                require(rows.isNotEmpty())
                requireNotNull(a.contentResolver.openOutputStream(uri,"wt")).bufferedWriter(Charsets.UTF_8).use{out->
                    out.write("\uFEFF")
                    rows.forEachIndexed{i,t->t.csv(out,i+1)}
                }
            }.isSuccess
            a.handler.post{a.toast(if(ok)"CSVを保存しました" else "CSVの保存に失敗しました")}
        }.start()
    }
}
