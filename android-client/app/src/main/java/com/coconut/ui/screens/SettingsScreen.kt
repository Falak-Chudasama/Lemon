package com.coconut.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coconut.ui.AppThemeMode
import com.coconut.ui.MainViewModel
import com.coconut.ui.ThemePreferences
import com.coconut.ui.components.LemonParitySegmentedPills
import com.coconut.ui.components.MonoTag
import com.coconut.ui.components.ReliabilityRow
import com.coconut.ui.components.TelemetryWell
import com.coconut.ui.theme.AzeretMono
import com.coconut.ui.theme.CherryHostGrotesk
import com.coconut.ui.theme.LemonPageTitleStyle
import com.coconut.ui.theme.LemonParityShapes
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
        item {
            Column {
                Text("Settings", style = LemonPageTitleStyle.copy(color = p.textPrimary))
                Text(
                    text = "TAILSCALE SYNC · NODE POLICY",
                    fontFamily = AzeretMono,
                    fontSize = 10.sp,
                    letterSpacing = 0.5.sp,
                    color = p.textMuted
                )
            }
        }

        // Tailscale MongoDB Sync Card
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
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(if (state.syncConnected) p.positive else p.textMuted.copy(alpha = 0.45f))
                        )
                        Text(
                            text = "Tailscale Sync",
                            fontFamily = CherryHostGrotesk,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = p.textPrimary
                        )
                    }
                    MonoTag(
                        text = if (state.syncConnected) "ONLINE" else "OFFLINE",
                        color = if (state.syncConnected) p.positive else p.textMuted,
                        background = if (state.syncConnected) p.positiveSoft else p.inputBg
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
                        fontSize = 11.5.sp,
                        color = p.textPrimary
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TelemetryWell("QUEUED", state.pendingSyncCount.toString(), p.accentText, Modifier.weight(1f))
                    TelemetryWell("STORE", "MONGO", p.positive, Modifier.weight(1f))
                    TelemetryWell("MODE", "PASSIVE", p.info, Modifier.weight(1f))
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .clip(LemonParityShapes.pill)
                            .background(if (copied) p.positiveSoft else p.iconButtonBg)
                            .clickable {
                                clipboard.setText(AnnotatedString(state.serverUrl))
                                copied = true
                            }
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy, null, tint = if (copied) p.positive else p.textSecondary, modifier = Modifier.size(14.dp))
                        Text(if (copied) "Copied" else "Copy", fontFamily = CherryHostGrotesk, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (copied) p.positive else p.textPrimary)
                    }
                    Row(
                        modifier = Modifier
                            .clip(LemonParityShapes.pill)
                            .background(p.iconButtonBg)
                            .clickable(enabled = !state.isSyncing) { viewModel.pushFullBackup() }
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(Icons.Rounded.CloudUpload, null, tint = p.textSecondary, modifier = Modifier.size(14.dp))
                        Text("Backup", fontFamily = CherryHostGrotesk, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.textPrimary)
                    }
                    Spacer(Modifier.weight(1f))
                    Row(
                        modifier = Modifier
                            .clip(LemonParityShapes.pill)
                            .background(p.accent)
                            .clickable(enabled = !state.isSyncing) { viewModel.syncNow() }
                            .padding(horizontal = 16.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(Icons.Rounded.Sync, null, tint = p.onAccent, modifier = Modifier.size(14.dp))
                        Text(if (state.isSyncing) "Syncing" else "Sync", fontFamily = CherryHostGrotesk, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.onAccent)
                    }
                }

                Text(
                    text = "${state.lastSyncStatus} · node:${viewModel.syncManager.prefs.clientId}",
                    fontFamily = AzeretMono,
                    fontSize = 10.sp,
                    color = p.textMuted
                )
            }
        }

        // Security Card
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .lemonCard(p)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("SECURITY & THEME", fontFamily = AzeretMono, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, color = p.textMuted)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Biometric App Lock", fontFamily = CherryHostGrotesk, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = p.textPrimary)
                        Text("Lock Lemon when switching apps", fontFamily = CherryHostGrotesk, fontSize = 12.sp, color = p.textMuted)
                    }
                    Switch(
                        checked = state.isAppLockEnabled,
                        onCheckedChange = { viewModel.toggleAppLockEnabled(it) },
                        colors = SwitchDefaults.colors(checkedTrackColor = p.accent, checkedThumbColor = p.onAccent)
                    )
                }
                HorizontalDivider(thickness = 1.dp, color = p.border)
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

        // Reliability Card
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .lemonCard(p)
            ) {
                Text(
                    text = "SYSTEM RELIABILITY",
                    fontFamily = AzeretMono,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = p.textMuted,
                    modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 6.dp)
                )
                ReliabilityRow("Accessibility Snap Hook", state.isAccessibilityGranted) {
                    runCatching { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                }
                HorizontalDivider(modifier = Modifier.padding(horizontal = 14.dp), thickness = 1.dp, color = p.border)
                ReliabilityRow("Local DNS VPN Consent", state.isVpnPrepared) {
                    runCatching { context.startActivity(Intent(Settings.ACTION_VPN_SETTINGS)) }
                }
                HorizontalDivider(modifier = Modifier.padding(horizontal = 14.dp), thickness = 1.dp, color = p.border)
                ReliabilityRow("Exact Schedule Alarms", state.isExactAlarmPermitted) {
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
                HorizontalDivider(modifier = Modifier.padding(horizontal = 14.dp), thickness = 1.dp, color = p.border)
                ReliabilityRow("Battery Unrestricted", batteryUnrestricted) {
                    runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                                data = Uri.parse("package:${context.packageName}")
                            }
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
            }
        }
    }
}
