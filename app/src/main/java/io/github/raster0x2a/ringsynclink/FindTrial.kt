package io.github.raster0x2a.ringsynclink

class FindTrial {
    private val pending=mutableListOf<Int>()
    private val history=ArrayDeque<String>()
    var delay=-1; private set
    var writes=0
    var elapsed=-1L
    var completed=0; private set
    val running get()=delay>=0
    fun begin():Int {
        check(!running)
        if(pending.isEmpty())pending.addAll(listOf(0,150,800).shuffled())
        delay=pending.first()
        writes=0
        elapsed=-1
        return delay
    }
    fun cancel(){
        delay=-1
        pending.shuffle()
    }
    fun valid()=running && (if(delay==0)writes==1 else writes==2 && elapsed in (delay-50L)..(delay+50L))
    fun answer(count:Int,length:Int){
        if(!valid() || count !in 0..6 || (count>0 && length !in choices.indices))return
        val setting=if(delay==0)"停止なし" else "設定 $delay ms · 書込差 $elapsed ms"
        val number=if(count==6)"6回以上" else "${count}回"
        val first=if(count==0)"" else " · 初回 "+choices[length]
        completed++
        history.addFirst("探索 #$completed · $setting · $number$first")
        if(history.size>18)history.removeLast()
        pending.removeAt(0)
        delay=-1
    }
    fun report()=history.joinToString("\n")
    companion object {val choices=arrayOf("短い","同じ","長い","不明")}
}
