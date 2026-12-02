package com.example.smarthome.transport.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import com.example.smarthome.util.AppLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class BleDevice(
    val address: String,
    val name: String?,
    val rssi: Int?,
    val bonded: Boolean,
    val smartHome: Boolean,
)

/** Показує пристрої SmartHome першими; без «показати всі» — лише їх. Порядок стабільний (без стрибків по RSSI). */
fun sortBleDevices(list: List<BleDevice>, showAll: Boolean): List<BleDevice> {
    val filtered = if (showAll) list else list.filter { it.smartHome }
    return filtered.sortedWith(
        compareByDescending<BleDevice> { it.smartHome }
            .thenByDescending { it.bonded }
            .thenBy { it.name ?: "\uFFFF" }
            .thenBy { it.address },
    )
}

interface BleScanning {
    val devices: StateFlow<List<BleDevice>>
    val scanning: StateFlow<Boolean>

    /** false — сканування неможливе (немає адаптера/сканера/дозволу). */
    fun start(scope: CoroutineScope): Boolean
    fun stop()
}

@SuppressLint("MissingPermission")
class BleScanner(context: Context) : BleScanning {
    private val appContext = context.applicationContext
    private val found = LinkedHashMap<String, BleDevice>()
    private val _devices = MutableStateFlow<List<BleDevice>>(emptyList())
    private val _scanning = MutableStateFlow(false)
    private var stopJob: Job? = null

    override val devices: StateFlow<List<BleDevice>> = _devices.asStateFlow()
    override val scanning: StateFlow<Boolean> = _scanning.asStateFlow()

    private val adapter: BluetoothAdapter?
        get() = (appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    private val callback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val device = result.device ?: return
            val record = result.scanRecord
            val name = record?.deviceName ?: safe(null) { device.name }
            val hasService = record?.serviceUuids?.any { it.uuid == BleUuids.SERVICE } == true
            val bonded = safe(false) { device.bondState == BluetoothDevice.BOND_BONDED }
            publish(
                BleDevice(
                    address = device.address,
                    name = name,
                    rssi = result.rssi,
                    bonded = bonded,
                    smartHome = hasService || name == BleUuids.DEVICE_NAME,
                ),
            )
        }

        override fun onScanFailed(errorCode: Int) {
            AppLog.e(TAG, "Сканування не вдалося, код $errorCode")
            _scanning.value = false
        }
    }

    override fun start(scope: CoroutineScope): Boolean {
        if (_scanning.value) return true
        val scanner = safe(null) { adapter?.bluetoothLeScanner } ?: return false
        synchronized(found) {
            found.clear()
            safe(emptySet<BluetoothDevice>()) { adapter?.bondedDevices ?: emptySet() }
                .filter { it.type == BluetoothDevice.DEVICE_TYPE_LE || it.type == BluetoothDevice.DEVICE_TYPE_DUAL }
                .forEach {
                    val n = safe(null) { it.name }
                    found[it.address] = BleDevice(
                        it.address, n, null, bonded = true,
                        smartHome = n == BleUuids.DEVICE_NAME,
                    )
                }
            _devices.value = found.values.toList()
        }
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        val started = safe(false) {
            scanner.startScan(null, settings, callback)
            true
        }
        if (!started) return false
        _scanning.value = true
        stopJob?.cancel()
        stopJob = scope.launch {
            delay(SCAN_TIMEOUT_MS)
            stop()
        }
        return true
    }

    override fun stop() {
        stopJob?.cancel()
        stopJob = null
        if (_scanning.value) {
            safe(Unit) { adapter?.bluetoothLeScanner?.stopScan(callback) }
            _scanning.value = false
        }
    }

    private fun publish(device: BleDevice) {
        synchronized(found) {
            val old = found[device.address]
            found[device.address] = device.copy(
                name = device.name ?: old?.name,
                smartHome = device.smartHome || old?.smartHome == true,
            )
            _devices.value = found.values.toList()
        }
    }

    private inline fun <T> safe(default: T, block: () -> T): T = try {
        block()
    } catch (e: SecurityException) {
        AppLog.e(TAG, "Немає дозволу Bluetooth", e)
        default
    } catch (e: IllegalStateException) {
        AppLog.e(TAG, "Bluetooth у неочікуваному стані", e)
        default
    }

    private companion object {
        const val TAG = "BleScanner"
        const val SCAN_TIMEOUT_MS = 15_000L
    }
}
