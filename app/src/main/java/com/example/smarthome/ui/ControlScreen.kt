package com.example.smarthome.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.smarthome.R
import com.example.smarthome.protocol.DeviceLimits
import com.example.smarthome.transport.ConnectionState
import com.example.smarthome.ui.components.AlarmCard
import com.example.smarthome.ui.components.AlertsCard
import com.example.smarthome.ui.components.FanCard
import com.example.smarthome.ui.components.LedCard
import com.example.smarthome.ui.components.MorseCard
import com.example.smarthome.ui.components.MusicCard
import com.example.smarthome.ui.components.RgbCard
import com.example.smarthome.ui.components.SensorsCard
import com.example.smarthome.ui.components.ServoCard
import com.example.smarthome.ui.components.StatusCard

/** Прокручуваний екран із картками. Поки з'єднання немає, елементи керування неактивні. */
@Composable
fun ControlScreen(state: UiState, vm: MainViewModel, modifier: Modifier = Modifier) {
    val enabled = state.connection is ConnectionState.Connected
    val d = state.device
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        StatusCard(
            transport = state.transport,
            deviceLabel = state.connectedLabel,
            state = state.connection,
            onDisconnect = vm::disconnect,
            onToConnection = vm::showConnectionScreen,
        )
        AlertsCard(d)
        LedCard(
            on = d.ledOn,
            sliderValue = state.ledSlider,
            enabled = enabled,
            onToggle = vm::setLedOn,
            onSlider = vm::onLedSlider,
            onApply = vm::applyLed,
        )
        RgbCard(
            activeColor = d.rgb,
            enabled = enabled,
            onColor = vm::setRgb,
            onOff = vm::rgbOff,
        )
        ServoCard(
            title = stringResource(R.string.window_title),
            sliderValue = state.windowSlider,
            maxAngle = DeviceLimits.WINDOW_MAX_ANGLE,
            enabled = enabled,
            onSlider = vm::onWindowSlider,
            onApply = vm::applyWindow,
            onOpen = { vm.setWindow(DeviceLimits.WINDOW_MAX_ANGLE) },
            onClose = { vm.setWindow(0) },
        )
        ServoCard(
            title = stringResource(R.string.door_title),
            sliderValue = state.doorSlider,
            maxAngle = DeviceLimits.DOOR_MAX_ANGLE,
            enabled = enabled,
            onSlider = vm::onDoorSlider,
            onApply = vm::applyDoor,
            onOpen = { vm.setDoor(DeviceLimits.DOOR_MAX_ANGLE) },
            onClose = { vm.setDoor(0) },
        )
        FanCard(
            sliderValue = state.fanSlider,
            enabled = enabled,
            onSlider = vm::onFanSlider,
            onApply = vm::applyFan,
            onStop = vm::stopFan,
        )
        MusicCard(
            playing = d.music,
            enabled = enabled,
            onMelody1 = vm::playMelody1,
            onMelody2 = vm::playMelody2,
            onStop = vm::stopMelody,
        )
        AlarmCard(
            armed = d.armed,
            enabled = enabled,
            onArm = vm::arm,
            onDisarm = vm::disarm,
        )
        MorseCard(
            input = state.morse,
            enabled = enabled,
            onSymbol = vm::onMorseSymbol,
            onOk = vm::submitMorse,
            onClear = vm::clearMorse,
        )
        SensorsCard(
            device = d,
            enabled = enabled,
            onRefresh = vm::refreshSensors,
        )
    }
}
