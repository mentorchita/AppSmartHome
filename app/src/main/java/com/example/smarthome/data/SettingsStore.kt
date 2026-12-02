package com.example.smarthome.data

import android.content.Context
import android.content.SharedPreferences
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.example.smarthome.protocol.DeviceLimits
import com.example.smarthome.transport.TransportType
import com.example.smarthome.util.AppLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

data class UserSettings(
    val transport: TransportType = TransportType.BLE,
    val bleAddress: String? = null,
    val bleName: String? = null,
    val wifiHost: String? = null,
    val wifiPort: Int = DeviceLimits.DEFAULT_TCP_PORT,
    val autoConnect: Boolean = false,
)

interface SettingsStore {
    val settings: Flow<UserSettings>
    suspend fun setTransport(type: TransportType)
    suspend fun setLastBle(address: String, name: String?)
    suspend fun setLastWifi(host: String, port: Int)
    suspend fun setAutoConnect(enabled: Boolean)

    /** Токен зберігається окремо — у шифрованому сховищі. */
    suspend fun getToken(): String
    suspend fun setToken(token: String)
}

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

class DataStoreSettingsStore(context: Context) : SettingsStore {
    private val appContext = context.applicationContext
    private val store get() = appContext.settingsDataStore

    private val securePrefs: SharedPreferences? by lazy {
        try {
            val masterKey = MasterKey.Builder(appContext)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                appContext,
                SECURE_FILE,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        } catch (e: Exception) {
            // Keystore може бути недоступним (збій TEE, зміна блокування екрана): працюємо без збереження токена.
            AppLog.e(TAG, "Шифроване сховище недоступне", e)
            null
        }
    }

    override val settings: Flow<UserSettings> = store.data.map { p ->
        UserSettings(
            transport = p[KEY_TRANSPORT]?.let { runCatching { TransportType.valueOf(it) }.getOrNull() }
                ?: TransportType.BLE,
            bleAddress = p[KEY_BLE_ADDRESS],
            bleName = p[KEY_BLE_NAME],
            wifiHost = p[KEY_WIFI_HOST],
            wifiPort = p[KEY_WIFI_PORT] ?: DeviceLimits.DEFAULT_TCP_PORT,
            autoConnect = p[KEY_AUTO_CONNECT] ?: false,
        )
    }

    override suspend fun setTransport(type: TransportType) {
        store.edit { it[KEY_TRANSPORT] = type.name }
    }

    override suspend fun setLastBle(address: String, name: String?) {
        store.edit {
            it[KEY_BLE_ADDRESS] = address
            if (name != null) it[KEY_BLE_NAME] = name else it.remove(KEY_BLE_NAME)
        }
    }

    override suspend fun setLastWifi(host: String, port: Int) {
        store.edit {
            it[KEY_WIFI_HOST] = host
            it[KEY_WIFI_PORT] = port
        }
    }

    override suspend fun setAutoConnect(enabled: Boolean) {
        store.edit { it[KEY_AUTO_CONNECT] = enabled }
    }

    override suspend fun getToken(): String = withContext(Dispatchers.IO) {
        securePrefs?.getString(KEY_TOKEN, "") ?: ""
    }

    override suspend fun setToken(token: String) {
        withContext(Dispatchers.IO) {
            securePrefs?.edit()?.putString(KEY_TOKEN, token)?.apply()
        }
    }

    private companion object {
        const val TAG = "SettingsStore"
        const val SECURE_FILE = "secure_settings"
        const val KEY_TOKEN = "wifi_token"
        val KEY_TRANSPORT = stringPreferencesKey("transport")
        val KEY_BLE_ADDRESS = stringPreferencesKey("ble_address")
        val KEY_BLE_NAME = stringPreferencesKey("ble_name")
        val KEY_WIFI_HOST = stringPreferencesKey("wifi_host")
        val KEY_WIFI_PORT = intPreferencesKey("wifi_port")
        val KEY_AUTO_CONNECT = booleanPreferencesKey("auto_connect")
    }
}
