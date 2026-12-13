package io.github.raster0x2a.ringsynclink

import java.util.Locale

private val macPattern = Regex("[0-9A-F]{2}(:[0-9A-F]{2}){5}")

fun canonicalAddress(raw: String?): String? {
    val mac = raw?.trim()?.uppercase(Locale.ROOT)?.replace('-', ':') ?: return null
    return mac.takeIf { macPattern.matches(it) }
}
