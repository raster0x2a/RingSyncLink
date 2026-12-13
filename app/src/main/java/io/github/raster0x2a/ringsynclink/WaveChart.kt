package io.github.raster0x2a.ringsynclink

import android.graphics.*
import android.view.View

class WaveChart(private val a:MainActivity):View(a){
    private val pen=Paint(Paint.ANTI_ALIAS_FLAG)
    private val line=Path()
    private val names=arrayOf("速度","X","Y")
    private val colors=intArrayOf(a.blue,a.green,Color.parseColor(if(a.dark)"#FFAE72" else "#B24F13"))
    private var trace:MotionTrace?=null
    private var cursor=-1
    var overlay=false
    fun show(t:MotionTrace?,ms:Int){
        trace=t;cursor=ms;invalidate()
    }
    override fun onDraw(c:Canvas){
        val data=trace?.points
        val u=resources.displayMetrics.density
        val w=width.toFloat()
        val h=height.toFloat()
        val row=(h-23*u)/3
        val span=if(overlay)2000 else 12000
        val left=3*u;val right=w-3*u
        fun x(ms:Int)=left+(right-left)*ms/span
        fun text(s:String,px:Float,py:Float,color:Int,align:Paint.Align){
            pen.color=color;pen.style=Paint.Style.FILL;pen.textSize=12*u;pen.textAlign=align
            c.drawText(s,px,py,pen)
        }
        for(k in 0..2){
            val y=k*row
            var low=Int.MAX_VALUE;var high=Int.MIN_VALUE
            if(data!=null)for(p in data){
                if(overlay && MotionTrace.trial(p.ms)<=0)continue
                low=minOf(low,p.values[k]);high=maxOf(high,p.values[k])
            }
            val has=low<=high
            val range=if(has)"$low 〜 $high" else "—"
            val top=y+22*u;val bottom=y+row-5*u
            text(names[k],left,y+15*u,colors[k],Paint.Align.LEFT)
            text(range,right,y+15*u,a.muted,Paint.Align.RIGHT)
            pen.style=Paint.Style.FILL
            pen.color=a.bg
            c.drawRoundRect(left,top,right,bottom,5*u,5*u,pen)
            if(!overlay){
                pen.color=(a.blue and 0xffffff) or 0x13000000
                for(i in 1..3)c.drawRect(x(i*3000),top,x(i*3000+2000),bottom,pen)
            }
            pen.strokeWidth=u
            pen.color=(a.muted and 0xffffff) or 0x33000000
            for(i in 1..3)c.drawLine(x(i*span/4),top,x(i*span/4),bottom,pen)
            if(has && data!=null){
                fun ordinate(v:Int)=if(low==high)(top+bottom)/2 else bottom-2*u-(bottom-top-4*u)*(v-low)/(high-low)
                if(low<0 && high>0)c.drawLine(left,ordinate(0),right,ordinate(0),pen)
                pen.style=Paint.Style.STROKE
                pen.strokeWidth=1.6f*u
                pen.strokeJoin=Paint.Join.ROUND
                for(j in 1..if(overlay)3 else 1){
                    line.reset()
                    var last=-1000
                    pen.color=if(overlay)colors[j-1] else colors[k]
                    for(p in data){
                        if(overlay && MotionTrace.trial(p.ms)!=j)continue
                        val xx=x(if(overlay)p.ms%3000 else p.ms)
                        val yy=ordinate(p.values[k])
                        if(p.ms-last>200){line.moveTo(xx,yy);c.drawPoint(xx,yy,pen)}
                        else line.lineTo(xx,yy)
                        last=p.ms
                    }
                    c.drawPath(line,pen)
                }
            }
            if(cursor>=0 && !overlay){
                pen.color=a.ink;pen.strokeWidth=u
                c.drawLine(x(cursor),top,x(cursor),bottom,pen)
            }
        }
        for(i in 0..4){
            val t=i*span/4
            val value=if(t%1000==0)(t/1000).toString() else (t/1000.0).toString()
            text(value+if(i==4)" 秒" else "",x(t),h-5*u,a.muted,when(i){0->Paint.Align.LEFT;4->Paint.Align.RIGHT;else->Paint.Align.CENTER})
        }
    }
}
