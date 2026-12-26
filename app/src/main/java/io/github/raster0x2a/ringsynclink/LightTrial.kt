package io.github.raster0x2a.ringsynclink

// A null duration skips that colour. Zero sends OFF on the ON callback.
data class LightPlan(val red:Int?,val green:Int?,val cycles:Int,val gap:Int){
    companion object {
        val times=listOf(0,25,50,100,200,400,1000,2500)
        val counts=listOf(1,2,3,5,10)
        val gaps=listOf(0,25,50,100,200,400,500,1000,1500)
    }
    init{
        require(red!=null || green!=null)
        require((red==null || red in times) && (green==null || green in times))
        require(cycles in counts && gap in gaps)
    }
    val colors=listOfNotNull(red?.let{Metric.OXYGEN},green?.let{Metric.HEART})
    val total=cycles*colors.size
    val requestedMs=((red?:0)+(green?:0))*cycles+gap*(total-1)
    fun describe()=listOfNotNull(red?.let{"赤 ${it}ms"},green?.let{"緑 ${it}ms"}).joinToString(" → ")+
        " × ${cycles}周"+if(total>1)" · 消灯 ${gap}ms" else ""
}

class LightTrial @JvmOverloads constructor(val recovery:Metric?=null,val plan:LightPlan?=null){
    enum class Step { BUZZ, ON, OFF, DONE }
    var step=when{recovery!=null->Step.OFF;plan!=null->Step.ON;else->Step.BUZZ};private set
    var sensor=recovery?:plan?.colors?.first()?:Metric.OXYGEN;private set
    var failed=false;private set
    var cancelled=false;private set
    var index=0;private set
    val total=if(recovery!=null)1 else plan?.total?:4
    val duration get()=if(plan==null)1000 else if(sensor==Metric.OXYGEN)plan.red!! else plan.green!!
    val color get()=if(sensor==Metric.OXYGEN)"赤" else "緑"
    private var retries=0
    fun frame(device:Byte,seq:Byte):ByteArray=when(step){
        Step.BUZZ->Wire.packet(device,false)
        Step.ON,Step.OFF->RingData.sensor(device,seq,sensor,step==Step.ON)
        Step.DONE->error("Trial ended")
    }
    fun cancel(inFlight:Boolean){
        cancelled=true
        if(!inFlight && step!=Step.OFF)step=Step.DONE
    }
    fun written(ok:Boolean,elapsed:Long):Long{
        if(!ok)failed=true
        when(step){
            Step.BUZZ->{
                step=if(ok && !cancelled && index==0)Step.ON else Step.DONE
                if(step==Step.ON)return 1000
            }
            Step.ON->{step=Step.OFF;return if(ok && !cancelled)duration.toLong() else 0}
            Step.OFF->{
                if(!ok && retries++<2)return 120
                step=Step.DONE
                if(failed || cancelled || recovery!=null)return 0
                index++
                if(plan!=null && index<plan.total){
                    sensor=plan.colors[index%plan.colors.size]
                    step=Step.ON
                    return plan.gap.toLong()
                }
                if(plan==null){
                    if(index<total){
                        sensor=if(index%2==0)Metric.OXYGEN else Metric.HEART
                        step=Step.ON
                        return 500
                    }
                    step=Step.BUZZ
                    return (1300L-elapsed).coerceAtLeast(500)
                }
            }
            Step.DONE->return 0
        }
        return 0
    }
}

// Android write completion and a matching F618 response can arrive in either order.
class OpticalReply {
    private var expected:ByteArray?=null
    private var ack:Int?=null
    private var waiting=false
    private var retried=false
    var unconfirmed=0;private set
    enum class Result { WAIT, RETRY, ACCEPT, REJECT, UNKNOWN }
    fun start(frame:ByteArray){
        expected=frame
        ack=null
        waiting=false
        if(frame[10].toInt()!=0)retried=false
    }
    fun receive(v:ByteArray):Int?{
        val e=expected?:return null
        if(ack!=null || v.size<11 || v[0].toInt()!=0 || v[2].toInt()!=0 ||
            v[3]!=e[3] || (v[4].toInt() and 15)!=4 || v[5]!=e[5] ||
            v[8].toInt()!=1 || v[9].toInt()!=0)return null
        ack=v[10].toInt() and 255
        return ack
    }
    fun awaiting()=waiting
    fun finish(expired:Boolean):Result{
        if(ack==null && !expired){waiting=true;return Result.WAIT}
        waiting=false
        expected=null
        if(ack==1)return Result.ACCEPT
        if(!retried){retried=true;return Result.RETRY}
        if(ack!=null)return Result.REJECT
        unconfirmed++
        return Result.UNKNOWN
    }
}
