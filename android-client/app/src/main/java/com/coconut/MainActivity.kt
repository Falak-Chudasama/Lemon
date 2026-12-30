package com.coconut

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.coconut.ui.AppThemeMode
import com.coconut.ui.CoconutApp
import com.coconut.ui.LemonLockScreen
import com.coconut.ui.LemonTheme
import com.coconut.ui.MainViewModel
import com.coconut.ui.ThemePreferences
import com.coconut.ui.theme.LemonParityTheme

class MainActivity : FragmentActivity() {

    private val viewModel: MainViewModel by viewModels()

    // Exact Cherry lock state machine (reopen-proof, 5-attempt / 5-min cooldown, PIN fallback)
    private val isUnlocked = mutableStateOf(false)
    private val lockStatusText = mutableStateOf<String?>(null)
    private val needsBiometricEnroll = mutableStateOf(false)
    private val permanentLockoutFallback = mutableStateOf(false)
    private var isPromptShowing = false
    private var userDismissedPrompt = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        if (!viewModel.repo.appLockManager.isAppLockEnabled) {
            isUnlocked.value = true
            viewModel.unlockSession()
        }

        setContent {
            val mode by ThemePreferences.themeModeFlow.collectAsState()
            val systemDark = isSystemInDarkTheme()
            val isDark = when (mode) {
                AppThemeMode.DARK -> true
                AppThemeMode.LIGHT -> false
                AppThemeMode.SYSTEM -> systemDark
            }
            val unlocked by isUnlocked
            val statusMsg by lockStatusText
            val enrollRequired by needsBiometricEnroll
            val pinFallback by permanentLockoutFallback
            val lockoutUntilMs by viewModel.syncManager.prefs.biometricLockoutUntilMs.collectAsState()

            LemonTheme {
                LemonParityTheme(darkTheme = isDark) {
                    if (unlocked || !viewModel.repo.appLockManager.isAppLockEnabled) {
                        CoconutApp(viewModel = viewModel)
                    } else {
                        LemonLockScreen(
                            statusMessage = statusMsg,
                            needsEnroll = enrollRequired,
                            lockoutUntilMs = lockoutUntilMs,
                            usePinFallback = pinFallback,
                            onLockoutExpired = {
                                viewModel.syncManager.prefs.clearBiometricLockout()
                                lockStatusText.value = null
                                userDismissedPrompt = false
                                permanentLockoutFallback.value = false
                                requestFingerprintUnlock(force = true)
                            },
                            onUnlockClick = {
                                userDismissedPrompt = false
                                if (pinFallback) {
                                    requestDeviceCredentialUnlock()
                                } else {
                                    requestFingerprintUnlock(force = true)
                                }
                            },
                            onOpenEnroll = { openBiometricSettings() },
                            onExitClick = { finish() }
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refresh()
        (application as? CoconutApplication)?.triggerInstantSync(delayMs = 200L, respectCooldown = true)

        if (!viewModel.repo.appLockManager.isAppLockEnabled) {
            isUnlocked.value = true
            viewModel.unlockSession()
            return
        }

        val prefs = viewModel.syncManager.prefs
        val remainingLock = prefs.biometricLockoutUntilMs.value - System.currentTimeMillis()
        if (remainingLock <= 0L && prefs.biometricLockoutUntilMs.value > 0L) {
            prefs.clearBiometricLockout()
            lockStatusText.value = null
        }
        if (!isUnlocked.value && !userDismissedPrompt && remainingLock <= 0L) {
            window.decorView.post {
                if (!isUnlocked.value && !isPromptShowing && !userDismissedPrompt) {
                    requestFingerprintUnlock(force = false)
                }
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!viewModel.repo.appLockManager.isAppLockEnabled) return
        val lockedOut = viewModel.syncManager.prefs.biometricLockoutUntilMs.value > System.currentTimeMillis()
        if (hasFocus && !isUnlocked.value && !isPromptShowing && !userDismissedPrompt && !lockedOut) {
            requestFingerprintUnlock(force = false)
        }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations && viewModel.repo.appLockManager.isAppLockEnabled) {
            isUnlocked.value = false
            viewModel.lockLemon()
            lockStatusText.value = null
            isPromptShowing = false
            userDismissedPrompt = false
        }
    }

    private fun openBiometricSettings() {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Intent(Settings.ACTION_BIOMETRIC_ENROLL).apply {
                putExtra(Settings.EXTRA_BIOMETRIC_AUTHENTICATORS_ALLOWED, BIOMETRIC_STRONG)
            }
        } else {
            Intent(Settings.ACTION_SECURITY_SETTINGS)
        }
        runCatching { startActivity(intent) }
    }

    private fun requestDeviceCredentialUnlock() {
        if (isUnlocked.value || isPromptShowing) return
        val bm = BiometricManager.from(this)
        val authenticators = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            BIOMETRIC_STRONG or DEVICE_CREDENTIAL
        } else {
            return
        }
        if (bm.canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) {
            lockStatusText.value = "Set up screen lock in Settings"
            return
        }
        val executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(
            this,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    isPromptShowing = false
                    userDismissedPrompt = false
                    permanentLockoutFallback.value = false
                    viewModel.syncManager.prefs.clearBiometricLockout()
                    lockStatusText.value = null
                    isUnlocked.value = true
                    viewModel.unlockSession()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    isPromptShowing = false
                    userDismissedPrompt = true
                    lockStatusText.value = "Unlock required"
                }
            }
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Lemon")
            .setSubtitle("Use device PIN or pattern to unlock")
            .setAllowedAuthenticators(authenticators)
            .build()
        isPromptShowing = true
        runCatching { prompt.authenticate(info) }.onFailure { isPromptShowing = false }
    }

    private fun requestFingerprintUnlock(force: Boolean) {
        if (isUnlocked.value || isPromptShowing) return
        val prefs = viewModel.syncManager.prefs
        val now = System.currentTimeMillis()
        if (prefs.biometricLockoutUntilMs.value > now) {
            return
        } else if (prefs.biometricLockoutUntilMs.value > 0L) {
            prefs.clearBiometricLockout()
        }

        val bm = BiometricManager.from(this)
        val authenticators = when {
            bm.canAuthenticate(BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS -> BIOMETRIC_STRONG
            bm.canAuthenticate(BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS -> BIOMETRIC_WEAK
            else -> {
                val strongState = bm.canAuthenticate(BIOMETRIC_STRONG)
                needsBiometricEnroll.value = strongState == BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED
                lockStatusText.value = if (needsBiometricEnroll.value) {
                    "Enroll a fingerprint in Settings to continue"
                } else {
                    "Biometric hardware unavailable"
                }
                return
            }
        }
        needsBiometricEnroll.value = false
        if (!force && lockStatusText.value != null) return

        val executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(
            this,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    isPromptShowing = false
                    userDismissedPrompt = false
                    permanentLockoutFallback.value = false
                    prefs.clearBiometricLockout()
                    lockStatusText.value = null
                    isUnlocked.value = true
                    viewModel.unlockSession()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    isPromptShowing = false
                    when (errorCode) {
                        BiometricPrompt.ERROR_LOCKOUT -> {
                            prefs.setBiometricLockoutUntil(System.currentTimeMillis() + 5 * 60_000L)
                            userDismissedPrompt = true
                            lockStatusText.value = null
                        }
                        BiometricPrompt.ERROR_LOCKOUT_PERMANENT -> {
                            permanentLockoutFallback.value = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                            prefs.setBiometricLockoutUntil(System.currentTimeMillis() + 5 * 60_000L)
                            userDismissedPrompt = true
                            lockStatusText.value = null
                        }
                        BiometricPrompt.ERROR_NEGATIVE_BUTTON,
                        BiometricPrompt.ERROR_USER_CANCELED -> {
                            userDismissedPrompt = true
                            lockStatusText.value = "Fingerprint required"
                        }
                        BiometricPrompt.ERROR_CANCELED -> Unit
                        else -> {
                            lockStatusText.value = errString.toString()
                        }
                    }
                }

                override fun onAuthenticationFailed() {
                    val lockoutUntil = prefs.recordBiometricFailure(maxAttempts = 5, lockoutMs = 5 * 60_000L)
                    if (lockoutUntil > 0L) {
                        isPromptShowing = false
                        userDismissedPrompt = true
                        lockStatusText.value = null
                    }
                }
            }
        )

        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Lemon")
            .setSubtitle("Touch fingerprint sensor to unlock")
            .setAllowedAuthenticators(authenticators)
            .setNegativeButtonText("Cancel")
            .build()

        isPromptShowing = true
        lockStatusText.value = null
        runCatching { prompt.authenticate(info) }.onFailure {
            isPromptShowing = false
        }
    }
}
