package io.github.raster0x2a.ringsynclink

const val LOG_CAPACITY=400
const val LOG_PREVIEW=10
const val LOG_PAGE=20

// The expanded view is anchored so that live events cannot shift the next page.
class LogWindow {
    private var head=-1L
    val rows=mutableListOf<String>()
    val expanded get()=rows.size>LOG_PREVIEW
    fun newCount(latest:Long)=(latest-head).coerceAtLeast(0)
    fun available(latest:Long):Int {
        val oldest=(latest-LOG_CAPACITY).coerceAtLeast(0)
        return (head-rows.size-oldest).coerceIn(0,LOG_CAPACITY.toLong()).toInt()
    }
    fun refresh(latest:Long,reset:Boolean,read:(Long)->String){
        if(!reset && (expanded || latest==head))return
        head=latest
        rows.clear()
        append(latest,LOG_PREVIEW,read)
    }
    fun append(latest:Long,count:Int,read:(Long)->String){
        repeat(minOf(available(latest),count)){
            rows.add(read(head-rows.size-1))
        }
    }
}
