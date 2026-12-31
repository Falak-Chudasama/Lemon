package com.coconut.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coconut.R
import com.coconut.ui.AppThemeMode
import com.coconut.ui.MainViewModel
import com.coconut.ui.ThemePreferences
import com.coconut.ui.components.LemonIconWell
import com.coconut.ui.components.LemonParityInputField
import com.coconut.ui.components.LemonParitySegmentedPills
import com.coconut.ui.components.LemonPillButton
import com.coconut.ui.components.LemonPillVariant
import com.coconut.ui.components.LemonSectionHeader
import com.coconut.ui.components.LemonToggle
import com.coconut.ui.components.MonoTag
import com.coconut.ui.components.ReliabilityRow
import com.coconut.ui.theme.AzeretMono
import com.coconut.ui.theme.CherryHostGrotesk
import com.coconut.ui.theme.LemonPageTitleStyle
import com.coconut.ui.theme.LocalLemonPalette
import com.coconut.ui.theme.lemonCard
import kotlinx.coroutines.delay

@Composable
fun SettingsScreen(viewModel: MainViewModel) {
    val state by viewModel.state.collectAsState()
    val p = LocalLemonPalette.current
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val themeMode by ThemePreferences.themeModeFlow.collectAsState()

    var copied by remember { mutableStateOf(false) }
    var editingUrl by remember { mutableStateOf(false) }
    var urlDraft by remember(state.serverUrl) { mutableStateOf(state.serverUrl) }

    val syncRotation = if (state.isSyncing) {
        rememberInfiniteTransition(label = "settingsSyncSpin").animateFloat(
            initialValue = 0f,
            targetValue = -360f,
            animationSpec = infiniteRepeatable(
                animation = tween(850, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "settingsSyncAngle"
        ).value
    } else 0f

    LaunchedEffect(copied) {
        if (copied) {
            delay(1800)
            copied = false
        }
    }

    val pm = context.getSystemService(PowerManager::class.java)
    val batteryUnrestricted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
        pm?.isIgnoringBatteryOptimizations(context.packageName) ?: false
    } else true

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(p.bg),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 1. Clean Header
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Settings", style = LemonPageTitleStyle.copy(color = p.textPrimary))
                Text(
                    text = "Tailscale backup & device reliability",
                    fontFamily = CherryHostGrotesk,
                    fontSize = 12.5.sp,
                    color = p.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // 2. Tailscale Sync Card
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .lemonCard(p)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    LemonIconWell(
                        icon = if (state.syncConnected) Icons.Rounded.CloudDone else Icons.Rounded.CloudOff,
                        tint = if (state.syncConnected) p.positive else p.textSecondary,
                        background = if (state.syncConnected) p.positiveSoft else p.iconButtonBg
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Tailscale sync",
                            fontFamily = CherryHostGrotesk,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = p.textPrimary,
                            maxLines = 1
                        )
                        Text(
                            text = buildString {
                                append(state.lastSyncStatus)
                                if (state.pendingSyncCount > 0) append(" · ${state.pendingSyncCount} queued")
                            },
                            fontFamily = CherryHostGrotesk,
                            fontSize = 12.sp,
                            color = if (state.syncConnected) p.positive else p.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    MonoTag(
                        text = if (state.syncConnected) "Online" else "Offline",
                        color = if (state.syncConnected) p.positive else p.textMuted,
                        background = if (state.syncConnected) p.positiveSoft else p.inputBg,
                        dotColor = if (state.syncConnected) p.positive else p.textMuted.copy(alpha = 0.5f)
                    )
                }

                if (editingUrl) {
                    LemonParityInputField(
                        value = urlDraft,
                        onValueChange = { urlDraft = it },
                        placeholder = "https://leopard.tail067772.ts.net:8442",
                        mono = true
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LemonPillButton(
                            text = "Save",
                            onClick = {
                                viewModel.setServerUrl(urlDraft.trim())
                                editingUrl = false
                            },
                            variant = LemonPillVariant.PRIMARY,
                            compact = true
                        )
                        LemonPillButton(
                            text = "Cancel",
                            onClick = { editingUrl = false },
                            variant = LemonPillVariant.SECONDARY,
                            compact = true
                        )
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Server URL",
                                fontFamily = CherryHostGrotesk,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = p.textMuted
                            )
                            Text(
                                text = "Edit",
                                fontFamily = CherryHostGrotesk,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = p.accentText,
                                modifier = Modifier.clickable { editingUrl = true }
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(p.inputBg)
                                .border(1.dp, p.border, RoundedCornerShape(10.dp))
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Text(
                                text = state.serverUrl,
                                fontFamily = AzeretMono,
                                fontSize = 11.sp,
                                lineHeight = 16.sp,
                                color = p.textPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LemonPillButton(
                        text = if (copied) "Copied" else "Copy",
                        onClick = {
                            clipboard.setText(AnnotatedString(state.serverUrl))
                            copied = true
                        },
                        variant = LemonPillVariant.SECONDARY,
                        icon = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                        compact = true
                    )
                    if (state.isTailscaleInstalled) {
                        LemonPillButton(
                            text = if (state.isTailscaleVpnActive) "TS Off" else "TS On",
                            onClick = { viewModel.toggleTailscaleVpn(!state.isTailscaleVpnActive) },
                            variant = LemonPillVariant.SECONDARY,
                            icon = Icons.Rounded.VpnKey,
                            enabled = !state.isSwitchingTailscale,
                            compact = true
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(p.accent)
                            .clickable(enabled = !state.isSyncing && !state.isSwitchingTailscale) {
                                if (state.isTailscaleInstalled && !state.syncConnected) {
                                    viewModel.syncViaTailscale(restoreDnsAfter = true)
                                } else {
                                    viewModel.syncNow()
                                }
                            }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Sync,
                            contentDescription = "Sync now",
                            tint = p.onAccent,
                            modifier = Modifier
                                .size(14.dp)
                                .rotate(syncRotation)
                        )
                        Text(
                            text = if (state.isSyncing) "Syncing" else "Sync",
                            fontFamily = CherryHostGrotesk,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = p.onAccent,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                Text(
                    text = "MongoDB backup · Desktop enforcement off · ${viewModel.syncManager.prefs.clientId}",
                    fontFamily = CherryHostGrotesk,
                    fontSize = 11.5.sp,
                    color = p.textMuted,
                    maxLines = 2
                )
            }
        }

        // 3. Preferences Card
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                LemonSectionHeader(title = "Preferences")
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .lemonCard(p)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (state.isAppLockEnabled) p.accentSoft else p.iconButtonBg),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_fingerprint),
                                contentDescription = null,
                                tint = if (state.isAppLockEnabled) p.accentText else p.textSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Biometric app lock",
                                fontFamily = CherryHostGrotesk,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                color = p.textPrimary
                            )
                            Text(
                                text = "Require fingerprint on open",
                                fontFamily = CherryHostGrotesk,
                                fontSize = 12.sp,
                                color = p.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        LemonToggle(
                            checked = state.isAppLockEnabled,
                            onCheckedChange = { viewModel.toggleAppLockEnabled(it) }
                        )
                    }

                    HorizontalDivider(thickness = 1.dp, color = p.border)

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Appearance",
                            fontFamily = CherryHostGrotesk,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = p.textMuted
                        )
                        LemonParitySegmentedPills(
                            options = listOf("System", "Light", "Dark"),
                            selected = when (themeMode) {
                                AppThemeMode.LIGHT -> "Light"
                                AppThemeMode.DARK -> "Dark"
                                AppThemeMode.SYSTEM -> "System"
                            },
                            onSelect = { opt ->
                                viewModel.themePreferences.setThemeMode(
                                    when (opt) {
                                        "Light" -> AppThemeMode.LIGHT
                                        "Dark" -> AppThemeMode.DARK
                                        else -> AppThemeMode.SYSTEM
                                    }
                                )
                            }
                        )
                    }
                }
            }
        }

        // 4. Reliability Card
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                LemonSectionHeader(title = "Reliability")
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .lemonCard(p)
                ) {
                    ReliabilityRow(
                        label = "Accessibility snap",
                        subtitle = "Required to intercept snapped apps",
                        ok = state.isAccessibilityGranted,
                        icon = Icons.Rounded.AccessibilityNew
                    ) {
                        runCatching { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                    }
                    HorizontalDivider(modifier = Modifier.padding(start = 62.dp, end = 16.dp), thickness = 1.dp, color = p.border)
                    ReliabilityRow(
                        label = "Local DNS VPN",
                        subtitle = "Filters domains & runs multiple DNS",
                        ok = state.isVpnPrepared,
                        icon = Icons.Rounded.VpnKey
                    ) {
                        runCatching { context.startActivity(Intent(Settings.ACTION_VPN_SETTINGS)) }
                    }
                    HorizontalDivider(modifier = Modifier.padding(start = 62.dp, end = 16.dp), thickness = 1.dp, color = p.border)
                    ReliabilityRow(
                        label = "Exact schedule alarms",
                        subtitle = "Switches Focus & Night lock on time",
                        ok = state.isExactAlarmPermitted,
                        icon = Icons.Rounded.Alarm
                    ) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                                        data = Uri.parse("package:${context.packageName}")
                                    }
                                )
                            }
                        }
                    }
                    HorizontalDivider(modifier = Modifier.padding(start = 62.dp, end = 16.dp), thickness = 1.dp, color = p.border)
                    ReliabilityRow(
                        label = "Battery unrestricted",
                        subtitle = "Keeps DNS & Snap alive in background",
                        ok = batteryUnrestricted,
                        icon = Icons.Rounded.BatteryChargingFull
                    ) {
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                                    data = Uri.parse("package:${context.packageName}")
                                }
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                }
            }
        }
    }
}
