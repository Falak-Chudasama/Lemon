package com.coconut

import android.app.Application
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.work.WorkManager
import com.coconut.data.AppDatabase
import com.coconut.data.CoconutRepository
import com.coconut.policy.FocusModeManager
import com.coconut.policy.LemonNotificationManager
import com.coconut.policy.LemonPolicyCoordinator
import com.coconut.policy.QuarantineManager
import com.coconut.sync.SyncManager
import com.coconut.sync.SyncWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

class CoconutApplication : Application() {
    val database: AppDatabase by lazy { AppDatabase.get(this) }
    val repository: CoconutRepository by lazy { CoconutRepository(this) }
    val syncManager: SyncManager by lazy { SyncManager.getInstance(this) }

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var debounceSyncJob: Job? = null
    private val activeVpnNetworks = ConcurrentHashMap.newKeySet<Network>()
    @Volatile private var lastResumeSyncAtMs = 0L

    fun triggerInstantSync(delayMs: Long = 300L, respectCooldown: Boolean = false) {
        if (respectCooldown) {
            val now = System.currentTimeMillis()
            if (now - lastResumeSyncAtMs < 15_000L) return
            lastResumeSyncAtMs = now
        }
        debounceSyncJob?.cancel()
        debounceSyncJob = appScope.launch {
            if (delayMs > 0L) delay(delayMs)
            syncManager.syncNow()
        }
    }

    private fun registerNetworkCallbacks() {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                val caps = cm.getNetworkCapabilities(network)
                if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true) {
                    if (activeVpnNetworks.add(network)) {
                        triggerInstantSync(delayMs = 900L)
                    }
                }
            }

            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                    // Only fire ONCE on VPN connect transition (Cherry-parity; avoids signal-spam!)
                    if (activeVpnNetworks.add(network)) {
                        triggerInstantSync(delayMs = 700L)
                    }
                } else {
                    activeVpnNetworks.remove(network)
                }
            }

            override fun onLost(network: Network) {
                val removed = activeVpnNetworks.remove(network)
                if (removed && activeVpnNetworks.isEmpty()) {
                    syncManager.prefs.setSyncState(connected = false, status = "Tailscale disconnected")
                }
            }
        }
        runCatching { cm.registerDefaultNetworkCallback(callback) }
        // Explicitly watch VPN transport (Tailscale often does not advertise NET_CAPABILITY_INTERNET)
        runCatching {
            val vpnRequest = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_VPN)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                .build()
            cm.registerNetworkCallback(vpnRequest, callback)
        }
    }

    override fun onCreate() {
        super.onCreate()

        LemonNotificationManager.initializeChannels(this)

        // Cherry-parity Tailscale sync listeners
        SyncWorker.schedulePeriodic(this)
        registerNetworkCallbacks()

        appScope.launch {
            FocusModeManager.getInstance(this@CoconutApplication)
            QuarantineManager.getInstance(this@CoconutApplication).reconcile()
            LemonPolicyCoordinator.getInstance(this@CoconutApplication).reconcile("application_start")
            syncManager.syncNow()
        }

        try {
            WorkManager.getInstance(this).cancelUniqueWork("coconut_policy_reconciliation")
        } catch (_: Exception) {}
    }
}
