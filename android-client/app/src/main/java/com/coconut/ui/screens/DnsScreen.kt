package com.coconut.ui.screens

import android.app.Activity
import android.net.VpnService
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.FilterAlt
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.VisibilityOff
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import com.coconut.data.DnsScheduleMode
import com.coconut.data.DnsServerEntity
import com.coconut.data.DnsServerRole
import com.coconut.dns.DnsScheduleManager
import com.coconut.policy.ActiveDnsProfileMode
import com.coconut.policy.VpnRuntimeState
import com.coconut.ui.MainViewModel
import com.coconut.ui.SiteIconCache
import com.coconut.ui.components.LemonIconWell
import com.coconut.ui.components.LemonParitySegmentedPills
import com.coconut.ui.components.LemonPillButton
import com.coconut.ui.components.LemonPillVariant
import com.coconut.ui.components.LemonSectionHeader
import com.coconut.ui.components.LemonTelemetryBar
import com.coconut.ui.components.LemonTelemetryItem
import com.coconut.ui.components.LemonToggle
import com.coconut.ui.components.MonoTag
import com.coconut.ui.theme.AzeretMono
import com.coconut.ui.theme.CherryHostGrotesk
import com.coconut.ui.theme.LemonPageTitleStyle
import com.coconut.ui.theme.LemonParityShapes
import com.coconut.ui.theme.LocalLemonPalette
import com.coconut.ui.theme.lemonCard

@OptIn(ExperimentalLayoutApi::class)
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

    val requestEnableDns: () -> Unit = {
        val prepare = VpnService.prepare(context)
        if (prepare != null) vpnPrepareLauncher.launch(prepare)
        else viewModel.toggleDns(true)
    }

    val schedLabel = DnsScheduleManager.NIGHT_LOCK_WINDOW_LABEL

    val isStrictWindow = state.activeDnsMode != ActiveDnsProfileMode.FREE_TIME
    val isNightActive = state.activeDnsMode == ActiveDnsProfileMode.NIGHT
    val isProtected = state.vpnRuntimeState == VpnRuntimeState.PROTECTED
    val isStarting = state.vpnRuntimeState == VpnRuntimeState.STARTING ||
        state.vpnRuntimeState == VpnRuntimeState.RECOVERING ||
        state.vpnRuntimeState == VpnRuntimeState.RUNNING
    val isRevoked = state.vpnRuntimeState == VpnRuntimeState.REVOKED

    val modeSubtitle = when {
        isRevoked && state.effectiveDnsDesired -> "Paused by another VPN"
        state.activeDnsMode == ActiveDnsProfileMode.QUARANTINE -> "Quarantine active · Strict DNS"
        isNightActive -> "Night lock · $schedLabel"
        state.activeDnsMode == ActiveDnsProfileMode.FOCUS -> "Focus mode active"
        isProtected -> "Free time · ${state.activeServerIds.size} DNS running"
        isStarting -> "Starting local DNS…"
        else -> "Off · tap Shield to start"
    }

    val filteredServers = remember(state.dnsServers, filterMode) {
        when (filterMode) {
            "Free time" -> state.dnsServers.filter { it.scheduleMode == DnsScheduleMode.FREE_TIME || it.scheduleMode == DnsScheduleMode.ALWAYS }
            "Focus" -> state.dnsServers.filter { it.scheduleMode == DnsScheduleMode.FOCUS_NIGHT || it.scheduleMode == DnsScheduleMode.ALWAYS }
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
        // 1. Clean Header (matches Cherry TodayScreen)
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("DNS", style = LemonPageTitleStyle.copy(color = p.textPrimary))
                Text(
                    text = modeSubtitle,
                    fontFamily = CherryHostGrotesk,
                    fontSize = 12.5.sp,
                    color = p.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // 2. Unified Cherry-Style 3-Cell Telemetry Bar
        item {
            val shieldVal = when {
                isProtected -> "On"
                isStarting -> "Start"
                isRevoked && state.effectiveDnsDesired -> "Paused"
                else -> "Off"
            }
            val shieldTint = when {
                isProtected -> p.telemetryEmerald
                isRevoked && state.effectiveDnsDesired -> p.telemetryAmber
                isStarting -> p.info
                else -> p.textMuted
            }
            val shieldBg = when {
                isProtected -> p.telemetryEmeraldBg
                isRevoked && state.effectiveDnsDesired -> p.telemetryAmberBg
                isStarting -> p.infoSoft
                else -> p.iconButtonBg
            }
            LemonTelemetryBar(
                items = listOf(
                    LemonTelemetryItem(
                        icon = Icons.Rounded.Shield,
                        label = "Shield",
                        value = shieldVal,
                        tint = shieldTint,
                        wellBg = shieldBg,
                        onClick = {
                            if (state.effectiveDnsDesired && !isRevoked) viewModel.toggleDns(false)
                            else requestEnableDns()
                        }
                    ),
                    LemonTelemetryItem(
                        icon = Icons.Rounded.Dns,
                        label = "Servers",
                        value = "${state.dnsServers.count { it.isEnabled }} on",
                        tint = p.telemetryAmber,
                        wellBg = p.telemetryAmberBg
                    ),
                    LemonTelemetryItem(
                        icon = Icons.Rounded.Block,
                        label = "Blocked",
                        value = state.blockedQueryCount.toString(),
                        tint = p.telemetryRose,
                        wellBg = p.telemetryRoseBg
                    )
                )
            )
        }

        // 3. Friendly Resume Banner when Tailscale took the VPN slot
        if (isRevoked && state.effectiveDnsDesired) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(LemonParityShapes.card)
                        .background(p.warningSoft)
                        .border(1.dp, p.warning.copy(alpha = 0.3f), LemonParityShapes.card)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Paused by Tailscale or another VPN",
                            fontFamily = CherryHostGrotesk,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = p.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Done syncing? Tap Resume to turn Lemon DNS back on.",
                            fontFamily = CherryHostGrotesk,
                            fontSize = 12.sp,
                            color = p.textSecondary,
                            maxLines = 2
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.End) {
                        LemonPillButton(
                            text = "Resume",
                            onClick = requestEnableDns,
                            variant = LemonPillVariant.PRIMARY,
                            compact = true
                        )
                        if (state.isTailscaleInstalled) {
                            LemonPillButton(
                                text = if (state.isSwitchingTailscale) "Syncing" else "Sync & off",
                                onClick = { viewModel.syncViaTailscale(restoreDnsAfter = true) },
                                variant = LemonPillVariant.SECONDARY,
                                enabled = !state.isSwitchingTailscale,
                                compact = true
                            )
                        }
                    }
                }
            }
        }

        // 4. Unified Controls Card (DNS Shield + Focus Timer + Night Lock)
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .lemonCard(p)
            ) {
                // Row 1: Shield toggle
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 60.dp)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    LemonIconWell(
                        icon = Icons.Rounded.Shield,
                        tint = if (state.effectiveDnsDesired) p.positive else p.textSecondary,
                        background = if (state.effectiveDnsDesired) p.positiveSoft else p.iconButtonBg
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "DNS Shield",
                            fontFamily = CherryHostGrotesk,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = p.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Runs all active DNS servers together",
                            fontFamily = CherryHostGrotesk,
                            fontSize = 12.sp,
                            color = p.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    LemonToggle(
                        checked = state.effectiveDnsDesired && !state.isTailscaleVpnActive,
                        enabled = !isStrictWindow || state.isTailscaleVpnActive,
                        onCheckedChange = { enable ->
                            if (enable) requestEnableDns() else viewModel.toggleDns(false)
                        }
                    )
                }

                HorizontalDivider(
                    modifier = Modifier.padding(start = 62.dp, end = 16.dp),
                    thickness = 1.dp,
                    color = p.border
                )

                // Row 1b: Tailscale VPN toggle (Android allows 1 VPN at a time — yields DNS slot)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 60.dp)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    LemonIconWell(
                        icon = Icons.Rounded.VpnKey,
                        tint = if (state.isTailscaleVpnActive) p.info else p.textSecondary,
                        background = if (state.isTailscaleVpnActive) p.infoSoft else p.iconButtonBg
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Tailscale VPN",
                            fontFamily = CherryHostGrotesk,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = p.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = when {
                                !state.isTailscaleInstalled -> "Tailscale app not installed"
                                state.isSwitchingTailscale -> "Switching VPN slot…"
                                state.isTailscaleVpnActive -> "Connected · pauses DNS while on"
                                else -> "Tap to toggle (1 VPN limit)"
                            },
                            fontFamily = CherryHostGrotesk,
                            fontSize = 12.sp,
                            color = if (state.isTailscaleVpnActive) p.info else p.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    LemonToggle(
                        checked = state.isTailscaleVpnActive,
                        enabled = state.isTailscaleInstalled && !state.isSwitchingTailscale,
                        onCheckedChange = { enable -> viewModel.toggleTailscaleVpn(enable) }
                    )
                }

                HorizontalDivider(
                    modifier = Modifier.padding(start = 62.dp, end = 16.dp),
                    thickness = 1.dp,
                    color = p.border
                )

                // Row 2: Focus timer
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        LemonIconWell(
                            icon = Icons.Rounded.Timer,
                            tint = if (state.isFocusActive) p.accentText else p.textSecondary,
                            background = if (state.isFocusActive) p.accentSoft else p.iconButtonBg
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Focus mode",
                                fontFamily = CherryHostGrotesk,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                color = p.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (state.isFocusActive) {
                                FocusCountdownSubtitle(viewModel = viewModel, isNightActive = isNightActive)
                            } else {
                                Text(
                                    text = "Switches to Focus DNS immediately",
                                    fontFamily = CherryHostGrotesk,
                                    fontSize = 12.sp,
                                    color = p.textMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (state.isFocusActive) {
                            LemonPillButton(
                                text = "Stop",
                                onClick = { viewModel.stopFocusMode() },
                                variant = LemonPillVariant.DESTRUCTIVE,
                                compact = true
                            )
                        }
                    }

                    if (!state.isFocusActive) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 46.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(25 to "25m", 45 to "45m", 60 to "1h").forEach { (mins, label) ->
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 34.dp)
                                        .clip(LemonParityShapes.pill)
                                        .background(p.inputBg)
                                        .border(1.dp, p.border, LemonParityShapes.pill)
                                        .clickable { viewModel.startFocusMode(mins) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = label,
                                        fontFamily = CherryHostGrotesk,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = p.textPrimary,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(
                    modifier = Modifier.padding(start = 62.dp, end = 16.dp),
                    thickness = 1.dp,
                    color = p.border
                )

                // Row 3: Night Lock — FOREVER FIXED to 11:00 PM – 6:00 AM (non-editable, no toggle)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 60.dp)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    LemonIconWell(
                        icon = Icons.Rounded.Schedule,
                        tint = p.focusPurple,
                        background = p.focusPurpleSoft
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Night lock",
                            fontFamily = CherryHostGrotesk,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = p.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "$schedLabel · locked forever",
                            fontFamily = CherryHostGrotesk,
                            fontSize = 12.sp,
                            color = p.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    MonoTag(
                        text = if (isNightActive) "Active" else "Always on",
                        color = p.focusPurple,
                        background = p.focusPurpleSoft,
                        dotColor = if (isNightActive) p.focusPurple else null
                    )
                }
            }
        }

        // 5. DNS Servers Section (simple, clean, supports custom typed DNS + multi-parallel!)
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                LemonSectionHeader(
                    title = "DNS servers",
                    subtitle = "Enabled servers run together in parallel",
                    trailing = {
                        LemonPillButton(
                            text = "Add DNS",
                            onClick = {
                                editingServer = null
                                showServerModal = true
                            },
                            variant = LemonPillVariant.PRIMARY,
                            icon = Icons.Rounded.Add,
                            compact = true
                        )
                    }
                )
                LemonParitySegmentedPills(
                    options = listOf("All", "Free time", "Focus"),
                    selected = filterMode,
                    onSelect = { filterMode = it }
                )
            }
        }

        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .lemonCard(p)
            ) {
                if (filteredServers.isEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "No DNS servers here yet",
                            fontFamily = CherryHostGrotesk,
                            fontSize = 13.5.sp,
                            color = p.textMuted
                        )
                        LemonPillButton(
                            text = "Add custom DNS",
                            onClick = {
                                editingServer = null
                                showServerModal = true
                            },
                            variant = LemonPillVariant.SECONDARY,
                            icon = Icons.Rounded.Add,
                            compact = true
                        )
                    }
                } else {
                    filteredServers.forEachIndexed { idx, server ->
                        val isLive = server.isEnabled && server.id in state.activeServerIds && isProtected
                        val telemetry = state.serverTelemetry[server.id]
                        val cleanHost = remember(server.endpoint, server.primaryIp) {
                            server.endpoint
                                .removePrefix("https://")
                                .removePrefix("http://")
                                .removePrefix("tls://")
                                .substringBefore("/")
                                .ifBlank { server.primaryIp }
                        }
                        val iconHost = remember(server.endpoint, server.primaryIp, server.name) {
                            resolveDnsIconHost(server)
                        }
                        val serverFavicon = remember(iconHost) {
                            mutableStateOf(if (iconHost != null) SiteIconCache.getCached(iconHost) else null)
                        }
                        LaunchedEffect(iconHost) {
                            if (iconHost != null && serverFavicon.value == null) {
                                serverFavicon.value = SiteIconCache.loadIcon(context, iconHost)
                            }
                        }
                        val (modeLabel, modeColor, modeBg) = when (server.scheduleMode) {
                            DnsScheduleMode.FREE_TIME -> Triple("Free", p.info, p.infoSoft)
                            DnsScheduleMode.FOCUS_NIGHT -> Triple("Focus", p.accentText, p.accentSoft)
                            else -> Triple("Always", p.positive, p.positiveSoft)
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 64.dp)
                                .clickable {
                                    editingServer = server
                                    showServerModal = true
                                }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            val srvBmp = serverFavicon.value
                            if (srvBmp != null) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(LemonParityShapes.iconWell)
                                        .background(if (isLive) p.positiveSoft else p.inputBg),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Image(
                                        bitmap = srvBmp,
                                        contentDescription = server.name,
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier
                                            .size(22.dp)
                                            .clip(RoundedCornerShape(5.dp))
                                    )
                                }
                            } else {
                                LemonIconWell(
                                    icon = Icons.Rounded.Dns,
                                    tint = when {
                                        isLive -> p.positive
                                        server.isEnabled -> p.textSecondary
                                        else -> p.textMuted.copy(alpha = 0.55f)
                                    },
                                    background = if (isLive) p.positiveSoft else p.iconButtonBg
                                )
                            }

                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = server.name,
                                    fontFamily = CherryHostGrotesk,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = if (server.isEnabled) p.textPrimary else p.textMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = cleanHost,
                                    fontFamily = AzeretMono,
                                    fontSize = 11.sp,
                                    color = p.textMuted,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    MonoTag(
                                        text = modeLabel,
                                        color = modeColor,
                                        background = modeBg,
                                        dotColor = if (isLive) p.positive else null
                                    )
                                    MonoTag(
                                        text = if (server.protocol == "UDP") "IP" else server.protocol,
                                        color = p.textSecondary,
                                        background = p.inputBg,
                                        useMono = true
                                    )
                                    if (server.role == DnsServerRole.FALLBACK) {
                                        MonoTag("Fallback", p.textSecondary, p.inputBg)
                                    }
                                    if (telemetry != null && telemetry.latencyMs > 0 && server.isEnabled) {
                                        MonoTag(
                                            text = "${telemetry.latencyMs}ms",
                                            color = p.textSecondary,
                                            background = p.inputBg,
                                            useMono = true
                                        )
                                    }
                                }
                            }

                            LemonToggle(
                                checked = server.isEnabled,
                                onCheckedChange = { viewModel.toggleDnsServer(server) }
                            )
                        }

                        if (idx < filteredServers.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.padding(start = 62.dp, end = 16.dp),
                                thickness = 1.dp,
                                color = p.border
                            )
                        }
                    }
                }
            }
        }

        // 6. SafeSearch & Content Filters (SafeSearch & YouTube Restricted ALWAYS forced ON in Night Lock / Focus / Quarantine)
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                LemonSectionHeader(
                    title = "SafeSearch & filters",
                    subtitle = if (isStrictWindow) {
                        "Locked on during Focus / Night lock"
                    } else {
                        "DNS VIPs · turn off browser Secure DNS"
                    }
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .lemonCard(p)
                ) {
                    BlocklistRow(
                        icon = Icons.Rounded.Search,
                        title = "SafeSearch",
                        subtitle = if (isStrictWindow) "Forced on · Google, Bing, DDG, Brave" else "Google, Bing, DDG, Brave",
                        checked = state.effectiveSafeSearch,
                        locked = isStrictWindow,
                        onCheckedChange = { viewModel.updateDnsConfiguration(safeSearchEnabled = it) }
                    )
                    HorizontalDivider(modifier = Modifier.padding(start = 62.dp, end = 16.dp), thickness = 1.dp, color = p.border)
                    BlocklistRow(
                        icon = Icons.Rounded.PlayCircleOutline,
                        title = "YouTube Restricted",
                        subtitle = if (isStrictWindow) "Forced on · strict filter" else "Hides mature videos & comments",
                        checked = state.effectiveYoutubeRestricted,
                        locked = isStrictWindow,
                        onCheckedChange = { viewModel.updateDnsConfiguration(youtubeRestrictedEnabled = it) }
                    )
                    HorizontalDivider(modifier = Modifier.padding(start = 62.dp, end = 16.dp), thickness = 1.dp, color = p.border)
                    BlocklistRow(
                        icon = Icons.Rounded.Block,
                        title = "YouTube Shorts",
                        subtitle = if (isStrictWindow) "Forced on · app & web browsers" else "Blocks Shorts in app & browsers",
                        checked = state.effectiveBlockYoutubeShorts,
                        locked = isStrictWindow,
                        onCheckedChange = { viewModel.updateDnsConfiguration(blockYoutubeShorts = it) }
                    )
                }
            }
        }

        // 7. Blocklists Card (matching simplified webapp)
        item {
            val cfg = state.dnsConfig
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                LemonSectionHeader(
                    title = "Blocklists",
                    subtitle = state.blocklistStatus ?: "Built-in HaGeZi protection feeds",
                    trailing = {
                        LemonPillButton(
                            text = if (state.isUpdatingBlocklist) "Updating" else "Update",
                            onClick = { viewModel.triggerBlocklistUpdate() },
                            variant = LemonPillVariant.SECONDARY,
                            icon = Icons.Rounded.Refresh,
                            enabled = !state.isUpdatingBlocklist,
                            compact = true
                        )
                    }
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .lemonCard(p)
                ) {
                    BlocklistRow(
                        icon = Icons.Rounded.BugReport,
                        title = "Malware & phishing",
                        subtitle = "HaGeZi TIF Mini",
                        checked = cfg?.blockThreats ?: true,
                        onCheckedChange = { viewModel.updateDnsConfiguration(blockThreats = it) }
                    )
                    HorizontalDivider(modifier = Modifier.padding(start = 62.dp, end = 16.dp), thickness = 1.dp, color = p.border)
                    BlocklistRow(
                        icon = Icons.Rounded.VisibilityOff,
                        title = "Adult content",
                        subtitle = "HaGeZi NSFW",
                        checked = cfg?.blockAdultContent ?: false,
                        onCheckedChange = { viewModel.updateDnsConfiguration(blockAdultContent = it) }
                    )
                    HorizontalDivider(modifier = Modifier.padding(start = 62.dp, end = 16.dp), thickness = 1.dp, color = p.border)
                    BlocklistRow(
                        icon = Icons.Rounded.FilterAlt,
                        title = "Ads & trackers",
                        subtitle = "HaGeZi Multi PRO Mini",
                        checked = cfg?.blockAdsTrackers ?: false,
                        onCheckedChange = { viewModel.updateDnsConfiguration(blockAds = it) }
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

private val IPV4_DNS_REGEX = Regex("""^\d{1,3}(\.\d{1,3}){3}$""")

private fun resolveDnsIconHost(server: DnsServerEntity): String? {
    val raw = "${server.endpoint} ${server.primaryIp} ${server.name}".lowercase()
    return when {
        "quad9" in raw || server.primaryIp in setOf("9.9.9.9", "149.112.112.112") -> "quad9.net"
        "cloudflare" in raw || server.primaryIp in setOf("1.1.1.1", "1.0.0.1", "1.1.1.2", "1.1.1.3") -> "cloudflare.com"
        "adguard" in raw || server.primaryIp.startsWith("94.140.") -> "adguard-dns.io"
        "cleanbrowsing" in raw || server.primaryIp.startsWith("185.228.") -> "cleanbrowsing.org"
        "nextdns" in raw || server.primaryIp.startsWith("45.90.") -> "nextdns.io"
        "controld" in raw || server.primaryIp.startsWith("76.76.2.") -> "controld.com"
        "opendns" in raw || server.primaryIp.startsWith("208.67.") -> "opendns.com"
        "mullvad" in raw -> "mullvad.net"
        "rethinkdns" in raw -> "rethinkdns.com"
        "yandex" in raw || server.primaryIp.startsWith("77.88.8.") -> "dns.yandex.com"
        "dns.google" in raw || server.primaryIp in setOf("8.8.8.8", "8.8.4.4") -> "dns.google"
        else -> {
            val host = server.endpoint
                .removePrefix("https://")
                .removePrefix("http://")
                .removePrefix("tls://")
                .substringBefore("/")
                .substringBefore(":")
                .trim()
                .lowercase()
            if (host.isNotBlank() && host.contains(".") && !IPV4_DNS_REGEX.matches(host) && !host.contains(":")) host
            else null
        }
    }
}

@Composable
private fun FocusCountdownSubtitle(viewModel: MainViewModel, isNightActive: Boolean) {
    val p = LocalLemonPalette.current
    val remainingSec by viewModel.focusModeManager.remainingSeconds.collectAsState()
    val m = remainingSec / 60L
    val s = remainingSec % 60L
    Text(
        text = if (isNightActive) {
            "%02d:%02d left · Night lock continues".format(m, s)
        } else {
            "%02d:%02d left · using Focus DNS".format(m, s)
        },
        fontFamily = AzeretMono,
        fontSize = 11.5.sp,
        color = p.accentText,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
private fun BlocklistRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    locked: Boolean = false,
    onCheckedChange: (Boolean) -> Unit
) {
    val p = LocalLemonPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 58.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        LemonIconWell(
            icon = icon,
            tint = if (checked) p.positive else p.textSecondary,
            background = if (checked) p.positiveSoft else p.iconButtonBg
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontFamily = CherryHostGrotesk,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = p.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                fontFamily = CherryHostGrotesk,
                fontSize = 12.sp,
                color = p.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (locked) {
            MonoTag(
                text = "Locked",
                color = p.accentText,
                background = p.accentSoft,
                dotColor = p.accentText
            )
        } else {
            LemonToggle(checked = checked, onCheckedChange = onCheckedChange)
        }
    }
}
