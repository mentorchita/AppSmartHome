package com.example.smarthome.transport.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.os.Build
import com.example.smarthome.transport.ConnectTarget
import com.example.smarthome.transport.ConnectionState
import com.example.smarthome.transport.ErrorReason
import com.example.smarthome.transport.Reconnect
import com.example.smarthome.transport.Transport
import com.example.smarthome.transport.runReconnect
import com.example.smarthome.util.AppLog
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * BLE-транспорт, сумісний з HM-10 (FFE0/FFE1).
 * Підключення вважається готовим лише після onDescriptorWrite для CCCD.
 * Запис іде через чергу: одна команда за раз, з очікуванням onCharacteristicWrite.
 */
@SuppressLint("MissingPermission")
class BleTransport(
    context: Context,
    private val scope: CoroutineScope,
) : Transport {

    private val appContext = context.applicationContext
    private val _state = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    private val _incoming = MutableSharedFlow<String>(extraBufferCapacity = 128)
    private val foreground = MutableStateFlow(true)

    override val state: StateFlow<ConnectionState> = _state.asStateFlow()
    override val incoming: Flow<String> = _incoming.asSharedFlow()

    @Volatile private var gatt: BluetoothGatt? = null
    @Volatile private var characteristic: BluetoothGattCharacteristic? = null
    @Volatile private var ready: CompletableDeferred<Boolean>? = null
    @Volatile private var writeAck: CompletableDeferred<Boolean>? = null
    @Volatile private var mtu = DEFAULT_MTU
    @Volatile private var userDisconnect = false
    @Volatile private var failReason = ErrorReason.GENERIC

    private var target: ConnectTarget.Ble? = null
    private var writeQueue: Channel<ByteArray>? = null
    private var writeJob: Job? = null
    private var reconnectJob: Job? = null

    override fun setForeground(foreground: Boolean) {
        this.foreground.value = foreground
    }

    override suspend fun connect(target: ConnectTarget) {
        require(target is ConnectTarget.Ble) { "BleTransport приймає лише ConnectTarget.Ble" }
        teardown()
        userDisconnect = false
        this.target = target
        _state.value = ConnectionState.Connecting
        val ok = openGatt(target.address)
        if (!ok && !userDisconnect) {
            closeGatt()
            _state.value = ConnectionState.Error(failReason)
        }
    }

    override suspend fun send(text: String) {
        if (_state.value !is ConnectionState.Connected) return
        writeQueue?.trySend(text.toByteArray(Charsets.UTF_8))
    }

    override fun disconnect() {
        userDisconnect = true
        reconnectJob?.cancel()
        ready?.complete(false)
        closeGatt()
        _state.value = ConnectionState.Disconnected
    }

    // ── Підключення ─────────────────────────────────────────────

    private suspend fun openGatt(address: String): Boolean {
        val adapter = (appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
        if (adapter == null || !adapter.isEnabled) {
            failReason = ErrorReason.BLUETOOTH_OFF
            return false
        }
        val device: BluetoothDevice = try {
            adapter.getRemoteDevice(address)
        } catch (e: IllegalArgumentException) {
            AppLog.e(TAG, "Некоректна MAC-адреса: $address", e)
            failReason = ErrorReason.GENERIC
            return false
        }
        closeGatt()
        failReason = ErrorReason.GENERIC
        val deferred = CompletableDeferred<Boolean>()
        ready = deferred
        mtu = DEFAULT_MTU
        gatt = safe(null) {
            device.connectGatt(appContext, false, callback, BluetoothDevice.TRANSPORT_LE)
        }
        if (gatt == null) return false
        val result = withTimeoutOrNull(CONNECT_TIMEOUT_MS) { deferred.await() }
        if (result == null) failReason = ErrorReason.TIMEOUT
        return result == true
    }

    private fun startReconnect() {
        val t = target ?: return
        stopWriter()
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            val ok = runReconnect(
                foreground = foreground,
                onAttempt = { _state.value = ConnectionState.Reconnecting(it, Reconnect.MAX_ATTEMPTS) },
                attempt = { openGatt(t.address) },
            )
            if (!ok && !userDisconnect) {
                closeGatt()
                _state.value = ConnectionState.Error(failReason)
            }
        }
    }

    private fun teardown() {
        reconnectJob?.cancel()
        ready?.complete(false)
        closeGatt()
    }

    private fun closeGatt() {
        stopWriter()
        val g = gatt
        gatt = null
        characteristic = null
        if (g != null) {
            safe(Unit) { g.disconnect() }
            safe(Unit) { g.close() }
        }
    }

    // ── Черга запису ────────────────────────────────────────────

    private fun startWriter(g: BluetoothGatt, ch: BluetoothGattCharacteristic) {
        stopWriter()
        val queue = Channel<ByteArray>(Channel.UNLIMITED)
        writeQueue = queue
        writeJob = scope.launch(Dispatchers.IO) {
            for (data in queue) {
                val chunk = (mtu - 3).coerceAtLeast(MIN_CHUNK)
                var offset = 0
                while (offset < data.size) {
                    val end = minOf(offset + chunk, data.size)
                    if (!writeChunk(g, ch, data.copyOfRange(offset, end))) {
                        AppLog.w(TAG, "Запис не вдався, пакет пропущено")
                        break
                    }
                    offset = end
                }
            }
        }
    }

    private fun stopWriter() {
        writeJob?.cancel()
        writeJob = null
        writeQueue?.close()
        writeQueue = null
        writeAck?.complete(false)
    }

    private suspend fun writeChunk(g: BluetoothGatt, ch: BluetoothGattCharacteristic, bytes: ByteArray): Boolean {
        repeat(WRITE_RETRIES) {
            val ack = CompletableDeferred<Boolean>()
            writeAck = ack
            val started = safe(false) { writeCompat(g, ch, bytes) }
            if (started) return withTimeoutOrNull(WRITE_TIMEOUT_MS) { ack.await() } == true
            delay(WRITE_RETRY_DELAY_MS) // стек зайнятий (наприклад, іде requestMtu)
        }
        return false
    }

    @Suppress("DEPRECATION")
    private fun writeCompat(g: BluetoothGatt, ch: BluetoothGattCharacteristic, bytes: ByteArray): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeCharacteristic(ch, bytes, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) ==
                BluetoothStatusCodes.SUCCESS
        } else {
            ch.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            ch.value = bytes
            g.writeCharacteristic(ch)
        }

    @Suppress("DEPRECATION")
    private fun writeCccd(g: BluetoothGatt, ch: BluetoothGattCharacteristic): Boolean {
        val descriptor = ch.getDescriptor(BleUuids.CCCD) ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeDescriptor(descriptor, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) ==
                BluetoothStatusCodes.SUCCESS
        } else {
            descriptor.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            g.writeDescriptor(descriptor)
        }
    }

    // ── Колбеки GATT ────────────────────────────────────────────

    private val callback = object : BluetoothGattCallback() {

        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            val current = gatt
            if (current != null && g !== current) {
                if (newState == BluetoothProfile.STATE_DISCONNECTED) safe(Unit) { g.close() }
                return
            }
            when (newState) {
                BluetoothProfile.STATE_CONNECTED ->
                    if (status == BluetoothGatt.GATT_SUCCESS) {
                        val started = safe(false) { g.discoverServices() }
                        if (!started) ready?.complete(false)
                    } else {
                        ready?.complete(false)
                    }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    AppLog.d(TAG, "GATT відключено, status=$status")
                    ready?.complete(false)
                    if (!userDisconnect && _state.value is ConnectionState.Connected) startReconnect()
                }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                ready?.complete(false)
                return
            }
            val ch = g.getService(BleUuids.SERVICE)?.getCharacteristic(BleUuids.CHARACTERISTIC)
            if (ch == null) {
                failReason = ErrorReason.SERVICE_NOT_FOUND
                ready?.complete(false)
                return
            }
            characteristic = ch
            val ok = safe(false) { g.setCharacteristicNotification(ch, true) && writeCccd(g, ch) }
            if (!ok) ready?.complete(false)
        }

        override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            if (descriptor.uuid != BleUuids.CCCD) return
            val ch = characteristic
            if (status == BluetoothGatt.GATT_SUCCESS && ch != null) {
                startWriter(g, ch)
                _state.value = ConnectionState.Connected
                ready?.complete(true)
                safe(Unit) { g.requestMtu(REQUESTED_MTU) } // не критично, якщо не вийде
            } else {
                ready?.complete(false)
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, newMtu: Int, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) mtu = newMtu
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, ch: BluetoothGattCharacteristic, status: Int) {
            writeAck?.complete(status == BluetoothGatt.GATT_SUCCESS)
        }

        // API 33+
        override fun onCharacteristicChanged(g: BluetoothGatt, ch: BluetoothGattCharacteristic, value: ByteArray) {
            _incoming.tryEmit(String(value, Charsets.UTF_8))
        }

        // API ≤ 32
        @Deprecated("Deprecated in Java")
        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(g: BluetoothGatt, ch: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return
            val value = ch.value ?: return
            _incoming.tryEmit(String(value, Charsets.UTF_8))
        }
    }

    private inline fun <T> safe(default: T, block: () -> T): T = try {
        block()
    } catch (e: SecurityException) {
        AppLog.e(TAG, "Немає дозволу Bluetooth", e)
        failReason = ErrorReason.PERMISSION
        default
    } catch (e: IllegalStateException) {
        AppLog.e(TAG, "Bluetooth у неочікуваному стані", e)
        default
    }

    private companion object {
        const val TAG = "BleTransport"
        const val CONNECT_TIMEOUT_MS = 15_000L
        const val WRITE_TIMEOUT_MS = 3_000L
        const val WRITE_RETRIES = 6
        const val WRITE_RETRY_DELAY_MS = 60L
        const val DEFAULT_MTU = 23
        const val REQUESTED_MTU = 247
        const val MIN_CHUNK = 20
    }
}
