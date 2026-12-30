package com.coconut.ui.screens

import android.content.Intent
import android.provider.Settings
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
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Search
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import com.coconut.data.DomainChangeOperation
import com.coconut.ui.AppIconCache
import com.coconut.ui.AppLoadingState
import com.coconut.ui.MainViewModel
import com.coconut.ui.SiteIconCache
import com.coconut.ui.components.LemonIconWell
import com.coconut.ui.components.LemonParityInputField
import com.coconut.ui.components.LemonParityModalDialog
import com.coconut.ui.components.LemonParitySegmentedPills
import com.coconut.ui.components.LemonPillButton
import com.coconut.ui.components.LemonPillVariant
import com.coconut.ui.components.LemonTelemetryBar
import com.coconut.ui.components.LemonTelemetryItem
import com.coconut.ui.components.LemonToggle
import com.coconut.ui.components.ModalCloseButton
import com.coconut.ui.components.MonoTag
import com.coconut.ui.theme.AzeretMono
import com.coconut.ui.theme.CherryHostGrotesk
import com.coconut.ui.theme.LemonPageTitleStyle
import com.coconut.ui.theme.LemonParityShapes
import com.coconut.ui.theme.LocalLemonPalette
import com.coconut.ui.theme.lemonCard
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SnapScreen(viewModel: MainViewModel) {
    val state by viewModel.state.collectAsState()
    val p = LocalLemonPalette.current
    val context = LocalContext.current
    val activity = context as? FragmentActivity

    var appFilter by remember { mutableStateOf("All") }
    var siteInput by remember { mutableStateOf("") }
    var bulkMode by remember { mutableStateOf(false) }

    val snappedPkgSet = remember(state.snappedApps) {
        state.snappedApps.map { it.packageName }.toSet()
    }
    val blockedSites = remember(state.domainRules) {
        state.domainRules.filter { it.ruleType == "BLOCK" }
    }
    val allowedSites = remember(state.domainRules) {
        state.domainRules.filter { it.ruleType == "ALLOW" }
    }

    val filteredApps = remember(state.installedApps, snappedPkgSet, state.searchQuery, appFilter) {
        state.installedApps
            .filter { app ->
                val matchesSearch = state.searchQuery.isBlank() ||
                    app.label.contains(state.searchQuery, ignoreCase = true) ||
                    app.packageName.contains(state.searchQuery, ignoreCase = true)
                val isSnapped = app.packageName in snappedPkgSet
                val matchesFilter = when (appFilter) {
                    "Snapped" -> isSnapped
                    "Active" -> !isSnapped
                    else -> true
                }
                matchesSearch && matchesFilter
            }
            .sortedByDescending { it.packageName in snappedPkgSet }
    }

    val activeSiteList = if (state.selectedRuleTab == "BLOCK") blockedSites else allowedSites
    val filteredSites = remember(activeSiteList, state.domainFilterQuery) {
        if (state.domainFilterQuery.isBlank()) activeSiteList
        else activeSiteList.filter { it.domain.contains(state.domainFilterQuery, ignoreCase = true) }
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
                Text("Snap", style = LemonPageTitleStyle.copy(color = p.textPrimary))
                Text(
                    text = if (state.isAccessibilityGranted) {
                        "Apps & websites blocked instantly"
                    } else {
                        "Accessibility off · tap below to enable app blocking"
                    },
                    fontFamily = CherryHostGrotesk,
                    fontSize = 12.5.sp,
                    color = if (state.isAccessibilityGranted) p.textMuted else p.danger,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // 2. Clean 2-Cell Telemetry Bar (Apps | Sites — no 30d queue clutter)
        item {
            LemonTelemetryBar(
                items = listOf(
                    LemonTelemetryItem(
                        icon = Icons.Rounded.Apps,
                        label = "Apps",
                        value = snappedPkgSet.size.toString(),
                        tint = p.telemetryAmber,
                        wellBg = p.telemetryAmberBg,
                        onClick = { viewModel.setSelectedSnapSegment("Apps") }
                    ),
                    LemonTelemetryItem(
                        icon = Icons.Rounded.Public,
                        label = "Sites",
                        value = blockedSites.size.toString(),
                        tint = p.telemetryRose,
                        wellBg = p.telemetryRoseBg,
                        onClick = { viewModel.setSelectedSnapSegment("Sites") }
                    )
                )
            )
        }

        // 3. Cherry Sliding Segmented Control: Apps | Sites
        item {
            LemonParitySegmentedPills(
                options = listOf("Apps", "Sites"),
                selected = state.selectedSnapSegment,
                onSelect = { viewModel.setSelectedSnapSegment(it) }
            )
        }

        if (state.selectedSnapSegment == "Apps") {
            if (!state.isAccessibilityGranted) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(LemonParityShapes.card)
                            .background(p.dangerSoft)
                            .border(1.dp, p.danger.copy(alpha = 0.28f), LemonParityShapes.card)
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Accessibility permission needed",
                                fontFamily = CherryHostGrotesk,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = p.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Turn on Lemon under Installed apps.",
                                fontFamily = CherryHostGrotesk,
                                fontSize = 12.sp,
                                color = p.textSecondary,
                                maxLines = 2
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        LemonPillButton(
                            text = "Open",
                            onClick = {
                                runCatching { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                            },
                            variant = LemonPillVariant.DESTRUCTIVE,
                            compact = true
                        )
                    }
                }
            }

            if (state.isQuarantineActive) {
                item {
                    val m = state.quarantineRemainingSeconds / 60L
                    val s = state.quarantineRemainingSeconds % 60L
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .lemonCard(p)
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            LemonIconWell(Icons.Rounded.HourglassTop, p.accentText, p.accentSoft)
                            Column {
                                Text(
                                    text = "Quarantine active",
                                    fontFamily = CherryHostGrotesk,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = p.textPrimary,
                                    maxLines = 1
                                )
                                Text(
                                    text = "${state.quarantinedPackages.size} apps locked",
                                    fontFamily = CherryHostGrotesk,
                                    fontSize = 12.sp,
                                    color = p.textMuted
                                )
                            }
                        }
                        MonoTag("%02d:%02d".format(m, s), p.onAccent, p.accent, useMono = true)
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    LemonParityInputField(
                        value = state.searchQuery,
                        onValueChange = { viewModel.setSearchQuery(it) },
                        placeholder = "Search installed apps…",
                        leadingIcon = Icons.Rounded.Search,
                        showClearButton = true
                    )
                    LemonParitySegmentedPills(
                        options = listOf("All", "Snapped", "Active"),
                        selected = appFilter,
                        onSelect = { appFilter = it }
                    )
                }
            }

            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .lemonCard(p)
                ) {
                    if (state.appLoadingState == AppLoadingState.INITIAL_LOADING || state.appLoadingState == AppLoadingState.LOADING) {
                        Text(
                            text = "Scanning installed apps…",
                            fontFamily = CherryHostGrotesk,
                            fontSize = 13.5.sp,
                            color = p.textMuted,
                            modifier = Modifier.padding(20.dp)
                        )
                    } else if (filteredApps.isEmpty()) {
                        Text(
                            text = "No matching apps found",
                            fontFamily = CherryHostGrotesk,
                            fontSize = 13.5.sp,
                            color = p.textMuted,
                            modifier = Modifier.padding(20.dp)
                        )
                    } else {
                        filteredApps.forEachIndexed { idx, app ->
                            val isSnapped = app.packageName in snappedPkgSet
                            val iconBitmap = remember(app.packageName) { mutableStateOf<ImageBitmap?>(null) }
                            LaunchedEffect(app.packageName) {
                                iconBitmap.value = AppIconCache.loadIcon(context, app.packageName)
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 60.dp)
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(LemonParityShapes.tile)
                                        .background(p.inputBg),
                                    contentAlignment = Alignment.Center
                                ) {
                                    val bmp = iconBitmap.value
                                    if (bmp != null) {
                                        Image(
                                            bitmap = bmp,
                                            contentDescription = app.label,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .clip(LemonParityShapes.tile)
                                        )
                                    } else {
                                        Text(
                                            text = app.label.take(1).uppercase(),
                                            fontFamily = CherryHostGrotesk,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = p.textMuted
                                        )
                                    }
                                }

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = app.label,
                                        fontFamily = CherryHostGrotesk,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = p.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = app.packageName,
                                        fontFamily = CherryHostGrotesk,
                                        fontSize = 11.5.sp,
                                        color = p.textMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                LemonPillButton(
                                    text = if (isSnapped) "Snapped" else "Snap",
                                    onClick = {
                                        if (activity != null) {
                                            if (isSnapped) {
                                                viewModel.requestUnsnap(activity, app.packageName, app.label)
                                            } else {
                                                viewModel.startSnapProcess(activity, app)
                                            }
                                        }
                                    },
                                    variant = if (isSnapped) LemonPillVariant.DESTRUCTIVE else LemonPillVariant.SECONDARY,
                                    compact = true
                                )
                            }
                            if (idx < filteredApps.lastIndex) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(start = 66.dp, end = 16.dp),
                                    thickness = 1.dp,
                                    color = p.border
                                )
                            }
                        }
                    }
                }
            }
        } else {
            // --- SITES TAB (DNS-ONLY, modeled on Cherry's RemindersScreen capture card) ---
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .lemonCard(p)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    LemonParityInputField(
                        value = siteInput,
                        onValueChange = { siteInput = it },
                        placeholder = if (bulkMode) "One domain per line\nreddit.com\ntwitter.com" else "Enter site (e.g. reddit.com)",
                        singleLine = !bulkMode,
                        minLines = if (bulkMode) 3 else 1,
                        mono = true,
                        leadingIcon = Icons.Rounded.Public,
                        showClearButton = !bulkMode
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (bulkMode) "Single entry" else "Add multiple",
                            fontFamily = CherryHostGrotesk,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = p.textSecondary,
                            modifier = Modifier
                                .clip(LemonParityShapes.pill)
                                .background(p.iconButtonBg)
                                .clickable { bulkMode = !bulkMode }
                                .padding(horizontal = 12.dp, vertical = 7.dp)
                        )
                        LemonPillButton(
                            text = if (state.selectedRuleTab == "BLOCK") "Block site" else "Allow site",
                            onClick = {
                                val raw = siteInput.trim()
                                if (raw.isNotEmpty()) {
                                    if (bulkMode) {
                                        viewModel.addBulkDomains(raw, state.selectedRuleTab)
                                        siteInput = ""
                                    } else if (activity != null) {
                                        if (state.selectedRuleTab == "BLOCK") {
                                            viewModel.requestAddBlocklistDomain(activity, raw)
                                        } else {
                                            viewModel.requestAddAllowlistDomain(activity, raw)
                                        }
                                        siteInput = ""
                                    }
                                }
                            },
                            variant = LemonPillVariant.PRIMARY,
                            icon = Icons.Rounded.Add,
                            enabled = siteInput.isNotBlank(),
                            compact = true
                        )
                    }
                }
            }

            if (state.pendingDomainRequests.isNotEmpty()) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .lemonCard(p)
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Pending 30-day changes",
                            fontFamily = CherryHostGrotesk,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = p.warning
                        )
                        state.pendingDomainRequests.forEachIndexed { idx, req ->
                            val remMs = (req.effectiveAtEpochMillis - System.currentTimeMillis()).coerceAtLeast(0L)
                            val remDays = TimeUnit.MILLISECONDS.toDays(remMs)
                            val opLbl = if (req.operation == DomainChangeOperation.REMOVE_BLOCK) "Unblock" else "Allow"
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = req.normalizedDomain,
                                        fontFamily = AzeretMono,
                                        fontSize = 12.sp,
                                        color = p.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "$opLbl in ${remDays}d",
                                        fontFamily = CherryHostGrotesk,
                                        fontSize = 12.sp,
                                        color = p.textMuted
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                LemonPillButton(
                                    text = "Cancel",
                                    onClick = { viewModel.cancelPendingRequest(req.id) },
                                    variant = LemonPillVariant.DESTRUCTIVE,
                                    compact = true
                                )
                            }
                            if (idx < state.pendingDomainRequests.lastIndex) {
                                HorizontalDivider(thickness = 1.dp, color = p.border)
                            }
                        }
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    LemonParitySegmentedPills(
                        options = listOf("Blocked", "Allowed"),
                        selected = if (state.selectedRuleTab == "BLOCK") "Blocked" else "Allowed",
                        onSelect = { sel ->
                            viewModel.setSelectedRuleTab(if (sel == "Blocked") "BLOCK" else "ALLOW")
                        }
                    )
                    if (activeSiteList.size > 4) {
                        LemonParityInputField(
                            value = state.domainFilterQuery,
                            onValueChange = { viewModel.setDomainFilterQuery(it) },
                            placeholder = "Filter sites…",
                            leadingIcon = Icons.Rounded.Search,
                            showClearButton = true,
                            mono = true
                        )
                    }
                }
            }

            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .lemonCard(p)
                ) {
                    if (filteredSites.isEmpty()) {
                        Text(
                            text = if (state.selectedRuleTab == "BLOCK") "No blocked sites yet" else "No allowlisted sites yet",
                            fontFamily = CherryHostGrotesk,
                            fontSize = 13.5.sp,
                            color = p.textMuted,
                            modifier = Modifier.padding(20.dp)
                        )
                    } else {
                        filteredSites.forEachIndexed { idx, rule ->
                            val isBlock = rule.ruleType == "BLOCK"
                            val faviconState = remember(rule.domain) {
                                mutableStateOf(SiteIconCache.getCached(rule.domain))
                            }
                            LaunchedEffect(rule.domain) {
                                if (faviconState.value == null) {
                                    faviconState.value = SiteIconCache.loadIcon(context, rule.domain)
                                }
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 58.dp)
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                val fav = faviconState.value
                                if (fav != null) {
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(LemonParityShapes.iconWell)
                                            .background(p.inputBg),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Image(
                                            bitmap = fav,
                                            contentDescription = rule.domain,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .size(24.dp)
                                                .clip(RoundedCornerShape(5.dp))
                                        )
                                    }
                                } else {
                                    LemonIconWell(
                                        icon = if (isBlock) Icons.Rounded.Public else Icons.Rounded.CheckCircleOutline,
                                        tint = if (isBlock) p.danger else p.positive,
                                        background = if (isBlock) p.dangerSoft else p.positiveSoft
                                    )
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Text(
                                        text = rule.domain,
                                        fontFamily = AzeretMono,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = if (rule.isEnabled) p.textPrimary else p.textMuted,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(
                                            text = if (isBlock) "Blocked via DNS" else "Always allowed",
                                            fontFamily = CherryHostGrotesk,
                                            fontSize = 11.5.sp,
                                            color = p.textMuted
                                        )
                                    }
                                }
                                LemonToggle(
                                    checked = rule.isEnabled,
                                    onCheckedChange = { viewModel.toggleDomainRule(rule) }
                                )
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(RoundedCornerShape(50))
                                        .clickable(role = Role.Button) {
                                            if (activity != null) {
                                                if (isBlock) {
                                                    viewModel.requestRemoveBlocklistDomain(activity, rule.domain)
                                                } else {
                                                    viewModel.requestRemoveAllowlistDomain(activity, rule.domain)
                                                }
                                            }
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = "Remove",
                                        tint = p.textMuted,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            if (idx < filteredSites.lastIndex) {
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
        }
    }

    // Two-step Snap Confirmation Dialog (Cherry-styled)
    state.pendingSnapApp?.let { pendingApp ->
        LemonParityModalDialog(onDismiss = { viewModel.cancelSnapConfirmation() }) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Confirm Snap",
                    fontFamily = CherryHostGrotesk,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = p.textPrimary
                )
                ModalCloseButton(onClick = { viewModel.cancelSnapConfirmation() })
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = "Type uppercase SNAP to lock ${pendingApp.label}. It will also sync to your Lemon server.",
                fontFamily = CherryHostGrotesk,
                fontSize = 13.5.sp,
                color = p.textSecondary
            )
            Spacer(Modifier.height(12.dp))
            LemonParityInputField(
                value = state.typedSnapText,
                onValueChange = { viewModel.updateTypedSnapText(it) },
                placeholder = "SNAP",
                mono = true
            )
            Spacer(Modifier.height(18.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LemonPillButton(
                    text = "Cancel",
                    onClick = { viewModel.cancelSnapConfirmation() },
                    variant = LemonPillVariant.SECONDARY,
                    modifier = Modifier.weight(1f)
                )
                LemonPillButton(
                    text = "Lock Snap",
                    onClick = { viewModel.commitSnap() },
                    variant = LemonPillVariant.PRIMARY,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}
