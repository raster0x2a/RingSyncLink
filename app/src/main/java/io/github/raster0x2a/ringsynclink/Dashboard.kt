package io.github.raster0x2a.ringsynclink

import android.graphics.*
import android.os.Bundle
import android.view.*
import android.widget.*
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher

enum class Page(val title:String){
    HOME("ホーム"), HEALTH("健康"), ALARMS("アラーム"), ALERTS("通知"), SETTINGS("設定"), LOG("接続ログ"), BATTERY("電池管理"), LAB("開発者モード"), WAVE("ジェスチャー測定")
}

class Dashboard(private val a:MainActivity){
    private val layout=LinearLayout(a)
    private val header=TextView(a)
    private val indicator=TextView(a)
    private val back=Button(a)
    private val tabs=LinearLayout(a)
    private val scrolls=Page.values().associateWith{ScrollView(a)}
    private val columns=Page.values().associateWith{LinearLayout(a)}
    private val icons=mutableMapOf<Page,TabIcon>()
    private val captions=mutableMapOf<Page,TextView>()
    private val callback=OnBackInvokedCallback{select(if(current==Page.LOG || current==Page.LAB || current==Page.WAVE)Page.SETTINGS else Page.HOME)}
    private var registered=false
    var current=Page.HOME
        private set
    operator fun get(page:Page)=columns.getValue(page)
    init{
        layout.orientation=LinearLayout.VERTICAL
        layout.setBackgroundColor(a.bg)
        layout.setOnApplyWindowInsetsListener{v,i->
            val inset=i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            v.setPadding(inset.left,inset.top,inset.right,inset.bottom);i
        }
        val bar=LinearLayout(a).apply{
            gravity=Gravity.CENTER_VERTICAL
            setPadding(a.dp(18),a.dp(10),a.dp(18),a.dp(4))
        }
        back.apply{
            text="‹";textSize=28f;setTextColor(a.blue);background=a.shape(a.pale,16)
            setPadding(0,0,0,0);contentDescription="設定に戻る"
            setOnClickListener{select(if(current==Page.LOG || current==Page.LAB || current==Page.WAVE)Page.SETTINGS else Page.HOME)}
        }
        bar.addView(back,a.dp(48),a.dp(48))
        header.apply{
            maxLines=1;setAutoSizeTextTypeUniformWithConfiguration(14,23,1,android.util.TypedValue.COMPLEX_UNIT_SP);setTypeface(null,Typeface.BOLD);setTextColor(a.ink)
            minHeight=a.dp(48);gravity=Gravity.CENTER_VERTICAL
            isAccessibilityHeading=true
        }
        bar.addView(header,LinearLayout.LayoutParams(0,-2,1f))
        indicator.apply{
            textSize=12f;setTypeface(null,Typeface.BOLD)
            setPadding(a.dp(11),a.dp(7),a.dp(11),a.dp(7))
        }
        bar.addView(indicator)
        layout.addView(bar,-1,-2)
        val host=FrameLayout(a)
        layout.addView(host,LinearLayout.LayoutParams(-1,0,1f))
        for(page in Page.values()){
            val column=get(page)
            column.orientation=LinearLayout.VERTICAL
            column.setPadding(a.dp(16),0,a.dp(16),a.dp(24))
            val scroll=scrolls.getValue(page)
            scroll.addView(column,FrameLayout.LayoutParams(-1,-2))
            scroll.visibility=View.GONE
            host.addView(scroll,-1,-1)
            if(page==Page.LOG || page==Page.BATTERY || page==Page.LAB || page==Page.WAVE)continue
            val tab=LinearLayout(a).apply{
                orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER
                setPadding(0,a.dp(5),0,a.dp(5));minimumHeight=a.dp(66)
                contentDescription=a.word(page.title);isFocusable=true
                setOnClickListener{select(page)}
            }
            val symbol=TabIcon(a,page)
            icons[page]=symbol
            tab.addView(symbol,a.dp(50),a.dp(30))
            val caption=TextView(a).apply{
                text=a.word(page.title);textSize=12f;gravity=Gravity.CENTER
                importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            captions[page]=caption
            tab.addView(caption,-1,-2)
            tabs.addView(tab,LinearLayout.LayoutParams(0,-2,1f))
        }
        tabs.setBackgroundColor(a.surface)
        tabs.elevation=a.dp(5).toFloat()
        layout.addView(tabs,-1,-2)
    }
    fun attach(saved:Bundle?,initial:Page){
        a.setContentView(layout)
        val restored=saved?.getString("screen")?.let{key->Page.values().find{it.name==key}}
        select(restored?:initial)
        layout.post{
            layout.requestApplyInsets()
            layout.windowInsetsController?.setSystemBarsAppearance(if(a.dark)0 else 24,24)
        }
        for((page,view) in scrolls){
            val y=saved?.getInt("scroll."+page.name)?:0
            if(y>0)view.addOnLayoutChangeListener(object:View.OnLayoutChangeListener{
                override fun onLayoutChange(v:View,l:Int,t:Int,r:Int,b:Int,ol:Int,ot:Int,or:Int,ob:Int){
                    if(v.height>0){v.removeOnLayoutChangeListener(this);v.scrollTo(0,y)}
                }
            })
        }
    }
    fun save(out:Bundle){
        out.putString("screen",current.name)
        scrolls.forEach{(page,v)->out.putInt("scroll."+page.name,v.scrollY)}
    }
    fun select(page:Page){
        if(current==page)scrolls.getValue(page).scrollTo(0,0)
        if(current==Page.HOME && page!=Page.HOME)LinkService.instance?.cancelLight()
        if(current==Page.LAB && page!=Page.LAB)a.leaveLab()
        if(current==Page.WAVE && page!=Page.WAVE)a.leaveWave()
        current=page
        if((page!=Page.HOME)!=registered){
            if(registered)a.onBackInvokedDispatcher.unregisterOnBackInvokedCallback(callback)
            else a.onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT,callback)
            registered=!registered
        }
        header.text=if(page==Page.HOME)a.getString(R.string.app_name) else a.word(page.title)
        val detail=page==Page.LOG || page==Page.BATTERY || page==Page.LAB || page==Page.WAVE
        back.contentDescription=if(page==Page.LOG || page==Page.LAB || page==Page.WAVE)"設定に戻る" else "ホームに戻る"
        header.setPadding(if(detail)a.dp(12) else 0,0,0,0)
        back.visibility=if(detail)View.VISIBLE else View.GONE
        for((key,v) in scrolls)v.visibility=if(key==page)View.VISIBLE else View.GONE
        for((key,icon) in icons){
            val selected=key==page || (key==Page.HOME && page==Page.BATTERY) || (key==Page.SETTINGS && (page==Page.LOG || page==Page.LAB || page==Page.WAVE))
            tabs.getChildAt(key.ordinal).isSelected=selected
            icon.isSelected=selected
            icon.background=if(selected)a.shape(a.pale,15) else null
            icon.invalidate()
            captions.getValue(key).apply{
                setTextColor(if(selected)a.blue else a.muted)
                setTypeface(null,if(selected)Typeface.BOLD else Typeface.NORMAL)
            }
        }
        a.render()
    }
    fun connection(ready:Boolean,active:Boolean){
        val value=a.word(when{ready->"●  接続済み";active->"●  接続待ち";else->"○  未接続"})
        if(indicator.text==value)return
        indicator.text=value
        indicator.setTextColor(if(ready)a.green else a.muted)
        indicator.background=a.shape(if(ready) (a.green and 0xffffff) or 0x19000000 else a.surface,18)
    }
}

private class TabIcon(private val a:MainActivity,private val page:Page):View(a){
    private val p=Paint(Paint.ANTI_ALIAS_FLAG).apply{
        style=Paint.Style.STROKE;strokeWidth=1.9f;strokeCap=Paint.Cap.ROUND;strokeJoin=Paint.Join.ROUND
    }
    private val path=Path()
    override fun onDraw(c:Canvas){
        val scale=height/32f
        c.translate(width/2f,height/2f);c.scale(scale,scale);c.translate(-12f,-12f)
        p.color=if(isSelected)a.blue else a.muted
        path.reset()
        with(path){
            when(page){
                Page.HOME->{moveTo(2f,10f);lineTo(12f,2f);lineTo(22f,10f);lineTo(22f,21f);lineTo(15f,21f);lineTo(15f,14f);lineTo(9f,14f);lineTo(9f,21f);lineTo(2f,21f);close()}
                Page.HEALTH->{moveTo(1f,12f);lineTo(6f,12f);lineTo(10f,3f);lineTo(14f,21f);lineTo(18f,12f);lineTo(23f,12f)}
                Page.ALARMS->{c.drawCircle(12f,13f,8.5f,p);moveTo(12f,8f);lineTo(12f,13f);lineTo(16f,15f);moveTo(2f,5f);lineTo(6f,2f);moveTo(18f,2f);lineTo(22f,5f)}
                Page.ALERTS->{moveTo(3f,17f);quadTo(5f,15f,5f,10f);cubicTo(5f,0f,19f,0f,19f,10f);quadTo(19f,15f,21f,17f);close();moveTo(9f,20f);quadTo(12f,24f,15f,20f)}
                Page.SETTINGS->for(i in 0..2){
                    val y=5f+7*i;val x=if(i==1)16f else 8f
                    c.drawLine(2f,y,x-2.6f,y,p);c.drawCircle(x,y,2.6f,p);c.drawLine(x+2.6f,y,22f,y,p)
                }
                else->Unit
            }
        }
        c.drawPath(path,p)
    }
}

class ChargeDial(a:MainActivity):View(a){
    private val pen=Paint(Paint.ANTI_ALIAS_FLAG).apply{strokeCap=Paint.Cap.ROUND;textAlign=Paint.Align.CENTER}
    private var level:Int?=null
    init{contentDescription="電池残量は未取得です"}
    fun update(value:Int?){
        if(level==value)return
        level=value
        contentDescription=value?.let{"リングの電池残量 $it パーセント"}?:"電池残量は未取得です"
        invalidate()
    }
    override fun onDraw(c:Canvas){
        val u=minOf(width,height)/112f
        c.translate(width/2f,height/2f);c.scale(u,u)
        pen.style=Paint.Style.STROKE;pen.strokeWidth=8f;pen.color=0x35ffffff
        c.drawCircle(0f,0f,49f,pen)
        val n=level
        pen.color=if(n!=null && n<=20)0xffffbd80.toInt() else 0xff75ead1.toInt()
        if(n!=null && n>0)c.drawArc(-49f,-49f,49f,49f,-90f,n*3.6f,false,pen)
        pen.style=Paint.Style.FILL;pen.color=Color.WHITE;pen.textSize=26f;pen.typeface=Typeface.DEFAULT_BOLD
        c.drawText(n?.let{"$it%"}?:"—",0f,3f,pen)
        pen.textSize=12f;pen.typeface=Typeface.DEFAULT
        c.drawText("電池残量",0f,22f,pen)
    }
}
