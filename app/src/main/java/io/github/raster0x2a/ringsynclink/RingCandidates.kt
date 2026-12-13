package io.github.raster0x2a.ringsynclink

data class RingCandidate(val address:String,val name:String,val sources:Set<String>,val ringService:Boolean){
    val priority get()=when{
        name.contains("K100",ignoreCase=true)->0
        ringService->1
        name.contains("ring",ignoreCase=true)->2
        name.isNotBlank()->3
        else->4
    }
    fun title()=name.ifBlank{"名前なし"}+"  ·  "+sources.joinToString(" / ")+(if(ringService)" · F618" else "")+"\n"+address
}

class RingCandidates {
    private val entries=mutableMapOf<String,RingCandidate>()
    fun add(raw:String?,name:String?,source:String,service:Boolean=false):Boolean {
        val address=canonicalAddress(raw)?:return false
        val prev=entries[address]
        val label=name.orEmpty().replace(Regex("[\\p{Cc}\\p{Cf}]"),"").trim().take(60)
        val candidate=RingCandidate(address,label.ifEmpty{prev?.name.orEmpty()},
            prev?.sources.orEmpty()+source,service || prev?.ringService==true)
        val next=if(prev!=null && prev.priority<candidate.priority)candidate.copy(name=prev.name) else candidate
        entries[address]=next
        return prev!=next
    }
    fun sorted()=entries.values.sortedWith(compareBy<RingCandidate>{it.priority}.thenBy{it.name}.thenBy{it.address})
}
