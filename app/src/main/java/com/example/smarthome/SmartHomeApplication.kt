package com.example.smarthome

import android.app.Application
import com.example.smarthome.data.DataStoreSettingsStore
import com.example.smarthome.data.SettingsStore
import com.example.smarthome.data.SmartHomeRepository
import com.example.smarthome.transport.TransportType
import com.example.smarthome.transport.ble.BleScanner
import com.example.smarthome.transport.ble.BleTransport
import com.example.smarthome.transport.wifi.WifiDiscovery
import com.example.smarthome.transport.wifi.WifiTransport
import com.example.smarthome.util.AlertHandler
import com.example.smarthome.util.AndroidAlertHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Простий контейнер залежностей: з'єднання живе тут, а не в Activity. */
class SmartHomeApplication : Application() {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val settings: SettingsStore by lazy { DataStoreSettingsStore(this) }
    val repository: SmartHomeRepository by lazy {
        SmartHomeRepository(
            appScope,
            mapOf(
                TransportType.BLE to BleTransport(this, appScope),
                TransportType.WIFI to WifiTransport(appScope),
            ),
        )
    }
    val bleScanner: BleScanner by lazy { BleScanner(this) }
    val wifiDiscovery: WifiDiscovery by lazy { WifiDiscovery(this) }
    val alertHandler: AlertHandler by lazy { AndroidAlertHandler(this) }
}
