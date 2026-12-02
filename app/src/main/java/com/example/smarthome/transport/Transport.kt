package com.example.smarthome.transport

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first

enum class TransportType { BLE, WIFI }

enum class ErrorReason {
    GENERIC, BLUETOOTH_OFF, TIMEOUT, AUTH_FAILED, AUTH_REQUIRED, SERVICE_NOT_FOUND, PERMISSION
}

sealed class ConnectionState {
    data object Disconnected : ConnectionState()
    data object Connecting : ConnectionState()
    data class Reconnecting(val attempt: Int, val maxAttempts: Int) : ConnectionState()
    data object Connected : ConnectionState()
    data class Error(val reason: ErrorReason) : ConnectionState()
}

val ConnectionState.isConnected: Boolean get() = this is ConnectionState.Connected
val ConnectionState.isBusy: Boolean
    get() = this is ConnectionState.Connecting || this is ConnectionState.Reconnecting

sealed class ConnectTarget {
    data class Ble(val address: String, val name: String?) : ConnectTarget()
    data class Wifi(val host: String, val port: Int, val token: String) : ConnectTarget()
}

/** Спільний інтерфейс транспорту. Репозиторій не знає, який саме транспорт активний. */
interface Transport {
    val state: StateFlow<ConnectionState>

    /** Сирі байти, декодовані в рядки (шматки можуть бути неповними повідомленнями). */
    val incoming: Flow<String>

    /** Повертається, коли підключення готове або зазнало невдачі (тоді state = Error). */
    suspend fun connect(target: ConnectTarget)

    suspend fun send(text: String)
    fun disconnect()

    /** У фоні автоперепідключення призупиняється. */
    fun setForeground(foreground: Boolean)
}

internal object Reconnect {
    const val MAX_ATTEMPTS = 3
    fun delayMs(attempt: Int): Long = 1500L * attempt
}

/** До 3 спроб із наростаючою паузою; у фоні чекає повернення на передній план. */
internal suspend fun runReconnect(
    foreground: StateFlow<Boolean>,
    onAttempt: (Int) -> Unit,
    attempt: suspend () -> Boolean,
): Boolean {
    for (i in 1..Reconnect.MAX_ATTEMPTS) {
        onAttempt(i)
        delay(Reconnect.delayMs(i))
        foreground.first { it }
        if (attempt()) return true
    }
    return false
}
