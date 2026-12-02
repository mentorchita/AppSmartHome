package com.example.smarthome.util

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.smarthome.MainActivity
import com.example.smarthome.R

enum class AlertKind { GAS, RAIN, MOTION }

/** Побічні ефекти тривог (вібрація, системні сповіщення). Абстракція потрібна для unit-тестів. */
interface AlertHandler {
    fun vibrateMotion()
    fun notify(kind: AlertKind)
}

object NoOpAlertHandler : AlertHandler {
    override fun vibrateMotion() = Unit
    override fun notify(kind: AlertKind) = Unit
}

class AndroidAlertHandler(context: Context) : AlertHandler {
    private val appContext = context.applicationContext

    init {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                appContext.getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_HIGH,
            )
            appContext.getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }

    /** Патерн 0, 500, 200, 500, 200, 500 мс. */
    @Suppress("DEPRECATION")
    override fun vibrateMotion() {
        try {
            val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                appContext.getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (vibrator == null || !vibrator.hasVibrator()) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createWaveform(MOTION_PATTERN, -1))
            } else {
                vibrator.vibrate(MOTION_PATTERN, -1)
            }
        } catch (e: SecurityException) {
            AppLog.w(TAG, "Немає дозволу VIBRATE", e)
        }
    }

    override fun notify(kind: AlertKind) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return
        val textRes = when (kind) {
            AlertKind.GAS -> R.string.alert_gas
            AlertKind.RAIN -> R.string.alert_rain
            AlertKind.MOTION -> R.string.alert_motion
        }
        val intent = PendingIntent.getActivity(
            appContext,
            0,
            Intent(appContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle(appContext.getString(R.string.app_name))
            .setContentText(appContext.getString(textRes))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(intent)
            .build()
        try {
            NotificationManagerCompat.from(appContext).notify(kind.ordinal + 1, notification)
        } catch (e: SecurityException) {
            AppLog.w(TAG, "Сповіщення заблоковано", e)
        }
    }

    private companion object {
        const val TAG = "AlertHandler"
        const val CHANNEL_ID = "alerts"
        val MOTION_PATTERN = longArrayOf(0, 500, 200, 500, 200, 500)
    }
}
