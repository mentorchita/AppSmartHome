package com.example.smarthome.transport.ble

import java.util.UUID

object BleUuids {
    val SERVICE: UUID = UUID.fromString("0000FFE0-0000-1000-8000-00805F9B34FB")
    val CHARACTERISTIC: UUID = UUID.fromString("0000FFE1-0000-1000-8000-00805F9B34FB")
    val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805F9B34FB")
    const val DEVICE_NAME = "SmartHome-ESP32"
}
