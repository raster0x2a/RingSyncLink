package io.github.raster0x2a.ringsynclink

import android.app.*
import android.appwidget.*
import android.content.*
import android.content.pm.*
import android.graphics.drawable.Icon
import android.os.Bundle
import android.service.quicksettings.*
import android.widget.*

private fun Context.requestPulse(){
    val message=LinkService.instance?.pulse(false)?:"リングが未接続です"
    Toast.makeText(this,message,Toast.LENGTH_SHORT).show()
}

class RingTile:TileService(){
    override fun onStartListening(){
        super.onStartListening()
        qsTile?.apply{
            val ready=LinkService.instance?.ready==true
            state=if(ready)Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            subtitle=if(ready)"接続済み" else "未接続"
            updateTile()
        }
    }
    override fun onClick(){
        super.onClick()
        if(isLocked)unlockAndRun{requestPulse()} else requestPulse()
    }
}
class WidgetPulse:BroadcastReceiver(){
    override fun onReceive(c:Context,i:Intent){c.requestPulse()}
}
class RingWidget:AppWidgetProvider(){
    override fun onUpdate(c:Context,m:AppWidgetManager,ids:IntArray){refresh(c)}
    companion object{
        fun refresh(c:Context){
            runCatching{
                val manager=AppWidgetManager.getInstance(c)
                val ids=manager.getAppWidgetIds(ComponentName(c,RingWidget::class.java))
                if(ids.isEmpty())return
                val view=RemoteViews(c.packageName,R.layout.ring_widget)
                val s=LinkService.instance
                val text=if(s?.ready==true)"接続済み"+(s.level?.let{" · $it%"}?:"") else "未接続"
                view.setTextViewText(R.id.widget_state,text)
                val flags=PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                view.setOnClickPendingIntent(R.id.open_ring,PendingIntent.getActivity(c,931,Intent(c,MainActivity::class.java),flags))
                view.setOnClickPendingIntent(R.id.widget_buzz,PendingIntent.getBroadcast(c,932,Intent(c,WidgetPulse::class.java),flags))
                manager.updateAppWidget(ids,view)
            }
        }
    }
}

fun MainActivity.registerShortcuts(){
    runCatching{
        val manager=getSystemService(ShortcutManager::class.java)
        val entries=listOf("alarms" to getString(R.string.alarms),"battery" to getString(R.string.battery),"alerts" to getString(R.string.alerts))
        if(manager.dynamicShortcuts.associate{it.id to it.shortLabel.toString()}==entries.toMap())return
        manager.dynamicShortcuts=entries.map{(key,label)->
            ShortcutInfo.Builder(this,key).setShortLabel(label)
                .setIcon(Icon.createWithResource(this,R.mipmap.ic_launcher))
                .setIntent(Intent(this,MainActivity::class.java).setAction(Intent.ACTION_VIEW).putExtra(key,true)).build()
        }
    }
}

const val EXTERNAL_PULSE="io.github.raster0x2a.ringsynclink.PULSE"
class AutomationActivity:Activity(){
    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        if(intent.action!=EXTERNAL_PULSE || !prefs().getBoolean("externalPrompt",false)){finish();return}
        AlertDialog.Builder(this).setTitle("リングを1回振動しますか？")
            .setMessage("外部アプリからのリクエストです。")
            .setNegativeButton("キャンセル"){_,_->finish()}
            .setPositiveButton("振動"){_,_->
                if(prefs().getBoolean("externalPrompt",false))requestPulse()
                finish()
            }.setOnCancelListener{finish()}.show()
    }
}
fun MainActivity.integrationMenu(){
    val on=prefs().getBoolean("externalPrompt",false)
    val details="アプリの長押しでアラーム・電池・通知を開けます。ホームのウィジェットとクイック設定のタイルから1回振動できます。\n\nTasker / MacroDroid のインテント送信\n対象　Activity\nアクション　$EXTERNAL_PULSE\nパッケージ　$packageName\n\n外部連携は初期状態でオフです。オンの場合も振動前に毎回確認します。"
    AlertDialog.Builder(this).setTitle("ショートカットと外部連携").setMessage(details)
        .setNegativeButton("閉じる",null).setNeutralButton("設定値をコピー"){_,_->
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("RingSyncLink","$EXTERNAL_PULSE\n$packageName"))
        }.setPositiveButton(if(on)"連携をオフ" else "連携をオン"){_,_->prefs().edit().putBoolean("externalPrompt",!on).apply()}.show()
}
