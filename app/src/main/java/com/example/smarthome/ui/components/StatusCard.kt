package com.example.smarthome.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import com.example.smarthome.R
import com.example.smarthome.transport.ConnectionState
import com.example.smarthome.transport.ErrorReason
import com.example.smarthome.transport.TransportType
import androidx.compose.foundation.layout.Column
import com.example.smarthome.ui.theme.SmartHomeTheme

@Composable
fun errorReasonText(reason: ErrorReason): String = stringResource(
    when (reason) {
        ErrorReason.GENERIC -> R.string.error_generic
        ErrorReason.BLUETOOTH_OFF -> R.string.error_bluetooth_off
        ErrorReason.TIMEOUT -> R.string.error_timeout
        ErrorReason.AUTH_FAILED -> R.string.error_auth_failed
        ErrorReason.AUTH_REQUIRED -> R.string.error_auth_required
        ErrorReason.SERVICE_NOT_FOUND -> R.string.error_service_not_found
        ErrorReason.PERMISSION -> R.string.error_permission
    },
)

@Composable
fun connectionStatusText(state: ConnectionState, searching: Boolean = false): String = when (state) {
    ConnectionState.Disconnected ->
        stringResource(if (searching) R.string.status_scanning else R.string.status_disconnected)
    ConnectionState.Connecting -> stringResource(R.string.status_connecting)
    is ConnectionState.Reconnecting ->
        stringResource(R.string.status_reconnecting, state.attempt, state.maxAttempts)
    ConnectionState.Connected -> stringResource(R.string.status_connected)
    is ConnectionState.Error ->
        stringResource(R.string.status_error) + ": " + errorReasonText(state.reason)
}

@Composable
fun transportLabel(type: TransportType): String = stringResource(
    if (type == TransportType.BLE) R.string.transport_ble else R.string.transport_wifi,
)

/** Статус підключення зверху екрана керування. */
@Composable
fun StatusCard(
    transport: TransportType,
    deviceLabel: String?,
    state: ConnectionState,
    onDisconnect: () -> Unit,
    onToConnection: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SectionCard(stringResource(R.string.status_card_title), modifier) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(connectionStatusText(state), style = MaterialTheme.typography.bodyLarge)
                Text(
                    stringResource(R.string.status_transport, transportLabel(transport)),
                    style = MaterialTheme.typography.bodySmall,
                )
                if (deviceLabel != null) {
                    Text(
                        stringResource(R.string.status_device, deviceLabel),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            val active = state is ConnectionState.Connected || state is ConnectionState.Reconnecting
            Button(onClick = if (active) onDisconnect else onToConnection) {
                Text(stringResource(if (active) R.string.btn_disconnect else R.string.btn_to_connection))
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun StatusCardPreview() {
    SmartHomeTheme {
        StatusCard(TransportType.BLE, "SmartHome-ESP32", ConnectionState.Connected, {}, {})
    }
}
