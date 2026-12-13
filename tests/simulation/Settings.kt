package android.provider

object Settings {
    object Global {
        const val BOOT_COUNT="boot_count"
        var boot=1
        fun getInt(resolver:Any,key:String,fallback:Int)=if(key==BOOT_COUNT)boot else fallback
    }
}
