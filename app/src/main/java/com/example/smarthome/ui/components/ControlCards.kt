package com.example.smarthome.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.smarthome.R
import com.example.smarthome.ui.theme.SmartHomeTheme
import kotlin.math.roundToInt

data class RgbPreset(val nameRes: Int, val rgb: Int)

val RgbPresets = listOf(
    RgbPreset(R.string.color_red, 0xFF0000),
    RgbPreset(R.string.color_orange, 0xC86400),
    RgbPreset(R.string.color_yellow, 0xC8C800),
    RgbPreset(R.string.color_green, 0x00FF00),
    RgbPreset(R.string.color_cyan, 0x0064FF),
    RgbPreset(R.string.color_blue, 0x0000FF),
    RgbPreset(R.string.color_violet, 0x6400FF),
    RgbPreset(R.string.color_white, 0xFFFFFF),
)

@Composable
fun LedCard(
    on: Boolean,
    sliderValue: Int,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    onSlider: (Int) -> Unit,
    onApply: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SectionCard(stringResource(R.string.light_title), modifier) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.led_switch))
            Switch(checked = on, onCheckedChange = onToggle, enabled = enabled)
        }
        Text(stringResource(R.string.led_brightness, sliderValue))
        Slider(
            value = sliderValue.toFloat(),
            onValueChange = { onSlider(it.roundToInt()) },
            valueRange = 0f..255f,
            enabled = enabled,
        )
        Button(onClick = onApply, enabled = enabled) { Text(stringResource(R.string.btn_set)) }
    }
}

@Composable
fun RgbCard(
    activeColor: Int?,
    enabled: Boolean,
    onColor: (Int) -> Unit,
    onOff: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SectionCard(stringResource(R.string.rgb_title), modifier) {
        RgbPresets.chunked(4).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                row.forEach { preset ->
                    val name = stringResource(preset.nameRes)
                    val description = stringResource(R.string.cd_color, name)
                    val selected = activeColor == preset.rgb
                    val border = if (selected) {
                        BorderStroke(3.dp, MaterialTheme.colorScheme.primary)
                    } else {
                        BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    }
                    androidx.compose.foundation.layout.Box(
                        Modifier
                            .size(52.dp)
                            .alpha(if (enabled) 1f else 0.4f)
                            .clip(CircleShape)
                            .background(Color(0xFF000000.toInt() or preset.rgb))
                            .border(border, CircleShape)
                            .clickable(enabled = enabled) { onColor(preset.rgb) }
                            .semantics { contentDescription = description },
                    )
                }
            }
        }
        OutlinedButton(onClick = onOff, enabled = enabled) { Text(stringResource(R.string.rgb_off)) }
    }
}

/** Спільна картка для вікна й дверей: слайдер, «Встановити», «Відкрити» (максимум), «Закрити» (0). */
@Composable
fun ServoCard(
    title: String,
    sliderValue: Int,
    maxAngle: Int,
    enabled: Boolean,
    onSlider: (Int) -> Unit,
    onApply: () -> Unit,
    onOpen: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SectionCard(title, modifier) {
        Text(stringResource(R.string.angle_value, sliderValue))
        Slider(
            value = sliderValue.toFloat(),
            onValueChange = { onSlider(it.roundToInt()) },
            valueRange = 0f..maxAngle.toFloat(),
            enabled = enabled,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onApply, enabled = enabled) { Text(stringResource(R.string.btn_set)) }
            FilledTonalButton(onClick = onOpen, enabled = enabled) { Text(stringResource(R.string.btn_open)) }
            OutlinedButton(onClick = onClose, enabled = enabled) { Text(stringResource(R.string.btn_close)) }
        }
    }
}

@Composable
fun FanCard(
    sliderValue: Int,
    enabled: Boolean,
    onSlider: (Int) -> Unit,
    onApply: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SectionCard(stringResource(R.string.fan_title), modifier) {
        Text(stringResource(R.string.fan_speed, sliderValue))
        Slider(
            value = sliderValue.toFloat(),
            onValueChange = { onSlider(it.roundToInt()) },
            valueRange = 0f..255f,
            enabled = enabled,
        )
        Text(stringResource(R.string.fan_hint), style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onApply, enabled = enabled) { Text(stringResource(R.string.btn_set)) }
            OutlinedButton(onClick = onStop, enabled = enabled) { Text(stringResource(R.string.btn_stop)) }
        }
    }
}

@Composable
fun MusicCard(
    playing: Int,
    enabled: Boolean,
    onMelody1: () -> Unit,
    onMelody2: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SectionCard(stringResource(R.string.music_title), modifier) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MelodyButton(playing == 1, enabled, onMelody1, stringResource(R.string.music_birthday))
            MelodyButton(playing == 2, enabled, onMelody2, stringResource(R.string.music_ode))
            OutlinedButton(onClick = onStop, enabled = enabled) { Text(stringResource(R.string.btn_stop)) }
        }
    }
}

@Composable
private fun MelodyButton(active: Boolean, enabled: Boolean, onClick: () -> Unit, label: String) {
    if (active) Button(onClick = onClick, enabled = enabled) { Text(label) }
    else FilledTonalButton(onClick = onClick, enabled = enabled) { Text(label) }
}

@Preview(showBackground = true)
@Composable
private fun LedCardPreview() {
    SmartHomeTheme { LedCard(true, 128, true, {}, {}, {}) }
}

@Preview(showBackground = true)
@Composable
private fun RgbCardPreview() {
    SmartHomeTheme { RgbCard(0x00FF00, true, {}, {}) }
}

@Preview(showBackground = true)
@Composable
private fun ServoCardPreview() {
    SmartHomeTheme { ServoCard("Вікно", 60, 130, true, {}, {}, {}, {}) }
}

@Preview(showBackground = true)
@Composable
private fun FanMusicPreview() {
    SmartHomeTheme {
        androidx.compose.foundation.layout.Column {
            FanCard(100, false, {}, {}, {})
            MusicCard(1, true, {}, {}, {})
        }
    }
}
