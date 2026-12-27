package com.coconut.policy

import android.content.Context
import com.coconut.data.AppDatabase
import com.coconut.data.FocusStateEntity
import com.coconut.sync.SyncManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class FocusModeManager private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val db = AppDatabase.get(appContext)
    private val dao = db.focusStateDao()
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private val _isFocusActive = MutableStateFlow(false)
    val isFocusActive: StateFlow<Boolean> = _isFocusActive.asStateFlow()

    private val _remainingSeconds = MutableStateFlow(0L)
    val remainingSeconds: StateFlow<Long> = _remainingSeconds.asStateFlow()

    private val _focusLabel = MutableStateFlow("Deep Focus")
    val focusLabel: StateFlow<String> = _focusLabel.asStateFlow()

    private var tickerJob: Job? = null

    init {
        scope.launch {
            dao.observe().collect { state ->
                if (state != null && state.isActive && state.endsAtMs > System.currentTimeMillis()) {
                    _isFocusActive.value = true
                    _focusLabel.value = state.label
                    _remainingSeconds.value = ((state.endsAtMs - System.currentTimeMillis()) / 1000L).coerceAtLeast(0L)
                    startTicker(state.endsAtMs)
                } else {
                    _isFocusActive.value = false
                    _remainingSeconds.value = 0L
                    tickerJob?.cancel()
                    if (state != null && state.isActive && state.endsAtMs <= System.currentTimeMillis()) {
                        dao.upsert(state.copy(isActive = false))
                        LemonPolicyCoordinator.getInstance(appContext).reconcile("focus_expired")
                    }
                }
            }
        }
    }

    private fun startTicker(endsAtMs: Long) {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            while (isActive) {
                val rem = ((endsAtMs - System.currentTimeMillis()) / 1000L).coerceAtLeast(0L)
                _remainingSeconds.value = rem
                if (rem <= 0L) {
                    _isFocusActive.value = false
                    val current = dao.get() ?: FocusStateEntity()
                    dao.upsert(current.copy(isActive = false))
                    LemonPolicyCoordinator.getInstance(appContext).reconcile("focus_expired")
                    break
                }
                delay(1000L)
            }
        }
    }

    suspend fun startFocus(durationMinutes: Int, label: String = "Deep Focus") = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val endsAt = now + durationMinutes * 60_000L
        val entity = FocusStateEntity(
            id = 1,
            isActive = true,
            startedAtMs = now,
            endsAtMs = endsAt,
            durationMinutes = durationMinutes.coerceIn(5, 720),
            label = label.ifBlank { "Deep Focus" }
        )
        dao.upsert(entity)
        _isFocusActive.value = true
        _focusLabel.value = entity.label
        _remainingSeconds.value = (durationMinutes * 60L)
        startTicker(endsAt)
        SyncManager.getInstance(appContext).enqueueFocusState(entity)
        LemonPolicyCoordinator.getInstance(appContext).reconcile("focus_started")
    }

    suspend fun stopFocus() = withContext(Dispatchers.IO) {
        val current = dao.get() ?: FocusStateEntity()
        val updated = current.copy(isActive = false, endsAtMs = 0L)
        dao.upsert(updated)
        _isFocusActive.value = false
        _remainingSeconds.value = 0L
        tickerJob?.cancel()
        SyncManager.getInstance(appContext).enqueueFocusState(updated)
        LemonPolicyCoordinator.getInstance(appContext).reconcile("focus_stopped")
    }

    companion object {
        @Volatile
        private var INSTANCE: FocusModeManager? = null

        fun getInstance(context: Context): FocusModeManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: FocusModeManager(context).also { INSTANCE = it }
            }
        }
    }
}
