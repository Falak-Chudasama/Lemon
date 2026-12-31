package com.coconut.ui

import android.app.Application
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.coconut.data.AppCategoryOverrideEntity
import com.coconut.data.CoconutRepository
import com.coconut.data.DnsConfigurationEntity
import com.coconut.data.DnsScheduleEntity
import com.coconut.data.DnsServerEntity
import com.coconut.data.DomainChangeRequestEntity
import com.coconut.data.DomainRuleEntity
import com.coconut.data.SnappedAppEntity
import com.coconut.data.StrictModeConfigEntity
import com.coconut.dns.CoconutVpnService
import com.coconut.dns.DnsScheduleManager
import com.coconut.dns.DnsServerTelemetry
import com.coconut.policy.ActiveDnsProfileMode
import com.coconut.policy.FocusModeManager
import com.coconut.policy.LemonPolicyCoordinator
import com.coconut.policy.QuarantineManager
import com.coconut.policy.VpnRuntimeState
import com.coconut.security.AppLockManager
import com.coconut.security.BiometricHelper
import com.coconut.service.SnapAccessibilityService
import com.coconut.sync.SyncManager
import com.coconut.sync.SyncWorker
import com.coconut.sync.TailscaleController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class NavigationTab {
    SNAP,
    DNS,
    SETTINGS
}

enum class AppLoadingState {
    INITIAL_LOADING,
    LOADING,
    LOADED,
    EMPTY,
    ERROR,
    REFRESHING
}

data class InstalledApp(
    val packageName: String,
    val label: String,
    val category: String,
    val isSystemApp: Boolean
)

data class MainUiState(
    val selectedTab: NavigationTab = NavigationTab.SNAP,
    val appLoadingState: AppLoadingState = AppLoadingState.INITIAL_LOADING,
    val appLoadingError: String? = null,
    val isSessionUnlocked: Boolean = false,
    val isAppLockEnabled: Boolean = true,
    val isAccessibilityGranted: Boolean = false,
    val isVpnRunning: Boolean = false,
    val vpnRuntimeState: VpnRuntimeState = VpnRuntimeState.DISABLED,
    val effectiveDnsDesired: Boolean = false,
    val manualDnsPreference: Boolean = false,
    val manualDnsConfirmed: Boolean = true,
    val isVpnPrepared: Boolean = false,
    val isExactAlarmPermitted: Boolean = true,
    val isStrictModeActive: Boolean = false,
    // Quarantine State
    val isQuarantineActive: Boolean = false,
    val quarantineRemainingSeconds: Long = 0L,
    val quarantinedPackages: Set<String> = emptySet(),
    // Focus Mode State
    val isFocusActive: Boolean = false,
    val focusRemainingSeconds: Long = 0L,
    val focusLabel: String = "Deep Focus",
    val activeDnsMode: ActiveDnsProfileMode = ActiveDnsProfileMode.FREE_TIME,
    val effectiveSafeSearch: Boolean = false,
    val effectiveYoutubeRestricted: Boolean = false,
    val effectiveBlockYoutubeShorts: Boolean = false,
    // Tailscale VPN Control State
    val isTailscaleInstalled: Boolean = false,
    val isTailscaleVpnActive: Boolean = false,
    val isSwitchingTailscale: Boolean = false,
    // Multi-DNS State
    val dnsServers: List<DnsServerEntity> = emptyList(),
    val activeServerIds: Set<String> = emptySet(),
    val serverTelemetry: Map<String, DnsServerTelemetry> = emptyMap(),
    val blockedQueryCount: Long = 0L,
    val allowedQueryCount: Long = 0L,
    // Tailscale Sync State
    val serverUrl: String = com.coconut.sync.SyncPreferences.DEFAULT_SERVER_URL,
    val syncConnected: Boolean = false,
    val isSyncing: Boolean = false,
    val lastSyncStatus: String = "Never synced",
    val lastSyncAt: String? = null,
    val pendingSyncCount: Int = 0,
    val selectedSnapSegment: String = "Apps", // "Apps" | "Sites"
    val installedApps: List<InstalledApp> = emptyList(),
    val snappedApps: List<SnappedAppEntity> = emptyList(),
    val domainRules: List<DomainRuleEntity> = emptyList(),
    val pendingDomainRequests: List<DomainChangeRequestEntity> = emptyList(),
    val dnsSchedule: DnsScheduleEntity? = null,
    val isInsideNightSchedule: Boolean = false,
    val dnsConfig: DnsConfigurationEntity? = null,
    val strictModeConfig: StrictModeConfigEntity? = null,
    val categoryOverrides: Map<String, String> = emptyMap(),
    val searchQuery: String = "",
    val domainFilterQuery: String = "",
    val selectedRuleTab: String = "BLOCK", // "BLOCK" or "ALLOW"
    val isUpdatingBlocklist: Boolean = false,
    val blocklistStatus: String? = null,
    // Two-step Snap confirmation state
    val pendingSnapApp: InstalledApp? = null,
    val showSnapTypedSheet: Boolean = false,
    val typedSnapText: String = "",
    val bannerMessage: String? = null,
    val errorMessage: String? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    val repo = CoconutRepository(application)
    val themePreferences = ThemePreferences(application)
    private val pm = application.packageManager
    val coordinator = LemonPolicyCoordinator.getInstance(application)
    val quarantineManager = QuarantineManager.getInstance(application)
    val focusModeManager = FocusModeManager.getInstance(application)
    val syncManager = SyncManager.getInstance(application)

    private val _state = MutableStateFlow(MainUiState())
    val state: StateFlow<MainUiState> = _state.asStateFlow()

    init {
        observeData()
        refresh()
        loadInstalledApps(isInitial = true)
    }

    private fun observeData() {
        // App Lock session state
        viewModelScope.launch {
            AppLockManager.isSessionUnlocked.collect { unlocked ->
                _state.update {
                    it.copy(
                        isSessionUnlocked = unlocked,
                        isAppLockEnabled = repo.appLockManager.isAppLockEnabled
                    )
                }
            }
        }

        // VPN Runtime State & Policy Coordinator
        viewModelScope.launch {
            coordinator.vpnRuntimeState.collectLatest { runtimeState ->
                _state.update {
                    it.copy(
                        vpnRuntimeState = runtimeState,
                        isVpnRunning = runtimeState == VpnRuntimeState.PROTECTED || runtimeState == VpnRuntimeState.RUNNING
                    )
                }
            }
        }

        viewModelScope.launch {
            coordinator.effectiveDnsDesired.collectLatest { desired ->
                _state.update { it.copy(effectiveDnsDesired = desired) }
            }
        }

        viewModelScope.launch {
            coordinator.manualDnsPreference.collectLatest { manual ->
                _state.update { it.copy(manualDnsPreference = manual) }
            }
        }

        viewModelScope.launch {
            coordinator.manualDnsConfirmed.collectLatest { confirmed ->
                _state.update { it.copy(manualDnsConfirmed = confirmed) }
            }
        }

        // Quarantine active state & packages (countdown timer is observed directly in SnapScreen to avoid 1Hz full-app recomposition!)
        viewModelScope.launch {
            quarantineManager.isQuarantineActive.collectLatest { active ->
                _state.update { it.copy(isQuarantineActive = active) }
            }
        }

        viewModelScope.launch {
            quarantineManager.quarantinedPackages.collectLatest { pkgs ->
                _state.update { it.copy(quarantinedPackages = pkgs) }
            }
        }

        // Snapped apps
        viewModelScope.launch {
            repo.observeSnappedApps().collect { snapped ->
                _state.update { it.copy(snappedApps = snapped) }
            }
        }

        // Domain rules
        viewModelScope.launch {
            repo.observeDomainRules().collect { rules ->
                _state.update { it.copy(domainRules = rules) }
            }
        }

        // 30-Day pending requests
        viewModelScope.launch {
            repo.observePendingChangeRequests().collect { pending ->
                _state.update { it.copy(pendingDomainRequests = pending) }
            }
        }

        // Nightly DNS Schedule (FOREVER LOCKED to 11:00 PM – 6:00 AM, mandatory)
        viewModelScope.launch {
            repo.observeDnsSchedule().collect { schedule ->
                _state.update {
                    it.copy(
                        dnsSchedule = schedule,
                        isInsideNightSchedule = DnsScheduleManager.isInsidePermanentNightLock()
                    )
                }
            }
        }

        // DNS Config
        viewModelScope.launch {
            repo.observeDnsConfig().collect { config ->
                _state.update {
                    it.copy(
                        dnsConfig = config,
                        manualDnsPreference = config?.manualDnsEnabled ?: false
                    )
                }
            }
        }

        // Category Overrides
        viewModelScope.launch {
            repo.observeCategoryOverrides().collect { overrides ->
                val map = overrides.associate { it.packageName to it.category }
                _state.update { it.copy(categoryOverrides = map) }
                refreshAppCategories(map)
            }
        }

        // Strict Mode
        viewModelScope.launch {
            repo.observeStrictModeConfig().collect { strict ->
                _state.update {
                    it.copy(
                        strictModeConfig = strict,
                        isStrictModeActive = repo.strictModeManager.isStrictProtectionActive()
                    )
                }
            }
        }

        // Accessibility Service
        viewModelScope.launch {
            SnapAccessibilityService.isRunning.collect { running ->
                _state.update { it.copy(isAccessibilityGranted = running || repo.isAccessibilityPermissionGranted()) }
            }
        }

        // Blocklist updates
        viewModelScope.launch {
            repo.blocklistManager.isUpdating.collect { updating ->
                _state.update { it.copy(isUpdatingBlocklist = updating) }
            }
        }

        viewModelScope.launch {
            repo.blocklistManager.lastUpdateStatus.collect { status ->
                _state.update { it.copy(blocklistStatus = status) }
            }
        }

        // Active DNS Profile Mode & Effective SafeSearch / YouTube Restricted
        viewModelScope.launch {
            coordinator.activeProfileMode.collectLatest { mode ->
                _state.update { it.copy(activeDnsMode = mode) }
            }
        }
        viewModelScope.launch {
            coordinator.effectiveSafeSearch.collectLatest { on ->
                _state.update { it.copy(effectiveSafeSearch = on) }
            }
        }
        viewModelScope.launch {
            coordinator.effectiveYoutubeRestricted.collectLatest { on ->
                _state.update { it.copy(effectiveYoutubeRestricted = on) }
            }
        }
        viewModelScope.launch {
            coordinator.effectiveBlockYoutubeShorts.collectLatest { on ->
                _state.update { it.copy(effectiveBlockYoutubeShorts = on) }
            }
        }

        // Focus Mode active flag & label (countdown timer is observed directly in DnsScreen to avoid 1Hz full-app recomposition!)
        viewModelScope.launch {
            focusModeManager.isFocusActive.collectLatest { active ->
                _state.update { it.copy(isFocusActive = active) }
            }
        }
        viewModelScope.launch {
            focusModeManager.focusLabel.collectLatest { lbl ->
                _state.update { it.copy(focusLabel = lbl) }
            }
        }

        // Multi-DNS Servers & Live Telemetry
        viewModelScope.launch {
            repo.observeDnsServers().distinctUntilChanged().collectLatest { servers ->
                _state.update { it.copy(dnsServers = servers) }
            }
        }
        viewModelScope.launch {
            CoconutVpnService.activeServerIds.collectLatest { ids ->
                _state.update { it.copy(activeServerIds = ids) }
            }
        }
        viewModelScope.launch {
            CoconutVpnService.serverTelemetry.collectLatest { map ->
                _state.update { it.copy(serverTelemetry = map) }
            }
        }
        viewModelScope.launch {
            CoconutVpnService.blockedQueryCount.collectLatest { cnt ->
                _state.update { it.copy(blockedQueryCount = cnt) }
            }
        }
        viewModelScope.launch {
            CoconutVpnService.allowedQueryCount.collectLatest { cnt ->
                _state.update { it.copy(allowedQueryCount = cnt) }
            }
        }

        // Tailscale Sync Telemetry
        viewModelScope.launch {
            syncManager.prefs.serverUrl.collectLatest { url ->
                _state.update { it.copy(serverUrl = url) }
            }
        }
        viewModelScope.launch {
            syncManager.prefs.syncConnected.collectLatest { ok ->
                _state.update { it.copy(syncConnected = ok) }
            }
        }
        viewModelScope.launch {
            syncManager.prefs.isSyncing.collectLatest { busy ->
                _state.update { it.copy(isSyncing = busy) }
            }
        }
        viewModelScope.launch {
            syncManager.prefs.lastSyncStatus.collectLatest { st ->
                _state.update { it.copy(lastSyncStatus = st) }
            }
        }
        viewModelScope.launch {
            syncManager.prefs.lastSyncAt.collectLatest { ts ->
                _state.update { it.copy(lastSyncAt = ts) }
            }
        }
        viewModelScope.launch {
            syncManager.observePendingCount().collectLatest { count ->
                _state.update { it.copy(pendingSyncCount = count) }
            }
        }
    }

    fun refresh() {
        val ctx = getApplication<Application>()
        _state.update {
            it.copy(
                isAccessibilityGranted = repo.isAccessibilityPermissionGranted(),
                isVpnPrepared = repo.isVpnPermissionPrepared(),
                isExactAlarmPermitted = repo.scheduleManager.canScheduleExactAlarms(),
                isStrictModeActive = repo.strictModeManager.isStrictProtectionActive(),
                isInsideNightSchedule = DnsScheduleManager.isInsidePermanentNightLock(),
                isAppLockEnabled = repo.appLockManager.isAppLockEnabled,
                isTailscaleInstalled = TailscaleController.isInstalled(ctx),
                isTailscaleVpnActive = TailscaleController.isExternalVpnActive(ctx)
            )
        }

        // Trigger schedule reconciliation and coordinator reconciliation
        viewModelScope.launch {
            repo.scheduleManager.reconcileSchedule()
            quarantineManager.reconcile()
            coordinator.reconcile("refresh")
        }
    }

    // --- APP LOCK ACTIONS ---

    fun unlockSession() {
        AppLockManager.unlockSession()
    }

    fun lockLemon() {
        AppLockManager.lockSession()
    }

    fun toggleAppLockEnabled(enabled: Boolean) {
        repo.appLockManager.isAppLockEnabled = enabled
        _state.update { it.copy(isAppLockEnabled = enabled) }
    }

    // --- NAVIGATION & UI STATE ---

    fun selectTab(tab: NavigationTab) {
        _state.update { it.copy(selectedTab = tab) }
    }

    fun setSearchQuery(query: String) {
        _state.update { it.copy(searchQuery = query) }
    }

    fun setDomainFilterQuery(query: String) {
        _state.update { it.copy(domainFilterQuery = query) }
    }

    fun setSelectedRuleTab(tab: String) {
        _state.update { it.copy(selectedRuleTab = tab) }
    }

    fun setSelectedSnapSegment(segment: String) {
        _state.update { it.copy(selectedSnapSegment = segment) }
    }

    // --- TAILSCALE SYNC ACTIONS ---

    fun syncNow() {
        val ctx = getApplication<Application>()
        val url = syncManager.prefs.serverUrl.value
        if (SyncWorker.isTailscaleUrl(url) && !SyncWorker.isTailscaleConnected(ctx)) {
            syncManager.prefs.setSyncState(connected = false, status = "Tailscale disconnected")
            _state.update { it.copy(errorMessage = "Tailscale disconnected — tap TS On") }
            return
        }
        viewModelScope.launch {
            val ok = syncManager.syncNow()
            _state.update {
                it.copy(
                    bannerMessage = if (ok) "Synced with Lemon server" else null,
                    errorMessage = if (!ok) "Server unreachable — check Tailscale" else null
                )
            }
        }
    }

    fun pushFullBackup() {
        viewModelScope.launch {
            val ok = syncManager.pushFullBackupNow()
            _state.update {
                it.copy(
                    bannerMessage = if (ok) "Full backup pushed to MongoDB" else null,
                    errorMessage = if (!ok) "Server unreachable — connect Tailscale" else null
                )
            }
        }
    }

    fun setServerUrl(url: String) {
        syncManager.prefs.setServerUrl(url)
        viewModelScope.launch { syncManager.syncNow() }
    }

    fun toggleTailscaleVpn(enable: Boolean) {
        val ctx = getApplication<Application>()
        if (!TailscaleController.isInstalled(ctx)) {
            _state.update { it.copy(errorMessage = "Tailscale app is not installed") }
            return
        }
        if (_state.value.isSwitchingTailscale) return
        viewModelScope.launch {
            val hadLemonDns = CoconutVpnService.isVpnRunning.value || coordinator.effectiveDnsDesired.value
            _state.update { it.copy(isSwitchingTailscale = true) }
            try {
                if (enable) {
                    val sent = TailscaleController.connect(ctx)
                    if (!sent) {
                        _state.update { it.copy(errorMessage = "Could not signal Tailscale") }
                        return@launch
                    }
                    var connected = false
                    repeat(20) {
                        delay(400L)
                        if (TailscaleController.isTailscaleVpnActive(ctx)) {
                            connected = true
                            return@repeat
                        }
                    }
                    if (!connected) {
                        // Never leave both VPNs OFF if Tailscale failed to start
                        if (hadLemonDns && repo.isVpnPermissionPrepared()) {
                            coordinator.reconcile("tailscale_disconnected")
                        }
                        _state.update {
                            it.copy(
                                isTailscaleVpnActive = false,
                                errorMessage = "Tailscale didn't start — open Tailscale once to allow toggle"
                            )
                        }
                        return@launch
                    }
                    _state.update {
                        it.copy(
                            isTailscaleVpnActive = true,
                            bannerMessage = "Tailscale connected · syncing…"
                        )
                    }
                    delay(450L)
                    val synced = syncManager.syncNow()
                    if (synced) {
                        _state.update { it.copy(bannerMessage = "Tailscale connected & synced") }
                    }
                } else {
                    TailscaleController.disconnect(ctx)
                    var stillOn = TailscaleController.isTailscaleVpnActive(ctx)
                    repeat(10) {
                        if (!stillOn) return@repeat
                        delay(300L)
                        stillOn = TailscaleController.isTailscaleVpnActive(ctx)
                    }
                    _state.update { it.copy(isTailscaleVpnActive = stillOn) }
                    if (!stillOn && coordinator.effectiveDnsDesired.value && repo.isVpnPermissionPrepared()) {
                        coordinator.reconcile("tailscale_disconnected")
                        delay(400L)
                        _state.update { it.copy(bannerMessage = "Tailscale off · Lemon DNS resumed") }
                    } else if (!stillOn) {
                        _state.update { it.copy(bannerMessage = "Tailscale disconnected") }
                    } else {
                        _state.update { it.copy(errorMessage = "Open Tailscale to disconnect") }
                    }
                }
            } finally {
                refresh()
                _state.update { it.copy(isSwitchingTailscale = false) }
            }
        }
    }

    fun syncViaTailscale(restoreDnsAfter: Boolean = true) {
        val ctx = getApplication<Application>()
        if (!TailscaleController.isInstalled(ctx)) {
            _state.update { it.copy(errorMessage = "Tailscale app is not installed") }
            return
        }
        if (_state.value.isSwitchingTailscale) return
        viewModelScope.launch {
            val shouldRestoreDns = restoreDnsAfter && (coordinator.effectiveDnsDesired.value || CoconutVpnService.isVpnRunning.value)
            _state.update { it.copy(isSwitchingTailscale = true, bannerMessage = "Connecting Tailscale to sync…") }
            try {
                if (!TailscaleController.isTailscaleVpnActive(ctx)) {
                    TailscaleController.connect(ctx)
                    var connected = false
                    repeat(24) {
                        delay(400L)
                        if (TailscaleController.isTailscaleVpnActive(ctx)) {
                            connected = true
                            return@repeat
                        }
                    }
                    if (!connected) {
                        if (shouldRestoreDns && repo.isVpnPermissionPrepared()) {
                            coordinator.reconcile("tailscale_sync_restore")
                        }
                        _state.update {
                            it.copy(
                                isTailscaleVpnActive = false,
                                errorMessage = "Tailscale didn't connect — open Tailscale once"
                            )
                        }
                        return@launch
                    }
                }
                _state.update { it.copy(isTailscaleVpnActive = true) }
                delay(450L)
                val synced = syncManager.syncNow()

                if (shouldRestoreDns) {
                    TailscaleController.disconnect(ctx)
                    var stillOn = TailscaleController.isTailscaleVpnActive(ctx)
                    repeat(10) {
                        if (!stillOn) return@repeat
                        delay(300L)
                        stillOn = TailscaleController.isTailscaleVpnActive(ctx)
                    }
                    _state.update { it.copy(isTailscaleVpnActive = stillOn) }
                    if (!stillOn && repo.isVpnPermissionPrepared()) {
                        coordinator.reconcile("tailscale_sync_restore")
                        delay(400L)
                    }
                    _state.update {
                        it.copy(
                            bannerMessage = if (synced) "Synced & Lemon DNS restored" else null,
                            errorMessage = if (!synced) "Sync failed — Lemon DNS restored" else null
                        )
                    }
                } else {
                    _state.update {
                        it.copy(
                            bannerMessage = if (synced) "Synced with Lemon server" else null,
                            errorMessage = if (!synced) "Server unreachable over Tailscale" else null
                        )
                    }
                }
            } finally {
                refresh()
                _state.update { it.copy(isSwitchingTailscale = false) }
            }
        }
    }

    fun openTailscaleApp() {
        val ctx = getApplication<Application>()
        if (!TailscaleController.openApp(ctx)) {
            _state.update { it.copy(errorMessage = "Tailscale app is not installed") }
        }
    }

    // --- MULTI-DNS SERVER ACTIONS ---

    fun upsertDnsServer(server: DnsServerEntity) {
        viewModelScope.launch {
            repo.upsertDnsServer(server)
            _state.update { it.copy(bannerMessage = "Saved DNS ${server.name}") }
        }
    }

    fun toggleDnsServer(server: DnsServerEntity) {
        viewModelScope.launch {
            repo.toggleDnsServer(server)
        }
    }

    fun updateDnsServerScheduleMode(server: DnsServerEntity, mode: String) {
        viewModelScope.launch {
            repo.updateDnsServerScheduleMode(server, mode)
        }
    }

    fun deleteDnsServer(server: DnsServerEntity) {
        viewModelScope.launch {
            repo.deleteDnsServer(server.id)
            _state.update { it.copy(bannerMessage = "Removed ${server.name}") }
        }
    }

    // --- FOCUS MODE & SCHEDULE WINDOW ACTIONS ---

    fun startFocusMode(durationMinutes: Int, label: String = "Deep Focus") {
        viewModelScope.launch {
            focusModeManager.startFocus(durationMinutes, label)
            refresh()
            _state.update { it.copy(bannerMessage = "Focus Mode active (${durationMinutes}m)") }
        }
    }

    fun stopFocusMode() {
        viewModelScope.launch {
            focusModeManager.stopFocus()
            refresh()
            _state.update { it.copy(bannerMessage = "Focus Mode ended") }
        }
    }

    fun updateScheduleWindow(startHour: Int, startMinute: Int, endHour: Int, endMinute: Int) {
        // Night Lock is permanently locked to 11:00 PM – 6:00 AM forever.
        _state.update {
            it.copy(bannerMessage = "Night Lock is permanently fixed to ${DnsScheduleManager.NIGHT_LOCK_WINDOW_LABEL}")
        }
    }

    fun clearBanner() {
        _state.update { it.copy(bannerMessage = null, errorMessage = null) }
    }

    // --- INSTALLED APPS LOADING STATE MACHINE ---

    fun loadInstalledApps(isInitial: Boolean = false, isRefresh: Boolean = false) {
        viewModelScope.launch(Dispatchers.IO) {
            val hasExisting = _state.value.installedApps.isNotEmpty()
            val nextLoadingState = when {
                isInitial -> AppLoadingState.INITIAL_LOADING
                isRefresh && hasExisting -> AppLoadingState.REFRESHING
                else -> AppLoadingState.LOADING
            }
            _state.update { it.copy(appLoadingState = nextLoadingState, appLoadingError = null) }

            try {
                val packages = pm.getInstalledApplications(PackageManager.GET_META_DATA)
                val launchIntent = Intent(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) }
                val launchablePackages = pm.queryIntentActivities(launchIntent, 0)
                    .map { it.activityInfo.packageName }
                    .toSet()
                val overrides = _state.value.categoryOverrides

                val apps = packages
                    .filter { it.packageName != getApplication<Application>().packageName && launchablePackages.contains(it.packageName) }
                    .map { info ->
                        val isSystem = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                        val category = repo.safePackageHelper.resolveCategory(info, overrides[info.packageName])
                        InstalledApp(
                            packageName = info.packageName,
                            label = pm.getApplicationLabel(info).toString(),
                            category = category,
                            isSystemApp = isSystem
                        )
                    }
                    .sortedBy { it.label.lowercase() }

                val finalState = if (apps.isEmpty()) AppLoadingState.EMPTY else AppLoadingState.LOADED
                _state.update {
                    it.copy(
                        installedApps = apps,
                        appLoadingState = finalState,
                        appLoadingError = null
                    )
                }
            } catch (e: Exception) {
                if (hasExisting) {
                    _state.update {
                        it.copy(
                            appLoadingState = AppLoadingState.LOADED,
                            errorMessage = "Refresh failed: ${e.message}"
                        )
                    }
                } else {
                    _state.update {
                        it.copy(
                            appLoadingState = AppLoadingState.ERROR,
                            appLoadingError = e.message ?: "Failed to retrieve installed packages"
                        )
                    }
                }
            }
        }
    }

    private fun refreshAppCategories(overrides: Map<String, String>) {
        val updated = _state.value.installedApps.map { app ->
            val manual = overrides[app.packageName]
            if (manual != null) app.copy(category = manual) else app
        }
        _state.update { it.copy(installedApps = updated) }
    }

    fun setAppCategoryOverride(packageName: String, category: String) {
        viewModelScope.launch {
            repo.setCategoryOverride(packageName, category)
        }
    }

    // --- SNAP TWO-STEP CONFIRMATION WORKFLOW ---

    fun startSnapProcess(activity: FragmentActivity, app: InstalledApp) {
        if (repo.safePackageHelper.isProtectedPackage(app.packageName)) {
            val reason = repo.safePackageHelper.getProtectionReason(app.packageName) ?: "System-protected package."
            _state.update { it.copy(errorMessage = reason) }
            return
        }

        BiometricHelper.authenticate(
            activity = activity,
            title = "Snap ${app.label}",
            subtitle = "Biometric required to confirm restriction",
            allowDeviceCredential = true,
            onSuccess = {
                _state.update {
                    it.copy(
                        pendingSnapApp = app,
                        showSnapTypedSheet = true,
                        typedSnapText = ""
                    )
                }
            },
            onError = { error ->
                _state.update { it.copy(errorMessage = "Biometric failed: $error") }
            }
        )
    }

    fun updateTypedSnapText(text: String) {
        _state.update { it.copy(typedSnapText = text) }
    }

    fun commitSnap() {
        val app = _state.value.pendingSnapApp ?: return
        if (_state.value.typedSnapText != "SNAP") {
            _state.update { it.copy(errorMessage = "Enter exact uppercase SNAP to confirm") }
            return
        }

        viewModelScope.launch {
            val result = repo.snapApp(app.packageName, app.label, app.category)
            result.fold(
                onSuccess = {
                    _state.update {
                        it.copy(
                            pendingSnapApp = null,
                            showSnapTypedSheet = false,
                            typedSnapText = "",
                            bannerMessage = "Snapped ${app.label}"
                        )
                    }
                },
                onFailure = { error ->
                    _state.update {
                        it.copy(
                            pendingSnapApp = null,
                            showSnapTypedSheet = false,
                            typedSnapText = "",
                            errorMessage = error.message
                        )
                    }
                }
            )
        }
    }

    fun cancelSnapConfirmation() {
        _state.update {
            it.copy(
                pendingSnapApp = null,
                showSnapTypedSheet = false,
                typedSnapText = ""
            )
        }
    }

    fun requestUnsnap(activity: FragmentActivity, packageName: String, label: String) {
        BiometricHelper.authenticate(
            activity = activity,
            title = "Unsnap $label",
            subtitle = "Biometric required to remove app interception",
            allowDeviceCredential = true,
            onSuccess = {
                viewModelScope.launch {
                    repo.removeSnap(packageName)
                    _state.update { it.copy(bannerMessage = "Unsnapped $label") }
                }
            },
            onError = { err ->
                _state.update { it.copy(errorMessage = "Authentication failed: $err") }
            }
        )
    }

    // --- QUARANTINE ACTIONS ---

    fun startQuarantineSession(
        activity: FragmentActivity,
        durationMinutes: Int,
        packages: Set<String>
    ) {
        if (packages.isEmpty()) {
            _state.update { it.copy(errorMessage = "Select at least one application to quarantine") }
            return
        }

        BiometricHelper.authenticate(
            activity = activity,
            title = "Start Quarantine",
            subtitle = "Biometric required to lock self-control session ($durationMinutes mins)",
            allowDeviceCredential = true,
            onSuccess = {
                viewModelScope.launch {
                    val result = quarantineManager.startQuarantine(durationMinutes, packages)
                    result.fold(
                        onSuccess = {
                            _state.update {
                                it.copy(
                                    bannerMessage = "Quarantine started for $durationMinutes minutes"
                                )
                            }
                        },
                        onFailure = { err ->
                            _state.update { it.copy(errorMessage = err.message) }
                        }
                    )
                }
            },
            onError = { err ->
                _state.update { it.copy(errorMessage = "Authentication failed: $err") }
            }
        )
    }

    // --- DNS ACTIONS ---

    fun toggleDns(enable: Boolean) {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            if (enable && TailscaleController.isTailscaleVpnActive(ctx)) {
                TailscaleController.disconnect(ctx)
                var stillOn = true
                repeat(10) {
                    delay(300L)
                    stillOn = TailscaleController.isTailscaleVpnActive(ctx)
                    if (!stillOn) return@repeat
                }
                _state.update { it.copy(isTailscaleVpnActive = stillOn) }
            }
            val allowed = coordinator.setManualDnsPreference(enable)
            if (!allowed) {
                _state.update {
                    it.copy(
                        errorMessage = "DNS locked ON during Night Lock (${DnsScheduleManager.NIGHT_LOCK_WINDOW_LABEL}), Focus, or Quarantine"
                    )
                }
            } else {
                delay(350L)
                refresh()
            }
        }
    }

    fun confirmManualDnsPreference(keepAlwaysOn: Boolean) {
        viewModelScope.launch {
            coordinator.confirmManualDnsPreference(keepAlwaysOn)
            refresh()
        }
    }

    fun setScheduleEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repo.scheduleManager.setScheduleEnabled(enabled)
            refresh()
        }
    }

    fun updateUpstreamConfig(primary: String, secondary: String, custom: String, protocol: String) {
        viewModelScope.launch {
            repo.updateUpstreamConfiguration(primary, secondary, custom, protocol)
            _state.update { it.copy(bannerMessage = "Upstream DNS updated") }
        }
    }

    // --- DOMAIN RULES & 30-DAY QUEUE ---

    fun requestAddBlocklistDomain(activity: FragmentActivity, rawDomain: String) {
        val normalized = com.coconut.dns.DomainPolicyEngine.normalizeDomain(rawDomain)
        if (normalized == null || !com.coconut.dns.DomainPolicyEngine.isValidDomain(normalized)) {
            _state.update { it.copy(errorMessage = "Invalid domain format") }
            return
        }

        BiometricHelper.authenticate(
            activity = activity,
            title = "Block $normalized",
            subtitle = "Biometric required to add domain",
            allowDeviceCredential = true,
            onSuccess = {
                viewModelScope.launch {
                    val result = repo.addBlocklistDomain(normalized)
                    result.fold(
                        onSuccess = { domain ->
                            _state.update { it.copy(bannerMessage = "Blocked $domain") }
                        },
                        onFailure = { error ->
                            _state.update { it.copy(errorMessage = error.message) }
                        }
                    )
                }
            },
            onError = { error ->
                _state.update { it.copy(errorMessage = "Authentication failed: $error") }
            }
        )
    }

    fun requestRemoveBlocklistDomain(activity: FragmentActivity, domain: String) {
        BiometricHelper.authenticate(
            activity = activity,
            title = "Remove $domain",
            subtitle = "Biometric required: 30-day delay applies",
            allowDeviceCredential = true,
            onSuccess = {
                viewModelScope.launch {
                    val result = repo.queueRemoveBlocklistDomain(domain)
                    result.fold(
                        onSuccess = {
                            _state.update { it.copy(bannerMessage = "Removal queued: 30 days remaining") }
                        },
                        onFailure = { error ->
                            _state.update { it.copy(errorMessage = error.message) }
                        }
                    )
                }
            },
            onError = { error ->
                _state.update { it.copy(errorMessage = "Authentication failed: $error") }
            }
        )
    }

    fun requestAddAllowlistDomain(activity: FragmentActivity, rawDomain: String) {
        val normalized = com.coconut.dns.DomainPolicyEngine.normalizeDomain(rawDomain)
        if (normalized == null || !com.coconut.dns.DomainPolicyEngine.isValidDomain(normalized)) {
            _state.update { it.copy(errorMessage = "Invalid domain format") }
            return
        }

        BiometricHelper.authenticate(
            activity = activity,
            title = "Allow $normalized",
            subtitle = "Biometric required: 30-day delay applies",
            allowDeviceCredential = true,
            onSuccess = {
                viewModelScope.launch {
                    val result = repo.queueAddAllowlistDomain(normalized)
                    result.fold(
                        onSuccess = {
                            _state.update { it.copy(bannerMessage = "Allow queued: 30 days remaining") }
                        },
                        onFailure = { error ->
                            _state.update { it.copy(errorMessage = error.message) }
                        }
                    )
                }
            },
            onError = { error ->
                _state.update { it.copy(errorMessage = "Authentication failed: $error") }
            }
        )
    }

    fun requestRemoveAllowlistDomain(activity: FragmentActivity, domain: String) {
        BiometricHelper.authenticate(
            activity = activity,
            title = "Remove allowed $domain",
            subtitle = "Biometric required",
            allowDeviceCredential = true,
            onSuccess = {
                viewModelScope.launch {
                    repo.removeAllowlistDomain(domain)
                    _state.update { it.copy(bannerMessage = "Removed $domain from allowlist") }
                }
            },
            onError = { error ->
                _state.update { it.copy(errorMessage = "Authentication failed: $error") }
            }
        )
    }

    fun cancelPendingRequest(id: Long) {
        viewModelScope.launch {
            repo.cancelDomainChangeRequest(id)
            _state.update { it.copy(bannerMessage = "Request cancelled") }
        }
    }

    fun addBulkDomains(text: String, ruleType: String) {
        viewModelScope.launch {
            val (added, invalid) = repo.addBulkDomains(text, ruleType)
            _state.update {
                it.copy(
                    bannerMessage = "Added $added domains" + (if (invalid > 0) " ($invalid invalid skipped)" else "")
                )
            }
        }
    }

    fun toggleDomainRule(rule: DomainRuleEntity) {
        viewModelScope.launch {
            repo.toggleDomainRule(rule)
        }
    }

    fun clearDomainRules(type: String) {
        viewModelScope.launch {
            repo.clearRules(type)
            _state.update { it.copy(bannerMessage = "Cleared all $type rules") }
        }
    }

    fun updateDnsConfiguration(
        blockThreats: Boolean? = null,
        blockAdultContent: Boolean? = null,
        blockAds: Boolean? = null,
        autoUpdate: Boolean? = null,
        wifiOnly: Boolean? = null,
        safeSearchEnabled: Boolean? = null,
        youtubeRestrictedEnabled: Boolean? = null,
        blockYoutubeShorts: Boolean? = null
    ) {
        viewModelScope.launch {
            repo.updateDnsConfiguration(
                blockThreats, blockAdultContent, blockAds, autoUpdate, wifiOnly,
                safeSearchEnabled, youtubeRestrictedEnabled, blockYoutubeShorts
            )
        }
    }

    fun triggerBlocklistUpdate() {
        viewModelScope.launch {
            repo.blocklistManager.updateBlocklist(wifiOnly = false)
        }
    }

    // --- STRICT MODE ACTIONS ---

    fun setStrictMode(enabled: Boolean, passcode: String? = null) {
        viewModelScope.launch {
            repo.setStrictModeEnabled(enabled, passcode)
            _state.update {
                it.copy(
                    isStrictModeActive = repo.strictModeManager.isStrictProtectionActive(),
                    bannerMessage = if (enabled) "Strict Mode enabled" else "Strict Mode disabled"
                )
            }
        }
    }

    fun startUnlockCountdown() {
        viewModelScope.launch {
            repo.startUnlockCountdown()
        }
    }

    fun completeUnlock() {
        viewModelScope.launch {
            val unlocked = repo.completeUnlockAfterCountdown()
            if (unlocked) {
                _state.update {
                    it.copy(
                        isStrictModeActive = false,
                        bannerMessage = "Temporary 15-minute Settings window active"
                    )
                }
            } else {
                _state.update { it.copy(errorMessage = "Unlock countdown still active") }
            }
        }
    }

    fun cancelUnlock() {
        viewModelScope.launch {
            repo.cancelUnlockCountdown()
        }
    }

    suspend fun exportRules(): String = repo.exportRulesToPlainText()

    suspend fun importRules(content: String): Pair<Int, Int> = repo.importRulesFromPlainText(content)
}
