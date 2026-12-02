package com.example.smarthome.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import android.content.pm.PackageManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.smarthome.R
import com.example.smarthome.transport.ConnectionState
import com.example.smarthome.transport.TransportType
import com.example.smarthome.util.rememberBleGate
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmartHomeRoot(vm: MainViewModel) {
    val state by vm.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val showMessage: (Int) -> Unit = { res ->
        scope.launch { snackbar.showSnackbar(context.getString(res)) }
    }
    val gate = rememberBleGate(onMessage = showMessage)

    // Разові повідомлення ViewModel → Snackbar.
    LaunchedEffect(vm) {
        vm.effects.collect { effect ->
            if (effect is UiEffect.Message) snackbar.showSnackbar(context.getString(effect.resId))
        }
    }

    // Фон: опитування й автоперепідключення призупиняються.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, vm) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> vm.onForeground(true)
                Lifecycle.Event.ON_STOP -> vm.onForeground(false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Автопідключення при запуску (для BLE — через перевірку дозволів).
    LaunchedEffect(state.autoConnectPending) {
        if (state.autoConnectPending) {
            vm.consumeAutoConnect()
            if (state.transport == TransportType.BLE) gate.run(false) { vm.connectLast() }
            else vm.connectLast()
        }
    }

    // Дозвіл на сповіщення (Android 13+) — один раз.
    val notificationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    var asked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!asked && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            asked = true
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    BackHandler(enabled = state.screen == Screen.CONTROL && state.connection !is ConnectionState.Connected) {
        vm.showConnectionScreen()
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.app_name)) }) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        when (state.screen) {
            Screen.CONNECTION -> ConnectionScreen(state, vm, gate, Modifier.padding(padding))
            Screen.CONTROL -> ControlScreen(state, vm, Modifier.padding(padding))
        }
    }
}
