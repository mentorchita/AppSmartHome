package com.example.smarthome.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.smarthome.R
import com.example.smarthome.domain.MorsePassword
import com.example.smarthome.protocol.DeviceLimits
import com.example.smarthome.ui.DeviceState
import com.example.smarthome.ui.theme.SmartHomeTheme

/** Рядок сповіщень: ГАЗ, дощ, рух і стан охорони. */
@Composable
fun AlertsCard(device: DeviceState, modifier: Modifier = Modifier) {
    val hasDanger = device.gasAlert || device.rainAlert || device.motionAlert
    val colors = if (hasDanger) {
        CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
        )
    } else {
        CardDefaults.elevatedCardColors()
    }
    ElevatedCard(modifier.fillMaxWidth(), colors = colors) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(stringResource(R.string.alerts_title), style = MaterialTheme.typography.titleMedium)
            if (device.gasAlert) Text(stringResource(R.string.alert_gas))
            if (device.rainAlert) Text(stringResource(R.string.alert_rain))
            if (device.motionAlert) Text(stringResource(R.string.alert_motion))
            if (device.motionInfo) Text(stringResource(R.string.alert_motion_info))
            Text(
                when (device.armed) {
                    true -> stringResource(R.string.alert_armed)
                    false -> stringResource(R.string.alert_disarmed)
                    null -> stringResource(R.string.alert_state_unknown)
                },
            )
        }
    }
}

@Composable
fun AlarmCard(
    armed: Boolean?,
    enabled: Boolean,
    onArm: () -> Unit,
    onDisarm: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SectionCard(stringResource(R.string.alarm_title), modifier) {
        Text(
            stringResource(
                when (armed) {
                    true -> R.string.alarm_state_armed
                    false -> R.string.alarm_state_disarmed
                    null -> R.string.alarm_state_unknown
                },
            ),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onArm, enabled = enabled && armed != true) {
                Text(stringResource(R.string.alarm_arm))
            }
            FilledTonalButton(onClick = onDisarm, enabled = enabled && armed != false) {
                Text(stringResource(R.string.alarm_disarm))
            }
        }
    }
}

@Composable
fun MorseCard(
    input: String,
    enabled: Boolean,
    onSymbol: (Char) -> Unit,
    onOk: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SectionCard(stringResource(R.string.morse_title), modifier) {
        Text(
            if (input.isEmpty()) stringResource(R.string.morse_input_empty)
            else stringResource(R.string.morse_input, MorsePassword.display(input)),
            style = MaterialTheme.typography.titleLarge,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = { onSymbol('.') }, enabled = enabled) {
                Text(stringResource(R.string.morse_dot))
            }
            FilledTonalButton(onClick = { onSymbol('-') }, enabled = enabled) {
                Text(stringResource(R.string.morse_dash))
            }
            Button(onClick = onOk, enabled = enabled) { Text(stringResource(R.string.morse_ok)) }
            OutlinedButton(onClick = onClear, enabled = input.isNotEmpty()) {
                Text(stringResource(R.string.morse_clear))
            }
        }
    }
}

@Composable
fun SensorsCard(
    device: DeviceState,
    enabled: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dash = stringResource(R.string.no_data)
    SectionCard(stringResource(R.string.sensors_title), modifier) {
        val gasText = when (device.gas) {
            true -> stringResource(R.string.gas_detected)
            false -> stringResource(R.string.gas_normal)
            null -> dash
        }
        Text(stringResource(R.string.sensor_gas, gasText))

        val water = device.water
        Text(stringResource(R.string.sensor_water, water?.toString() ?: dash))
        Box(Modifier.fillMaxWidth()) {
            LinearProgressIndicator(
                progress = { (water ?: 0).coerceIn(0, DeviceLimits.WATER_MAX) / DeviceLimits.WATER_MAX.toFloat() },
                modifier = Modifier.fillMaxWidth(),
            )
            // Позначка порога
            Row(Modifier.matchParentSize()) {
                Spacer(Modifier.weight(DeviceLimits.WATER_RAIN_THRESHOLD.toFloat()))
                Box(
                    Modifier
                        .width(2.dp)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.error),
                )
                Spacer(Modifier.weight((DeviceLimits.WATER_MAX - DeviceLimits.WATER_RAIN_THRESHOLD).toFloat()))
            }
        }
        Text(
            stringResource(R.string.sensor_water_threshold, DeviceLimits.WATER_RAIN_THRESHOLD),
            style = MaterialTheme.typography.bodySmall,
        )

        Text(stringResource(R.string.sensor_temperature, device.temperature?.toString() ?: dash))
        Text(stringResource(R.string.sensor_humidity, device.humidity?.toString() ?: dash))

        Button(onClick = onRefresh, enabled = enabled) {
            Text(stringResource(R.string.btn_refresh_sensors))
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun AlertsPreview() {
    SmartHomeTheme { AlertsCard(DeviceState(gasAlert = true, armed = true)) }
}

@Preview(showBackground = true)
@Composable
private fun AlarmMorsePreview() {
    SmartHomeTheme {
        Column {
            AlarmCard(true, true, {}, {})
            MorseCard(".--", true, {}, {}, {})
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun SensorsPreview() {
    SmartHomeTheme {
        SensorsCard(DeviceState(gas = false, water = 640, temperature = 23, humidity = 45), true, {})
    }
}
