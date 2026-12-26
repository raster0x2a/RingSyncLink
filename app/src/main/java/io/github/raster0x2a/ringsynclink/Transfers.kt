package io.github.raster0x2a.ringsynclink

import android.app.AlertDialog
import android.content.*
import android.net.Uri
import android.widget.*
import java.io.ByteArrayOutputStream

object Transfers{
    const val EXPORT=731
    const val IMPORT=732
    const val HEALTH=733
    const val CONNECTION=734
    const val POWER=735
    fun choose(a:MainActivity,code:Int){
        val extension=if(code==EXPORT)"rsl" else "csv"
        val name=when(code){HEALTH->"health";CONNECTION->"connections";POWER->"power";else->"settings"}
        val i=if(code==IMPORT)Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*")
            else Intent(Intent.ACTION_CREATE_DOCUMENT).setType(if(code==EXPORT)"application/octet-stream" else "text/csv")
                .putExtra(Intent.EXTRA_TITLE,"RingSyncLink-$name.$extension")
        runCatching{a.startActivityForResult(i.addCategory(Intent.CATEGORY_OPENABLE),code)}
            .onFailure{a.toast("ファイル選択画面を開けません")}
    }
    private fun read(a:MainActivity,uri:Uri):Portable{
        val bytes=ByteArrayOutputStream()
        requireNotNull(a.contentResolver.openInputStream(uri)).use{stream->
            val buf=ByteArray(4096)
            while(true){
                val n=stream.read(buf)
                if(n<0)break
                require(n>0 && bytes.size()+n<=Portable.LIMIT)
                bytes.write(buf,0,n)
            }
        }
        return Portable.decode(bytes.toString("UTF-8"))
    }
    private fun MainActivity.csv(code:Int):String=buildString{
        when(code){
            HEALTH->{
                require(savedAddress()!=null)
                appendLine("epoch_ms,metric,value")
                for(m in Metric.values())for(r in History.decode(health().getString(m.name,"").orEmpty()))
                    appendLine("${r.time},${m.name},${r.value}")
            }
            POWER->{
                require(savedAddress()!=null)
                appendLine("epoch_ms,ring_percent,charging,phone_percent,plugged")
                for(r in PowerData.read(powerPrefs().getString("series","").orEmpty(),System.currentTimeMillis()))
                    appendLine("${r.time},${r.ring},${r.charging},${if(r.phone<0)"" else r.phone},${r.plugged}")
            }
            CONNECTION->{
                appendLine("start_ms,saved_ms,elapsed_ms,connected_ms,drops,longest_ms,end")
                for(r in connectionRows())
                    appendLine("${r.began},${r.saved},${r.elapsed},${r.connected},${r.drops},${r.longest},${r.end}")
            }
        }
    }
    fun result(a:MainActivity,code:Int,uri:Uri){
        if(uri.scheme!="content"){a.toast("対応していない保存先です");return}
        val data=runCatching{when(code){IMPORT->null;EXPORT->a.portable().encode();else->a.csv(code)}}.getOrElse{
            a.toast("設定または接続先を確認してください");return
        }
        Thread{
            val result=runCatching{
                if(data==null)read(a,uri) else{
                    requireNotNull(a.contentResolver.openOutputStream(uri,"wt")).bufferedWriter().use{it.write(data)}
                    null
                }
            }
            a.runOnUiThread{
                if(a.isDestroyed || a.isFinishing)return@runOnUiThread
                result.fold({if(it==null)a.toast("保存しました") else preview(a,it)},
                    {a.toast(if(code==IMPORT)"読み込めません。形式・サイズ・破損を確認してください" else "保存に失敗しました")})
            }
        }.start()
    }
    private fun preview(a:MainActivity,v:Portable){
        val address=a.savedAddress()
        val device=CheckBox(a).apply{
            text="現在のリングに電池・心拍測定の設定を適用"
            isEnabled=address!=null && v.device!=null
        }
        val extra=when{
            v.device==null->"リング別設定なし"
            address==null->"リング未選択のため電池・測定設定は適用しません"
            else->"定期心拍測定 ${v.device.interval}分（0はオフ）、健康履歴保存 "+if(v.device.save)"オン" else "オフ"
        }
        val active=v.alarms.count{it.next(System.currentTimeMillis())!=null}
        val changes="通知対象 ${a.selectedApps().size} → ${v.apps.size}件・アラーム ${Alarms.list(a).size} → ${v.alarms.size}件（有効 $active 件）"
        AlertDialog.Builder(a).setTitle(a.getString(R.string.confirm_restore))
            .setMessage("${changes}\n$extra\n\nテーマ、接続モード、通知設定、アラームを置き換えます。通知転送は一旦停止します。接続先・記録・Web設定は維持します。自分で保存したファイルだけを使用してください。")
            .setView(device).setNegativeButton(a.getString(R.string.prev_step),null).setPositiveButton(a.getString(R.string.proceed)){_,_->
                if(address!=a.savedAddress()){a.toast("接続先が変更されました。やり直してください");return@setPositiveButton}
                a.installConfig(v,device.isChecked)
                a.toast(if(active>0 && !Alarms.allowed(a))"復元しました。アラームの許可が必要です" else "復元しました。通知転送は必要に応じて再開してください")
                a.recreate()
            }.show()
    }
}

fun MainActivity.transferMenu(){
    val names=arrayOf("設定を保存","設定を復元","健康記録 CSV","接続履歴 CSV","電池履歴 CSV").map{word(it)}.toTypedArray()
    AlertDialog.Builder(this).setTitle(getString(R.string.backup)).setItems(names){_,i->
        val code=Transfers.EXPORT+i
        if(code==Transfers.IMPORT)Transfers.choose(this,code)
        else AlertDialog.Builder(this).setTitle(names[i]).setMessage(if(i==0)
            getString(R.string.app_file)
            else getString(R.string.csv_file))
            .setNegativeButton(getString(R.string.prev_step),null).setPositiveButton(getString(R.string.choose_file)){_,_->Transfers.choose(this,code)}.show()
    }.show()
}

fun Context.connectionRows():List<ConnectionSample>{
    val s=LinkService.instance
    return (s?.journal?:ConnectionJournal(this)).rows(s)
}
