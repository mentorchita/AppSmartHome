package com.example.smarthome.protocol

/** Орієнтовні значення з офіційних прикладів KS5009 — потребують калібрування. */
object DeviceLimits {
    const val WINDOW_MAX_ANGLE = 130
    const val DOOR_MAX_ANGLE = 165
    const val PWM_MAX = 255
    const val WATER_RAIN_THRESHOLD = 800
    const val WATER_MAX = 1023
    const val DEFAULT_TCP_PORT = 8080
    const val AP_ADDRESS = "192.168.4.1"
    const val MORSE_PASSWORD = ".--.-."
}

private fun hex6(rgb: Int): String =
    (rgb and 0xFFFFFF).toString(16).padStart(6, '0').uppercase()

/** Команди застосунок → пристрій. Значення обмежуються межами прошивки. */
sealed class Command {
    abstract fun encode(): String

    data object LedOn : Command() { override fun encode() = "a" }
    data object LedOff : Command() { override fun encode() = "b" }
    data class LedBrightness(val value: Int) : Command() {
        override fun encode() = "v${value.coerceIn(0, DeviceLimits.PWM_MAX)}#"
    }

    data object RgbWhite : Command() { override fun encode() = "c" }
    data object RgbOff : Command() { override fun encode() = "d" }
    data class RgbColor(val rgb: Int) : Command() {
        override fun encode() = "r${hex6(rgb)}#"
    }

    data object Arm : Command() { override fun encode() = "m" }
    data object Disarm : Command() { override fun encode() = "n" }

    data object QueryGas : Command() { override fun encode() = "i" }
    data object QueryWater : Command() { override fun encode() = "k" }
    data object QueryClimate : Command() { override fun encode() = "o" }

    data object Melody1 : Command() { override fun encode() = "e" }
    data object Melody2 : Command() { override fun encode() = "f" }
    data object MelodyStop : Command() { override fun encode() = "g" }

    data object FanStop : Command() { override fun encode() = "s" }
    data class FanSpeed(val value: Int) : Command() {
        override fun encode() = "w${value.coerceIn(0, DeviceLimits.PWM_MAX)}#"
    }

    data class Window(val angle: Int) : Command() {
        override fun encode() = "t${angle.coerceIn(0, DeviceLimits.WINDOW_MAX_ANGLE)}#"
    }

    data class Door(val angle: Int) : Command() {
        override fun encode() = "u${angle.coerceIn(0, DeviceLimits.DOOR_MAX_ANGLE)}#"
    }

    data object Snapshot : Command() { override fun encode() = "x" }

    data class Auth(val token: String) : Command() {
        override fun encode() = "p$token#"
    }
}
