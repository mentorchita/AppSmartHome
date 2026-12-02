package com.example.smarthome.protocol

import com.example.smarthome.util.AppLog

/** Повідомлення пристрій → застосунок. */
sealed class DeviceEvent {
    data class LedState(val on: Boolean) : DeviceEvent()
    data class Pwm(val value: Int) : DeviceEvent()
    data class Rgb(val color: Int) : DeviceEvent()
    data class Fan(val value: Int) : DeviceEvent()
    data class Window(val angle: Int) : DeviceEvent()
    data class Door(val angle: Int) : DeviceEvent()

    /** track: 1, 2 або 0 (стоп). */
    data class Music(val track: Int) : DeviceEvent()
    data class AlarmState(val armed: Boolean) : DeviceEvent()

    data class Gas(val detected: Boolean) : DeviceEvent()
    data class Water(val value: Int) : DeviceEvent()
    data class Temperature(val celsius: Int) : DeviceEvent()
    data class Humidity(val percent: Int) : DeviceEvent()

    data object Danger : DeviceEvent()
    data object Rain : DeviceEvent()
    data object Motion : DeviceEvent()
    data object MotionOk : DeviceEvent()

    data object AuthOk : DeviceEvent()
    data object AuthFail : DeviceEvent()
    data object AuthRequired : DeviceEvent()

    data class Unknown(val raw: String) : DeviceEvent()
}

/**
 * Накопичувальний буфер: повідомлення можуть приходити частинами або кілька в одному пакеті.
 * Розбиття по '#', прибирання \r, \n і пробілів. Невідоме логується й повертається як [DeviceEvent.Unknown].
 */
class IncomingParser(private val maxBuffer: Int = 512) {
    private val buffer = StringBuilder()

    fun feed(chunk: String): List<DeviceEvent> {
        buffer.append(chunk)
        val out = mutableListOf<DeviceEvent>()
        while (true) {
            val idx = buffer.indexOf("#")
            if (idx < 0) break
            val raw = buffer.substring(0, idx)
            buffer.delete(0, idx + 1)
            val msg = raw.filterNot { it.isWhitespace() }
            if (msg.isEmpty()) continue
            out += parseMessage(msg)
        }
        if (buffer.length > maxBuffer) {
            AppLog.w(TAG, "Буфер без роздільника перевищив $maxBuffer символів — очищено")
            buffer.clear()
        }
        return out
    }

    fun reset() = buffer.clear()

    companion object {
        private const val TAG = "IncomingParser"

        /** Розбір одного повідомлення (без '#', без пробілів). */
        fun parseMessage(msg: String): DeviceEvent {
            val m = msg.lowercase()
            when (m) {
                "led_on" -> return DeviceEvent.LedState(true)
                "led_off" -> return DeviceEvent.LedState(false)
                "music_1" -> return DeviceEvent.Music(1)
                "music_2" -> return DeviceEvent.Music(2)
                "music_off" -> return DeviceEvent.Music(0)
                "armed" -> return DeviceEvent.AlarmState(true)
                "disarmed" -> return DeviceEvent.AlarmState(false)
                "danger" -> return DeviceEvent.Danger
                "rain" -> return DeviceEvent.Rain
                "motion" -> return DeviceEvent.Motion
                "motion_ok" -> return DeviceEvent.MotionOk
                "auth_ok" -> return DeviceEvent.AuthOk
                "auth_fail" -> return DeviceEvent.AuthFail
                "auth_required" -> return DeviceEvent.AuthRequired
                "i0" -> return DeviceEvent.Gas(false)
                "i1" -> return DeviceEvent.Gas(true)
            }
            // Префікси temp і hum — раніше за однобуквені.
            val parsed: DeviceEvent? = when {
                m.startsWith("temp") -> m.substring(4).toIntOrNull()?.let { DeviceEvent.Temperature(it) }
                m.startsWith("hum") -> m.substring(3).toIntOrNull()?.let { DeviceEvent.Humidity(it) }
                m.startsWith("pwm_") -> m.substring(4).toIntOrNull()?.let { DeviceEvent.Pwm(it) }
                m.startsWith("fan_") -> m.substring(4).toIntOrNull()?.let { DeviceEvent.Fan(it) }
                m.startsWith("window_") -> m.substring(7).toIntOrNull()?.let { DeviceEvent.Window(it) }
                m.startsWith("door_") -> m.substring(5).toIntOrNull()?.let { DeviceEvent.Door(it) }
                m.startsWith("rgb_") -> parseHex6(m.substring(4))?.let { DeviceEvent.Rgb(it) }
                m.length > 1 && m[0] == 'k' -> m.substring(1).toIntOrNull()?.let { DeviceEvent.Water(it) }
                else -> null
            }
            if (parsed != null) return parsed
            AppLog.w(TAG, "Невідоме повідомлення: $msg")
            return DeviceEvent.Unknown(msg)
        }

        private fun parseHex6(s: String): Int? =
            if (s.length == 6 && s.all { it in '0'..'9' || it in 'a'..'f' }) s.toInt(16) else null
    }
}
