@file:Suppress("MissingPermission")
package io.github.raster0x2a.ringsynclink

import android.app.AlertDialog
import android.bluetooth.*
import android.bluetooth.le.*
import android.content.pm.PackageManager
import android.os.*
import android.widget.*

class RingPicker(private val a:MainActivity) {
    private val handler=Handler(Looper.getMainLooper())
    private var cancel:(()->Unit)?=null
    fun pause(){cancel?.invoke()}
    fun open(){
        val actions=linkedMapOf<String,()->Unit>(
            "ペアリング済み・接続中の機器" to {a.permit{list(false)}},
            "近くのBLE機器を検索（15秒）" to {a.permit{scan()}},
            "Androidの機器選択を開く" to {a.permit{a.systemPicker()}},
            a.getString(R.string.address) to {a.permit{a.manual()}}
        )
        if(a.savedAddress()!=null)actions["このアプリの接続先を解除"]={a.forgetRing()}
        AlertDialog.Builder(a).setTitle(a.getString(R.string.ring_select))
            .setItems(actions.keys.map{a.word(it)}.toTypedArray()){_,i->actions.values.elementAt(i)()}
            .setNegativeButton(a.getString(R.string.cancel),null).show()
    }
    fun scan(){
        if(a.checkSelfPermission(android.Manifest.permission.BLUETOOTH_SCAN)!=PackageManager.PERMISSION_GRANTED){
            a.requestPermissions(arrayOf(android.Manifest.permission.BLUETOOTH_SCAN),SCAN)
            return
        }
        list(true)
    }
    private fun list(scan:Boolean){
        val manager=a.getSystemService(BluetoothManager::class.java)
        val adapter=manager?.adapter
        if(adapter==null || !runCatching{adapter.isEnabled}.getOrDefault(false)){
            a.toast(a.getString(R.string.bt_on));return
        }
        val devices=RingCandidates()
        fun add(d:BluetoothDevice,source:String){
            devices.add(d.address,runCatching{d.name}.getOrNull(),source)
        }
        runCatching{adapter.bondedDevices.forEach{add(it,"ペアリング済み")}}
        runCatching{manager.getConnectedDevices(BluetoothProfile.GATT).forEach{add(it,a.getString(R.string.connecting))}}
        runCatching{a.companionManager?.myAssociations?.forEach{
            val mac=it.deviceMacAddress?.toString()
            if(mac!=null)add(adapter.getRemoteDevice(mac),"登録済み")
        }}
        val status=TextView(a).apply{setPadding(a.dp(22),a.dp(10),a.dp(22),a.dp(10))}
        val rows=ArrayAdapter<String>(a,android.R.layout.simple_list_item_1)
        var items=emptyList<RingCandidate>()
        fun refresh(){
            items=devices.sorted()
            rows.setNotifyOnChange(false)
            rows.clear();rows.addAll(items.map{it.title()});rows.notifyDataSetChanged()
        }
        refresh()
        val dialog=AlertDialog.Builder(a).setCustomTitle(status)
            .setAdapter(rows){_,i->items.getOrNull(i)?.let{a.confirmRing(it.address,it.name)}}
            .setNegativeButton(a.getString(R.string.prev_step)){_,_->open()}
            .setNeutralButton(a.getString(R.string.manual)){_,_->a.manual()}
            .setPositiveButton(if(scan)a.getString(R.string.rescan) else a.getString(R.string.ble_search)){_,_->pause();this.scan()}.create()
        status.text=if(scan)a.getString(R.string.start_scan) else a.getString(R.string.registered)
        val hint=a.getString(R.string.scan_hint)
        if(!scan && items.isEmpty())status.text="候補がありません。$hint"
        if(!scan){dialog.show();return}
        val scanner=runCatching{adapter.bluetoothLeScanner}.getOrNull()
        if(scanner==null){a.toast(a.getString(R.string.scan_fail));return}
        var active=true
        val cb=object:ScanCallback(){
            override fun onScanResult(type:Int,r:ScanResult){
                if(!active || !dialog.isShowing)return
                val record=r.scanRecord
                val name=record?.deviceName?:runCatching{r.device.name}.getOrNull()
                if(devices.add(r.device.address,name,"検出",record?.serviceUuids?.any{it.uuid==Wire.service}==true))refresh()
            }
            override fun onScanFailed(errorCode:Int){
                if(!active)return
                pause()
                status.text="検索失敗 ($errorCode) · 少し待ってから再検索してください。$hint"
            }
        }
        val timeout=Runnable{
            pause()
            status.text="検索終了 · 候補 ${items.size} 件\n$hint"
        }
        val stop={
            if(active){
                active=false
                handler.removeCallbacks(timeout)
                runCatching{scanner.stopScan(cb)}
                cancel=null
            }
        }
        cancel=stop
        dialog.setOnDismissListener{stop()}
        dialog.show()
        handler.postDelayed(timeout,15000)
        try{scanner.startScan(null,ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(),cb)}
        catch(e:Exception){stop();status.text="検索を開始できません。$hint"}
    }
    companion object {const val SCAN=62}
}
