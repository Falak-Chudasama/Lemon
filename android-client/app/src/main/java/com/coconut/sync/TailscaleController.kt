package com.coconut.sync

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.coconut.dns.CoconutVpnService

/**
 * Controls the official Tailscale Android client (com.tailscale.ipn) via its exported
 * automation broadcast intents (IPNReceiver: CONNECT_VPN / DISCONNECT_VPN).
 *
 * Note: Android allows only one active VpnService per user profile at a time.
 * Connecting Tailscale cleanly pauses Lemon's local DNS VPN, and disconnecting Tailscale
 * allows Lemon to immediately restore DNS filtering.
 */
object TailscaleController {
    const val TAILSCALE_PACKAGE = "com.tailscale.ipn"
    private const val TAILSCALE_RECEIVER = "com.tailscale.ipn.IPNReceiver"
    const val ACTION_CONNECT_VPN = "com.tailscale.ipn.CONNECT_VPN"
    const val ACTION_DISCONNECT_VPN = "com.tailscale.ipn.DISCONNECT_VPN"

    fun isInstalled(context: Context): Boolean {
        return runCatching {
            context.packageManager.getPackageInfo(TAILSCALE_PACKAGE, 0)
            true
        }.getOrDefault(false)
    }

    /**
     * Returns true when a VPN transport OTHER than Lemon's local DNS VPN is active
     * (in practice Tailscale when toggling from Lemon).
     */
    fun isExternalVpnActive(context: Context): Boolean {
        if (CoconutVpnService.isVpnRunning.value) return false
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        @Suppress("DEPRECATION")
        return cm.allNetworks.any { net ->
            cm.getNetworkCapabilities(net)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
        }
    }

    fun connect(context: Context): Boolean {
        if (!isInstalled(context)) return false
        return sendAction(context, ACTION_CONNECT_VPN)
    }

    fun disconnect(context: Context): Boolean {
        if (!isInstalled(context)) return false
        return sendAction(context, ACTION_DISCONNECT_VPN)
    }

    fun openApp(context: Context): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage(TAILSCALE_PACKAGE) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    private fun sendAction(context: Context, action: String): Boolean {
        return runCatching {
            val intent = Intent(action).apply {
                setPackage(TAILSCALE_PACKAGE)
                component = ComponentName(TAILSCALE_PACKAGE, TAILSCALE_RECEIVER)
                addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
            }
            context.sendBroadcast(intent)
            true
        }.getOrDefault(false)
    }
}
