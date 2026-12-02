package com.example.smarthome

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.smarthome.ui.MainViewModel
import com.example.smarthome.ui.SmartHomeRoot
import com.example.smarthome.ui.theme.SmartHomeTheme

/** Лише точка входу: без бізнес-логіки. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SmartHomeTheme {
                val vm: MainViewModel = viewModel(factory = MainViewModel.Factory)
                SmartHomeRoot(vm)
            }
        }
    }
}
