package com.example.smarthome.ui

import androidx.annotation.StringRes
import com.example.smarthome.data.UserSettings
import com.example.smarthome.protocol.DeviceEvent
import com.example.smarthome.protocol.DeviceLimits
import com.example.smarthome.transport.ConnectionState
import com.example.smarthome.transport.TransportType
import com.example.smarthome.transport.ble.BleDevice
import com.example.smarthome.transport.ble.sortBleDevices
import com.example.smarthome.transport.wifi.WifiDevice

enum class Screen { CONNECTION, CONTROL }

sealed interface UiEffect {
    data class Message(@StringRes val resId: Int) : UiEffect
}

/** Стан пристрою — лише з підтверджень і повідомлень пристрою, не з локальних припущень. */
data class DeviceState(
    val ledOn: Boolean = false,
    val ledPwm: Int = 0,
    val rgb: Int? = null,
    val fan: Int = 0,
    val window: Int = 0,
    val door: Int = 0,
    val music: Int = 0,
    val armed: Boolean? = null,
    val gas: Boolean? = null,
    val water: Int? = null,
    val temperature: Int? = null,
    val humidity: Int? = null,
    val gasAlert: Boolean = false,
    val rainAlert: Boolean = false,
    val motionAlert: Boolean = false,
    val motionInfo: Boolean = false,
)

data class UiState(
    val screen: Screen = Screen.CONNECTION,
    val transport: TransportType = TransportType.BLE,
    val connection: ConnectionState = ConnectionState.Disconnected,
    val connectedLabel: String? = null,

    // Екран підключення
    val bleDevices: List<BleDevice> = emptyList(),
    val bleScanning: Boolean = false,
    val showAllBle: Boolean = false,
    val selectedBleAddress: String? = null,
    val wifiDevices: List<WifiDevice> = emptyList(),
    val wifiDiscovering: Boolean = false,
    val wifiAddress: String = "",
    val token: String = "",
    val saved: UserSettings = UserSettings(),
    val autoConnectPending: Boolean = false,

    // Керування
    val device: DeviceState = DeviceState(),
    val ledSlider: Int = 0,
    val windowSlider: Int = 0,
    val doorSlider: Int = 0,
    val fanSlider: Int = 0,
    val morse: String = "",
) {
    val visibleBleDevices: List<BleDevice> get() = sortBleDevices(bleDevices, showAllBle)

    /** Підпис останньої цілі для поточного транспорту; null, якщо її ще немає. */
    val lastTargetLabel: String?
        get() = when (transport) {
            TransportType.BLE -> saved.bleAddress?.let { saved.bleName ?: it }
            TransportType.WIFI -> saved.wifiHost?.let { "$it:${saved.wifiPort}" }
        }
}

/** Чиста функція: застосовує подію пристрою до стану. */
fun reduceDevice(s: DeviceState, e: DeviceEvent): DeviceState = when (e) {
    is DeviceEvent.LedState -> s.copy(ledOn = e.on)
    is DeviceEvent.Pwm -> s.copy(ledPwm = e.value)
    is DeviceEvent.Rgb -> s.copy(rgb = e.color)
    is DeviceEvent.Fan -> s.copy(fan = e.value)
    is DeviceEvent.Window -> s.copy(window = e.angle)
    is DeviceEvent.Door -> s.copy(door = e.angle)
    is DeviceEvent.Music -> s.copy(music = e.track)
    is DeviceEvent.AlarmState ->
        s.copy(armed = e.armed, motionAlert = false, motionInfo = false)
    is DeviceEvent.Gas -> s.copy(gas = e.detected, gasAlert = s.gasAlert && e.detected)
    is DeviceEvent.Water ->
        s.copy(water = e.value, rainAlert = s.rainAlert && e.value > DeviceLimits.WATER_RAIN_THRESHOLD)
    is DeviceEvent.Temperature -> s.copy(temperature = e.celsius)
    is DeviceEvent.Humidity -> s.copy(humidity = e.percent)
    DeviceEvent.Danger -> s.copy(gas = true, gasAlert = true)
    DeviceEvent.Rain -> s.copy(rainAlert = true)
    DeviceEvent.Motion -> s.copy(motionAlert = true)
    DeviceEvent.MotionOk -> s.copy(motionInfo = true)
    DeviceEvent.AuthOk, DeviceEvent.AuthFail, DeviceEvent.AuthRequired, is DeviceEvent.Unknown -> s
}
