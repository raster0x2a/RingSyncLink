package io.github.raster0x2a.ringsynclink

class PulseComparison {
    private val totals=IntArray(4)
    private val history=ArrayDeque<String>()
    var firstBrief=false; private set
    var running=false; private set
    var ready=false; private set
    var cutMs=0L
    var writes=0
    private var interrupted=0

    fun begin(first:Boolean=kotlin.random.Random.nextBoolean()){
        check(!running)
        firstBrief=first
        running=true
        ready=false
        cutMs=0
        writes=0
    }
    fun complete(){
        if(!running)return
        if(writes!=3 || cutMs !in 100L..200L)cancel() else ready=true
    }
    fun cancel(){
        if(running)interrupted++
        running=false
        ready=false
    }
    fun answer(index:Int){
        if(!ready || index !in 0..3)return
        val brief=if(firstBrief)0 else 1
        val category=when(index){brief->0;0,1->1;else->index}
        totals[category]++
        history.addFirst("#${totals.sum()}  停止候補 ${brief+1}回目（$cutMs ms） · "+options[index])
        if(history.size>20)history.removeLast()
        running=false
        ready=false
    }
    fun summary()="比較 ${totals.sum()}組  ·  中断 ${interrupted}組\n"+
        "短く感じた方   150 ms設定 ${totals[0]}  /  通常 ${totals[1]}\n同じ ${totals[2]}  /  判定不能 ${totals[3]}"
    fun report()=summary()+"\n"+history.joinToString("\n")
    companion object {
        val options=arrayOf("1回目が短い","2回目が短い","同じに感じる","判定不能・回数が違う")
    }
}
