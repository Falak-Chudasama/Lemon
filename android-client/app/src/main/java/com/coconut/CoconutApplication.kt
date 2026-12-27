package com.coconut

import android.app.Activity
import android.app.Application
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Bundle
import androidx.work.WorkManager
import com.coconut.data.AppDatabase
import com.coconut.data.CoconutRepository
import com.coconut.policy.FocusModeManager
import com.coconut.policy.LemonNotificationManager
import com.coconut.policy.LemonPolicyCoordinator
import com.coconut.policy.QuarantineManager
import com.coconut.security.AppLockManager
import com.coconut.sync.SyncManager
import com.coconut.sync.SyncWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class CoconutApplication : Application() {
    val database: AppDatabase by lazy { AppDatabase.get(this) }
    val repository: CoconutRepository by lazy { CoconutRepository(this) }
    val syncManager: SyncManager by lazy { SyncManager.getInstance(this) }

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var debounceSyncJob: Job? = null

    fun triggerInstantSync(delayMs: Long = 300L) {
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
                triggerInstantSync(delayMs = 900L)
            }

            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                    triggerInstantSync(delayMs = 700L)
                }
            }

            override fun onLost(network: Network) {
                triggerInstantSync(delayMs = 600L)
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

        // Lifecycle-aware App Lock: lock session whenever Lemon leaves the foreground
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            private var startedActivityCount = 0
            private var isChangingConfigurations = false

            override fun onActivityStarted(activity: Activity) {
                startedActivityCount++
            }

            override fun onActivityStopped(activity: Activity) {
                isChangingConfigurations = activity.isChangingConfigurations
                startedActivityCount--
                if (startedActivityCount <= 0 && !isChangingConfigurations) {
                    AppLockManager.lockSession()
                }
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityResumed(activity: Activity) {
                triggerInstantSync(delayMs = 200L)
            }
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })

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
