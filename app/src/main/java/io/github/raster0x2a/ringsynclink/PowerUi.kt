package io.github.raster0x2a.ringsynclink

import android.app.*
import android.content.*
import android.graphics.*
import android.provider.Settings
import android.view.View
import android.widget.*
import java.text.SimpleDateFormat
import java.util.*

class PowerUi(private val a:MainActivity,root:LinearLayout){
    private val graph=PowerChart(a)
    private val headline:TextView
    private val detail:TextView
    private val rate:TextView
    private val window:Button
    private val threshold:Button
    private val buzz:Button
    private val full:Button
    private val permission:Button
    private val tracking:Button
    private val clear:Button
    private var days=1
    private var lastKey=""
    private var lastSeries:String?=null
    private val format=SimpleDateFormat("M/d HH:mm",Locale.JAPAN)
    private fun store()=a.powerPrefs()
    private fun toggle(key:String,default:Boolean){
        val prefs=store()
        val on=!prefs.getBoolean(key,default)
        prefs.edit().putBoolean(key,on).apply()
        if(key=="full" && !on)a.getSystemService(NotificationManager::class.java).cancel(82)
        update()
    }
    init{
        with(a){with(root){
            with(card()){
                this@PowerUi.headline=label("電池残量",20,ink,true)
                this@PowerUi.detail=label("",14)
                action("電池の通信ログをコピー"){
                    val service=LinkService.instance
                    if(service==null){toast("接続サービスが停止中です");return@action}
                    val clip=android.content.ClipData.newPlainText("RingSyncLink",service.batteryReport())
                    clip.description.extras=android.os.PersistableBundle().apply{putBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE,true)}
                    a.getSystemService(android.content.ClipboardManager::class.java)!!.setPrimaryClip(clip)
                    toast("電池の通信ログをコピーしました")
                }
                add(graph,12)
                label("● リング",14,blue,true)
                label("◆ スマホ全体",14,green,true)
                this@PowerUi.window=action("7日間を表示"){
                    days=if(days==1)7 else 1
                    lastKey="";update()
                }
                this@PowerUi.rate=label("",15,ink,false,14)
                label("直近24時間のうち連続して放電した区間で推定します。2時間以上かつ3ポイント以上の低下が必要です。",13)
            }
            with(card()){
                label("電池の通知",18,ink,true)
                this@PowerUi.threshold=action("低残量通知"){choose()}
                this@PowerUi.buzz=action("リング振動"){toggle("buzz",false)}
                this@PowerUi.full=action("充電完了通知"){toggle("full",true)}
                this@PowerUi.permission=action("通知設定"){
                    settings(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,packageName))
                }
                label("接続中の残量更新時にスマホへ通知します。低残量時の振動は、おやすみモード中や通信が混み合っているときは省略します。",14)
            }
            with(card()){
                label("履歴の管理",18,ink,true)
                label("リングとスマホの残量を端末内に最大7日分記録します。記録を停止しても電池の通知は使えます。",14)
                this@PowerUi.tracking=action("記録"){toggle("track",true)}
                this@PowerUi.clear=action("電池グラフの履歴を消去"){
                    AlertDialog.Builder(a).setTitle("このリングの電池グラフを消去しますか？")
                        .setMessage("記録の設定と接続ログは変更しません。")
                        .setNegativeButton("戻る",null).setPositiveButton("消去"){_,_->
                            store().edit().remove("series").apply();update()
                        }.show()
                }
            }
        }}
    }
    private fun choose(){
        val options=listOf(0,5,10,15,20,25,30,40,50)
        val current=store().getInt("low",20)
        AlertDialog.Builder(a).setTitle("低残量を通知するしきい値")
            .setSingleChoiceItems(options.map{if(it==0)"オフ" else "$it% 以下"}.toTypedArray(),options.indexOf(current)){d,i->
                val v=options[i]
                if(v!=current){
                    store().edit().putInt("low",v).remove("lowSent").apply()
                    a.getSystemService(NotificationManager::class.java).cancel(81)
                    LinkService.instance?.requestBattery()
                }
                d.dismiss();update()
            }.setNegativeButton("閉じる",null).show()
    }
    private fun describe(title:String,d:Drain?,estimate:Boolean):String{
        if(d==null)return "$title   —"
        val line=String.format(Locale.JAPAN,"%s   %.1f時間で %d pt低下（%.2f pt/時）",title,d.hours,d.loss,d.rate)
        return if(estimate)line+"\n残りの目安   "+if(d.remaining<1)"1時間未満" else "約 "+d.remaining.toInt()+" 時間" else line
    }
    fun update(){
        val id=a.savedAddress()
        val prefs=store()
        val thresholdValue=prefs.getInt("low",20)
        val active=prefs.getBoolean("track",true)
        val raw=prefs.getString("series","").orEmpty()
        val now=System.currentTimeMillis()
        val access=a.powerAllowed()
        val vibrator=prefs.getBoolean("buzz",false)
        val complete=prefs.getBoolean("full",true)
        val key="$id/$thresholdValue/$active/$access/$vibrator/$complete/${now/60000}/$days"
        if(key==lastKey && raw==lastSeries)return
        lastKey=key;lastSeries=raw
        val points=PowerData.read(raw,now)
        val newest=points.lastOrNull()
        headline.text=if(days==1)"過去24時間" else "過去7日間"
        detail.text=when{
            id==null->"先にリングを選択してください"
            newest==null->if(active)"残量の更新を待っています" else "記録はオフです"
            else->format.format(Date(newest.time))+"  ·  リング "+newest.ring+"%"+if(newest.phone>=0)"  ·  スマホ "+newest.phone+"%" else ""
        }
        graph.setPoints(points,now,days)
        window.text=if(days==1)"7日間を表示" else "24時間を表示"
        rate.text=if(!active)"履歴の記録はオフです" else describe("リング",PowerData.drain(points,false,now),true)+
            "\n"+describe("スマホ全体",PowerData.drain(points,true,now),false)
        threshold.text="低残量通知  ·  "+if(thresholdValue==0)"オフ" else "$thresholdValue% 以下"
        buzz.text="低残量時にリングを1回振動  ·  "+if(vibrator && thresholdValue>0)"オン" else "オフ"
        full.text="100% 到達通知  ·  "+if(complete)"オン" else "オフ"
        permission.text=if(access)"Android の通知設定" else "通知が無効です · 設定を開く"
        tracking.text="電池履歴の記録  ·  "+if(active)"オン" else "オフ"
        for(b in listOf(threshold,buzz,full,tracking,clear)){
            b.isEnabled=id!=null && (b!==buzz || thresholdValue>0) && (b!==clear || raw.isNotEmpty())
            b.alpha=if(b.isEnabled)1f else .45f
        }
    }
}

private class PowerChart(private val a:MainActivity):View(a){
    private val pen=Paint(Paint.ANTI_ALIAS_FLAG)
    private var points=emptyList<PowerPoint>()
    private var end=0L
    private var span=PowerData.DAY
    init{minimumHeight=a.dp(180)}
    fun setPoints(data:List<PowerPoint>,now:Long,days:Int){
        span=PowerData.DAY*days;end=now
        points=data.filter{it.time>=now-span}
        contentDescription="電池残量の推移、過去"+days+"日、"+points.size+"件"
        invalidate()
    }
    override fun onDraw(c:Canvas){
        val d=resources.displayMetrics.density
        val x0=38*d;val x1=width-7*d;val y1=height-28*d
        fun y(level:Int)=y1-(y1-12*d)*level/100
        pen.textSize=11*d;pen.textAlign=Paint.Align.RIGHT;pen.strokeWidth=d
        for(v in 0..100 step 25){
            pen.color=a.muted;c.drawText("$v%",x0-6*d,y(v)+4*d,pen)
            pen.color=a.pale;c.drawLine(x0,y(v),x1,y(v),pen)
        }
        pen.color=a.muted
        c.drawText("現在",x1,height-5*d,pen)
        pen.textAlign=Paint.Align.LEFT
        c.drawText(if(span==PowerData.DAY)"24時間前" else "7日前",x0,height-5*d,pen)
        if(points.isEmpty()){
            pen.textAlign=Paint.Align.CENTER;c.drawText("記録なし",(x0+x1)/2,y(50)-6*d,pen);return
        }
        for(phone in listOf(true,false)){
            pen.color=if(phone)a.green else a.blue
            pen.strokeWidth=d*(if(phone)1.6f else 2.4f)
            var px=0f;var py=0f;var last=0L
            for(p in points){
                val level=if(phone)p.phone else p.ring
                if(level<0){last=0L;continue}
                val x=x1-(x1-x0)*(end-p.time).toFloat()/span
                val yy=y(level)
                if(last>0 && p.time-last<=PowerData.GAP)c.drawLine(px,py,x,yy,pen)
                if(phone){
                    c.save();c.rotate(45f,x,yy);c.drawRect(x-2*d,yy-2*d,x+2*d,yy+2*d,pen);c.restore()
                }else c.drawCircle(x,yy,2.3f*d,pen)
                px=x;py=yy;last=p.time
            }
        }
    }
}
