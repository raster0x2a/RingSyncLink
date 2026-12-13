package io.github.raster0x2a.ringsynclink

import kotlin.math.abs
import java.util.Locale

// Detect sustained changes in processed motion, without assuming a direction or unit.
class ShakeDetector {
    private var last: IntArray? = null
    private var lastMs = -1L
    private var baseline = 0L
    private var samples = 0
    private var window = -1L
    private var total = 0L
    private var n = 0
    private var active = 0
    private var quiet = 0
    private var latched = false
    private val hits = IntArray(5)
    private val valid = IntArray(5)
    val count get() = hits.sum()
    private val threshold get() = maxOf(6.0, 3.0 * baseline / samples.coerceAtLeast(1))

    fun add(ms:Long, p:ByteArray) {
        if(ms !in 700L until 20000L || p.size != 6 || ms < lastMs) return
        val values = IntArray(3){i -> (p[2*i].toInt() and 255) or (p[2*i+1].toInt() shl 8)}
        val prev = last
        val gap = ms - lastMs
        last = values
        lastMs = ms
        if(prev == null || gap > 200){
            active = 0
            quiet = 0
            window = -1
            n = 0
            total = 0
            return
        }
        val delta = values.indices.sumOf { abs(values[it] - prev[it]) }
        if(ms < 3500){
            baseline += delta
            samples++
            return
        }
        if(ms < 4000 || samples < 25) return
        val index = ms / 250
        if(index != window){
            if(window >= 0) evaluate()
            window = index
            total = 0
            n = 0
        }
        total += delta
        n++
    }

    fun finish(){
        if(window >= 0) evaluate()
        window = -1
    }

    private fun evaluate(){
        if(n < 4){
            active = 0
            quiet = 0
            return
        }
        val phase = (window / 16).toInt()
        valid[phase]++
        val mean = total.toDouble() / n
        active = if(mean >= threshold) active+1 else 0
        quiet = if(mean < threshold * 0.7) quiet+1 else 0
        if(quiet >= 2) latched = false
        if(active >= 2 && !latched){
            hits[phase]++
            latched = true
        }
    }

    fun summary():String {
        if(samples < 25) return "静止データ不足（$samples / 25）"
        val phases = (1..4).joinToString(" / "){if(valid[it] < 2)"—" else hits[it].toString()}
        return "動きの検出 $count 回  ·  しきい値 %.1f".format(Locale.US,threshold) +
            "\n振る / 静止 / 振る / 静止\n$phases\n有効区間（各16） "+valid.drop(1).joinToString(" / ")
    }
}
