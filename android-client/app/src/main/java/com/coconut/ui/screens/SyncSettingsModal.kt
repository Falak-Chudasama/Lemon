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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coconut.ui.AppThemeMode
import com.coconut.ui.components.LemonParityInputField
import com.coconut.ui.components.LemonParityModalDialog
import com.coconut.ui.components.LemonParitySegmentedPills
import com.coconut.ui.components.ModalCloseButton
import com.coconut.ui.components.ReliabilityRow
import com.coconut.ui.theme.AzeretMono
import com.coconut.ui.theme.CherryHostGrotesk
import com.coconut.ui.theme.LocalLemonPalette
import kotlinx.coroutines.delay

@Composable
fun SyncSettingsModal(
    serverUrl: String,
    syncConnected: Boolean,
    isSyncing: Boolean,
    lastSyncStatus: String,
    pendingOutboxCount: Int,
    clientId: String,
    appLockEnabled: Boolean,
    themeMode: AppThemeMode,
    accessibilityOk: Boolean,
    vpnPreparedOk: Boolean,
    exactAlarmOk: Boolean,
    onDismiss: () -> Unit,
    onSaveServerUrl: (String) -> Unit,
    onSyncNow: () -> Unit,
    onFullBackup: () -> Unit,
    onToggleAppLock: (Boolean) -> Unit,
    onChangeTheme: (AppThemeMode) -> Unit
) {
    val p = LocalLemonPalette.current
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    var urlDraft by remember(serverUrl) { mutableStateOf(serverUrl) }
    var editingUrl by remember { mutableStateOf(false) }
    var copiedUrl by remember { mutableStateOf(false) }

    val syncRotation = if (isSyncing) {
        rememberInfiniteTransition(label = "syncSpin").animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(900, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "syncAngle"
        ).value
    } else 0f

    LaunchedEffect(copiedUrl) {
        if (copiedUrl) {
            delay(1800)
            copiedUrl = false
        }
    }

    val pm = context.getSystemService(PowerManager::class.java)
    val batteryUnrestricted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
        pm?.isIgnoringBatteryOptimizations(context.packageName) ?: false
    } else true

    LemonParityModalDialog(onDismiss = onDismiss) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Settings",
                fontFamily = AzeretMono,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = p.textPrimary
            )
            ModalCloseButton(onClick = onDismiss)
        }

        Spacer(Modifier.height(14.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "TAILSCALE SYNC NODE",
                fontFamily = AzeretMono,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Medium,
                color = p.textMuted
            )
            Text(
                text = if (editingUrl) "Cancel" else "Edit",
                fontFamily = CherryHostGrotesk,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = p.accentText,
                modifier = Modifier.clickable { editingUrl = !editingUrl }
            )
        }
        Spacer(Modifier.height(6.dp))
        if (editingUrl) {
            LemonParityInputField(
                value = urlDraft,
                onValueChange = { urlDraft = it },
                placeholder = "https://leopard.tail067772.ts.net:8442",
                mono = true
            )
            Spacer(Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(p.accent)
                    .clickable {
                        onSaveServerUrl(urlDraft.trim())
                        editingUrl = false
                    }
                    .padding(horizontal = 14.dp, vertical = 7.dp)
            ) {
                Text(
                    text = "Save URL",
                    fontFamily = CherryHostGrotesk,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = p.onAccent
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(p.inputBg)
                    .border(1.dp, p.border, RoundedCornerShape(10.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Text(
                    text = serverUrl,
                    fontFamily = AzeretMono,
                    fontSize = 11.5.sp,
                    color = p.textPrimary,
                    maxLines = 2
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (copiedUrl) p.positiveSoft else p.iconButtonBg)
                    .clickable {
                        clipboard.setText(AnnotatedString(serverUrl))
                        copiedUrl = true
                    }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = if (copiedUrl) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                    contentDescription = "Copy URL",
                    tint = if (copiedUrl) p.positive else p.textSecondary,
                    modifier = Modifier.size(13.dp)
                )
                Text(
                    text = if (copiedUrl) "Copied" else "Copy",
                    fontFamily = CherryHostGrotesk,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (copiedUrl) p.positive else p.textPrimary
                )
            }

            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(p.iconButtonBg)
                    .clickable(enabled = !isSyncing, onClick = onFullBackup)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.CloudUpload,
                    contentDescription = "Backup",
                    tint = p.textSecondary,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = "Backup",
                    fontFamily = CherryHostGrotesk,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = p.textPrimary
                )
            }

            Spacer(Modifier.weight(1f))
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(p.accent)
                    .clickable(enabled = !isSyncing, onClick = onSyncNow)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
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
                    text = if (isSyncing) "Syncing" else "Sync",
                    fontFamily = CherryHostGrotesk,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = p.onAccent
                )
            }
        }

        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = lastSyncStatus,
                fontFamily = AzeretMono,
                fontSize = 10.5.sp,
                color = if (syncConnected) p.positive else p.textMuted
            )
            if (pendingOutboxCount > 0) {
                Text(
                    text = "· $pendingOutboxCount queued",
                    fontFamily = AzeretMono,
                    fontSize = 10.5.sp,
                    color = p.accentText
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = "node:$clientId · Android allows 1 VPN at a time; connect Tailscale briefly to sync.",
            fontFamily = CherryHostGrotesk,
            fontSize = 11.5.sp,
            color = p.textMuted
        )

        Spacer(Modifier.height(14.dp))
        HorizontalDivider(thickness = 1.dp, color = p.border)
        Spacer(Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Biometric app lock",
                fontFamily = CherryHostGrotesk,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = p.textPrimary
            )
            Switch(
                checked = appLockEnabled,
                onCheckedChange = onToggleAppLock,
                colors = SwitchDefaults.colors(
                    checkedTrackColor = p.accent,
                    checkedThumbColor = p.onAccent
                )
            )
        }

        Spacer(Modifier.height(10.dp))
        Text(
            text = "THEME",
            fontFamily = AzeretMono,
            fontSize = 10.5.sp,
            color = p.textMuted
        )
        Spacer(Modifier.height(6.dp))
        LemonParitySegmentedPills(
            options = listOf("System", "Light", "Dark"),
            selected = when (themeMode) {
                AppThemeMode.LIGHT -> "Light"
                AppThemeMode.DARK -> "Dark"
                AppThemeMode.SYSTEM -> "System"
            },
            onSelect = { opt ->
                onChangeTheme(
                    when (opt) {
                        "Light" -> AppThemeMode.LIGHT
                        "Dark" -> AppThemeMode.DARK
                        else -> AppThemeMode.SYSTEM
                    }
                )
            }
        )

        Spacer(Modifier.height(14.dp))
        Text(
            text = "RELIABILITY",
            fontFamily = AzeretMono,
            fontSize = 10.5.sp,
            color = p.textMuted
        )
        Spacer(Modifier.height(6.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(p.inputBg)
        ) {
            ReliabilityRow("Accessibility snap", accessibilityOk) {
                runCatching { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            }
            HorizontalDivider(modifier = Modifier.padding(horizontal = 12.dp), thickness = 1.dp, color = p.border)
            ReliabilityRow("Local DNS VPN slot", vpnPreparedOk) {
                runCatching { context.startActivity(Intent(Settings.ACTION_VPN_SETTINGS)) }
            }
            HorizontalDivider(modifier = Modifier.padding(horizontal = 12.dp), thickness = 1.dp, color = p.border)
            ReliabilityRow("Exact alarms", exactAlarmOk) {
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
            HorizontalDivider(modifier = Modifier.padding(horizontal = 12.dp), thickness = 1.dp, color = p.border)
            ReliabilityRow("Battery unrestricted", batteryUnrestricted) {
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                            data = Uri.parse("package:${context.packageName}")
                        }
                    )
                }
            }
        }
    }
}
