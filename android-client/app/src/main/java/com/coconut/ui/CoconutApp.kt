package com.coconut.ui

import android.content.Intent
import android.provider.Settings
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.coconut.R
import com.coconut.ui.screens.DnsScreen
import com.coconut.ui.screens.SettingsScreen
import com.coconut.ui.screens.SnapScreen
import com.coconut.ui.screens.SyncSettingsModal
import com.coconut.ui.theme.AzeretMono
import com.coconut.ui.theme.CherryHostGrotesk
import com.coconut.ui.theme.LemonWordmarkStyle
import com.coconut.ui.theme.LocalLemonPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class LemonMainTab(val label: String, val icon: ImageVector) {
    SNAP("Snap", Icons.Rounded.Block),
    DNS("DNS", Icons.Rounded.Dns),
    SETTINGS("Settings", Icons.Rounded.Tune)
}

@Composable
fun CoconutApp(viewModel: MainViewModel) {
    val state by viewModel.state.collectAsState()
    val p = LocalLemonPalette.current
    val scope = rememberCoroutineScope()
    val themeMode by ThemePreferences.themeModeFlow.collectAsState()
    val systemDark = isSystemInDarkTheme()
    val isDark = when (themeMode) {
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
        AppThemeMode.SYSTEM -> systemDark
    }

    LaunchedEffect(state.bannerMessage, state.errorMessage) {
        if (state.bannerMessage != null || state.errorMessage != null) {
            delay(3600)
            viewModel.clearBanner()
        }
    }

    if (state.isAppLockEnabled && !state.isSessionUnlocked) {
        LemonLockScreen(
            viewModel = viewModel,
            onUnlockSuccess = { viewModel.unlockSession() }
        )
        return
    }

    val pagerState = rememberPagerState(initialPage = 0, pageCount = { LemonMainTab.entries.size })
    val activeTab by remember { derivedStateOf { LemonMainTab.entries[pagerState.currentPage] } }
    var showSyncModal by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(p.bg)
    ) {
        Scaffold(
            containerColor = p.bg,
            topBar = {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.statusBars)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    // Left: Logo + Azeret Mono wordmark + 7dp live Tailscale sync status dot
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Image(
                            painter = painterResource(R.drawable.ic_lemon_mark),
                            contentDescription = "Lemon",
                            modifier = Modifier.size(23.dp),
                            contentScale = ContentScale.Fit
                        )
                        Text(
                            text = "Lemon",
                            style = LemonWordmarkStyle.copy(color = p.textPrimary),
                            maxLines = 1,
                            softWrap = false
                        )
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(
                                    if (state.syncConnected) p.positive else p.textMuted.copy(alpha = 0.45f)
                                )
                                .clickable { showSyncModal = true }
                        )
                    }

                    // Right: 40dp circular Settings + cross-rotating Sun/Moon toggle (exact Cherry!)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(p.iconButtonBg)
                                .clickable { showSyncModal = true },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Settings,
                                contentDescription = "Sync & Settings",
                                tint = p.textSecondary,
                                modifier = Modifier.size(19.dp)
                            )
                        }

                        val animSpec = tween<Float>(durationMillis = 300, easing = FastOutSlowInEasing)
                        val sunAlpha by animateFloatAsState(if (isDark) 0f else 1f, animSpec, label = "sunAlpha")
                        val sunRot by animateFloatAsState(if (isDark) -90f else 0f, animSpec, label = "sunRot")
                        val sunScale by animateFloatAsState(if (isDark) 0.5f else 1f, animSpec, label = "sunScale")
                        val moonAlpha by animateFloatAsState(if (isDark) 1f else 0f, animSpec, label = "moonAlpha")
                        val moonRot by animateFloatAsState(if (isDark) 0f else 90f, animSpec, label = "moonRot")
                        val moonScale by animateFloatAsState(if (isDark) 1f else 0.5f, animSpec, label = "moonScale")

                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(p.iconButtonBg)
                                .clickable {
                                    viewModel.themePreferences.setThemeMode(
                                        if (isDark) AppThemeMode.LIGHT else AppThemeMode.DARK
                                    )
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.LightMode,
                                contentDescription = "Switch to dark mode",
                                tint = p.textSecondary,
                                modifier = Modifier
                                    .size(19.dp)
                                    .graphicsLayer {
                                        alpha = sunAlpha
                                        rotationZ = sunRot
                                        scaleX = sunScale
                                        scaleY = sunScale
                                    }
                            )
                            Icon(
                                imageVector = Icons.Rounded.DarkMode,
                                contentDescription = "Switch to light mode",
                                tint = p.textSecondary,
                                modifier = Modifier
                                    .size(19.dp)
                                    .graphicsLayer {
                                        alpha = moonAlpha
                                        rotationZ = moonRot
                                        scaleX = moonScale
                                        scaleY = moonScale
                                    }
                            )
                        }
                    }
                }
            },
            bottomBar = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(p.bg)
                        .windowInsetsPadding(WindowInsets.navigationBars)
                ) {
                    HorizontalDivider(thickness = 1.dp, color = p.border)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        LemonMainTab.entries.forEachIndexed { idx, tab ->
                            val selected = activeTab == tab
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable {
                                        scope.launch { pagerState.animateScrollToPage(idx) }
                                    }
                                    .padding(vertical = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(
                                    imageVector = tab.icon,
                                    contentDescription = tab.label,
                                    tint = if (selected) p.accentText else p.textMuted,
                                    modifier = Modifier.size(21.dp)
                                )
                                Text(
                                    text = tab.label,
                                    fontFamily = CherryHostGrotesk,
                                    fontSize = 11.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (selected) p.textPrimary else p.textMuted,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        ) { innerPadding ->
            HorizontalPager(
                state = pagerState,
                beyondViewportPageCount = 1,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) { page ->
                when (LemonMainTab.entries[page]) {
                    LemonMainTab.SNAP -> SnapScreen(viewModel = viewModel)
                    LemonMainTab.DNS -> DnsScreen(viewModel = viewModel)
                    LemonMainTab.SETTINGS -> SettingsScreen(viewModel = viewModel)
                }
            }
        }

        // Clean top feedback pill (Host Grotesk, never clips)
        val hasErr = state.errorMessage != null
        val bannerText = state.errorMessage ?: state.bannerMessage ?: ""
        AnimatedVisibility(
            visible = bannerText.isNotEmpty(),
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(180)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(top = 60.dp, start = 20.dp, end = 20.dp)
        ) {
            val shape = RoundedCornerShape(16.dp)
            Box(
                modifier = Modifier
                    .shadow(
                        elevation = if (p.isDark) 2.dp else 8.dp,
                        shape = shape,
                        ambientColor = p.ambientShadow,
                        spotColor = p.spotShadow
                    )
                    .clip(shape)
                    .background(if (hasErr) p.dangerSoft else p.surface)
                    .border(1.dp, if (hasErr) p.danger.copy(alpha = 0.35f) else p.borderStrong, shape)
                    .clickable { viewModel.clearBanner() }
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Text(
                    text = bannerText,
                    fontFamily = CherryHostGrotesk,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (hasErr) p.danger else p.textPrimary,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }

    if (showSyncModal) {
        SyncSettingsModal(
            serverUrl = state.serverUrl,
            syncConnected = state.syncConnected,
            isSyncing = state.isSyncing,
            lastSyncStatus = state.lastSyncStatus,
            pendingOutboxCount = state.pendingSyncCount,
            clientId = viewModel.syncManager.prefs.clientId,
            appLockEnabled = state.isAppLockEnabled,
            themeMode = themeMode,
            accessibilityOk = state.isAccessibilityGranted,
            vpnPreparedOk = state.isVpnPrepared,
            exactAlarmOk = state.isExactAlarmPermitted,
            onDismiss = { showSyncModal = false },
            onSaveServerUrl = { viewModel.setServerUrl(it) },
            onSyncNow = { viewModel.syncNow() },
            onFullBackup = { viewModel.pushFullBackup() },
            onToggleAppLock = { viewModel.toggleAppLockEnabled(it) },
            onChangeTheme = { viewModel.themePreferences.setThemeMode(it) }
        )
    }
}

@Composable
private fun LemonLockScreen(
    viewModel: MainViewModel,
    onUnlockSuccess: () -> Unit
) {
    val p = LocalLemonPalette.current
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    val syncPrefs = viewModel.syncManager.prefs

    // Exact Cherry Lock Screen geometry: pastel lemon light / matte charcoal dark + Azeret Mono wordmark
    val canvasBg = if (p.isDark) Color(0xFF32322F) else Color(0xFFFFF2B2)
    val wordmarkInk = if (p.isDark) Color(0xFFF4F3EF) else Color(0xFF1A170D)
    val subtleInk = if (p.isDark) Color(0xFFB3B0A8) else Color(0xFF6B5B1E)
    val fpTint = if (p.isDark) Color(0xFFFBDB7B) else Color(0xFFCA8A04)
    val actionSurface = if (p.isDark) Color(0xFF222220) else Color(0x181A170D)
    val actionBorder = if (p.isDark) Color(0x26FFFFFF) else Color(0x241A170D)

    val lockoutUntilMs by syncPrefs.biometricLockoutUntilMs.collectAsState()
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var usePinFallback by remember { mutableStateOf(false) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var promptLaunched by remember { mutableStateOf(false) }

    val remainingSec = ((lockoutUntilMs - nowMs) / 1000L).coerceAtLeast(0L)
    val isLockedOut = lockoutUntilMs > 0L && remainingSec > 0L

    fun launchBiometric(pinMode: Boolean = false) {
        val act = activity ?: return
        val bm = BiometricManager.from(act)
        val authenticators = if (pinMode && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            BIOMETRIC_STRONG or DEVICE_CREDENTIAL
        } else {
            BIOMETRIC_STRONG
        }
        val canAuth = bm.canAuthenticate(authenticators)
        if (canAuth != BiometricManager.BIOMETRIC_SUCCESS) {
            statusMessage = if (canAuth == BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED) {
                "Enroll fingerprint in Settings"
            } else {
                "Biometric hardware unavailable"
            }
            return
        }
        val executor = ContextCompat.getMainExecutor(act)
        val prompt = BiometricPrompt(
            act,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    syncPrefs.clearBiometricLockout()
                    statusMessage = null
                    usePinFallback = false
                    onUnlockSuccess()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    when (errorCode) {
                        BiometricPrompt.ERROR_LOCKOUT -> {
                            syncPrefs.setBiometricLockoutUntil(System.currentTimeMillis() + 5 * 60_000L)
                            statusMessage = null
                        }
                        BiometricPrompt.ERROR_LOCKOUT_PERMANENT -> {
                            usePinFallback = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R
                            syncPrefs.setBiometricLockoutUntil(System.currentTimeMillis() + 5 * 60_000L)
                            statusMessage = null
                        }
                        BiometricPrompt.ERROR_NEGATIVE_BUTTON,
                        BiometricPrompt.ERROR_USER_CANCELED -> {
                            statusMessage = "Fingerprint required"
                        }
                        BiometricPrompt.ERROR_CANCELED -> Unit
                        else -> statusMessage = errString.toString()
                    }
                }

                override fun onAuthenticationFailed() {
                    val lockedUntil = syncPrefs.recordBiometricFailure(maxAttempts = 5, lockoutMs = 5 * 60_000L)
                    if (lockedUntil > 0L) statusMessage = null
                }
            }
        )
        val builder = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Lemon")
            .setSubtitle(if (pinMode) "Use device PIN or pattern" else "Touch fingerprint sensor to unlock")
            .setAllowedAuthenticators(authenticators)
        if (!pinMode) builder.setNegativeButtonText("Cancel")
        runCatching { prompt.authenticate(builder.build()) }
    }

    LaunchedEffect(lockoutUntilMs) {
        if (lockoutUntilMs <= 0L) return@LaunchedEffect
        while (true) {
            val cur = System.currentTimeMillis()
            nowMs = cur
            if (cur >= lockoutUntilMs) {
                syncPrefs.clearBiometricLockout()
                usePinFallback = false
                statusMessage = null
                launchBiometric(false)
                break
            }
            delay(1000L)
        }
    }

    LaunchedEffect(Unit) {
        if (!promptLaunched && !isLockedOut) {
            promptLaunched = true
            launchBiometric(false)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(canvasBg)
            .windowInsetsPadding(WindowInsets.statusBars)
            .windowInsetsPadding(WindowInsets.navigationBars)
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(bottom = 36.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Image(
                painter = painterResource(R.drawable.ic_lemon_mark),
                contentDescription = "Lemon",
                modifier = Modifier.size(92.dp),
                contentScale = ContentScale.Fit
            )
            Text(
                text = "Lemon",
                fontFamily = AzeretMono,
                fontSize = 30.sp,
                fontWeight = FontWeight.Bold,
                color = wordmarkInk,
                letterSpacing = (-0.5).sp
            )
        }

        if (isLockedOut || statusMessage != null || usePinFallback) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 44.dp, start = 24.dp, end = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (isLockedOut) {
                    val mins = remainingSec / 60L
                    val secs = remainingSec % 60L
                    Text(
                        text = "Too many attempts · try again in %d:%02d".format(mins, secs),
                        fontFamily = CherryHostGrotesk,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = subtleInk
                    )
                } else if (statusMessage != null) {
                    Text(
                        text = statusMessage!!,
                        fontFamily = CherryHostGrotesk,
                        fontSize = 12.5.sp,
                        color = subtleInk,
                        textAlign = TextAlign.Center
                    )
                }
                if (!isLockedOut || usePinFallback) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(actionSurface)
                            .border(1.dp, actionBorder, RoundedCornerShape(50))
                            .clickable {
                                if (statusMessage == "Enroll fingerprint in Settings") {
                                    runCatching { context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS)) }
                                } else {
                                    launchBiometric(usePinFallback)
                                }
                            }
                            .padding(horizontal = 20.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Fingerprint,
                            contentDescription = null,
                            tint = fpTint,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = when {
                                statusMessage == "Enroll fingerprint in Settings" -> "Open Settings"
                                usePinFallback -> "Use phone PIN"
                                else -> "Tap to unlock"
                            },
                            fontFamily = CherryHostGrotesk,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = wordmarkInk,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
                Text(
                    text = "Close",
                    fontFamily = CherryHostGrotesk,
                    fontSize = 12.5.sp,
                    color = subtleInk,
                    modifier = Modifier
                        .clickable { activity?.finish() }
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                )
            }
        }
    }
}
