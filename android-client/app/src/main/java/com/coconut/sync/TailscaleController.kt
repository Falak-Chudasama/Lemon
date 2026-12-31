package com.coconut.sync

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import com.coconut.dns.CoconutVpnService

/**
 * Controls the official Tailscale Android client (com.tailscale.ipn).
 *
 * Uses Tailscale's exported transparent trampoline Activity (`AutomationActivity`) FIRST,
 * because modern Android (12–16) / Samsung One UI reliably wakes a stopped app via Activity
 * launch, whereas background broadcasts to IPNReceiver are frequently dropped.
 * Falls back to `IPNReceiver` broadcast on older Tailscale versions that lack AutomationActivity.
 *
 * Android allows only one active VpnService per user profile at a time.
 */
object TailscaleController {
    const val TAILSCALE_PACKAGE = "com.tailscale.ipn"
    private const val TAILSCALE_AUTOMATION_ACTIVITY = "com.tailscale.ipn.AutomationActivity"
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
     * Exact Tailscale tunnel detection (matches Cherry's SyncWorker).
     * Never falsely reports Lemon's own local DNS TUN (10.255.0.1 / fd00::1) as Tailscale.
     */
    fun isTailscaleVpnActive(context: Context): Boolean {
        if (CoconutVpnService.isVpnRunning.value) return false
        return SyncWorker.isTailscaleConnected(context)
    }

    /** Kept as alias for callers referencing external VPN check. */
    fun isExternalVpnActive(context: Context): Boolean = isTailscaleVpnActive(context)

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
        // 1. Primary: Tailscale's transparent AutomationActivity trampoline (wakes stopped app on Android 12–16 / One UI)
        val launchedActivity = runCatching {
            val activityIntent = Intent(action).apply {
                setPackage(TAILSCALE_PACKAGE)
                component = ComponentName(TAILSCALE_PACKAGE, TAILSCALE_AUTOMATION_ACTIVITY)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            }
            context.startActivity(activityIntent)
            true
        }.getOrDefault(false)
        if (launchedActivity) return true

        // 2. Fallback: Legacy IPNReceiver broadcast for older Tailscale builds
        return runCatching {
            val broadcastIntent = Intent(action).apply {
                setPackage(TAILSCALE_PACKAGE)
                component = ComponentName(TAILSCALE_PACKAGE, TAILSCALE_RECEIVER)
                addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
            }
            context.sendBroadcast(broadcastIntent)
            true
        }.getOrDefault(false)
    }
}
