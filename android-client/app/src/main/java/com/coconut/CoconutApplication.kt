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
    private val activeTailscaleNetworks = ConcurrentHashMap.newKeySet<Network>()
    @Volatile private var lastResumeSyncAtMs = 0L

    fun triggerInstantSync(delayMs: Long = 300L, respectCooldown: Boolean = false) {
        if (respectCooldown) {
            val now = System.currentTimeMillis()
            if (now - lastResumeSyncAtMs < 10_000L) return
            lastResumeSyncAtMs = now
        }
        debounceSyncJob?.cancel()
        debounceSyncJob = appScope.launch {
            if (delayMs > 0L) delay(delayMs)
            if (!SyncWorker.isTailscaleUrl(syncManager.prefs.serverUrl.value) ||
                SyncWorker.isTailscaleConnected(this@CoconutApplication)
            ) {
                syncManager.syncNow()
            } else {
                syncManager.prefs.setSyncState(connected = false, status = "Tailscale disconnected")
            }
        }
    }

    private fun isLemonLocalVpn(cm: ConnectivityManager, network: Network): Boolean {
        val lp = cm.getLinkProperties(network) ?: return false
        return lp.linkAddresses.any { la ->
            val ip = la.address?.hostAddress
            ip == "10.255.0.1" || ip == "fd00::1"
        }
    }

    private fun registerNetworkCallbacks() {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                val caps = cm.getNetworkCapabilities(network)
                if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true &&
                    !isLemonLocalVpn(cm, network)
                ) {
                    if (activeTailscaleNetworks.add(network)) {
                        triggerInstantSync(delayMs = 400L)
                        SyncWorker.enqueueImmediate(this@CoconutApplication, syncManager.prefs.serverUrl.value)
                    }
                }
            }

            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                    !isLemonLocalVpn(cm, network)
                ) {
                    if (activeTailscaleNetworks.add(network)) {
                        triggerInstantSync(delayMs = 400L)
                        SyncWorker.enqueueImmediate(this@CoconutApplication, syncManager.prefs.serverUrl.value)
                    }
                } else {
                    activeTailscaleNetworks.remove(network)
                }
            }

            override fun onLost(network: Network) {
                val removed = activeTailscaleNetworks.remove(network)
                if (removed && activeTailscaleNetworks.isEmpty()) {
                    syncManager.prefs.setSyncState(connected = false, status = "Tailscale disconnected")
                    SyncWorker.enqueueWhenTailscaleConnected(this@CoconutApplication, syncManager.prefs.serverUrl.value)
                }
            }
        }
        runCatching { cm.registerDefaultNetworkCallback(callback) }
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

        SyncWorker.schedulePeriodic(this)
        SyncWorker.enqueueWhenTailscaleConnected(this, syncManager.prefs.serverUrl.value)
        registerNetworkCallbacks()

        appScope.launch {
            FocusModeManager.getInstance(this@CoconutApplication)
            QuarantineManager.getInstance(this@CoconutApplication).reconcile()
            LemonPolicyCoordinator.getInstance(this@CoconutApplication).reconcile("application_start")
            if (!SyncWorker.isTailscaleUrl(syncManager.prefs.serverUrl.value) ||
                SyncWorker.isTailscaleConnected(this@CoconutApplication)
            ) {
                syncManager.syncNow()
            }
        }

        try {
            WorkManager.getInstance(this).cancelUniqueWork("coconut_policy_reconciliation")
        } catch (_: Exception) {}
    }
}
