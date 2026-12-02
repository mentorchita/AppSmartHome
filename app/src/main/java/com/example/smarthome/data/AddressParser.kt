package com.example.smarthome.data

import com.example.smarthome.protocol.DeviceLimits

/** Розбір «хост» або «хост:порт». Повертає null для некоректного вводу. */
fun parseHostPort(input: String, defaultPort: Int = DeviceLimits.DEFAULT_TCP_PORT): Pair<String, Int>? {
    val text = input.trim()
    if (text.isEmpty() || text.any { it.isWhitespace() }) return null
    val parts = text.split(':')
    return when (parts.size) {
        1 -> text to defaultPort
        2 -> {
            val host = parts[0]
            val port = parts[1].toIntOrNull()
            if (host.isEmpty() || port == null || port !in 1..65535) null else host to port
        }
        else -> null
    }
}
