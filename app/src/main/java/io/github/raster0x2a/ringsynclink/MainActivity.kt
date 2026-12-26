@file:Suppress("DEPRECATION","MissingPermission")
package io.github.raster0x2a.ringsynclink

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
    private lateinit var alarms:AlarmUi
    private lateinit var timer:TimerUi
    private lateinit var healthUi:HealthUi
    private val themes=listOf("端末に合わせる","ライト","ダーク")
    private val themeIndex by lazy{prefs().getInt("appearance",0).coerceIn(0,2)}
    val dark by lazy{
        themeIndex==2 || (themeIndex==0 && (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK)==android.content.res.Configuration.UI_MODE_NIGHT_YES)
    }
    private fun tone(light:String,night:String)=Color.parseColor(if(dark)night else light)
    val ink get()=tone("#162341","#EAF0FF")
    val muted get()=tone("#4E5E78","#B0BCD4")
    val blue get()=tone("#3544C1","#B1BCFF")
    val pale get()=tone("#E8EEFF","#263552")
    val green get()=tone("#00705B","#66E6C0")
    val bg get()=tone("#F1F4FA","#0D1320")
    val surface get()=tone("#FFFFFF","#192235")
    private lateinit var stepTotal:TextView
    private lateinit var stepInfo:TextView
    private lateinit var stepToggle:Button
    private lateinit var batteryText:TextView
    private lateinit var videoUi:VideoUi
    private lateinit var waveUi:WaveUi
    private lateinit var labUi:LabUi
    private lateinit var dashboard:Dashboard
    private lateinit var powerUi:PowerUi
    private lateinit var dial:ChargeDial
    private lateinit var overviewAlarm:Button
    private lateinit var overviewAlerts:Button
    private lateinit var overviewHealth:Button
    private lateinit var batteryButton:Button
    private lateinit var measureStatus:TextView
    private lateinit var stopMeasure:Button
    private val metricButtons=mutableMapOf<Metric,Button>()
    private fun selectTheme(){
        AlertDialog.Builder(this).setTitle(getString(R.string.theme)).setSingleChoiceItems(themes.toTypedArray(),themeIndex){dialog,index->
            dialog.dismiss()
            if(index!=themeIndex){
                prefs().edit().putInt("appearance",index).apply()
                recreate()
            }
        }.setNegativeButton(getString(R.string.close),null).show()
    }
    val handler=Handler(Looper.getMainLooper())
    private lateinit var connectionStatus:TextView
    lateinit var address:TextView
    lateinit var stats:TextView
    lateinit var log:TextView
    private val history=LogWindow()
    private lateinit var logCount:TextView
    private lateinit var moreLogs:Button
    private lateinit var collapse:Button
    private fun showLog(reset:Boolean=false,more:Boolean=false){
        val p=prefs()
        val n=p.logSize()
        history.refresh(n,reset){p.logAt(it)}
        if(more)history.append(n,LOG_PAGE){p.logAt(it)}
        val left=history.available(n)
        val fresh=history.newCount(n)
        val shown=history.rows.size
        val text=history.rows.joinToString("\n").ifEmpty{"接続すると記録が始まります"}
        if(log.text.toString()!=text)log.text=text
        logCount.text=if(fresh>0)"${shown}件を表示中  ·  新着${fresh}件" else "${shown} / ${shown+left}件を表示中"
        moreLogs.visibility=if(left>0)View.VISIBLE else View.GONE
        moreLogs.text="さらに${minOf(LOG_PAGE,left)}件読み込む"
        collapse.visibility=if(history.expanded)View.VISIBLE else View.GONE
    }
    lateinit var connect:Button
    private lateinit var reselect:Button
    private val picker=RingPicker(this)
    private var pickerGeneration=0
    lateinit var buzz:Button
    private lateinit var lightTest:Button
    private lateinit var lightOptions:Button
    private lateinit var lightStatus:TextView
    lateinit var find:Button
    lateinit var tx:Button
    lateinit var stop:Button
    private val webConfigured by lazy { relayOrigin()!=null }
    lateinit var webState:TextView
    lateinit var webToggle:Button
    lateinit var webCopy:Button
    lateinit var rotate:Button
    lateinit var appStatus:TextView
    lateinit var chooseApps:Button
    lateinit var forwardButton:Button
    lateinit var reconnectListener:Button
    lateinit var listenerStatus:TextView
    private fun repairListener(){
        AlertDialog.Builder(this).setTitle("通知サービスを再登録しますか？")
            .setMessage("通知サービスだけを一度無効にして再登録します。端末によっては通知へのアクセスを再度許可する必要があります。")
            .setNegativeButton("戻る",null).setPositiveButton("再登録"){_,_->
                RingListener.reconnect(this,true);render()
            }.show()
    }
    lateinit var phoneStatus:TextView
    lateinit var phoneButton:Button
    lateinit var power:TextView
    var afterPermission:(()->Unit)?=null
    val companionManager by lazy {getSystemService(CompanionDeviceManager::class.java)}
    fun dp(i:Int)=(resources.displayMetrics.density*i).toInt()
    fun shape(tone:Int,r:Int)=GradientDrawable().apply{setColor(tone);cornerRadius=dp(r).toFloat()}
    fun LinearLayout.add(v:View,gap:Int=8){
        addView(v,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(gap)})
    }
    fun LinearLayout.label(s:String,size:Int=15,tone:Int=muted,bold:Boolean=false,gap:Int=6)=TextView(this@MainActivity).apply{
        text=word(s);textSize=size.toFloat();setTextColor(tone);if(bold)setTypeface(null,Typeface.BOLD)
        setLineSpacing(dp(2).toFloat(),1f)
        this@label.add(this,gap)
    }
    fun LinearLayout.card()=LinearLayout(this@MainActivity).apply{
        orientation=LinearLayout.VERTICAL;setPadding(dp(18),dp(12),dp(18),dp(18))
        background=shape(surface,22);this@card.add(this,14)
    }
    fun LinearLayout.action(s:String,main:Boolean=false,fn:()->Unit)=Button(this@MainActivity).apply{
        isAllCaps=false;text=word(s);textSize=16f;minHeight=dp(50);setTextColor(if(main)tone("#FFFFFF","#121A38") else blue)
        background=android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x26000000),shape(if(main)blue else pale,14),null)
        stateListAnimator=null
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
        if(code==RingPicker.SCAN){
            if(r.firstOrNull()==android.content.pm.PackageManager.PERMISSION_GRANTED)picker.scan()
            else toast("BLE検索には付近のデバイスの許可が必要です。手入力も使えます")
            return
        }
        if(code==31){
            val on=phoneAllowed()
            prefs().edit().putBoolean("calls",on).apply()
            if(!on)toast("着信転送には電話の権限が必要です")
            LinkService.instance?.alerts?.sync()
            render()
            return
        }
        val fn=afterPermission;afterPermission=null
        if(allowed())fn?.invoke() else toast("付近のデバイスの許可が必要です")
    }
    private var resumed=false
    private var pendingConnect=false
    private fun beginWhenVisible(){
        if(!resumed || !pendingConnect || isFinishing || isDestroyed)return
        pendingConnect=false
        if(!allowed()){toast(getString(R.string.allow_bt));return}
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
        if(savedAddress()!=mac)RingTimer.cancel(this)
        if(savedAddress()!=mac)LinkService.instance?.liveSteps?.clear()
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
        pickerGeneration++
        picker.open()
    }
    fun forgetRing(){
        val old=savedAddress()?:return
        AlertDialog.Builder(this).setTitle("接続先を解除しますか？")
            .setMessage("$old\n自動再接続を停止します。測定履歴とAndroidのペアリングは残ります。")
            .setNegativeButton(getString(R.string.cancel),null).setPositiveButton("解除"){_,_->
                if(savedAddress()!=old)return@setPositiveButton
                pickerGeneration++
                pendingConnect=false
                RingTimer.cancel(this)
                LinkService.instance?.shutdown()
                prefs().edit().remove("address").putBoolean("enabled",false).apply()
                render()
                toast("接続先を解除しました")
            }.show()
    }
    fun confirmRing(raw:String?,name:String?=null){
        if(isFinishing || isDestroyed)return
        val mac=canonicalAddress(raw)
        if(mac==null){toast("アドレスを確認してください");return}
        val warning=if(mac!=savedAddress() && prefs().contains("sendKey"))"\n接続先を変更するとWeb受信がオフになり、送信用URLが変わります。" else ""
        AlertDialog.Builder(this).setTitle(getString(R.string.pair_confirm))
            .setMessage(listOfNotNull(name?.takeIf{it.isNotBlank()},mac).joinToString("\n")+warning)
            .setNegativeButton(getString(R.string.another)){_,_->select()}
            .setPositiveButton(getString(R.string.connect)){_,_->pickerGeneration++;remember(mac)}.show()
    }
    fun systemPicker(){
        val generation=++pickerGeneration
        val manager=companionManager?:return manual()
        val req=AssociationRequest.Builder().addDeviceFilter(BluetoothLeDeviceFilter.Builder().build()).setSingleDevice(false).build()
        try{manager.associate(req,mainExecutor,object:CompanionDeviceManager.Callback(){
            override fun onAssociationPending(i:IntentSender){
                if(generation!=pickerGeneration || isDestroyed)return
                try{startIntentSenderForResult(i,2,null,0,0,0)}catch(e:Exception){toast("選択画面を開けません")}
            }
            override fun onAssociationCreated(a:AssociationInfo){
                if(generation==pickerGeneration)confirmRing(a.deviceMacAddress?.toString())
            }
            override fun onFailure(e:CharSequence?){toast("選択できませんでした。Bluetoothと位置情報の設定を確認してください")}
        })}catch(e:Exception){manual()}
    }
    fun manual(){
        val field=EditText(this).apply{hint="AA:BB:CC:DD:EE:FF";isSingleLine=true}
        AlertDialog.Builder(this).setTitle("自分のリングのBLEアドレス").setView(field)
            .setNegativeButton(getString(R.string.cancel),null).setPositiveButton(getString(R.string.connect)){_,_->
                confirmRing(field.text.toString())
            }.show()
    }
    fun chooseTx(){
        val s=LinkService.instance?:return
        if(s.measuring!=null){toast("測定を中止してから切り替えてください");return}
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
    private fun appPicker(){
        val selected=selectedApps().toMutableSet()
        val pm=packageManager
        val query=Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        Thread {
            val labels=runCatching{
                pm.queryIntentActivities(query,0).distinctBy{it.activityInfo.packageName}
                    .filter{it.activityInfo.packageName!=packageName}
                    .associate{it.activityInfo.packageName to it.loadLabel(pm).toString()}
            }.getOrDefault(emptyMap())
            val ids=(labels.keys+selected).sortedWith(compareBy<String>{it !in selected}.thenBy{labels[it]?:it})
            runOnUiThread{
                if(isFinishing||isDestroyed)return@runOnUiThread
                if(ids.isEmpty()){toast("対象アプリが見つかりません");return@runOnUiThread}
                val rows=ids.map{(labels[it]?:"未検出")+"\n"+it}.toTypedArray()
                AlertDialog.Builder(this).setTitle(getString(R.string.apps_pick))
                    .setMultiChoiceItems(rows,BooleanArray(ids.size){ids[it] in selected}){_,i,on->
                        if(on)selected.add(ids[i]) else selected.remove(ids[i])
                    }.setNegativeButton(getString(R.string.cancel),null)
                    .setPositiveButton(getString(R.string.save)){_,_->
                        val edit=prefs().edit().putStringSet("packages",selected.toSet())
                        for(id in selectedApps()-selected)edit.remove("pulses."+id).remove("gap."+id).remove("short."+id).remove("custom."+id).remove("cooldown."+id)
                        if(selected.isEmpty())edit.putBoolean("forward",false)
                        edit.apply();LinkService.instance?.alerts?.cancelApp();render()
                        if(selected.isNotEmpty()&&!prefs().getBoolean("forward",false))
                            toast("保存しました。「通知転送を開始」を押してください")
                    }.show()
            }
        }.start()
    }
    fun accessGranted()=getSystemService(NotificationManager::class.java)
        .isNotificationListenerAccessGranted(ComponentName(this,RingListener::class.java))
    private fun accessSettings(){
        AlertDialog.Builder(this).setTitle("通知へのアクセス")
            .setMessage("Androidの許可はすべての通知が対象です。RingSyncLinkは選択したアプリの通知を端末内で判定し、本文を読み取ったり保存・送信したりしません。設定でRingSyncLinkを選んでください。\n\n「セキュリティ保護のため現在利用できません」と出る場合は、提供元を信頼できる場合に限り、アプリ情報の︙で「制限付き設定を許可」を選び、通知設定に戻ってください。")
            .setNeutralButton("アプリ情報"){_,_->settings(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.parse("package:$packageName")))}
            .setNegativeButton("戻る",null).setPositiveButton("設定を開く"){_,_->
                settings(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            }.show()
    }
    override fun onCreate(b:Bundle?){
        setTheme(if(dark)android.R.style.Theme_Material_NoActionBar else android.R.style.Theme_Material_Light_NoActionBar)
        super.onCreate(b)
        record("アプリ画面を開きました 起動後 ${SystemClock.elapsedRealtime()/1000}秒")
        window.statusBarColor=bg;window.navigationBarColor=bg
        window.setDecorFitsSystemWindows(false)
        dashboard=Dashboard(this)
        with(dashboard[Page.HOME]){
            with(card()){
                background=GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    intArrayOf(Color.parseColor("#243772"),Color.parseColor("#343994"),Color.parseColor("#205C76"))).apply{cornerRadius=dp(24).toFloat()}
                val top=LinearLayout(this@MainActivity).apply{gravity=Gravity.CENTER_VERTICAL}
                add(top,4)
                val info=LinearLayout(this@MainActivity).apply{orientation=LinearLayout.VERTICAL}
                top.addView(info,LinearLayout.LayoutParams(0,-2,1f))
                with(info){
                    label("マイリング",14,Color.parseColor("#D6DEFF"),true,0)
                    connectionStatus=label("",21,Color.WHITE,true)
                    batteryText=label("",13,Color.parseColor("#DAE4FF"))
                }
                dial=ChargeDial(this@MainActivity)
                dial.setOnClickListener{dashboard.select(Page.BATTERY)}
                val side=dp(if(resources.configuration.screenWidthDp<360)88 else 108)
                top.addView(dial,LinearLayout.LayoutParams(side,side).apply{leftMargin=dp(6)})
                connect=action("リングを選ぶ"){permit{
                    val a=savedAddress()
                    if(a==null)select() else remember(a)
                }}
                reselect=action("リングを選び直す"){select()}
                batteryButton=action("電池残量を更新"){LinkService.instance?.requestBattery();render()}
                action("電池グラフと通知設定"){dashboard.select(Page.BATTERY)}
                for(v in listOf(connect,reselect,batteryButton)){
                    v.setTextColor(Color.WHITE)
                    v.background=android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x33ffffff),shape(0x25ffffff,14),null)
                }
            }
            val quick=LinearLayout(this@MainActivity)
            add(quick,2)
            with(quick){
                buzz=action("1回振動",true){toast(LinkService.instance?.pulse(false)?:"未接続です")}
                find=action("探す · 5回"){toast(LinkService.instance?.pulse(true)?:"未接続です")}
                for(v in listOf(buzz,find))v.layoutParams=LinearLayout.LayoutParams(0,-1,1f).apply{
                    topMargin=dp(10);if(v===buzz)rightMargin=dp(10)
                }
            }
            with(card()){
                label("今日の活動",18,ink,true)
                stepTotal=label("",22,green,true)
                stepInfo=label("",14)
                stepToggle=action("集計を開始"){
                    val on=prefs().getBoolean("liveSteps",false)
                    prefs().edit().putBoolean("liveSteps",!on).apply()
                    if(on)LinkService.instance?.liveSteps?.clear() else LinkService.instance?.startSteps()
                    render()
                }
                label("リングから受信した区間のみ。集計を止めるか接続サービスが終了すると記録は消えます。",14)
            }
            with(card()){
                lightTest=action("振動2回 ＋ LED4回テスト"){toast(LinkService.instance?.testLight()?:"未接続です");render()}
                label("振動 → 赤・緑・赤・緑 → 振動。最初の振動から1秒待ち、各1000ms、消灯待ち500ms。実際の点灯時間はリングによって異なります。",13)
                lightOptions=action("LEDの点滅テスト（振動なし）"){
                    val service=LinkService.instance
                    if(service?.testingLight==true){service.cancelLight();render()}else lightDialog()
                }
                lightStatus=label("",14)
                action("直近の発光ログをコピー"){
                    val report=LinkService.instance?.lightReport().orEmpty()
                    if(report.isBlank()){toast("発光テストの記録はありません");return@action}
                    val clip=ClipData.newPlainText("RingSyncLink LED",report)
                    clip.description.extras=PersistableBundle().apply{putBoolean(ClipDescription.EXTRA_IS_SENSITIVE,true)}
                    getSystemService(ClipboardManager::class.java)!!.setPrimaryClip(clip)
                    toast("発光テストのログをコピーしました")
                }
            }
            with(card()){
                label("ショートカット",18,ink,true)
                overviewHealth=action("健康"){dashboard.select(Page.HEALTH)}
                overviewAlarm=action("アラーム"){dashboard.select(Page.ALARMS)}
                overviewAlerts=action("通知"){dashboard.select(Page.ALERTS)}
            }
            videoUi=VideoUi(this@MainActivity,card())
        }
        with(dashboard[Page.HEALTH]){
            with(card()){
                label("リング測定",18,ink,true)
                measureStatus=label("",15)
                for(m in Metric.values()){
                    metricButtons[m]=action(m.title+"を測定"){LinkService.instance?.measure(m);render()}
                }
                stopMeasure=action("測定を中止"){LinkService.instance?.finishMeasure();render()}
                label("参考値です。履歴保存は初期状態でオフです。Webには送信しません。",14)
            }
            val scheduleBox=card()
            with(scheduleBox){label("定期測定と履歴",18,ink,true)}
            healthUi=HealthUi(this@MainActivity,scheduleBox,card())
        }
        with(dashboard[Page.ALARMS]){
            alarms=AlarmUi(this@MainActivity,card())
            timer=TimerUi(this@MainActivity,card())
        }
        with(dashboard[Page.ALERTS]){
            with(card()){
                label("アプリ通知",18,ink,true)
                appStatus=label("",15,green,true)
                listenerStatus=label("",14)
                label("対象を選択してアクセスを許可したら「通知転送を開始」を押してください。常駐通知を除き、連続通知はまとめます。",14)
                chooseApps=action("アプリを選ぶ"){appPicker()}
                action("アプリ別の振動設定"){patternPicker()}
                action("おやすみ時間"){quietMenu()}
                action("通知の判定履歴"){alertHistory()}
                action("通知へのアクセス設定"){accessSettings()}
                reconnectListener=action("通知サービスを再登録"){repairListener()}
                val quiet=CheckBox(this@MainActivity).apply{
                    text=getString(R.string.low_priority)
                    textSize=15f;setTextColor(ink)
                    isChecked=prefs().getBoolean("includeQuiet",false)
                    setOnCheckedChangeListener{_,checked->
                        prefs().edit().putBoolean("includeQuiet",checked).apply()
                        LinkService.instance?.alerts?.cancelApp()
                    }
                }
                add(quiet,10)
                val filtered=CheckBox(this@MainActivity).apply{
                    text=getString(R.string.override_dnd)
                    textSize=15f;setTextColor(ink)
                    isChecked=prefs().getBoolean("ringWhenFiltered",false)
                    setOnCheckedChangeListener{_,checked->
                        prefs().edit().putBoolean("ringWhenFiltered",checked).apply()
                        LinkService.instance?.alerts?.cancelApp()
                        record(if(checked)"制限中のアプリ通知もリングに転送" else "アプリ通知の割り込み制限に従う")
                    }
                }
                add(filtered,6)
                label("選択した全アプリが対象です。オンにすると、おやすみモード中もリングが振動します。スマホの音や電話着信の設定は変わりません。",14)
                forwardButton=action("通知転送を開始",true){
                    val on=!prefs().getBoolean("forward",false)
                    when{
                        on && selectedApps().isEmpty()->appPicker()
                        on && !accessGranted()->accessSettings()
                        else->{
                            prefs().edit().putBoolean("forward",on).apply()
                            record(if(on)"通知転送を開始" else "通知転送を停止")
                            if(on)RingListener.reconnect(this@MainActivity) else RingListener.stopWaiting()
                            LinkService.instance?.alerts?.cancelApp();render()
                        }
                    }
                }
            }
            with(card()){
                label("電話の着信",18,ink,true)
                phoneStatus=label("",15,green,true)
                label("標準回線の着信中に最大2回振動します。電話の権限で通話状態だけを確認します。おやすみモード中は停止します。",14)
                phoneButton=action("着信転送を開始"){
                    val on=!prefs().getBoolean("calls",false)
                    if(on&&!phoneAllowed())requestPermissions(arrayOf(PHONE_PERMISSION),31)
                    else{
                        prefs().edit().putBoolean("calls",on).apply()
                        LinkService.instance?.alerts?.sync();render()
                    }
                }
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
                        val clip=ClipData.newPlainText("RingSyncLink",url)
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
        }
        with(dashboard[Page.SETTINGS]){
            with(card()){
                label("接続状況",18,ink,true)
                address=label("",14)
                stats=label("",15,ink)
                action("接続診断とグラフ"){diagnose()}
                action("接続モード"){profileMenu()}
                action("接続履歴・長時間の集計"){showHistory()}
                action("接続ログを見る"){dashboard.select(Page.LOG)}
                tx=action("書き込み先"){chooseTx()}
                stop=action("接続を停止"){RingTimer.cancel(this@MainActivity);LinkService.instance?.shutdown()?:prefs().edit().putBoolean("enabled",false).apply();render()}
            }
            with(card()){
                label("表示",18,ink,true)
                action("初回セットアップ"){setupGuide()}
                action("言語 / Language"){languageMenu()}
                action("バックアップと書き出し"){transferMenu()}
                action("ショートカットと外部連携"){integrationMenu()}
                action(getString(R.string.theme)+"  ·  "+themes[themeIndex]){selectTheme()}
            }
            with(card()){
                label("接続設定",18,ink,true)
                label("旧版・LuckRing・Web版の接続を停止してください。見つからない場合は旧版の設定にあるBLEアドレスを入力できます。")
                action("リングを選び直す"){select()}
                action("BLEアドレスを入力"){permit{manual()}}
                power=label("",14)
                action("アプリの設定を開く"){settings(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.parse("package:$packageName")))}
                action("電池の最適化設定"){settings(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))}
                label("接続管理中は再起動後も復帰を試みます。終了するには「接続を停止」を押してください。",14)
            }
            with(card()){
                label("実験機能",18,ink,true)
                action("ジェスチャー測定"){dashboard.select(Page.WAVE)}
                action("開発者モード"){dashboard.select(Page.LAB)}
            }
            label(buildLabel(),13,muted,false,18)
        }
        waveUi=WaveUi(this,dashboard[Page.WAVE],b)
        labUi=LabUi(this,dashboard[Page.LAB])
        powerUi=PowerUi(this,dashboard[Page.BATTERY])
        with(dashboard[Page.LOG]){
            with(card()){
                logCount=label("",14)
                fun copyLogs(visible:Boolean){
                    val text=if(visible)history.rows.joinToString("\n") else {
                        val p=prefs()
                        val n=p.logSize()
                        stats.text.toString()+"\n"+(0 until minOf(n,LOG_CAPACITY.toLong()).toInt()).joinToString("\n"){p.logAt(n-1-it)}
                    }
                    if(text.isEmpty()){toast("表示中のログはありません");return}
                    val clip=ClipData.newPlainText("RingSyncLink",text)
                    clip.description.extras=PersistableBundle().apply{putBoolean(ClipDescription.EXTRA_IS_SENSITIVE,true)}
                    getSystemService(ClipboardManager::class.java)!!.setPrimaryClip(clip)
                    toast(if(visible)"表示中の${history.rows.size}件をコピーしました" else "全ログをコピーしました")
                }
                val copies=LinearLayout(this@MainActivity)
                add(copies,2)
                with(copies){
                    val all=action("全ログをコピー"){copyLogs(false)}
                    val shown=action("表示分をコピー"){copyLogs(true)}
                    for(v in listOf(all,shown))v.layoutParams=LinearLayout.LayoutParams(0,-1,1f).apply{
                        topMargin=dp(10);if(v===all)rightMargin=dp(8)
                    }
                }
                collapse=action("最新10件に戻す"){showLog(reset=true)}
                log=label("",14,ink)
                moreLogs=action("さらに読み込む"){showLog(more=true)}
            }
        }
        registerShortcuts()
        if(b==null && savedAddress()==null && !prefs().getBoolean("introDone",false) &&
            intent.action==Intent.ACTION_MAIN && prefs().logSize()<=3)setupGuide()
        dashboard.attach(b,when{intent.getBooleanExtra("alarms",false)->Page.ALARMS;intent.getBooleanExtra("battery",false)->Page.BATTERY;intent.getBooleanExtra("alerts",false)->Page.ALERTS;else->Page.HOME})
    }
    override fun onNewIntent(i:Intent){
        super.onNewIntent(i)
        if(i.getBooleanExtra("alarms",false))dashboard.select(Page.ALARMS)
        else if(i.getBooleanExtra("battery",false))dashboard.select(Page.BATTERY)
        else if(i.getBooleanExtra("alerts",false))dashboard.select(Page.ALERTS)
    }
    override fun onSaveInstanceState(out:Bundle){
        waveUi.save(out)
        dashboard.save(out)
        super.onSaveInstanceState(out)
    }
    private fun showHistory(){
        val service=LinkService.instance
        val journal=service?.journal?:ConnectionJournal(this)
        val on=journal.enabled
        val report=if(on)journal.report(service) else ""
        val note=if(on)"直近14回と現在の接続管理を表示します。中断時は最終保存までの集計です。記録のない時間は接続率に含みません。"
            else "保存はオフです。オンにすると、接続管理ごとの時間と切断回数を端末内に保存します。"
        val dialog=AlertDialog.Builder(this).setTitle("接続履歴")
            .setMessage(note+if(on)"\n\n"+report.ifEmpty{"まだ記録がありません。"} else "")
            .setPositiveButton(getString(R.string.close),null)
            .setNegativeButton(if(on)"保存をオフ" else "保存をオン"){_,_->
                if(on)AlertDialog.Builder(this).setTitle("履歴を削除して保存を停止しますか？")
                    .setMessage("接続履歴だけを削除します。接続管理と接続ログはそのままです。")
                    .setNegativeButton(getString(R.string.cancel),null)
                    .setPositiveButton("削除して停止"){_,_->
                        (LinkService.instance?.journal?:journal).setEnabled(false)
                        toast("接続履歴を削除しました")
                    }.show()
                else{
                    val current=LinkService.instance
                    (current?.journal?:journal).setEnabled(true)
                    current?.journal?.save(current,true)
                    showHistory()
                }
            }
        if(report.isNotEmpty())dialog.setNeutralButton("コピー"){_,_->
            val clip=ClipData.newPlainText("接続履歴",buildLabel()+"\n"+report)
            clip.description.extras=PersistableBundle().apply{putBoolean(ClipDescription.EXTRA_IS_SENSITIVE,true)}
            getSystemService(ClipboardManager::class.java)!!.setPrimaryClip(clip)
            toast("接続履歴をコピーしました")
        }
        dialog.show()
    }
    fun time(ms:Long)="%02d:%02d:%02d".format(ms/3600000,ms/60000%60,ms/1000%60)
    fun render(){
        alarms.render()
        val s=LinkService.instance
        val a=savedAddress()
        val ready=s?.ready==true
        val active=prefs().getBoolean("enabled",false)
        videoUi.update(s)
        healthUi.update(s,a!=null)
        connectionStatus.text=s?.state?.let{word(it)}?:if(a==null)getString(R.string.ring_connect) else getString(R.string.disconnected)
        dashboard.connection(ready,active)
        address.text=if(a==null)getString(R.string.guide_pick) else "$a    "+(s?.rssi?.let{"$it dBm"}?:"")
        val percent=s?.level
        dial.update(if(ready)percent else null)
        batteryText.text=when{
            !ready->if(a==null)getString(R.string.unpaired) else getString(R.string.pending_battery)
            percent==null->s.batteryInfo
            else->(if(s.charging)"充電中  ·  " else "")+s.batteryTime+if(s.batteryInfo=="取得できませんでした")" 前回値 · 更新失敗" else " 更新"
        }
        val next=Alarms.next(this)
        val countdown=timer.render()
        overviewAlarm.text=when{
            (s?.alarm?.remaining?:0)>0->"振動中  ·  アラームを開く"
            countdown!=null->"タイマー  ·  $countdown"
            next>0 && Alarms.allowed(this)->"次のアラーム  ·  "+java.text.SimpleDateFormat("M/d HH:mm",java.util.Locale.JAPAN).format(java.util.Date(next))
            else->getString(R.string.alarm_config)
        }
        overviewHealth.text=s?.measuring?.let{it.title+"を測定中"}?:getString(R.string.health_history)
        val tracking=prefs().getBoolean("liveSteps",false)
        stepToggle.text=if(tracking)getString(R.string.steps_stop) else getString(R.string.steps_start)
        stepTotal.visibility=if(tracking)View.VISIBLE else View.GONE
        stepTotal.text=if(tracking)s?.liveSteps?.summary()?:"— 歩    ·    — m" else ""
        stepInfo.text=when{
            !tracking->"歩数と距離を端末のメモリ内で集計します"
            !ready->getString(R.string.wait_ring)
            else->s!!.liveSteps.info()
        }
        val measuring=s?.measuring
        batteryButton.visibility=if(ready)View.VISIBLE else View.GONE
        batteryButton.isEnabled=ready && !s.testingLight && !s.lab.busy && !s.sleepBusy && measuring==null && s.batteryInfo!="取得中"
        batteryButton.alpha=if(batteryButton.isEnabled)1f else .55f
        batteryButton.text=if(s?.batteryInfo=="取得中")getString(R.string.read_battery) else getString(R.string.battery_update)
        measureStatus.text=if(ready)s?.measureInfo else getString(R.string.wait_ring)
        for((m,b) in metricButtons){
            val result=s?.readings?.get(m)
            b.text=if(m==measuring)m.title+"  ·  測定中…" else if(result==null)m.title+"を測定" else m.title+"   "+result
            b.isEnabled=ready && !s.testingLight && measuring==null && !s.sleepBusy && s.batteryInfo!="取得中"
            b.alpha=if(b.isEnabled || m==measuring)1f else .55f
        }
        stopMeasure.visibility=if(measuring!=null)View.VISIBLE else View.GONE
        stats.text=if(s!=null&&s.start>0){
            val now=SystemClock.elapsedRealtime()
            val total=(now-s.start).coerceAtLeast(1)
            val current=if(ready)now-s.connectedAt else 0
            "連続接続  ${time(current)}　 切断  ${s.drops}回\n稼働  ${time(total)}　 接続率  %.1f%%".format((s.up+current)*100.0/total)
        }else ""
        stats.visibility=if(stats.text.isEmpty())View.GONE else View.VISIBLE
        connect.text=if(a==null)getString(R.string.ring_select) else if(s!=null)getString(R.string.reconnect) else getString(R.string.link_start)
        reselect.visibility=if(a!=null)View.VISIBLE else View.GONE
        connect.visibility=if(ready)View.GONE else View.VISIBLE
        stop.visibility=if(active)View.VISIBLE else View.GONE
        lightTest.isEnabled=s?.labReady()==true && !s.lab.busy && s.batteryInfo!="取得中"
        lightOptions.isEnabled=lightTest.isEnabled || s?.testingLight==true
        lightOptions.text=if(s?.testingLight==true)"テストを停止" else "LEDの点滅テスト（振動なし）"
        lightStatus.text=s?.lightInfo.orEmpty()
        lightStatus.visibility=if(lightStatus.text.isEmpty())View.GONE else View.VISIBLE
        for(v in listOf(buzz,find)){v.isEnabled=ready && !s.testingLight;v.alpha=if(v.isEnabled)1f else .42f}
        tx.visibility=if(ready&&s!!.choices.size>1)View.VISIBLE else View.GONE
        if(ready)tx.text="書き込み先  ${s!!.choice+1} / ${s.choices.size}"
        val selected=selectedApps().size
        val forward=prefs().getBoolean("forward",false)
        overviewAlerts.text=when{
            !forward->getString(R.string.alert_off)
            !RingListener.bound->getString(R.string.alert_down)
            !ready->getString(R.string.alert_wait)
            else->"アプリ通知  ·  $selected 件を転送中"
        }
        val calls=prefs().getBoolean("calls",false)
        chooseApps.text=getString(R.string.apps)+"  ·  $selected"
        forwardButton.text=if(forward)getString(R.string.stop_forward) else getString(R.string.start_forward)
        val granted=accessGranted()
        listenerStatus.text="通知アクセス "+(if(granted)"許可済み" else "未許可")+"  ·  サービス "+RingListener.phase
        reconnectListener.visibility=if(forward&&granted&&!RingListener.bound)View.VISIBLE else View.GONE
        reconnectListener.isEnabled=!RingListener.pending
        reconnectListener.text=if(RingListener.pending)"接続を確認中（最大10秒）" else "通知サービスを再登録"
        appStatus.text=when{
            !forward && selected==0->"オフ · アプリを選んでください"
            !forward->if(granted)"停止中 · 通知転送を開始してください" else "オフ · アクセス未許可"
            !granted->"通知へのアクセスが必要です"
            !RingListener.bound->if(RingListener.pending)"通知サービスに接続中" else "未接続 · 再登録をお試しください"
            !ready->getString(R.string.wait_ring)
            else->"転送中  ·  アプリ別設定"
        }
        phoneButton.text=if(calls)getString(R.string.calls_stop) else getString(R.string.calls_start)
        phoneStatus.text=when{
            !calls->"オフ"
            !phoneAllowed()->"電話の権限が必要です。停止後に再開してください"
            !ready->getString(R.string.wait_ring)
            s?.alerts?.watching==true->"着信待ち  ·  最大2回振動"
            else->"着信監視を開始できません"
        }
        val web=prefs().getBoolean("web",false)
        webState.text=if(!webConfigured)getString(R.string.no_web) else s?.relay?.status?:if(web)getString(R.string.wait_ring) else getString(R.string.web_off)
        webToggle.text=if(web)getString(R.string.receive_stop) else getString(R.string.receive)
        webToggle.isEnabled=web||(ready&&webConfigured)
        webToggle.alpha=if(webToggle.isEnabled)1f else .45f
        webCopy.visibility=if(web)View.VISIBLE else View.GONE
        webCopy.isEnabled=s?.relay?.online==true
        webCopy.alpha=if(webCopy.isEnabled)1f else .45f
        rotate.visibility=if(webCopy.isEnabled)View.VISIBLE else View.GONE
        val opt=getSystemService(PowerManager::class.java)!!.isIgnoringBatteryOptimizations(packageName)
        val notify=getSystemService(NotificationManager::class.java)!!.areNotificationsEnabled()
        power.text="電池の最適化　"+(if(opt)"対象外" else "有効")+"　通知　"+if(notify)"許可" else "オフ"
        if(dashboard.current==Page.WAVE && resumed)waveUi.update()
        if(dashboard.current==Page.LAB){
            s?.lab?.observing=resumed
            labUi.update(s)
        }
        if(dashboard.current==Page.LOG)showLog()
        if(dashboard.current==Page.BATTERY)powerUi.update()
    }
    val update=object:Runnable{override fun run(){render();handler.postDelayed(this,1000)}}
    override fun onResume(){super.onResume();resumed=true;LinkService.instance?.alerts?.sync()
        RingTimer.reconcile(this)
        if(Alarms.next(this)==0L || !Alarms.allowed(this) || Alarms.next(this)<System.currentTimeMillis()-90000)Alarms.schedule(this)
        if(prefs().getBoolean("forward",false) && accessGranted())RingListener.reconnect(this)
        if(!pendingConnect && LinkService.instance==null && prefs().getBoolean("enabled",false) && allowed() && savedAddress()!=null){
            record("画面復帰時に接続管理を再開")
            pendingConnect=true
        }
        beginWhenVisible();update.run()}
    fun leaveLab(){
        LinkService.instance?.lab?.let{it.observing=false;it.cancelPair();it.cancelFind();it.stopMotion()}
    }
    fun gesturePage(action:Int){
        val page=listOf(Page.HOME,Page.BATTERY,Page.ALARMS,Page.HEALTH,Page.ALERTS).getOrNull(action)?:return
        if(dashboard.current==Page.WAVE)dashboard.select(page)
    }
    fun leaveWave(){waveUi.pause()}
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?){
        super.onActivityResult(requestCode,resultCode,data)
        if(requestCode in Transfers.EXPORT..Transfers.POWER && resultCode==RESULT_OK)data?.data?.let{Transfers.result(this,requestCode,it)}
        if(requestCode==WaveUi.SAVE)waveUi.exportResult(if(resultCode==RESULT_OK)data?.data else null)
    }
    override fun onPause(){LinkService.instance?.cancelLight();resumed=false;picker.pause();leaveWave();leaveLab();handler.removeCallbacks(update);super.onPause()}
}
