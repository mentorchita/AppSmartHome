package com.example.smarthome

import com.example.smarthome.data.SettingsStore
import com.example.smarthome.data.SmartHomeRepository
import com.example.smarthome.data.UserSettings
import com.example.smarthome.protocol.DeviceLimits
import com.example.smarthome.transport.ConnectTarget
import com.example.smarthome.transport.ConnectionState
import com.example.smarthome.transport.Transport
import com.example.smarthome.transport.TransportType
import com.example.smarthome.transport.ble.BleDevice
import com.example.smarthome.transport.ble.BleScanning
import com.example.smarthome.transport.wifi.WifiDevice
import com.example.smarthome.transport.wifi.WifiDiscovering
import com.example.smarthome.ui.MainViewModel
import com.example.smarthome.ui.Screen
import com.example.smarthome.ui.UiEffect
import com.example.smarthome.util.AlertHandler
import com.example.smarthome.util.AlertKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private class FakeTransport : Transport {
    val stateFlow = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    val incomingFlow = MutableSharedFlow<String>(extraBufferCapacity = 64)
    val sent = mutableListOf<String>()
    var lastTarget: ConnectTarget? = null

    override val state: StateFlow<ConnectionState> = stateFlow
    override val incoming: Flow<String> = incomingFlow

    override suspend fun connect(target: ConnectTarget) {
        lastTarget = target
        stateFlow.value = ConnectionState.Connecting
        stateFlow.value = ConnectionState.Connected
    }

    override suspend fun send(text: String) {
        sent += text
    }

    override fun disconnect() {
        stateFlow.value = ConnectionState.Disconnected
    }

    override fun setForeground(foreground: Boolean) = Unit
}

private class FakeSettings : SettingsStore {
    override val settings: Flow<UserSettings> = flowOf(UserSettings())
    override suspend fun setTransport(type: TransportType) = Unit
    override suspend fun setLastBle(address: String, name: String?) = Unit
    override suspend fun setLastWifi(host: String, port: Int) = Unit
    override suspend fun setAutoConnect(enabled: Boolean) = Unit
    override suspend fun getToken(): String = ""
    override suspend fun setToken(token: String) = Unit
}

private class FakeScanner : BleScanning {
    override val devices = MutableStateFlow<List<BleDevice>>(emptyList())
    override val scanning = MutableStateFlow(false)
    override fun start(scope: CoroutineScope): Boolean = true.also { scanning.value = true }
    override fun stop() { scanning.value = false }
}

private class FakeDiscovery : WifiDiscovering {
    override val devices = MutableStateFlow<List<WifiDevice>>(emptyList())
    override val discovering = MutableStateFlow(false)
    override fun start(scope: CoroutineScope) { discovering.value = true }
    override fun stop() { discovering.value = false }
}

private class FakeAlerts : AlertHandler {
    var vibrations = 0
    val notified = mutableListOf<AlertKind>()
    override fun vibrateMotion() { vibrations++ }
    override fun notify(kind: AlertKind) { notified += kind }
}

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModelTest {

    @Before fun setUp() { kotlinx.coroutines.Dispatchers.setMain(UnconfinedTestDispatcher()) }
    @After fun tearDown() { kotlinx.coroutines.Dispatchers.resetMain() }


    private class Harness(scope: CoroutineScope) {
        val ble = FakeTransport()
        val wifi = FakeTransport()
        val alerts = FakeAlerts()
        var now = 0L
        val repo = SmartHomeRepository(scope, mapOf(TransportType.BLE to ble, TransportType.WIFI to wifi))
        val vm = MainViewModel(repo, FakeSettings(), FakeScanner(), FakeDiscovery(), alerts) { now }
    }

    /**
     * Скоуп репозиторію — звичайний (не backgroundScope): advanceUntilIdle() не виконує
     * завдання фонових скоупів, тож корутини репозиторію в тестах не рухалися б.
     */
    private fun TestScope.repoScope(): CoroutineScope =
        CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))

    private suspend fun TestScope.connectedWifi(): Harness {
        val h = Harness(repoScope())
        advanceUntilIdle()
        h.vm.selectTransport(TransportType.WIFI)
        h.vm.onWifiAddressChange("192.168.4.1:8080")
        h.vm.connectWifi()
        advanceUntilIdle()
        h.wifi.sent.clear()
        return h
    }

    @Test fun connectSendsSnapshotThenSensorQueries() = runTest {
        val h = Harness(repoScope())
        advanceUntilIdle()
        h.vm.selectTransport(TransportType.WIFI)
        h.vm.onWifiAddressChange("192.168.4.1:8080")
        h.vm.connectWifi()
        advanceUntilIdle()

        assertEquals(listOf("x", "i", "k", "o"), h.wifi.sent)
        assertEquals(ConnectTarget.Wifi("192.168.4.1", 8080, ""), h.wifi.lastTarget)
        assertEquals(Screen.CONTROL, h.vm.ui.value.screen)
        assertTrue(h.vm.ui.value.connection is ConnectionState.Connected)
    }

    @Test fun invalidWifiAddressShowsMessageAndDoesNotConnect() = runTest {
        val h = Harness(repoScope())
        advanceUntilIdle()
        h.vm.selectTransport(TransportType.WIFI)
        h.vm.onWifiAddressChange("a b")
        h.vm.connectWifi()
        advanceUntilIdle()
        assertEquals(UiEffect.Message(R.string.wifi_invalid_address), h.vm.effects.first())
        assertEquals(null, h.wifi.lastTarget)
    }

    @Test fun deviceConfirmationsUpdateUiState() = runTest {
        val h = connectedWifi()
        h.wifi.incomingFlow.emit("LED_ON#PWM_200#RGB_00FF00#FAN_80#WINDOW_130#DOOR_20#")
        h.wifi.incomingFlow.emit("MUSIC_2#armed#i0#k640#temp2")
        h.wifi.incomingFlow.emit("3#hum45#")
        advanceUntilIdle()

        val ui = h.vm.ui.value
        assertTrue(ui.device.ledOn)
        assertEquals(200, ui.device.ledPwm)
        assertEquals(200, ui.ledSlider)
        assertEquals(0x00FF00, ui.device.rgb)
        assertEquals(80, ui.fanSlider)
        assertEquals(130, ui.windowSlider)
        assertEquals(20, ui.doorSlider)
        assertEquals(2, ui.device.music)
        assertEquals(true, ui.device.armed)
        assertEquals(false, ui.device.gas)
        assertEquals(640, ui.device.water)
        assertEquals(23, ui.device.temperature)
        assertEquals(45, ui.device.humidity)
    }

    @Test fun controlsSendEncodedCommands() = runTest {
        val h = connectedWifi()
        h.vm.setLedOn(true)
        h.vm.onLedSlider(77)
        h.vm.applyLed()
        h.vm.setRgb(0xFF0000)
        h.vm.setWindow(DeviceLimits.WINDOW_MAX_ANGLE)
        h.vm.setDoor(0)
        h.vm.onFanSlider(120)
        h.vm.applyFan()
        h.vm.stopFan()
        h.vm.arm()
        advanceUntilIdle()
        assertEquals(
            listOf("a", "v77#", "rFF0000#", "t130#", "u0#", "w120#", "s", "m"),
            h.wifi.sent,
        )
    }

    @Test fun wrongMorseShowsSnackbarAndSendsNothing() = runTest {
        val h = connectedWifi()
        "...".forEach { h.vm.onMorseSymbol(it) }
        h.vm.submitMorse()
        advanceUntilIdle()
        assertEquals(UiEffect.Message(R.string.morse_wrong), h.vm.effects.first())
        assertTrue(h.wifi.sent.isEmpty())
        assertEquals("", h.vm.ui.value.morse)
    }

    @Test fun correctMorseDisarms() = runTest {
        val h = connectedWifi()
        DeviceLimits.MORSE_PASSWORD.forEach { h.vm.onMorseSymbol(it) }
        h.vm.submitMorse()
        advanceUntilIdle()
        assertEquals(listOf("n"), h.wifi.sent)
        assertEquals("", h.vm.ui.value.morse)
    }

    @Test fun motionVibratesAndNotifiesEveryTime() = runTest {
        val h = connectedWifi()
        h.wifi.incomingFlow.emit("motion#")
        advanceUntilIdle()
        assertEquals(1, h.alerts.vibrations)
        assertEquals(listOf(AlertKind.MOTION), h.alerts.notified)
        assertTrue(h.vm.ui.value.device.motionAlert)
    }

    @Test fun gasAndRainNotificationsAreThrottledWithoutVibration() = runTest {
        val h = connectedWifi()
        h.wifi.incomingFlow.emit("danger#")
        advanceUntilIdle()
        h.now = 10_000
        h.wifi.incomingFlow.emit("danger#rain#")
        advanceUntilIdle()
        assertEquals(listOf(AlertKind.GAS, AlertKind.RAIN), h.alerts.notified)

        h.now = 31_000 // від першого GAS минуло > 30 с
        h.wifi.incomingFlow.emit("danger#rain#")
        advanceUntilIdle()
        assertEquals(listOf(AlertKind.GAS, AlertKind.RAIN, AlertKind.GAS), h.alerts.notified)
        assertEquals(0, h.alerts.vibrations)
    }

    @Test fun gasAlertClearsOnNormalReading() = runTest {
        val h = connectedWifi()
        h.wifi.incomingFlow.emit("i1#danger#")
        advanceUntilIdle()
        assertTrue(h.vm.ui.value.device.gasAlert)
        h.wifi.incomingFlow.emit("i0#")
        advanceUntilIdle()
        assertFalse(h.vm.ui.value.device.gasAlert)
    }

    @Test fun controlsAreIgnoredWhenNotConnected() = runTest {
        val h = Harness(repoScope())
        advanceUntilIdle()
        h.vm.setLedOn(true)
        advanceUntilIdle()
        assertTrue(h.ble.sent.isEmpty())
    }

    @Test fun switchingTransportDisconnectsPreviousOne() = runTest {
        val h = connectedWifi()
        h.vm.selectTransport(TransportType.BLE)
        advanceUntilIdle()
        assertEquals(ConnectionState.Disconnected, h.wifi.stateFlow.value)
        assertEquals(TransportType.BLE, h.vm.ui.value.transport)
        assertEquals(Screen.CONNECTION, h.vm.ui.value.screen)
    }

    @Test fun disconnectReturnsToConnectionScreen() = runTest {
        val h = connectedWifi()
        h.vm.disconnect()
        advanceUntilIdle()
        assertEquals(Screen.CONNECTION, h.vm.ui.value.screen)
        assertEquals(ConnectionState.Disconnected, h.vm.ui.value.connection)
    }
}