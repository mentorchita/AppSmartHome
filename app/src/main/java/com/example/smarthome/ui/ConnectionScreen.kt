package com.example.smarthome.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.smarthome.R
import com.example.smarthome.transport.ConnectionState
import com.example.smarthome.transport.TransportType
import com.example.smarthome.transport.ble.BleDevice
import com.example.smarthome.transport.isBusy
import com.example.smarthome.transport.isConnected
import com.example.smarthome.transport.wifi.WifiDevice
import com.example.smarthome.ui.components.SectionCard
import com.example.smarthome.ui.components.connectionStatusText
import com.example.smarthome.ui.theme.SmartHomeTheme
import com.example.smarthome.util.BleGate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnectionScreen(
    state: UiState,
    vm: MainViewModel,
    gate: BleGate,
    modifier: Modifier = Modifier,
) {
    val connected = state.connection.isConnected
    val busy = state.connection.isBusy
    val searching = state.bleScanning || state.wifiDiscovering

    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        val types = TransportType.entries
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            types.forEachIndexed { index, type ->
                SegmentedButton(
                    selected = state.transport == type,
                    onClick = { vm.selectTransport(type) },
                    shape = SegmentedButtonDefaults.itemShape(index, types.size),
                ) {
                    Text(
                        stringResource(
                            if (type == TransportType.BLE) R.string.transport_ble else R.string.transport_wifi,
                        ),
                    )
                }
            }
        }

        Text(
            connectionStatusText(state.connection, searching),
            style = MaterialTheme.typography.titleMedium,
            color = if (state.connection is ConnectionState.Error) MaterialTheme.colorScheme.error
            else MaterialTheme.colorScheme.onSurface,
        )

        when (state.transport) {
            TransportType.BLE -> BleSection(state, vm, gate, connectEnabled = !connected && !busy)
            TransportType.WIFI -> WifiSection(state, vm, connectEnabled = !connected && !busy)
        }

        state.lastTargetLabel?.let { label ->
            OutlinedButton(
                onClick = {
                    if (state.transport == TransportType.BLE) gate.run(false) { vm.connectLast() }
                    else vm.connectLast()
                },
                enabled = !connected && !busy,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.btn_reconnect_last, label)) }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    if (state.transport == TransportType.BLE) gate.run(false) { vm.connectSelectedBle() }
                    else vm.connectWifi()
                },
                enabled = !connected && !busy &&
                    (state.transport == TransportType.WIFI || state.selectedBleAddress != null),
            ) { Text(stringResource(R.string.btn_connect)) }
            OutlinedButton(onClick = vm::disconnect, enabled = connected || busy) {
                Text(stringResource(R.string.btn_disconnect))
            }
            if (connected) {
                TextButton(onClick = vm::showControlScreen) { Text(stringResource(R.string.btn_open_control)) }
            }
        }

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.auto_connect), Modifier.weight(1f))
            Switch(checked = state.saved.autoConnect, onCheckedChange = vm::setAutoConnect)
        }
    }
}

@Composable
private fun BleSection(state: UiState, vm: MainViewModel, gate: BleGate, connectEnabled: Boolean) {
    SectionCard(stringResource(R.string.transport_ble)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (state.bleScanning) {
                OutlinedButton(onClick = vm::stopBleScan) { Text(stringResource(R.string.btn_stop_scan)) }
            } else {
                Button(onClick = { gate.run(true) { vm.startBleScan() } }, enabled = connectEnabled) {
                    Text(stringResource(R.string.btn_scan))
                }
            }
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.show_all_devices), Modifier.weight(1f))
            Switch(checked = state.showAllBle, onCheckedChange = vm::setShowAllBle)
        }
        val devices = state.visibleBleDevices
        if (devices.isEmpty()) {
            Text(stringResource(R.string.ble_empty), style = MaterialTheme.typography.bodyMedium)
        }
        devices.forEach { device ->
            BleDeviceRow(device, selected = device.address == state.selectedBleAddress) {
                vm.selectBleDevice(device)
            }
        }
    }
}

@Composable
fun BleDeviceRow(device: BleDevice, selected: Boolean, onClick: () -> Unit) {
    val colors = if (selected) {
        CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
    } else {
        CardDefaults.cardColors()
    }
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick), colors = colors) {
        Column(Modifier.padding(12.dp)) {
            Text(
                device.name ?: stringResource(R.string.device_unknown),
                style = MaterialTheme.typography.titleSmall,
            )
            Text(device.address, style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                device.rssi?.let {
                    Text(stringResource(R.string.device_rssi, it), style = MaterialTheme.typography.bodySmall)
                }
                if (device.bonded) {
                    Text(stringResource(R.string.device_bonded), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun WifiSection(state: UiState, vm: MainViewModel, connectEnabled: Boolean) {
    SectionCard(stringResource(R.string.transport_wifi)) {
        Text(stringResource(R.string.wifi_found_title), style = MaterialTheme.typography.titleSmall)
        if (state.wifiDevices.isEmpty() && !state.wifiDiscovering) {
            Text(stringResource(R.string.wifi_none), style = MaterialTheme.typography.bodyMedium)
        }
        state.wifiDevices.forEach { WifiDeviceRow(it) { vm.pickWifiDevice(it) } }
        OutlinedButton(onClick = vm::startWifiDiscovery, enabled = connectEnabled && !state.wifiDiscovering) {
            Text(stringResource(R.string.btn_search))
        }
        OutlinedTextField(
            value = state.wifiAddress,
            onValueChange = vm::onWifiAddressChange,
            label = { Text(stringResource(R.string.wifi_address_label)) },
            placeholder = { Text(stringResource(R.string.wifi_address_placeholder)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = state.token,
            onValueChange = vm::onTokenChange,
            label = { Text(stringResource(R.string.wifi_token_label)) },
            singleLine = true,
            visualTransformation = if (state.token.isEmpty()) VisualTransformation.None
            else PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )
        Text(stringResource(R.string.wifi_ap_hint), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun WifiDeviceRow(device: WifiDevice, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Column(Modifier.padding(12.dp)) {
            Text(device.name, style = MaterialTheme.typography.titleSmall)
            Text("${device.host}:${device.port}", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun BleDeviceRowPreview() {
    SmartHomeTheme {
        BleDeviceRow(BleDevice("AA:BB:CC:DD:EE:FF", "SmartHome-ESP32", -58, true, true), true) {}
    }
}
