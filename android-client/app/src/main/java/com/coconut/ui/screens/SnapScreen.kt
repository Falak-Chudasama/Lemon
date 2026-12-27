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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Search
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import com.coconut.data.DomainChangeOperation
import com.coconut.ui.AppIconCache
import com.coconut.ui.AppLoadingState
import com.coconut.ui.MainViewModel
import com.coconut.ui.components.LemonParityInputField
import com.coconut.ui.components.LemonParityModalDialog
import com.coconut.ui.components.LemonParitySegmentedPills
import com.coconut.ui.components.ModalCloseButton
import com.coconut.ui.components.MonoTag
import com.coconut.ui.components.TelemetryWell
import com.coconut.ui.theme.AzeretMono
import com.coconut.ui.theme.CherryHostGrotesk
import com.coconut.ui.theme.LemonPageTitleStyle
import com.coconut.ui.theme.LemonParityShapes
import com.coconut.ui.theme.LocalLemonPalette
import com.coconut.ui.theme.lemonCard
import java.util.concurrent.TimeUnit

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
        // Page Header (Azeret Mono)
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("Snap", style = LemonPageTitleStyle.copy(color = p.textPrimary))
                    Text(
                        text = "APP + SITE INTERCEPTION",
                        fontFamily = AzeretMono,
                        fontSize = 10.sp,
                        letterSpacing = 0.5.sp,
                        color = p.textMuted
                    )
                }
                MonoTag(
                    text = if (state.isAccessibilityGranted) "HOOK ON" else "HOOK OFF",
                    color = if (state.isAccessibilityGranted) p.positive else p.danger,
                    background = if (state.isAccessibilityGranted) p.positiveSoft else p.dangerSoft,
                    modifier = Modifier.clickable {
                        if (!state.isAccessibilityGranted) {
                            runCatching { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                        }
                    }
                )
            }
        }

        // Unified Telemetry Strip
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TelemetryWell("APPS", snappedPkgSet.size.toString(), p.accentText, Modifier.weight(1f))
                TelemetryWell("SITES", blockedSites.size.toString(), p.danger, Modifier.weight(1f))
                TelemetryWell("30D QUEUE", state.pendingDomainRequests.size.toString(), p.info, Modifier.weight(1f))
            }
        }

        // Primary Segment Toggle: Apps | Sites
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
                            .border(1.dp, p.danger.copy(alpha = 0.35f), LemonParityShapes.card)
                            .clickable {
                                runCatching { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                            }
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Accessibility service inactive",
                                fontFamily = CherryHostGrotesk,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = p.textPrimary
                            )
                            Text(
                                text = "Enable Lemon Snap in Settings to intercept snapped apps.",
                                fontFamily = CherryHostGrotesk,
                                fontSize = 12.sp,
                                color = p.textSecondary
                            )
                        }
                        MonoTag("ENABLE", p.danger, p.surface)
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
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.HourglassTop, null, tint = p.accentText, modifier = Modifier.size(18.dp))
                            Column {
                                Text("Quarantine Active", fontFamily = CherryHostGrotesk, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = p.textPrimary)
                                Text("${state.quarantinedPackages.size} apps locked", fontFamily = CherryHostGrotesk, fontSize = 12.sp, color = p.textMuted)
                            }
                        }
                        MonoTag("%02d:%02d".format(m, s), p.onAccent, p.accent)
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    LemonParityInputField(
                        value = state.searchQuery,
                        onValueChange = { viewModel.setSearchQuery(it) },
                        placeholder = "Search installed apps..."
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
                            text = "Scanning installed packages...",
                            fontFamily = AzeretMono,
                            fontSize = 11.5.sp,
                            color = p.textMuted,
                            modifier = Modifier.padding(18.dp)
                        )
                    } else if (filteredApps.isEmpty()) {
                        Text(
                            text = "No matching apps found.",
                            fontFamily = CherryHostGrotesk,
                            fontSize = 13.sp,
                            color = p.textMuted,
                            modifier = Modifier.padding(18.dp)
                        )
                    } else {
                        filteredApps.forEachIndexed { idx, app ->
                            val isSnapped = app.packageName in snappedPkgSet
                            val iconBitmap = remember(app.packageName) {
                                mutableStateOf<ImageBitmap?>(null)
                            }
                            LaunchedEffect(app.packageName) {
                                iconBitmap.value = AppIconCache.loadIcon(context, app.packageName)
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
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
                                            modifier = Modifier.size(32.dp)
                                        )
                                    } else {
                                        Text(
                                            text = app.label.take(1).uppercase(),
                                            fontFamily = AzeretMono,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold,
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
                                        fontFamily = AzeretMono,
                                        fontSize = 9.5.sp,
                                        color = p.textMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Box(
                                    modifier = Modifier
                                        .clip(LemonParityShapes.pill)
                                        .background(if (isSnapped) p.dangerSoft else p.iconButtonBg)
                                        .border(
                                            width = 1.dp,
                                            color = if (isSnapped) p.danger.copy(alpha = 0.35f) else p.border,
                                            shape = LemonParityShapes.pill
                                        )
                                        .clickable {
                                            if (isSnapped) {
                                                if (activity != null) viewModel.requestUnsnap(activity, app.packageName, app.label)
                                            } else {
                                                if (activity != null) viewModel.startSnapProcess(activity, app)
                                            }
                                        }
                                        .padding(horizontal = 13.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = if (isSnapped) "Snapped" else "Snap",
                                        fontFamily = CherryHostGrotesk,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (isSnapped) p.danger else p.textPrimary
                                    )
                                }
                            }
                            if (idx < filteredApps.lastIndex) {
                                HorizontalDivider(modifier = Modifier.padding(start = 64.dp, end = 14.dp), thickness = 1.dp, color = p.border)
                            }
                        }
                    }
                }
            }
        } else {
            // --- SITES SEGMENT (DNS-ONLY NXDOMAIN SNAPPING) ---
            item {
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
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Rounded.Public, null, tint = p.accentText, modifier = Modifier.size(16.dp))
                            Text(
                                text = "Snap a Site (DNS NXDOMAIN)",
                                fontFamily = CherryHostGrotesk,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = p.textPrimary
                            )
                        }
                        Text(
                            text = if (bulkMode) "Single" else "Bulk",
                            fontFamily = AzeretMono,
                            fontSize = 10.5.sp,
                            color = p.accentText,
                            modifier = Modifier.clickable { bulkMode = !bulkMode }
                        )
                    }

                    LemonParityInputField(
                        value = siteInput,
                        onValueChange = { siteInput = it },
                        placeholder = if (bulkMode) "One domain per line\ninstagram.com\nreddit.com" else "example.com",
                        singleLine = !bulkMode,
                        minLines = if (bulkMode) 3 else 1,
                        mono = true
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Blocks root + all subdomains via local DNS",
                            fontFamily = CherryHostGrotesk,
                            fontSize = 11.5.sp,
                            color = p.textMuted
                        )
                        Row(
                            modifier = Modifier
                                .clip(LemonParityShapes.pill)
                                .background(p.accent)
                                .clickable {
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
                                }
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(Icons.Rounded.Add, null, tint = p.onAccent, modifier = Modifier.size(15.dp))
                            Text(
                                text = if (state.selectedRuleTab == "BLOCK") "Snap Site" else "Queue Allow",
                                fontFamily = CherryHostGrotesk,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = p.onAccent
                            )
                        }
                    }
                }
            }

            // Pending 30-day unlock requests
            if (state.pendingDomainRequests.isNotEmpty()) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .lemonCard(p)
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "PENDING 30-DAY REQUESTS",
                            fontFamily = AzeretMono,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = p.warning
                        )
                        state.pendingDomainRequests.forEachIndexed { idx, req ->
                            val remMs = (req.effectiveAtEpochMillis - System.currentTimeMillis()).coerceAtLeast(0L)
                            val remDays = TimeUnit.MILLISECONDS.toDays(remMs)
                            val opLbl = if (req.operation == DomainChangeOperation.REMOVE_BLOCK) "UNSNAP" else "ALLOW"
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(req.normalizedDomain, fontFamily = AzeretMono, fontSize = 12.sp, color = p.textPrimary)
                                    Text("$opLbl · ${remDays}d left", fontFamily = AzeretMono, fontSize = 10.sp, color = p.textMuted)
                                }
                                MonoTag(
                                    text = "CANCEL",
                                    color = p.danger,
                                    background = p.dangerSoft,
                                    modifier = Modifier.clickable { viewModel.cancelPendingRequest(req.id) }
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
                        options = listOf("Blocked (${blockedSites.size})", "Allowed (${allowedSites.size})"),
                        selected = if (state.selectedRuleTab == "BLOCK") "Blocked (${blockedSites.size})" else "Allowed (${allowedSites.size})",
                        onSelect = { sel ->
                            viewModel.setSelectedRuleTab(if (sel.startsWith("Blocked")) "BLOCK" else "ALLOW")
                        }
                    )
                    LemonParityInputField(
                        value = state.domainFilterQuery,
                        onValueChange = { viewModel.setDomainFilterQuery(it) },
                        placeholder = "Filter domains...",
                        mono = true
                    )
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
                            text = if (state.selectedRuleTab == "BLOCK") "No snapped sites yet. Enter a domain above." else "No allowlisted domains.",
                            fontFamily = CherryHostGrotesk,
                            fontSize = 13.sp,
                            color = p.textMuted,
                            modifier = Modifier.padding(18.dp)
                        )
                    } else {
                        filteredSites.forEachIndexed { idx, rule ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = rule.domain,
                                        fontFamily = AzeretMono,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = p.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    MonoTag(
                                        text = if (rule.ruleType == "BLOCK") "NXDOMAIN" else "ALLOW",
                                        color = if (rule.ruleType == "BLOCK") p.danger else p.positive,
                                        background = if (rule.ruleType == "BLOCK") p.dangerSoft else p.positiveSoft
                                    )
                                }
                                Switch(
                                    checked = rule.isEnabled,
                                    onCheckedChange = { viewModel.toggleDomainRule(rule) },
                                    colors = SwitchDefaults.colors(
                                        checkedTrackColor = p.accent,
                                        checkedThumbColor = p.onAccent
                                    )
                                )
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "Remove rule",
                                    tint = p.textMuted,
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clickable {
                                            if (activity != null) {
                                                if (rule.ruleType == "BLOCK") {
                                                    viewModel.requestRemoveBlocklistDomain(activity, rule.domain)
                                                } else {
                                                    viewModel.requestRemoveAllowlistDomain(activity, rule.domain)
                                                }
                                            }
                                        }
                                )
                            }
                            if (idx < filteredSites.lastIndex) {
                                HorizontalDivider(modifier = Modifier.padding(horizontal = 14.dp), thickness = 1.dp, color = p.border)
                            }
                        }
                    }
                }
            }
        }
    }

    // Two-step Snap Confirmation Dialog (exact existing safety invariant, Cherry-styled!)
    state.pendingSnapApp?.let { pendingApp ->
        LemonParityModalDialog(onDismiss = { viewModel.cancelSnapConfirmation() }) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Confirm Snap", fontFamily = AzeretMono, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = p.textPrimary)
                ModalCloseButton(onClick = { viewModel.cancelSnapConfirmation() })
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = "Type exact uppercase SNAP to lock interception on ${pendingApp.label}. It will be backed up to your Lemon server.",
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
            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(LemonParityShapes.pill)
                        .background(p.iconButtonBg)
                        .clickable { viewModel.cancelSnapConfirmation() }
                        .padding(vertical = 11.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Cancel", fontFamily = CherryHostGrotesk, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = p.textPrimary)
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(LemonParityShapes.pill)
                        .background(p.accent)
                        .clickable { viewModel.commitSnap() }
                        .padding(vertical = 11.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Lock Snap",
                        fontFamily = CherryHostGrotesk,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = p.onAccent
                    )
                }
            }
        }
    }
}
