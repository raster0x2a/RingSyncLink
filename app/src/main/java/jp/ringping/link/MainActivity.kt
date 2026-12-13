@file:Suppress("DEPRECATION","MissingPermission")
package jp.ringping.link

import android.app.*
import android.companion.*
import android.content.*
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.os.*
import android.provider.Settings
import android.view.*
import android.widget.*

class MainActivity:Activity(){
    val ink=Color.rgb(22,35,65)
    val muted=Color.rgb(78,94,120)
    val blue=Color.rgb(56,73,211)
    val pale=Color.rgb(232,238,255)
    val green=Color.rgb(0,112,91)
    val bg=Color.rgb(242,245,251)
    val handler=Handler(Looper.getMainLooper())
    lateinit var status:TextView
    lateinit var address:TextView
    lateinit var stats:TextView
    lateinit var log:TextView
    lateinit var connect:Button
    lateinit var buzz:Button
    lateinit var find:Button
    lateinit var tx:Button
    lateinit var stop:Button
    private val webConfigured by lazy { relayOrigin()!=null }
    lateinit var webState:TextView
    lateinit var webToggle:Button
    lateinit var webCopy:Button
    lateinit var rotate:Button
    lateinit var power:TextView
    var afterPermission:(()->Unit)?=null
    val companionManager by lazy {getSystemService(CompanionDeviceManager::class.java)}
    fun dp(i:Int)=(resources.displayMetrics.density*i).toInt()
    fun shape(tone:Int,r:Int)=GradientDrawable().apply{setColor(tone);cornerRadius=dp(r).toFloat()}
    fun LinearLayout.add(v:View,gap:Int=8){
        addView(v,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(gap)})
    }
    fun LinearLayout.label(s:String,size:Int=15,tone:Int=muted,bold:Boolean=false,gap:Int=6)=TextView(this@MainActivity).apply{
        text=s;textSize=size.toFloat();setTextColor(tone);if(bold)setTypeface(null,Typeface.BOLD)
        setLineSpacing(dp(2).toFloat(),1f)
        this@label.add(this,gap)
    }
    fun LinearLayout.card()=LinearLayout(this@MainActivity).apply{
        orientation=LinearLayout.VERTICAL;setPadding(dp(18),dp(12),dp(18),dp(18))
        background=shape(Color.WHITE,22);this@card.add(this,14)
    }
    fun LinearLayout.action(s:String,main:Boolean=false,fn:()->Unit)=Button(this@MainActivity).apply{
        isAllCaps=false;text=s;textSize=16f;minHeight=dp(50);setTextColor(if(main)Color.WHITE else blue)
        background=shape(if(main)blue else pale,14);stateListAnimator=null
        setPadding(dp(10),dp(8),dp(10),dp(8));setOnClickListener{fn()}
        this@action.add(this,10)
    }
    fun toast(s:String)=Toast.makeText(this,s,Toast.LENGTH_SHORT).show()
    fun permit(fn:()->Unit){
        if(allowed()){fn();return}
        afterPermission=fn
        requestPermissions(arrayOf(android.Manifest.permission.BLUETOOTH_CONNECT,android.Manifest.permission.POST_NOTIFICATIONS),12)
    }
    override fun onRequestPermissionsResult(code:Int,p:Array<out String>,r:IntArray){
        super.onRequestPermissionsResult(code,p,r)
        val fn=afterPermission;afterPermission=null
        if(allowed())fn?.invoke() else toast("付近のデバイスの許可が必要です")
    }
    private var resumed=false
    private var pendingConnect=false
    private fun beginWhenVisible(){
        if(!resumed || !pendingConnect || isFinishing || isDestroyed)return
        pendingConnect=false
        if(!allowed()){toast("付近のデバイスを許可してください");return}
        try{
            val intent=Intent(this,LinkService::class.java).setAction("start")
            check(startService(intent)!=null)
            record("画面から接続を要求")
        }catch(e:Exception){
            record("接続要求失敗 ${e.javaClass.simpleName} ${e.message?.take(160)}")
            toast("接続を開始できません。接続ログを確認してください")
        }
    }
    fun remember(raw:String?){
        val mac=canonicalAddress(raw)
        if(mac==null){
            record("アドレスの形式が不正です。リングを選び直してください")
            toast("リングを選び直すか、AA:BB:CC:DD:EE:FF の形式で入力してください")
            return
        }
        if(savedAddress()!=mac && prefs().contains("sendKey")){
            LinkService.instance?.relay?.configure(false)
            prefs().edit().putBoolean("web",false).remove("sendKey").apply()
            record("リング変更のためWeb受信を停止しました")
        }
        prefs().edit().putString("address",mac).apply()
        pendingConnect=true;beginWhenVisible()
        render()
    }
    fun select(){
        val manager=companionManager?:return manual()
        val req=AssociationRequest.Builder().addDeviceFilter(BluetoothLeDeviceFilter.Builder().build()).setSingleDevice(false).build()
        try{manager.associate(req,mainExecutor,object:CompanionDeviceManager.Callback(){
            override fun onAssociationPending(i:IntentSender){
                try{startIntentSenderForResult(i,2,null,0,0,0)}catch(e:Exception){toast("選択画面を開けません")}
            }
            override fun onAssociationCreated(a:AssociationInfo){
                remember(a.deviceMacAddress?.toString())
            }
            override fun onFailure(e:CharSequence?){toast("選択できませんでした。Bluetoothと位置情報の設定を確認してください")}
        })}catch(e:Exception){manual()}
    }
    fun manual(){
        val field=EditText(this).apply{hint="AA:BB:CC:DD:EE:FF";isSingleLine=true}
        AlertDialog.Builder(this).setTitle("自分のリングのBLEアドレス").setView(field)
            .setNegativeButton("キャンセル",null).setPositiveButton("接続"){_,_->
                remember(field.text.toString())
            }.show()
    }
    fun chooseTx(){
        val s=LinkService.instance?:return
        val list=s.choices
        val options=list.mapIndexed{i,c->"${i+1}　${c.uuid}"}.toTypedArray()
        AlertDialog.Builder(this).setTitle("書き込み先").setSingleChoiceItems(options,s.choice){d,k->
            if(s.ready&&s.choices===list){
                s.choice=k;prefs().edit().putInt("tx"+prefs().getString("address",""),k).apply()
                record("書込先 ${k+1} を選択")
            };d.dismiss();render()
        }.show()
    }
    fun settings(i:Intent){
        try{startActivity(i)}catch(e:Exception){startActivity(Intent(Settings.ACTION_SETTINGS))}
    }
    override fun onCreate(b:Bundle?){
        super.onCreate(b)
        record("アプリ画面を開きました 起動後 ${SystemClock.elapsedRealtime()/1000}秒")
        window.statusBarColor=bg;window.navigationBarColor=bg
        window.setDecorFitsSystemWindows(false)
        val scroll=ScrollView(this).apply{
            setBackgroundColor(bg);setOnApplyWindowInsetsListener{v,i->
                val a=i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(a.left,a.top,a.right,a.bottom);i
            }
        }
        val root=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(18),dp(12),dp(18),dp(36))}
        scroll.addView(root);setContentView(scroll)
        scroll.post { scroll.windowInsetsController?.setSystemBarsAppearance(24,24) }
        with(root){
            label("RingPing  /  LINK",17,blue,true)
            val top=card()
            with(top){
                status=label("未接続",25,ink,true)
                address=label("",14)
                stats=label("",15,ink)
                connect=action("リングを選ぶ",true){permit{
                    val a=savedAddress()
                    if(a==null)select() else remember(a)
                }}
                stop=action("接続を停止"){LinkService.instance?.shutdown()?:prefs().edit().putBoolean("enabled",false).apply();render()}
            }
            with(card()){
                label("Web通知",18,ink,true)
                webState=label("",16,green,true)
                label("URLを知る人が5秒に1回まで、リングを1回振動させられます。受信中は通信量と電池消費が増えます。",14)
                webToggle=action("受信を開始",true){
                    val relay=LinkService.instance?.relay
                    val on=prefs().getBoolean("web",false)
                    if(relay!=null)relay.configure(!on)
                    else if(on)prefs().edit().putBoolean("web",false).apply()
                    else toast("先にリングを接続してください")
                    render()
                }
                webCopy=action("送信用URLをコピー"){
                    val url=LinkService.instance?.relay?.url()
                    if(url==null)toast("受信開始をお待ちください")
                    else{
                        val clip=ClipData.newPlainText("RingPing",url)
                        clip.description.extras=PersistableBundle().apply{putBoolean(ClipDescription.EXTRA_IS_SENSITIVE,true)}
                        getSystemService(ClipboardManager::class.java)!!.setPrimaryClip(clip)
                        toast("送信用URLをコピーしました")
                    }
                }
                rotate=action("URLを再発行"){
                    AlertDialog.Builder(this@MainActivity).setTitle("URLを再発行しますか？")
                        .setMessage("新しいURLの登録が完了すると以前のURLは無効になります。")
                        .setNegativeButton("戻る",null).setPositiveButton("再発行"){_,_->LinkService.instance?.relay?.configure(true,true);render()}.show()
                }
            }
            with(card()){
                label("振動テスト",18,ink,true)
                buzz=action("1回振動",true){toast(LinkService.instance?.pulse(false)?:"未接続です")}
                find=action("デバイスを探す  ·  5回"){toast(LinkService.instance?.pulse(true)?:"未接続です")}
                tx=action("書き込み先"){chooseTx()}
            }
            with(card()){
                label("接続設定",18,ink,true)
                label("LuckRingとWeb版の接続を切ってから選択してください。登録済みの場合は同じリングを再利用します。")
                action("リングを選び直す"){permit{select()}}
                action("BLEアドレスを入力"){permit{manual()}}
                power=label("",14)
                action("アプリの設定を開く"){settings(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.parse("package:$packageName")))}
                action("電池の最適化設定"){settings(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))}
                label("接続管理中は再起動後も復帰を試みます。終了するには「接続を停止」を押してください。",14)
            }
            with(card()){
                label("接続ログ",18,ink,true)
                action("ログをコピー"){
                    getSystemService(ClipboardManager::class.java)!!.setPrimaryClip(ClipData.newPlainText("RingPing Link",stats.text.toString()+"\n"+prefs().getString("log","")))
                    toast("コピーしました")
                }
                log=label("",14,ink)
            }
            label("RingPing Link   0.2.0   ·   Web通知対応",13,muted)
        }
    }
    fun time(ms:Long)="%02d:%02d:%02d".format(ms/3600000,ms/60000%60,ms/1000%60)
    fun render(){
        val s=LinkService.instance
        val a=savedAddress()
        val ready=s?.ready==true
        val active=prefs().getBoolean("enabled",false)
        status.text=s?.state?:if(a==null)"リングを接続" else "未接続"
        status.setTextColor(if(ready)green else ink)
        address.text=if(a==null)"初回は自分のリングを選択してください。" else "$a    "+(s?.rssi?.let{"$it dBm"}?:"")
        stats.text=if(s!=null&&s.start>0){
            val now=SystemClock.elapsedRealtime()
            val total=(now-s.start).coerceAtLeast(1)
            val current=if(ready)now-s.connectedAt else 0
            "連続接続  ${time(current)}　 切断  ${s.drops}回\n稼働  ${time(total)}　 接続率  %.1f%%".format((s.up+current)*100.0/total)
        }else ""
        stats.visibility=if(stats.text.isEmpty())View.GONE else View.VISIBLE
        connect.text=if(a==null)"リングを選ぶ" else if(s!=null)"今すぐ再接続" else "接続を開始"
        connect.visibility=if(ready)View.GONE else View.VISIBLE
        stop.visibility=if(active)View.VISIBLE else View.GONE
        for(v in listOf(buzz,find)){v.isEnabled=ready;v.alpha=if(ready)1f else .42f}
        tx.visibility=if(ready&&s!!.choices.size>1)View.VISIBLE else View.GONE
        if(ready)tx.text="書き込み先  ${s!!.choice+1} / ${s.choices.size}"
        val web=prefs().getBoolean("web",false)
        webState.text=if(!webConfigured)"中継サーバー未設定" else s?.relay?.status?:if(web)"リングの接続待ち" else "受信オフ"
        webToggle.text=if(web)"受信を停止" else "受信を開始"
        webToggle.isEnabled=web||(ready&&webConfigured)
        webToggle.alpha=if(webToggle.isEnabled)1f else .45f
        webCopy.visibility=if(web)View.VISIBLE else View.GONE
        webCopy.isEnabled=s?.relay?.online==true
        webCopy.alpha=if(webCopy.isEnabled)1f else .45f
        rotate.visibility=if(webCopy.isEnabled)View.VISIBLE else View.GONE
        val opt=getSystemService(PowerManager::class.java)!!.isIgnoringBatteryOptimizations(packageName)
        val notify=getSystemService(NotificationManager::class.java)!!.areNotificationsEnabled()
        power.text="電池の最適化　"+(if(opt)"対象外" else "有効")+"　通知　"+if(notify)"許可" else "オフ"
        val value=prefs().getString("log","接続すると記録が始まります")
        if(log.text.toString()!=value)log.text=value
    }
    val update=object:Runnable{override fun run(){render();handler.postDelayed(this,1000)}}
    override fun onResume(){super.onResume();resumed=true
        if(!pendingConnect && LinkService.instance==null && prefs().getBoolean("enabled",false) && allowed() && savedAddress()!=null){
            record("画面復帰時に接続管理を再開")
            pendingConnect=true
        }
        beginWhenVisible();update.run()}
    override fun onPause(){resumed=false;handler.removeCallbacks(update);super.onPause()}
}
