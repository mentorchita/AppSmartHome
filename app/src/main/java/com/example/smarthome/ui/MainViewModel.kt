package com.example.smarthome.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.smarthome.R
import com.example.smarthome.SmartHomeApplication
import com.example.smarthome.data.SettingsStore
import com.example.smarthome.data.SmartHomeRepository
import com.example.smarthome.data.UserSettings
import com.example.smarthome.data.parseHostPort
import com.example.smarthome.domain.MorsePassword
import com.example.smarthome.protocol.Command
import com.example.smarthome.protocol.DeviceEvent
import com.example.smarthome.transport.ConnectTarget
import com.example.smarthome.transport.ConnectionState
import com.example.smarthome.transport.TransportType
import com.example.smarthome.transport.ble.BleDevice
import com.example.smarthome.transport.ble.BleScanning
import com.example.smarthome.transport.wifi.WifiDevice
import com.example.smarthome.transport.wifi.WifiDiscovering
import com.example.smarthome.util.AlertHandler
import com.example.smarthome.util.AlertKind
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class MainViewModel(
    private val repo: SmartHomeRepository,
    private val settings: SettingsStore,
    private val scanner: BleScanning,
    private val discovery: WifiDiscovering,
    private val alerts: AlertHandler,
    private val clock: () -> Long = System::currentTimeMillis,
) : ViewModel() {

    private val _ui = MutableStateFlow(UiState(transport = repo.activeType.value))
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    private val _effects = Channel<UiEffect>(Channel.BUFFERED)
    val effects: Flow<UiEffect> = _effects.receiveAsFlow()

    private val lastNotified = mutableMapOf<AlertKind, Long>()

    init {
        viewModelScope.launch { loadSettings() }
        viewModelScope.launch { repo.connectionState.collect(::onConnectionState) }
        viewModelScope.launch { repo.events.collect(::onEvent) }
        viewModelScope.launch { scanner.devices.collect { l -> _ui.update { it.copy(bleDevices = l) } } }
        viewModelScope.launch { scanner.scanning.collect { b -> _ui.update { it.copy(bleScanning = b) } } }
        viewModelScope.launch { discovery.devices.collect { l -> _ui.update { it.copy(wifiDevices = l) } } }
        viewModelScope.launch { discovery.discovering.collect { b -> _ui.update { it.copy(wifiDiscovering = b) } } }
    }

    private suspend fun loadSettings() {
        val s = settings.settings.first()
        val token = settings.getToken()
        repo.selectTransport(s.transport)
        _ui.update {
            it.copy(
                saved = s,
                transport = s.transport,
                token = token,
                wifiAddress = s.wifiHost?.let { h -> "$h:${s.wifiPort}" } ?: it.wifiAddress,
                autoConnectPending = s.autoConnect && hasTarget(s.transport, s),
            )
        }
        if (s.transport == TransportType.WIFI) discovery.start(viewModelScope)
    }

    private fun hasTarget(t: TransportType, s: UserSettings) = when (t) {
        TransportType.BLE -> s.bleAddress != null
        TransportType.WIFI -> s.wifiHost != null
    }

    // ── Стан з'єднання та події ─────────────────────────────────

    private fun onConnectionState(state: ConnectionState) {
        _ui.update { cur ->
            val justConnected = state is ConnectionState.Connected && cur.connection !is ConnectionState.Connected
            cur.copy(connection = state, screen = if (justConnected) Screen.CONTROL else cur.screen)
        }
    }

    private fun onEvent(event: DeviceEvent) {
        _ui.update { cur ->
            val device = reduceDevice(cur.device, event)
            cur.copy(
                device = device,
                ledSlider = if (event is DeviceEvent.Pwm) event.value else cur.ledSlider,
                windowSlider = if (event is DeviceEvent.Window) event.angle else cur.windowSlider,
                doorSlider = if (event is DeviceEvent.Door) event.angle else cur.doorSlider,
                fanSlider = if (event is DeviceEvent.Fan) event.value else cur.fanSlider,
            )
        }
        when (event) {
            DeviceEvent.Motion -> {
                alerts.vibrateMotion()
                alerts.notify(AlertKind.MOTION)
            }
            DeviceEvent.Danger -> notifyThrottled(AlertKind.GAS)
            DeviceEvent.Rain -> notifyThrottled(AlertKind.RAIN)
            else -> Unit
        }
    }

    /** Пристрій повторює danger#/rain# при кожному запиті — сповіщаємо не частіше ніж раз на 30 с, без вібрації. */
    private fun notifyThrottled(kind: AlertKind) {
        val now = clock()
        val last = lastNotified[kind]
        if (last == null || now - last >= NOTIFY_INTERVAL_MS) {
            lastNotified[kind] = now
            alerts.notify(kind)
        }
    }

    // ── Підключення ─────────────────────────────────────────────

    fun selectTransport(type: TransportType) {
        if (type == _ui.value.transport) return
        stopBleScan()
        discovery.stop()
        repo.disconnect()
        repo.selectTransport(type)
        _ui.update { it.copy(transport = type, screen = Screen.CONNECTION, device = DeviceState()) }
        viewModelScope.launch { settings.setTransport(type) }
        if (type == TransportType.WIFI) discovery.start(viewModelScope)
    }

    fun startBleScan() {
        if (!scanner.start(viewModelScope)) _effects.trySend(UiEffect.Message(R.string.scan_failed))
    }

    fun stopBleScan() = scanner.stop()

    fun setShowAllBle(show: Boolean) = _ui.update { it.copy(showAllBle = show) }

    fun selectBleDevice(device: BleDevice) = _ui.update { it.copy(selectedBleAddress = device.address) }

    fun connectSelectedBle() {
        val s = _ui.value
        val device = s.bleDevices.firstOrNull { it.address == s.selectedBleAddress } ?: return
        connectBle(device.address, device.name)
    }

    private fun connectBle(address: String, name: String?) {
        scanner.stop()
        _ui.update {
            it.copy(
                connectedLabel = name ?: address,
                saved = it.saved.copy(bleAddress = address, bleName = name),
            )
        }
        viewModelScope.launch { settings.setLastBle(address, name) }
        repo.connect(ConnectTarget.Ble(address, name))
    }

    fun startWifiDiscovery() = discovery.start(viewModelScope)

    fun onWifiAddressChange(text: String) = _ui.update { it.copy(wifiAddress = text) }

    fun onTokenChange(text: String) {
        _ui.update { it.copy(token = text) }
        viewModelScope.launch { settings.setToken(text) }
    }

    fun pickWifiDevice(device: WifiDevice) =
        _ui.update { it.copy(wifiAddress = "${device.host}:${device.port}") }

    fun connectWifi() {
        val parsed = parseHostPort(_ui.value.wifiAddress)
        if (parsed == null) {
            _effects.trySend(UiEffect.Message(R.string.wifi_invalid_address))
            return
        }
        connectWifi(parsed.first, parsed.second)
    }

    private fun connectWifi(host: String, port: Int) {
        discovery.stop()
        val token = _ui.value.token
        _ui.update {
            it.copy(
                connectedLabel = "$host:$port",
                saved = it.saved.copy(wifiHost = host, wifiPort = port),
            )
        }
        viewModelScope.launch { settings.setLastWifi(host, port) }
        repo.connect(ConnectTarget.Wifi(host, port, token))
    }

    /** «Підключитися знову» та автопідключення. Для BLE виклик має пройти через BleGate. */
    fun connectLast() {
        val s = _ui.value.saved
        when (_ui.value.transport) {
            TransportType.BLE -> s.bleAddress?.let { connectBle(it, s.bleName) }
            TransportType.WIFI -> s.wifiHost?.let { connectWifi(it, s.wifiPort) }
        }
    }

    fun consumeAutoConnect() = _ui.update { it.copy(autoConnectPending = false) }

    fun setAutoConnect(enabled: Boolean) {
        _ui.update { it.copy(saved = it.saved.copy(autoConnect = enabled)) }
        viewModelScope.launch { settings.setAutoConnect(enabled) }
    }

    fun disconnect() {
        repo.disconnect()
        _ui.update { it.copy(screen = Screen.CONNECTION, device = DeviceState(), morse = "") }
    }

    fun showConnectionScreen() = _ui.update { it.copy(screen = Screen.CONNECTION) }
    fun showControlScreen() = _ui.update { it.copy(screen = Screen.CONTROL) }

    /** У фоні автоперепідключення призупиняється, сканування/пошук зупиняються. */
    fun onForeground(foreground: Boolean) {
        repo.setForeground(foreground)
        if (!foreground) {
            scanner.stop()
            discovery.stop()
        }
    }

    // ── Керування ───────────────────────────────────────────────

    private fun send(command: Command) = repo.send(command)

    fun setLedOn(on: Boolean) = send(if (on) Command.LedOn else Command.LedOff)
    fun onLedSlider(v: Int) = _ui.update { it.copy(ledSlider = v) }
    fun applyLed() = send(Command.LedBrightness(_ui.value.ledSlider))

    fun setRgb(rgb: Int) = send(Command.RgbColor(rgb))
    fun rgbOff() = send(Command.RgbOff)

    fun onWindowSlider(v: Int) = _ui.update { it.copy(windowSlider = v) }
    fun applyWindow() = send(Command.Window(_ui.value.windowSlider))
    fun setWindow(angle: Int) = send(Command.Window(angle))

    fun onDoorSlider(v: Int) = _ui.update { it.copy(doorSlider = v) }
    fun applyDoor() = send(Command.Door(_ui.value.doorSlider))
    fun setDoor(angle: Int) = send(Command.Door(angle))

    fun onFanSlider(v: Int) = _ui.update { it.copy(fanSlider = v) }
    fun applyFan() = send(Command.FanSpeed(_ui.value.fanSlider))
    fun stopFan() = send(Command.FanStop)

    fun playMelody1() = send(Command.Melody1)
    fun playMelody2() = send(Command.Melody2)
    fun stopMelody() = send(Command.MelodyStop)

    fun arm() = send(Command.Arm)
    fun disarm() = send(Command.Disarm)

    fun refreshSensors() = repo.refreshSensors()

    // ── Пароль Морзе ────────────────────────────────────────────

    fun onMorseSymbol(symbol: Char) = _ui.update { it.copy(morse = MorsePassword.append(it.morse, symbol)) }
    fun clearMorse() = _ui.update { it.copy(morse = "") }

    fun submitMorse() {
        if (MorsePassword.isCorrect(_ui.value.morse)) send(Command.Disarm)
        else _effects.trySend(UiEffect.Message(R.string.morse_wrong))
        clearMorse()
    }

    override fun onCleared() {
        scanner.stop()
        discovery.stop()
    }

    companion object {
        const val NOTIFY_INTERVAL_MS = 30_000L

        val Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as SmartHomeApplication
                MainViewModel(app.repository, app.settings, app.bleScanner, app.wifiDiscovery, app.alertHandler)
            }
        }
    }
}
