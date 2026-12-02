package com.example.smarthome.transport.wifi

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import com.example.smarthome.util.AppLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

data class WifiDevice(val name: String, val host: String, val port: Int)

interface WifiDiscovering {
    val devices: StateFlow<List<WifiDevice>>
    val discovering: StateFlow<Boolean>
    fun start(scope: CoroutineScope)
    fun stop()
}

/** Пошук `_smarthome._tcp` через NsdManager. Резолв виконується послідовно (обмеження NSD). */
class WifiDiscovery(context: Context) : WifiDiscovering {
    private val appContext = context.applicationContext
    private val nsd = appContext.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val _devices = MutableStateFlow<List<WifiDevice>>(emptyList())
    private val _discovering = MutableStateFlow(false)

    private var listener: NsdManager.DiscoveryListener? = null
    private var multicastLock: WifiManager.MulticastLock? = null
    private var resolveQueue: Channel<NsdServiceInfo>? = null
    private var resolveJob: Job? = null
    private var stopJob: Job? = null

    override val devices: StateFlow<List<WifiDevice>> = _devices.asStateFlow()
    override val discovering: StateFlow<Boolean> = _discovering.asStateFlow()

    override fun start(scope: CoroutineScope) {
        if (listener != null) return
        _devices.value = emptyList()
        acquireMulticast()

        val queue = Channel<NsdServiceInfo>(Channel.UNLIMITED)
        resolveQueue = queue
        resolveJob = scope.launch {
            for (info in queue) {
                val device = resolve(info) ?: continue
                _devices.update { list -> list.filterNot { it.name == device.name } + device }
            }
        }

        val l = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) {
                _discovering.value = true
            }

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                queue.trySend(serviceInfo)
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                _devices.update { list -> list.filterNot { it.name == serviceInfo.serviceName } }
            }

            override fun onDiscoveryStopped(serviceType: String) {
                _discovering.value = false
            }

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                AppLog.e(TAG, "NSD: не вдалося почати пошук, код $errorCode")
                _discovering.value = false
                listener = null
                release()
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                AppLog.w(TAG, "NSD: не вдалося зупинити пошук, код $errorCode")
            }
        }
        listener = l
        try {
            nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, l)
        } catch (e: IllegalArgumentException) {
            AppLog.e(TAG, "NSD: discoverServices", e)
            listener = null
            release()
            return
        }
        stopJob?.cancel()
        stopJob = scope.launch {
            delay(DISCOVERY_TIMEOUT_MS)
            stop()
        }
    }

    override fun stop() {
        stopJob?.cancel()
        stopJob = null
        val l = listener
        listener = null
        if (l != null) {
            try {
                nsd.stopServiceDiscovery(l)
            } catch (e: IllegalArgumentException) {
                AppLog.w(TAG, "NSD: слухач уже зупинено", e)
            }
        }
        _discovering.value = false
        release()
    }

    private fun release() {
        resolveJob?.cancel()
        resolveJob = null
        resolveQueue?.close()
        resolveQueue = null
        multicastLock?.let { if (it.isHeld) it.release() }
        multicastLock = null
    }

    private fun acquireMulticast() {
        val wifi = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return
        try {
            multicastLock = wifi.createMulticastLock("smarthome-mdns").apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (e: SecurityException) {
            AppLog.w(TAG, "Немає CHANGE_WIFI_MULTICAST_STATE", e)
        }
    }

    @Suppress("DEPRECATION")
    private suspend fun resolve(info: NsdServiceInfo): WifiDevice? =
        withTimeoutOrNull(RESOLVE_TIMEOUT_MS) {
            suspendCancellableCoroutine<WifiDevice?> { cont ->
                try {
                    nsd.resolveService(
                        info,
                        object : NsdManager.ResolveListener {
                            override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                                AppLog.w(TAG, "NSD: резолв не вдався, код $errorCode")
                                if (cont.isActive) cont.resume(null)
                            }

                            override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                                val host = serviceInfo.host?.hostAddress
                                if (cont.isActive) {
                                    cont.resume(
                                        if (host == null) null
                                        else WifiDevice(serviceInfo.serviceName, host, serviceInfo.port),
                                    )
                                }
                            }
                        },
                    )
                } catch (e: IllegalArgumentException) {
                    if (cont.isActive) cont.resume(null)
                }
            }
        }

    private companion object {
        const val TAG = "WifiDiscovery"
        const val SERVICE_TYPE = "_smarthome._tcp"
        const val DISCOVERY_TIMEOUT_MS = 20_000L
        const val RESOLVE_TIMEOUT_MS = 5_000L
    }
}
