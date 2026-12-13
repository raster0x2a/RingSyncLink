package io.github.raster0x2a.ringsynclink

import android.app.AlertDialog
import android.bluetooth.BluetoothDevice
import android.content.Intent
import android.content.ClipData
import android.content.ClipboardManager
import android.provider.Settings
import android.view.View
import android.widget.*

class VideoUi(private val a:MainActivity,box:LinearLayout){
    private val state:TextView
    private val bond:Button
    private val choose:Button
    private val off:Button
    init{
        with(a){with(box){
            label("ショート動画",18,ink,true)
            this@VideoUi.state=label("",14,ink)
            this@VideoUi.bond=action("リングをペアリング"){
                toast(LinkService.instance?.pairVideo()?:"リングを接続してください")
                render()
            }
            this@VideoUi.choose=action("スワイプ操作を設定",true){
                AlertDialog.Builder(a).setTitle("ショート動画の操作方法")
                    .setItems(arrayOf("手首を上下に振る","タッチで送る（対応機種）")){_,i->
                        confirm(if(i==0)VideoMode.WRIST else VideoMode.TOUCH)
                    }.setNegativeButton("戻る",null).show()
            }
            this@VideoUi.off=action("手首・タッチを両方オフ"){send(VideoMode.OFF)}
            label("動画を開き、手首を上に振ると次、下に振ると前へ。タッチは1回で次、3回で前へ。使い終わったらオフにしてください。",14)
            action("動画操作のログをコピー"){
                val p=a.prefs()
                val end=p.logSize()
                val lines=(end-1 downTo maxOf(0L,end-LOG_CAPACITY)).asSequence()
                    .map{p.logAt(it)}.filter{it.drop(16).startsWith("動画操作 · ")}.take(30).toList()
                if(lines.isEmpty())toast("動画操作の記録はありません")
                else{
                    a.getSystemService(ClipboardManager::class.java).setPrimaryClip(
                        ClipData.newPlainText("RingSyncLink",lines.joinToString("\n")))
                    toast("動画操作のログをコピーしました")
                }
            }
            action("AndroidのBluetooth設定"){settings(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))}
        }}
    }
    private fun confirm(mode:VideoMode){
        AlertDialog.Builder(a).setTitle(mode.title+"を使う")
            .setMessage("オフにするまで、このリングの再接続時に設定を復元します。以前の設定は上書きされ、他の画面にも入力されることがあります。使用中はリングの電池消費が増えます。")
            .setPositiveButton("設定する"){_,_->send(mode)}.setNegativeButton("戻る",null).show()
    }
    private fun send(mode:VideoMode){
        a.toast(LinkService.instance?.configureVideo(mode)?:"リングを接続してください")
        a.render()
    }
    fun update(s:LinkService?){
        val ready=s?.ready==true
        val paired=if(ready)s?.videoBond() else null
        val busy=s?.video?.pending==true
        bond.visibility=if(ready && paired!=BluetoothDevice.BOND_BONDED)View.VISIBLE else View.GONE
        bond.isEnabled=!busy && paired!=BluetoothDevice.BOND_BONDING
        choose.isEnabled=ready && !busy && paired==BluetoothDevice.BOND_BONDED
        val target=s?.videoTarget
        off.isEnabled=(ready || target!=null) && !busy
        off.text=if(!ready && target!=null)"復元を解除して次回オフ" else "手首・タッチを両方オフ"
        val connection=if(!ready)"リングの接続待ち" else when(paired){
            BluetoothDevice.BOND_BONDED->"ペアリング済み"
            BluetoothDevice.BOND_BONDING->"Androidのペアリングを確認してください"
            else->"先にBluetoothでペアリングしてください"
        }
        val goal=when(target){
            null->null
            VideoMode.OFF->"オフ設定の書込待ち"
            else->"自動復元 · "+target.title
        }
        state.text=listOfNotNull(connection,goal,s?.videoNotice?.takeIf{it.isNotEmpty()},
            s?.video?.status()?:if(ready && target==null)"この接続では未設定" else null).joinToString("\n")
    }
}
