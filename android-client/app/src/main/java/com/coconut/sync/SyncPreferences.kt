package com.coconut.sync

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

class SyncPreferences(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("lemon_sync_prefs", Context.MODE_PRIVATE)

    val clientId: String
        get() {
            val existing = prefs.getString(KEY_CLIENT_ID, null)
            if (!existing.isNullOrBlank()) return existing
            val generated = "lemon-android-${UUID.randomUUID().toString().take(8)}"
            prefs.edit().putString(KEY_CLIENT_ID, generated).apply()
            return generated
        }

    var hasSeededInitialBackup: Boolean
        get() = prefs.getBoolean(KEY_INITIAL_BACKUP_SEEDED, false)
        set(value) {
            prefs.edit().putBoolean(KEY_INITIAL_BACKUP_SEEDED, value).apply()
        }

    private val _serverUrl = MutableStateFlow(
        prefs.getString(KEY_SERVER_URL, DEFAULT_SERVER_URL) ?: DEFAULT_SERVER_URL
    )
    val serverUrl: StateFlow<String> = _serverUrl.asStateFlow()

    private val _syncConnected = MutableStateFlow(false)
    val syncConnected: StateFlow<Boolean> = _syncConnected.asStateFlow()

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _lastSyncAt = MutableStateFlow(prefs.getString(KEY_LAST_SYNC_AT, null))
    val lastSyncAt: StateFlow<String?> = _lastSyncAt.asStateFlow()

    private val _lastSyncStatus = MutableStateFlow(
        prefs.getString(KEY_LAST_SYNC_STATUS, "Never synced") ?: "Never synced"
    )
    val lastSyncStatus: StateFlow<String> = _lastSyncStatus.asStateFlow()

    private val _biometricLockoutUntilMs = MutableStateFlow(
        prefs.getLong(KEY_BIOMETRIC_LOCKOUT_UNTIL_MS, 0L)
    )
    val biometricLockoutUntilMs: StateFlow<Long> = _biometricLockoutUntilMs.asStateFlow()

    private val _biometricFailedAttempts = MutableStateFlow(
        prefs.getInt(KEY_BIOMETRIC_FAILED_ATTEMPTS, 0)
    )
    val biometricFailedAttempts: StateFlow<Int> = _biometricFailedAttempts.asStateFlow()

    fun setServerUrl(url: String) {
        val clean = url.trim().trimEnd('/')
        prefs.edit().putString(KEY_SERVER_URL, clean).apply()
        _serverUrl.value = clean
    }

    fun setSyncing(syncing: Boolean) {
        _isSyncing.value = syncing
    }

    fun setSyncState(connected: Boolean, status: String, syncedAtIso: String? = null) {
        val editor = prefs.edit().putString(KEY_LAST_SYNC_STATUS, status)
        if (syncedAtIso != null) {
            editor.putString(KEY_LAST_SYNC_AT, syncedAtIso)
            _lastSyncAt.value = syncedAtIso
        }
        editor.apply()
        _syncConnected.value = connected
        _lastSyncStatus.value = status
    }

    fun recordBiometricFailure(maxAttempts: Int = 5, lockoutMs: Long = 5 * 60_000L): Long {
        val next = _biometricFailedAttempts.value + 1
        return if (next >= maxAttempts) {
            val until = System.currentTimeMillis() + lockoutMs
            prefs.edit()
                .putInt(KEY_BIOMETRIC_FAILED_ATTEMPTS, 0)
                .putLong(KEY_BIOMETRIC_LOCKOUT_UNTIL_MS, until)
                .apply()
            _biometricFailedAttempts.value = 0
            _biometricLockoutUntilMs.value = until
            until
        } else {
            prefs.edit().putInt(KEY_BIOMETRIC_FAILED_ATTEMPTS, next).apply()
            _biometricFailedAttempts.value = next
            0L
        }
    }

    fun setBiometricLockoutUntil(untilMs: Long) {
        prefs.edit()
            .putInt(KEY_BIOMETRIC_FAILED_ATTEMPTS, 0)
            .putLong(KEY_BIOMETRIC_LOCKOUT_UNTIL_MS, untilMs)
            .apply()
        _biometricFailedAttempts.value = 0
        _biometricLockoutUntilMs.value = untilMs
    }

    fun clearBiometricLockout() {
        if (_biometricFailedAttempts.value == 0 && _biometricLockoutUntilMs.value == 0L) return
        prefs.edit()
            .putInt(KEY_BIOMETRIC_FAILED_ATTEMPTS, 0)
            .putLong(KEY_BIOMETRIC_LOCKOUT_UNTIL_MS, 0L)
            .apply()
        _biometricFailedAttempts.value = 0
        _biometricLockoutUntilMs.value = 0L
    }

    companion object {
        const val DEFAULT_SERVER_URL = "https://leopard.tail067772.ts.net:8442"
        private const val KEY_CLIENT_ID = "client_id"
        private const val KEY_SERVER_URL = "server_url"
        private const val KEY_LAST_SYNC_AT = "last_sync_at"
        private const val KEY_LAST_SYNC_STATUS = "last_sync_status"
        private const val KEY_INITIAL_BACKUP_SEEDED = "initial_backup_seeded"
        private const val KEY_BIOMETRIC_LOCKOUT_UNTIL_MS = "biometric_lockout_until_ms"
        private const val KEY_BIOMETRIC_FAILED_ATTEMPTS = "biometric_failed_attempts"
    }
}
