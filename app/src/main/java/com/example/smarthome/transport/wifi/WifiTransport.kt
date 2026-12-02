package com.example.smarthome.transport.wifi

import com.example.smarthome.protocol.Command
import com.example.smarthome.protocol.DeviceEvent
import com.example.smarthome.protocol.IncomingParser
import com.example.smarthome.transport.ConnectTarget
import com.example.smarthome.transport.ConnectionState
import com.example.smarthome.transport.ErrorReason
import com.example.smarthome.transport.Reconnect
import com.example.smarthome.transport.Transport
import com.example.smarthome.transport.runReconnect
import com.example.smarthome.util.AppLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException

/**
 * TCP-транспорт. Читання й запис — у корутинах на Dispatchers.IO.
 *
 * Автентифікація: прошивка сама шле auth_required#, якщо токен увімкнено. Тому після підключення
 * коротко чекаємо на нього; якщо прийшов — надсилаємо p<токен># і чекаємо auth_ok#/auth_fail#.
 * Якщо нічого не прийшло — пристрій без автентифікації, підключення готове.
 */
class WifiTransport(private val scope: CoroutineScope) : Transport {

    private val _state = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    private val _incoming = MutableSharedFlow<String>(extraBufferCapacity = 128)
    private val foreground = MutableStateFlow(true)
    private val writeMutex = Mutex()

    override val state: StateFlow<ConnectionState> = _state.asStateFlow()
    override val incoming: Flow<String> = _incoming.asSharedFlow()

    @Volatile private var socket: Socket? = null
    @Volatile private var userDisconnect = false
    private var target: ConnectTarget.Wifi? = null
    private var readerJob: Job? = null
    private var reconnectJob: Job? = null

    override fun setForeground(foreground: Boolean) {
        this.foreground.value = foreground
    }

    override suspend fun connect(target: ConnectTarget) {
        require(target is ConnectTarget.Wifi) { "WifiTransport приймає лише ConnectTarget.Wifi" }
        reconnectJob?.cancel()
        closeSocket()
        userDisconnect = false
        this.target = target
        _state.value = ConnectionState.Connecting
        val error = attempt(target)
        if (error != null && !userDisconnect) {
            closeSocket()
            _state.value = ConnectionState.Error(error)
        }
    }

    override suspend fun send(text: String) {
        val s = socket ?: return
        if (_state.value !is ConnectionState.Connected) return
        writeRaw(s, text)
    }

    override fun disconnect() {
        userDisconnect = true
        reconnectJob?.cancel()
        closeSocket()
        _state.value = ConnectionState.Disconnected
    }

    /** Повертає null при успіху, інакше причину помилки. */
    private suspend fun attempt(t: ConnectTarget.Wifi): ErrorReason? {
        closeSocket()
        val s = Socket()
        val connectError: ErrorReason? = withContext(Dispatchers.IO) {
            try {
                s.keepAlive = true
                s.tcpNoDelay = true
                s.connect(InetSocketAddress(t.host, t.port), CONNECT_TIMEOUT_MS)
                null
            } catch (e: SocketTimeoutException) {
                AppLog.w(TAG, "Таймаут підключення до ${t.host}:${t.port}")
                ErrorReason.TIMEOUT
            } catch (e: IOException) {
                AppLog.w(TAG, "Не вдалося підключитися до ${t.host}:${t.port}", e)
                ErrorReason.GENERIC
            } catch (e: SecurityException) {
                AppLog.e(TAG, "Немає дозволу INTERNET", e)
                ErrorReason.GENERIC
            }
        }
        if (connectError != null) {
            closeQuietly(s)
            return connectError
        }
        socket = s
        val auth = Channel<DeviceEvent>(Channel.UNLIMITED)
        startReader(s, auth)
        return handshake(t, auth)
    }

    private suspend fun handshake(t: ConnectTarget.Wifi, auth: Channel<DeviceEvent>): ErrorReason? {
        val s = socket ?: return ErrorReason.GENERIC
        val probeMs = if (t.token.isBlank()) AUTH_PROBE_MS else AUTH_PROBE_WITH_TOKEN_MS
        val first = withTimeoutOrNull(probeMs) { auth.receiveCatching() }
            ?: return markConnected() // auth_required не прийшов — автентифікація не потрібна
        when (first.getOrNull()) {
            null -> return ErrorReason.GENERIC // сокет закрито
            DeviceEvent.AuthOk -> return markConnected()
            DeviceEvent.AuthFail -> return ErrorReason.AUTH_FAILED
            else -> Unit // AuthRequired
        }
        if (t.token.isBlank()) return ErrorReason.AUTH_REQUIRED
        writeRaw(s, Command.Auth(t.token).encode())
        val result = withTimeoutOrNull(AUTH_TIMEOUT_MS) { auth.receiveCatching() }?.getOrNull()
        return when (result) {
            DeviceEvent.AuthOk -> markConnected()
            DeviceEvent.AuthFail -> ErrorReason.AUTH_FAILED
            else -> ErrorReason.TIMEOUT
        }
    }

    private fun markConnected(): ErrorReason? {
        _state.value = ConnectionState.Connected
        return null
    }

    private fun startReader(s: Socket, auth: Channel<DeviceEvent>) {
        readerJob?.cancel()
        readerJob = scope.launch(Dispatchers.IO) {
            val parser = IncomingParser()
            val buffer = ByteArray(1024)
            try {
                val input = s.getInputStream()
                while (isActive) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    val text = String(buffer, 0, n, Charsets.UTF_8)
                    parser.feed(text).forEach { event ->
                        if (event is DeviceEvent.AuthOk || event is DeviceEvent.AuthFail ||
                            event is DeviceEvent.AuthRequired
                        ) {
                            auth.trySend(event)
                        }
                    }
                    _incoming.emit(text)
                }
            } catch (e: IOException) {
                if (!userDisconnect) AppLog.w(TAG, "Помилка читання з сокета", e)
            } finally {
                auth.close()
                onSocketClosed(s)
            }
        }
    }

    private fun onSocketClosed(s: Socket) {
        if (s !== socket) return
        closeQuietly(s)
        if (userDisconnect) return
        if (_state.value is ConnectionState.Connected) startReconnect()
    }

    private fun startReconnect() {
        val t = target ?: return
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            var lastError: ErrorReason? = ErrorReason.GENERIC
            val ok = runReconnect(
                foreground = foreground,
                onAttempt = { _state.value = ConnectionState.Reconnecting(it, Reconnect.MAX_ATTEMPTS) },
                attempt = {
                    lastError = attempt(t)
                    lastError == null
                },
            )
            if (!ok && !userDisconnect) {
                closeSocket()
                _state.value = ConnectionState.Error(lastError ?: ErrorReason.GENERIC)
            }
        }
    }

    private suspend fun writeRaw(s: Socket, text: String) {
        withContext(Dispatchers.IO) {
            writeMutex.withLock {
                try {
                    val out = s.getOutputStream()
                    out.write(text.toByteArray(Charsets.UTF_8))
                    out.flush()
                } catch (e: IOException) {
                    AppLog.w(TAG, "Помилка запису в сокет", e)
                    closeQuietly(s) // читач завершиться й запустить перепідключення
                }
            }
        }
    }

    private fun closeSocket() {
        val s = socket
        socket = null
        readerJob?.cancel()
        readerJob = null
        if (s != null) scope.launch(Dispatchers.IO) { closeQuietly(s) }
    }

    private fun closeQuietly(s: Socket) {
        try {
            s.close()
        } catch (e: IOException) {
            AppLog.d(TAG, "close(): ${e.message}")
        }
    }

    private companion object {
        const val TAG = "WifiTransport"
        const val CONNECT_TIMEOUT_MS = 5_000
        const val AUTH_PROBE_MS = 800L
        const val AUTH_PROBE_WITH_TOKEN_MS = 2_500L
        const val AUTH_TIMEOUT_MS = 3_000L
    }
}
