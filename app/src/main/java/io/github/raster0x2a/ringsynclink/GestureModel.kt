package io.github.raster0x2a.ringsynclink

import kotlin.math.*

data class GestureTemplate(val name:String,val action:Int,val source:Long,val features:List<DoubleArray>){
    init{
        require(name.isNotBlank() && name.length<=24 && name.none{it=='|' || it.isISOControl()})
        require(action in 0..4 && features.size in 2..3)
        require(features.all{row->row.size==24 && row.all{it.isFinite() && it in 0.0..1.00001}})
    }
    fun encode()=listOf(name,action,source,features.joinToString(";"){it.joinToString(",")}).joinToString("|")
    companion object{
        fun decode(text:String):GestureTemplate?=runCatching{
            val f=text.split('|')
            require(f.size==4)
            GestureTemplate(f[0],f[1].toInt(),f[2].toLong(),f[3].split(';').map{row->row.split(',').map{it.toDouble()}.toDoubleArray()})
        }.getOrNull()
    }
}

object GestureModel{
    fun features(t:MotionTrace,trial:Int):DoubleArray?{
        if(t.interrupted || trial !in 0..3)return null
        val start=if(trial==0)1000 else trial*3000
        val points=t.points.filter{it.ms in start until start+2000}
        if(points.size<16 || points.last().ms-points.first().ms<1500)return null
        val bins=DoubleArray(24)
        for(i in 1 until points.size){
            val p=points[i]
            val prev=points[i-1]
            if(p.ms-prev.ms>250)return null
            val j=(p.ms-start)/500*6
            for(axis in 0..2){
                val change=p.values[axis]-prev.values[axis]
                bins[j+axis*2+if(change<0)1 else 0]+=abs(change).toDouble()
            }
        }
        val norm=sqrt(bins.sumOf{it*it})
        if(norm<1.0)return null
        if(trial>0){
            val baseline=t.points.filter{it.ms in 1000 until 3000}
            if(baseline.size<16 || baseline.last().ms-baseline.first().ms<1500 || baseline.zipWithNext().any{(a,b)->b.ms-a.ms>250})return null
            val noise=baseline.zipWithNext().sumOf{(a,b)->(0..2).sumOf{abs(a.values[it]-b.values[it])}}.toDouble()/(baseline.size-1)
            if(bins.sum()/(points.size-1)<max(1.0,noise*1.6))return null
        }
        return DoubleArray(24){bins[it]/norm}
    }
    fun classify(t:MotionTrace,trial:Int,templates:List<GestureTemplate>,threshold:Int):GestureTemplate?{
        val f=features(t,trial)?:return null
        val scores=templates.filter{it.source!=t.created}.map{g->
            val score=g.features.map{example->f.indices.sumOf{f[it]*example[it]}}.sortedDescending().take(2).average()
            g to score
        }.sortedByDescending{it.second}
        val best=scores.firstOrNull()?:return null
        if(best.second<threshold/100.0 || best.second-(scores.getOrNull(1)?.second?:0.0)<0.05)return null
        return best.first
    }
    fun winner(votes:List<GestureTemplate?>):GestureTemplate?=
        votes.filterNotNull().groupBy{it.name}.values.firstOrNull{it.size>=2}?.first()
}
