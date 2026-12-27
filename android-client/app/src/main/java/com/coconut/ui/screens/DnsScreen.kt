package com.coconut.ui.screens

import android.app.Activity
import android.app.TimePickerDialog
import android.net.VpnService
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coconut.data.DnsScheduleMode
import com.coconut.data.DnsServerEntity
import com.coconut.data.DnsServerRole
import com.coconut.policy.ActiveDnsProfileMode
import com.coconut.policy.VpnRuntimeState
import com.coconut.ui.MainViewModel
import com.coconut.ui.components.LemonParitySegmentedPills
import com.coconut.ui.components.MonoTag
import com.coconut.ui.components.TelemetryWell
import com.coconut.ui.theme.AzeretMono
import com.coconut.ui.theme.CherryHostGrotesk
import com.coconut.ui.theme.LemonPageTitleStyle
import com.coconut.ui.theme.LemonParityShapes
import com.coconut.ui.theme.LocalLemonPalette
import com.coconut.ui.theme.lemonCard

@Composable
fun DnsScreen(viewModel: MainViewModel) {
    val state by viewModel.state.collectAsState()
    val p = LocalLemonPalette.current
    val context = LocalContext.current

    var filterMode by remember { mutableStateOf("All") }
    var showServerModal by remember { mutableStateOf(false) }
    var editingServer by remember { mutableStateOf<DnsServerEntity?>(null) }

    val vpnPrepareLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            viewModel.toggleDns(true)
        }
    }

    val schedule = state.dnsSchedule
    val schedStartH = schedule?.startHour ?: 23
    val schedStartM = schedule?.startMinute ?: 0
    val schedEndH = schedule?.endHour ?: 6
    val schedEndM = schedule?.endMinute ?: 0
    val schedLabel = "%02d:%02d–%02d:%02d".format(schedStartH, schedStartM, schedEndH, schedEndM)

    val (statusText, statusColor, statusBg) = when (state.vpnRuntimeState) {
        VpnRuntimeState.PROTECTED -> Triple("PROTECTED", p.positive, p.positiveSoft)
        VpnRuntimeState.STARTING, VpnRuntimeState.RECOVERING -> Triple("STARTING", p.info, p.infoSoft)
        VpnRuntimeState.RUNNING -> Triple("TUN OPEN", p.info, p.infoSoft)
        VpnRuntimeState.REVOKED -> Triple("VPN PAUSED", p.warning, p.warningSoft)
        VpnRuntimeState.FAILED -> Triple("ERROR", p.danger, p.dangerSoft)
        else -> Triple("OFF", p.textMuted, p.iconButtonBg)
    }

    val modeLabel = when (state.activeDnsMode) {
        ActiveDnsProfileMode.QUARANTINE -> "QUARANTINE"
        ActiveDnsProfileMode.FOCUS -> "FOCUS MODE"
        ActiveDnsProfileMode.NIGHT -> "NIGHT $schedLabel"
        ActiveDnsProfileMode.FREE_TIME -> "FREE TIME"
    }

    val filteredServers = remember(state.dnsServers, filterMode) {
        when (filterMode) {
            "Free" -> state.dnsServers.filter { it.scheduleMode == DnsScheduleMode.FREE_TIME || it.scheduleMode == DnsScheduleMode.ALWAYS }
            "Focus/Night" -> state.dnsServers.filter { it.scheduleMode == DnsScheduleMode.FOCUS_NIGHT || it.scheduleMode == DnsScheduleMode.ALWAYS }
            "Always" -> state.dnsServers.filter { it.scheduleMode == DnsScheduleMode.ALWAYS }
            else -> state.dnsServers
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(p.bg),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Page Header (Azeret Mono matching Cherry's Newsreader page title)
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("DNS", style = LemonPageTitleStyle.copy(color = p.textPrimary))
                    Text(
                        text = "PARALLEL MULTI-UPSTREAM FIREWALL",
                        fontFamily = AzeretMono,
                        fontSize = 10.sp,
                        letterSpacing = 0.5.sp,
                        color = p.textMuted
                    )
                }
                MonoTag(text = statusText, color = statusColor, background = statusBg)
            }
        }

        // Tailscale / VPN takeover friendly notice
        if (state.vpnRuntimeState == VpnRuntimeState.REVOKED && state.effectiveDnsDesired) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(LemonParityShapes.card)
                        .background(p.warningSoft)
                        .border(1.dp, p.warning.copy(alpha = 0.35f), LemonParityShapes.card)
                        .clickable {
                            val prepare = VpnService.prepare(context)
                            if (prepare != null) vpnPrepareLauncher.launch(prepare)
                            else viewModel.toggleDns(true)
                        }
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "DNS paused by another VPN",
                            fontFamily = CherryHostGrotesk,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = p.textPrimary
                        )
                        Text(
                            text = "Finished syncing with Tailscale? Tap to resume Lemon DNS.",
                            fontFamily = CherryHostGrotesk,
                            fontSize = 12.sp,
                            color = p.textSecondary
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    MonoTag(text = "RESUME", color = p.onAccent, background = p.accent)
                }
            }
        }

        // Hero Engine Control Card
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .lemonCard(p)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Local Loopback Shield",
                            fontFamily = CherryHostGrotesk,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = p.textPrimary
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            MonoTag(
                                text = modeLabel,
                                color = if (state.activeDnsMode == ActiveDnsProfileMode.FREE_TIME) p.info else p.accentText,
                                background = if (state.activeDnsMode == ActiveDnsProfileMode.FREE_TIME) p.infoSoft else p.accentSoft
                            )
                            MonoTag(
                                text = "BLOCK-WINS",
                                color = p.textSecondary,
                                background = p.inputBg
                            )
                        }
                    }
                    Switch(
                        checked = state.effectiveDnsDesired,
                        onCheckedChange = { enable ->
                            if (enable) {
                                val prepare = VpnService.prepare(context)
                                if (prepare != null) vpnPrepareLauncher.launch(prepare)
                                else viewModel.toggleDns(true)
                            } else {
                                viewModel.toggleDns(false)
                            }
                        },
                        colors = SwitchDefaults.colors(
                            checkedTrackColor = p.accent,
                            checkedThumbColor = p.onAccent
                        )
                    )
                }

                // Deep Networking Telemetry Strip
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TelemetryWell("ACTIVE DNS", "${state.activeServerIds.size} ALL", p.accentText, Modifier.weight(1f))
                    TelemetryWell("BLOCKED", state.blockedQueryCount.toString(), p.danger, Modifier.weight(1f))
                    TelemetryWell("ALLOWED", state.allowedQueryCount.toString(), p.positive, Modifier.weight(1f))
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "TUN 10.255.0.2 · fd00::2 · ZERO QUERY LOGS",
                        fontFamily = AzeretMono,
                        fontSize = 10.sp,
                        color = p.textMuted
                    )
                    Text(
                        text = "${state.domainRules.count { it.ruleType == "BLOCK" && it.isEnabled }} rules",
                        fontFamily = AzeretMono,
                        fontSize = 10.sp,
                        color = p.textMuted
                    )
                }
            }
        }

        // Focus Mode & Editable Schedule Window Card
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
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Rounded.Bolt, null, tint = p.accentText, modifier = Modifier.size(16.dp))
                        Text(
                            text = "Focus Mode",
                            fontFamily = CherryHostGrotesk,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = p.textPrimary
                        )
                    }
                    if (state.isFocusActive) {
                        val m = state.focusRemainingSeconds / 60L
                        val s = state.focusRemainingSeconds % 60L
                        MonoTag(
                            text = "%02d:%02d".format(m, s),
                            color = p.onAccent,
                            background = p.accent
                        )
                    }
                }

                if (state.isFocusActive) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Running Focus/Night DNS stack",
                            fontFamily = CherryHostGrotesk,
                            fontSize = 12.5.sp,
                            color = p.textSecondary
                        )
                        Box(
                            modifier = Modifier
                                .clip(LemonParityShapes.pill)
                                .background(p.dangerSoft)
                                .clickable { viewModel.stopFocusMode() }
                                .padding(horizontal = 14.dp, vertical = 7.dp)
                        ) {
                            Text("End Focus", fontFamily = CherryHostGrotesk, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.danger)
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(25, 45, 60, 90).forEach { mins ->
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(LemonParityShapes.pill)
                                    .background(p.inputBg)
                                    .border(1.dp, p.border, LemonParityShapes.pill)
                                    .clickable { viewModel.startFocusMode(mins) }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "${mins}m",
                                    fontFamily = AzeretMono,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = p.textPrimary
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(thickness = 1.dp, color = p.border)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .clickable {
                                TimePickerDialog(
                                    context,
                                    { _, sh, sm ->
                                        TimePickerDialog(
                                            context,
                                            { _, eh, em ->
                                                viewModel.updateScheduleWindow(sh, sm, eh, em)
                                            },
                                            schedEndH,
                                            schedEndM,
                                            true
                                        ).show()
                                    },
                                    schedStartH,
                                    schedStartM,
                                    true
                                ).show()
                            }
                    ) {
                        Icon(Icons.Rounded.Schedule, null, tint = p.textSecondary, modifier = Modifier.size(16.dp))
                        Column {
                            Text(
                                text = "Scheduled Focus Window",
                                fontFamily = CherryHostGrotesk,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = p.textPrimary
                            )
                            Text(
                                text = "$schedLabel · Tap to edit",
                                fontFamily = AzeretMono,
                                fontSize = 10.5.sp,
                                color = p.accentText
                            )
                        }
                    }
                    Switch(
                        checked = schedule?.enabled ?: true,
                        onCheckedChange = { viewModel.setScheduleEnabled(it) },
                        colors = SwitchDefaults.colors(
                            checkedTrackColor = p.accent,
                            checkedThumbColor = p.onAccent
                        )
                    )
                }
            }
        }

        // Multi-DNS Servers Section Header + Add button
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "DNS SERVERS (${state.dnsServers.count { it.isEnabled }}/${state.dnsServers.size})",
                            fontFamily = AzeretMono,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = p.textMuted
                        )
                        Text(
                            text = "All active filter servers query in parallel",
                            fontFamily = CherryHostGrotesk,
                            fontSize = 12.sp,
                            color = p.textSecondary
                        )
                    }
                    Row(
                        modifier = Modifier
                            .clip(LemonParityShapes.pill)
                            .background(p.accent)
                            .clickable {
                                editingServer = null
                                showServerModal = true
                            }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.Rounded.Add, "Add DNS", tint = p.onAccent, modifier = Modifier.size(15.dp))
                        Text("Add", fontFamily = CherryHostGrotesk, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.onAccent)
                    }
                }

                LemonParitySegmentedPills(
                    options = listOf("All", "Free", "Focus/Night", "Always"),
                    selected = filterMode,
                    onSelect = { filterMode = it }
                )
            }
        }

        // Multi-DNS Grouped Container
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .lemonCard(p)
            ) {
                if (filteredServers.isEmpty()) {
                    Text(
                        text = "No DNS servers in this mode. Tap + Add to add one.",
                        fontFamily = CherryHostGrotesk,
                        fontSize = 13.sp,
                        color = p.textMuted,
                        modifier = Modifier.padding(18.dp)
                    )
                } else {
                    filteredServers.forEachIndexed { idx, server ->
                        val isLive = server.id in state.activeServerIds
                        val telemetry = state.serverTelemetry[server.id]
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    editingServer = server
                                    showServerModal = true
                                }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(
                                                when {
                                                    !server.isEnabled -> p.textMuted.copy(alpha = 0.25f)
                                                    isLive -> p.positive
                                                    else -> p.accentText.copy(alpha = 0.6f)
                                                }
                                            )
                                    )
                                    Text(
                                        text = server.name,
                                        fontFamily = CherryHostGrotesk,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = p.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    MonoTag(
                                        text = server.protocol,
                                        color = p.info,
                                        background = p.infoSoft
                                    )
                                }
                                Switch(
                                    checked = server.isEnabled,
                                    onCheckedChange = { viewModel.toggleDnsServer(server) },
                                    colors = SwitchDefaults.colors(
                                        checkedTrackColor = p.accent,
                                        checkedThumbColor = p.onAccent
                                    )
                                )
                            }

                            Text(
                                text = server.endpoint.ifBlank { server.primaryIp },
                                fontFamily = AzeretMono,
                                fontSize = 10.5.sp,
                                color = p.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )

                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val modeTag = when (server.scheduleMode) {
                                    DnsScheduleMode.FREE_TIME -> Triple("FREE TIME", p.info, p.infoSoft)
                                    DnsScheduleMode.FOCUS_NIGHT -> Triple("FOCUS/NIGHT", p.accentText, p.accentSoft)
                                    else -> Triple("ALWAYS", p.positive, p.positiveSoft)
                                }
                                MonoTag(
                                    text = modeTag.first,
                                    color = modeTag.second,
                                    background = modeTag.third,
                                    modifier = Modifier.clickable {
                                        val next = when (server.scheduleMode) {
                                            DnsScheduleMode.ALWAYS -> DnsScheduleMode.FREE_TIME
                                            DnsScheduleMode.FREE_TIME -> DnsScheduleMode.FOCUS_NIGHT
                                            else -> DnsScheduleMode.ALWAYS
                                        }
                                        viewModel.updateDnsServerScheduleMode(server, next)
                                    }
                                )
                                if (server.role == DnsServerRole.FALLBACK) {
                                    MonoTag("FALLBACK", p.textSecondary, p.inputBg)
                                }
                                if (telemetry != null && telemetry.latencyMs > 0) {
                                    MonoTag("${telemetry.latencyMs}ms", p.textPrimary, p.inputBg)
                                }
                                if (telemetry != null && telemetry.blockedCount > 0) {
                                    MonoTag("${telemetry.blockedCount} blk", p.danger, p.dangerSoft)
                                }
                            }
                        }
                        if (idx < filteredServers.lastIndex) {
                            HorizontalDivider(modifier = Modifier.padding(horizontal = 14.dp), thickness = 1.dp, color = p.border)
                        }
                    }
                }
            }
        }

        // Local HaGeZi Threat Intelligence Feeds
        item {
            val cfg = state.dnsConfig
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .lemonCard(p)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "LOCAL THREAT FEEDS",
                        fontFamily = AzeretMono,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = p.textMuted
                    )
                    Row(
                        modifier = Modifier
                            .clip(LemonParityShapes.pill)
                            .background(p.iconButtonBg)
                            .clickable(enabled = !state.isUpdatingBlocklist) { viewModel.triggerBlocklistUpdate() }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.Rounded.Refresh, null, tint = p.textSecondary, modifier = Modifier.size(13.dp))
                        Text(
                            text = if (state.isUpdatingBlocklist) "Updating" else "Update",
                            fontFamily = CherryHostGrotesk,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = p.textPrimary
                        )
                    }
                }

                FeedToggleRow("HaGeZi TIF Mini (Malware / Phishing)", cfg?.blockThreats ?: true) {
                    viewModel.updateDnsConfiguration(blockThreats = it)
                }
                HorizontalDivider(thickness = 1.dp, color = p.border)
                FeedToggleRow("HaGeZi NSFW (Adult Content)", cfg?.blockAdultContent ?: false) {
                    viewModel.updateDnsConfiguration(blockAdultContent = it)
                }
                HorizontalDivider(thickness = 1.dp, color = p.border)
                FeedToggleRow("HaGeZi Multi PRO Mini (Ads / Trackers)", cfg?.blockAdsTrackers ?: false) {
                    viewModel.updateDnsConfiguration(blockAds = it)
                }
                if (!state.blocklistStatus.isNullOrBlank()) {
                    Text(
                        text = state.blocklistStatus!!,
                        fontFamily = AzeretMono,
                        fontSize = 10.sp,
                        color = p.textMuted,
                        style = TextStyle(fontFeatureSettings = "tnum")
                    )
                }
            }
        }
    }

    if (showServerModal) {
        DnsServerModal(
            existing = editingServer,
            onDismiss = {
                showServerModal = false
                editingServer = null
            },
            onSave = { server ->
                viewModel.upsertDnsServer(server)
                showServerModal = false
                editingServer = null
            },
            onDelete = editingServer?.let { srv ->
                {
                    viewModel.deleteDnsServer(srv)
                    showServerModal = false
                    editingServer = null
                }
            }
        )
    }
}

@Composable
private fun FeedToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val p = LocalLemonPalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontFamily = CherryHostGrotesk,
            fontSize = 13.5.sp,
            color = p.textPrimary,
            modifier = Modifier.weight(1f)
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedTrackColor = p.accent,
                checkedThumbColor = p.onAccent
            )
        )
    }
}
