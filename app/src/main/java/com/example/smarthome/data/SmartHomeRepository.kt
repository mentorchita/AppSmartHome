package com.example.smarthome.data

import com.example.smarthome.protocol.Command
import com.example.smarthome.protocol.DeviceEvent
import com.example.smarthome.protocol.IncomingParser
import com.example.smarthome.transport.ConnectTarget
import com.example.smarthome.transport.ConnectionState
import com.example.smarthome.transport.Transport
import com.example.smarthome.transport.TransportType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.launch

/**
 * Зв'язок активного транспорту з ViewModel. Працює лише з інтерфейсом [Transport].
 * Живе в Application-скоупі, тому з'єднання переживає зміну конфігурації та перестворення Activity.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SmartHomeRepository(
    private val scope: CoroutineScope,
    private val transports: Map<TransportType, Transport>,
) {
    private val _active = MutableStateFlow(TransportType.BLE)
    private val outbox = Channel<String>(Channel.UNLIMITED)
    private val _events = MutableSharedFlow<DeviceEvent>(extraBufferCapacity = 256)
    private var connectJob: Job? = null

    val activeType: StateFlow<TransportType> = _active.asStateFlow()
    val events: SharedFlow<DeviceEvent> = _events.asSharedFlow()

    val connectionState: StateFlow<ConnectionState> = _active
        .flatMapLatest { transports.getValue(it).state }
        .stateIn(scope, SharingStarted.Eagerly, ConnectionState.Disconnected)

    private val active: Transport get() = transports.getValue(_active.value)

    init {
        // Окремий парсер на кожне (пере)підключення активного транспорту.
        scope.launch {
            _active.flatMapLatest { type ->
                val parser = IncomingParser()
                transports.getValue(type).incoming.transform { chunk ->
                    parser.feed(chunk).forEach { emit(it) }
                }
            }.collect { _events.emit(it) }
        }
        // Відправка строго по черзі.
        scope.launch {
            for (message in outbox) active.send(message)
        }
        // Після кожного успішного підключення — знімок стану й запити датчиків.
        scope.launch {
            var previous: ConnectionState = ConnectionState.Disconnected
            connectionState.collect { state ->
                if (state is ConnectionState.Connected && previous !is ConnectionState.Connected) {
                    launch { initialQueries() }
                }
                previous = state
            }
        }
    }

    /** Перемикання транспорту без перезапуску: попередній відключається. */
    fun selectTransport(type: TransportType) {
        val current = _active.value
        if (current == type) return
        connectJob?.cancel()
        transports.getValue(current).disconnect()
        _active.value = type
    }

    fun connect(target: ConnectTarget) {
        connectJob?.cancel()
        connectJob = scope.launch { active.connect(target) }
    }

    fun disconnect() {
        connectJob?.cancel()
        active.disconnect()
    }

    fun send(command: Command) {
        if (connectionState.value is ConnectionState.Connected) outbox.trySend(command.encode())
    }

    /** i, k, o з паузою ~100 мс між командами. */
    fun refreshSensors() {
        scope.launch { sensorQueries() }
    }

    fun setForeground(foreground: Boolean) {
        transports.values.forEach { it.setForeground(foreground) }
    }

    private suspend fun initialQueries() {
        send(Command.Snapshot)
        delay(COMMAND_GAP_MS)
        sensorQueries()
    }

    private suspend fun sensorQueries() {
        for (command in listOf(Command.QueryGas, Command.QueryWater, Command.QueryClimate)) {
            send(command)
            delay(COMMAND_GAP_MS)
        }
    }

    private companion object {
        const val COMMAND_GAP_MS = 100L
    }
}
