package com.example.smarthome.util

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.example.smarthome.R

object Permissions {
    /** Дозволи, без яких BLE не працює. Android 12+: SCAN/CONNECT; ≤ 11: геолокація. */
    fun required(): Array<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }

    /** Що саме показати в системному діалозі. */
    fun toRequest(): Array<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) required()
        else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

    fun hasBlePermissions(context: Context): Boolean =
        required().all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }

    fun hasBleFeature(context: Context): Boolean =
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)

    fun isBluetoothEnabled(context: Context): Boolean =
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter?.isEnabled == true

    /** Android ≤ 11: для BLE-сканування геолокація має бути увімкнена. */
    fun needsLocationEnabled(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.S

    fun isLocationEnabled(context: Context): Boolean {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return false
        return LocationManagerCompat.isLocationEnabled(lm)
    }
}

/** Виконує дію лише після того, як усі умови для BLE виконані (дозволи → Bluetooth → геолокація). */
class BleGate internal constructor(private val start: (Boolean, () -> Unit) -> Unit) {
    fun run(needLocation: Boolean, action: () -> Unit) = start(needLocation, action)
}

private class PendingAction(val needLocation: Boolean, val action: () -> Unit)

private class GateState {
    var pending: PendingAction? = null
    var step: (PendingAction) -> Unit = {}
}

@Composable
fun rememberBleGate(onMessage: (Int) -> Unit): BleGate {
    val context = LocalContext.current
    val gate = remember { GateState() }
    var showLocationDialog by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        val p = gate.pending
        if (p != null) {
            if (Permissions.hasBlePermissions(context)) gate.step(p)
            else {
                gate.pending = null
                onMessage(R.string.perm_denied)
            }
        }
    }
    val enableLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        val p = gate.pending
        if (p != null) {
            if (Permissions.isBluetoothEnabled(context)) gate.step(p)
            else {
                gate.pending = null
                onMessage(R.string.bluetooth_not_enabled)
            }
        }
    }

    gate.step = { p ->
        when {
            !Permissions.hasBleFeature(context) -> {
                gate.pending = null
                onMessage(R.string.ble_not_supported)
            }
            !Permissions.hasBlePermissions(context) ->
                permissionLauncher.launch(Permissions.toRequest())
            !Permissions.isBluetoothEnabled(context) ->
                enableLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            p.needLocation && Permissions.needsLocationEnabled() && !Permissions.isLocationEnabled(context) -> {
                gate.pending = null
                showLocationDialog = true
            }
            else -> {
                gate.pending = null
                p.action()
            }
        }
    }

    if (showLocationDialog) {
        AlertDialog(
            onDismissRequest = { showLocationDialog = false },
            title = { Text(stringResource(R.string.perm_location_title)) },
            text = { Text(stringResource(R.string.perm_location_message)) },
            confirmButton = {
                TextButton(onClick = {
                    showLocationDialog = false
                    context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                }) { Text(stringResource(R.string.perm_open_settings)) }
            },
            dismissButton = {
                TextButton(onClick = { showLocationDialog = false }) {
                    Text(stringResource(R.string.btn_cancel))
                }
            },
        )
    }

    return remember(gate) {
        BleGate { needLocation, action ->
            val p = PendingAction(needLocation, action)
            gate.pending = p
            gate.step(p)
        }
    }
}
