package com.vega.assistant.core

import java.util.concurrent.ConcurrentHashMap

private val RX_CACHE = ConcurrentHashMap<String, Regex>()

/**
 * Same as `Regex(pattern, options)`, but each pattern is compiled only once. Compiling a regex costs far more than using it,
 * and the command parsers used to compile dozens of them on every spoken word ("next", "pause"...), which is lag.
 */
fun vegaRx(pattern: String, vararg options: RegexOption): Regex {
    val key = if (options.isEmpty()) pattern else pattern + '\u0000' + options.joinToString(",") { it.name }
    RX_CACHE[key]?.let { return it }
    val r = if (options.isEmpty()) Regex(pattern) else Regex(pattern, options.toSet())
    if (RX_CACHE.size < 2000) RX_CACHE[key] = r   // bounded, so a pattern built from user text can never grow it forever
    return r
}
