package com.coconut.policy

import android.content.Context
import android.net.VpnService
import com.coconut.data.AppDatabase
import com.coconut.data.DnsConfigurationEntity
import com.coconut.data.SecurityAuditEventEntity
import com.coconut.dns.CoconutVpnService
import com.coconut.dns.DnsScheduleManager
import com.coconut.sync.SyncManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class VpnRuntimeState {
    DISABLED,
    STARTING,
    RUNNING,
    PROTECTED,
    DEGRADED,
    REVOKED,
    RECOVERING,
    FAILED
}

enum class ActiveDnsProfileMode {
    FREE_TIME,
    FOCUS,
    NIGHT,
    QUARANTINE
}

data class PolicyDecision(
    val effectiveDnsDesired: Boolean,
    val canUserDisableManual: Boolean,
    val isMandatory: Boolean,
    val triggerReasons: List<String>
)

class LemonPolicyCoordinator(private val context: Context) {

    private val appContext = context.applicationContext
    private val db = AppDatabase.get(appContext)
    private val configDao = db.dnsConfigurationDao()
    private val auditDao = db.securityAuditDao()
    private val scheduleManager = DnsScheduleManager(appContext)
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val reconcileMutex = Mutex()

    private val _vpnRuntimeState = MutableStateFlow(VpnRuntimeState.DISABLED)
    val vpnRuntimeState: StateFlow<VpnRuntimeState> = _vpnRuntimeState.asStateFlow()

    private val _effectiveDnsDesired = MutableStateFlow(false)
    val effectiveDnsDesired: StateFlow<Boolean> = _effectiveDnsDesired.asStateFlow()

    private val _manualDnsPreference = MutableStateFlow(false)
    val manualDnsPreference: StateFlow<Boolean> = _manualDnsPreference.asStateFlow()

    private val _manualDnsConfirmed = MutableStateFlow(true)
    val manualDnsConfirmed: StateFlow<Boolean> = _manualDnsConfirmed.asStateFlow()

    private val _activeProfileMode = MutableStateFlow(ActiveDnsProfileMode.FREE_TIME)
    val activeProfileMode: StateFlow<ActiveDnsProfileMode> = _activeProfileMode.asStateFlow()

    private val _effectiveSafeSearch = MutableStateFlow(false)
    val effectiveSafeSearch: StateFlow<Boolean> = _effectiveSafeSearch.asStateFlow()

    private val _effectiveYoutubeRestricted = MutableStateFlow(false)
    val effectiveYoutubeRestricted: StateFlow<Boolean> = _effectiveYoutubeRestricted.asStateFlow()

    private val _effectiveBlockYoutubeShorts = MutableStateFlow(false)
    val effectiveBlockYoutubeShorts: StateFlow<Boolean> = _effectiveBlockYoutubeShorts.asStateFlow()

    private val _lastVerifiedEpochMillis = MutableStateFlow(0L)
    val lastVerifiedEpochMillis: StateFlow<Long> = _lastVerifiedEpochMillis.asStateFlow()

    private var recoveryAttempts = 0
    private val maxRecoveryAttempts = 3

    companion object {
        @Volatile
        private var INSTANCE: LemonPolicyCoordinator? = null

        fun getInstance(context: Context): LemonPolicyCoordinator {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: LemonPolicyCoordinator(context).also { INSTANCE = it }
            }
        }

        fun evaluatePolicy(
            manualDnsEnabled: Boolean,
            nightScheduleActive: Boolean,
            quarantineActive: Boolean,
            focusActive: Boolean = false
        ): PolicyDecision {
            val mandatory = nightScheduleActive || quarantineActive || focusActive
            val desired = manualDnsEnabled || mandatory
            val canDisable = !mandatory
            val reasons = mutableListOf<String>()
            if (manualDnsEnabled) reasons.add("MANUAL")
            if (nightScheduleActive) reasons.add("NIGHT_SCHEDULE")
            if (focusActive) reasons.add("FOCUS")
            if (quarantineActive) reasons.add("QUARANTINE")
            return PolicyDecision(
                effectiveDnsDesired = desired,
                canUserDisableManual = canDisable,
                isMandatory = mandatory,
                triggerReasons = reasons
            )
        }
    }

    init {
        scope.launch {
            configDao.getConfigurationFlow().collect { config ->
                if (config != null) {
                    _manualDnsPreference.value = config.manualDnsEnabled
                    _manualDnsConfirmed.value = config.manualDnsConfirmed
                }
            }
        }
    }

    suspend fun confirmManualDnsPreference(keepAlwaysOn: Boolean) = withContext(Dispatchers.IO) {
        configDao.confirmManualDnsPreference(keepAlwaysOn)
        _manualDnsPreference.value = keepAlwaysOn
        _manualDnsConfirmed.value = true
        configDao.getConfiguration()?.let { SyncManager.getInstance(appContext).enqueueDnsConfig(it) }
        reconcile("manual_preference_confirmed")
    }

    suspend fun isNightScheduleActive(): Boolean {
        return scheduleManager.isConfiguredWindowActive()
    }

    suspend fun reconcile(reason: String): VpnRuntimeState = withContext(Dispatchers.IO) {
        reconcileMutex.withLock {
            val config = configDao.getConfiguration() ?: DnsConfigurationEntity().also {
                configDao.insertOrUpdate(it)
            }
            val manualEnabled = config.manualDnsEnabled
            _manualDnsPreference.value = manualEnabled

            val nightActive = isNightScheduleActive()
            val quarantineActive = QuarantineManager.getInstance(appContext).isQuarantineActive.value
            val focusActive = FocusModeManager.getInstance(appContext).isFocusActive.value
            val isStrictWindow = nightActive || quarantineActive || focusActive

            // SafeSearch, YouTube Restricted, and YouTube Shorts blocking are ALWAYS forced ON during Focus Mode, Night Lock, or Quarantine
            _effectiveSafeSearch.value = config.safeSearchEnabled || isStrictWindow
            _effectiveYoutubeRestricted.value = config.youtubeRestrictedEnabled || isStrictWindow
            _effectiveBlockYoutubeShorts.value = config.blockYoutubeShorts || isStrictWindow

            // Priority order guarantees NO loophole when Focus Mode expires during Night Lock (e.g. 11:30 PM)
            _activeProfileMode.value = when {
                quarantineActive -> ActiveDnsProfileMode.QUARANTINE
                nightActive -> ActiveDnsProfileMode.NIGHT
                focusActive -> ActiveDnsProfileMode.FOCUS
                else -> ActiveDnsProfileMode.FREE_TIME
            }

            val decision = evaluatePolicy(manualEnabled, nightActive, quarantineActive, focusActive)
            val desired = decision.effectiveDnsDesired
            _effectiveDnsDesired.value = desired

            if (desired) {
                val prepareIntent = VpnService.prepare(appContext)
                if (prepareIntent != null) {
                    val wasRevoked = _vpnRuntimeState.value == VpnRuntimeState.REVOKED
                    _vpnRuntimeState.value = VpnRuntimeState.REVOKED
                    if (!wasRevoked && reason != "sync_snapshot" && reason != "tailscale_connect") {
                        LemonNotificationManager.notifyVpnRevoked(appContext)
                    }
                    return@withLock VpnRuntimeState.REVOKED
                }

                // Ground-truth check: NEVER get stuck in STARTING / RUNNING / REVOKED when the tunnel isn't actually up!
                val actuallyRunning = CoconutVpnService.isVpnRunning.value
                val forceStart = reason == "manual_user_toggle" ||
                    reason == "tailscale_disconnected" ||
                    reason == "tailscale_sync_restore"
                if (actuallyRunning) {
                    _vpnRuntimeState.value = VpnRuntimeState.PROTECTED
                } else if (forceStart || _vpnRuntimeState.value != VpnRuntimeState.STARTING) {
                    _vpnRuntimeState.value = VpnRuntimeState.STARTING
                    CoconutVpnService.start(appContext)
                }
            } else {
                if (_vpnRuntimeState.value != VpnRuntimeState.DISABLED || CoconutVpnService.isVpnRunning.value) {
                    CoconutVpnService.stop(appContext)
                    _vpnRuntimeState.value = VpnRuntimeState.DISABLED
                    recoveryAttempts = 0
                }
            }

            _vpnRuntimeState.value
        }
    }

    suspend fun setManualDnsPreference(enabled: Boolean): Boolean = withContext(Dispatchers.IO) {
        val nightActive = isNightScheduleActive()
        val quarantineActive = QuarantineManager.getInstance(appContext).isQuarantineActive.value
        val focusActive = FocusModeManager.getInstance(appContext).isFocusActive.value

        val decision = evaluatePolicy(enabled, nightActive, quarantineActive, focusActive)
        if (!enabled && !decision.canUserDisableManual) {
            return@withContext false
        }

        configDao.setManualDnsEnabled(enabled)
        _manualDnsPreference.value = enabled
        configDao.getConfiguration()?.let { SyncManager.getInstance(appContext).enqueueDnsConfig(it) }
        reconcile("manual_user_toggle")
        true
    }

    fun onServiceStarted() {
        if (_vpnRuntimeState.value != VpnRuntimeState.PROTECTED) {
            _vpnRuntimeState.value = VpnRuntimeState.RUNNING
        }
    }

    fun onTunnelEstablished() {
        _vpnRuntimeState.value = VpnRuntimeState.PROTECTED
        _lastVerifiedEpochMillis.value = System.currentTimeMillis()
        recoveryAttempts = 0
        LemonNotificationManager.notifyVpnRecovered(appContext)
    }

    fun onServiceRevoked() {
        // When the user activates Tailscale VPN to sync, Android cleanly revokes Lemon's VpnService.
        // Record the event without aggressively fighting Tailscale for the VPN slot.
        _vpnRuntimeState.value = VpnRuntimeState.REVOKED
        recoveryAttempts = 0

        scope.launch {
            auditDao.insert(
                SecurityAuditEventEntity(
                    eventType = "VPN_REVOKED",
                    target = "Lemon",
                    details = "Android VpnService.onRevoke() triggered (Tailscale or system VPN switch).",
                    severity = "INFO"
                )
            )
            // Wait briefly for Tailscale tunnel handshake before triggering instant sync
            delay(400L)
            if (com.coconut.sync.SyncWorker.isTailscaleConnected(appContext)) {
                SyncManager.getInstance(appContext).syncNow()
            }
        }
    }

    fun onServiceStoppedUnexpectedly() {
        if (!_effectiveDnsDesired.value) {
            _vpnRuntimeState.value = VpnRuntimeState.DISABLED
            return
        }
        if (_vpnRuntimeState.value == VpnRuntimeState.REVOKED) {
            return
        }
        if (recoveryAttempts < maxRecoveryAttempts) {
            recoveryAttempts++
            _vpnRuntimeState.value = VpnRuntimeState.RECOVERING
            scope.launch {
                val backoffMs = (1000L * (1 shl (recoveryAttempts - 1)))
                delay(backoffMs)
                if (_effectiveDnsDesired.value && _vpnRuntimeState.value == VpnRuntimeState.RECOVERING) {
                    CoconutVpnService.start(appContext)
                }
            }
        } else {
            _vpnRuntimeState.value = VpnRuntimeState.FAILED
        }
    }

    fun onServiceStoppedCleanly() {
        if (!_effectiveDnsDesired.value) {
            _vpnRuntimeState.value = VpnRuntimeState.DISABLED
        }
    }
}
