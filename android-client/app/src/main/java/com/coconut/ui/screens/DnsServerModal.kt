package com.coconut.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coconut.data.DnsProtocol
import com.coconut.data.DnsScheduleMode
import com.coconut.data.DnsServerEntity
import com.coconut.data.DnsServerRole
import com.coconut.ui.components.LemonParityInputField
import com.coconut.ui.components.LemonParityModalDialog
import com.coconut.ui.components.LemonParitySegmentedPills
import com.coconut.ui.components.ModalCloseButton
import com.coconut.ui.theme.AzeretMono
import com.coconut.ui.theme.CherryHostGrotesk
import com.coconut.ui.theme.LocalLemonPalette
import java.util.UUID

private data class QuickDnsTemplate(
    val label: String,
    val name: String,
    val protocol: String,
    val endpoint: String,
    val primaryIp: String,
    val secondaryIp: String,
    val port: Int,
    val defaultMode: String
)

private val QUICK_TEMPLATES = listOf(
    QuickDnsTemplate("AdGuard Family", "AdGuard Family", DnsProtocol.DOH, "https://family.adguard-dns.com/dns-query", "94.140.14.15", "94.140.15.16", 443, DnsScheduleMode.FOCUS_NIGHT),
    QuickDnsTemplate("AdGuard Std", "AdGuard Default", DnsProtocol.DOH, "https://dns.adguard-dns.com/dns-query", "94.140.14.14", "94.140.15.15", 443, DnsScheduleMode.FREE_TIME),
    QuickDnsTemplate("CleanBrowsing", "CleanBrowsing Family", DnsProtocol.DOH, "https://doh.cleanbrowsing.org/doh/family-filter/", "185.228.168.168", "185.228.169.168", 443, DnsScheduleMode.FOCUS_NIGHT),
    QuickDnsTemplate("Cloudflare Sec", "Cloudflare Security", DnsProtocol.DOH, "https://security.cloudflare-dns.com/dns-query", "1.1.1.2", "1.0.0.2", 443, DnsScheduleMode.ALWAYS),
    QuickDnsTemplate("Quad9", "Quad9 Security", DnsProtocol.DOH, "https://dns.quad9.net/dns-query", "9.9.9.9", "149.112.112.112", 443, DnsScheduleMode.ALWAYS),
    QuickDnsTemplate("Cloudflare", "Cloudflare 1.1.1.1", DnsProtocol.DOH, "https://cloudflare-dns.com/dns-query", "1.1.1.1", "1.0.0.1", 443, DnsScheduleMode.FREE_TIME),
    QuickDnsTemplate("Google DNS", "Google Public DNS", DnsProtocol.DOH, "https://dns.google/dns-query", "8.8.8.8", "8.8.4.4", 443, DnsScheduleMode.ALWAYS),
    QuickDnsTemplate("Control D", "Control D No-Adult", DnsProtocol.DOH, "https://freedns.controld.com/p3", "76.76.2.3", "76.76.10.3", 443, DnsScheduleMode.FOCUS_NIGHT)
)

@Composable
fun DnsServerModal(
    existing: DnsServerEntity?,
    onDismiss: () -> Unit,
    onSave: (DnsServerEntity) -> Unit,
    onDelete: (() -> Unit)? = null
) {
    val p = LocalLemonPalette.current

    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var protocol by remember { mutableStateOf(existing?.protocol ?: DnsProtocol.DOH) }
    var endpoint by remember { mutableStateOf(existing?.endpoint.orEmpty()) }
    var primaryIp by remember { mutableStateOf(existing?.primaryIp.orEmpty()) }
    var secondaryIp by remember { mutableStateOf(existing?.secondaryIp.orEmpty()) }
    var portStr by remember { mutableStateOf((existing?.port ?: 443).toString()) }
    var role by remember { mutableStateOf(existing?.role ?: DnsServerRole.FILTER) }
    var scheduleMode by remember { mutableStateOf(existing?.scheduleMode ?: DnsScheduleMode.ALWAYS) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    LemonParityModalDialog(onDismiss = onDismiss) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (existing == null) "Add DNS Server" else "Edit DNS Server",
                fontFamily = AzeretMono,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = p.textPrimary
            )
            ModalCloseButton(onClick = onDismiss)
        }

        if (existing == null) {
            Spacer(Modifier.height(12.dp))
            Text("QUICK PRESETS", fontFamily = AzeretMono, fontSize = 10.sp, color = p.textMuted)
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                QUICK_TEMPLATES.forEach { tpl ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(p.iconButtonBg)
                            .border(1.dp, p.border, RoundedCornerShape(50))
                            .clickable {
                                name = tpl.name
                                protocol = tpl.protocol
                                endpoint = tpl.endpoint
                                primaryIp = tpl.primaryIp
                                secondaryIp = tpl.secondaryIp
                                portStr = tpl.port.toString()
                                scheduleMode = tpl.defaultMode
                                errorMsg = null
                            }
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                    ) {
                        Text(
                            text = tpl.label,
                            fontFamily = CherryHostGrotesk,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = p.textPrimary
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        Text("NAME", fontFamily = AzeretMono, fontSize = 10.sp, color = p.textMuted)
        Spacer(Modifier.height(5.dp))
        LemonParityInputField(value = name, onValueChange = { name = it }, placeholder = "e.g. NextDNS Strict")

        Spacer(Modifier.height(12.dp))
        Text("PROTOCOL", fontFamily = AzeretMono, fontSize = 10.sp, color = p.textMuted)
        Spacer(Modifier.height(5.dp))
        LemonParitySegmentedPills(
            options = listOf("DoH", "DoT", "UDP"),
            selected = when (protocol) {
                DnsProtocol.DOT -> "DoT"
                DnsProtocol.UDP -> "UDP"
                else -> "DoH"
            },
            onSelect = { sel ->
                protocol = sel.uppercase()
                portStr = when (protocol) {
                    DnsProtocol.DOH -> "443"
                    DnsProtocol.DOT -> "853"
                    else -> "53"
                }
            }
        )

        Spacer(Modifier.height(12.dp))
        val endpointLabel = when (protocol) {
            DnsProtocol.DOH -> "DOH URL"
            DnsProtocol.DOT -> "DOT HOSTNAME"
            else -> "SERVER IP"
        }
        val endpointHint = when (protocol) {
            DnsProtocol.DOH -> "https://dns.nextdns.io/<id>"
            DnsProtocol.DOT -> "dns.adguard-dns.com"
            else -> "94.140.14.14"
        }
        Text(endpointLabel, fontFamily = AzeretMono, fontSize = 10.sp, color = p.textMuted)
        Spacer(Modifier.height(5.dp))
        LemonParityInputField(value = endpoint, onValueChange = { endpoint = it; errorMsg = null }, placeholder = endpointHint, mono = true)

        Spacer(Modifier.height(12.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ColumnLabelField("BOOTSTRAP IP", primaryIp, { primaryIp = it }, "Optional IP", Modifier.weight(1f), mono = true)
            ColumnLabelField("PORT", portStr, { portStr = it }, "443", Modifier.weight(0.45f), mono = true, numeric = true)
        }

        Spacer(Modifier.height(12.dp))
        Text("RUN SCHEDULE", fontFamily = AzeretMono, fontSize = 10.sp, color = p.textMuted)
        Spacer(Modifier.height(5.dp))
        LemonParitySegmentedPills(
            options = listOf("Always", "Free Time", "Focus/Night"),
            selected = when (scheduleMode) {
                DnsScheduleMode.FREE_TIME -> "Free Time"
                DnsScheduleMode.FOCUS_NIGHT -> "Focus/Night"
                else -> "Always"
            },
            onSelect = { sel ->
                scheduleMode = when (sel) {
                    "Free Time" -> DnsScheduleMode.FREE_TIME
                    "Focus/Night" -> DnsScheduleMode.FOCUS_NIGHT
                    else -> DnsScheduleMode.ALWAYS
                }
            }
        )

        Spacer(Modifier.height(12.dp))
        Text("CONSENSUS ROLE", fontFamily = AzeretMono, fontSize = 10.sp, color = p.textMuted)
        Spacer(Modifier.height(5.dp))
        LemonParitySegmentedPills(
            options = listOf("Filter (All Parallel)", "Fallback Only"),
            selected = if (role == DnsServerRole.FALLBACK) "Fallback Only" else "Filter (All Parallel)",
            onSelect = { sel ->
                role = if (sel.startsWith("Fallback")) DnsServerRole.FALLBACK else DnsServerRole.FILTER
            }
        )

        if (errorMsg != null) {
            Spacer(Modifier.height(8.dp))
            Text(errorMsg!!, fontFamily = CherryHostGrotesk, fontSize = 12.sp, color = p.danger)
        }

        Spacer(Modifier.height(18.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (onDelete != null) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(p.dangerSoft)
                        .clickable(onClick = onDelete)
                        .padding(horizontal = 16.dp, vertical = 11.dp)
                ) {
                    Text("Delete", fontFamily = CherryHostGrotesk, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.danger)
                }
            }
            Spacer(Modifier.weight(1f))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(p.iconButtonBg)
                    .clickable(onClick = onDismiss)
                    .padding(horizontal = 16.dp, vertical = 11.dp)
            ) {
                Text("Cancel", fontFamily = CherryHostGrotesk, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = p.textPrimary)
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(p.accent)
                    .clickable {
                        val cleanEp = endpoint.trim()
                        if (cleanEp.isBlank()) {
                            errorMsg = "Endpoint or IP is required"
                            return@clickable
                        }
                        val cleanName = name.trim().ifBlank { cleanEp.removePrefix("https://").substringBefore("/") }
                        val parsedPort = portStr.toIntOrNull() ?: when (protocol) {
                            DnsProtocol.DOH -> 443
                            DnsProtocol.DOT -> 853
                            else -> 53
                        }
                        onSave(
                            DnsServerEntity(
                                id = existing?.id ?: "custom_${UUID.randomUUID().toString().take(8)}",
                                name = cleanName,
                                protocol = protocol,
                                endpoint = cleanEp,
                                primaryIp = if (protocol == DnsProtocol.UDP && primaryIp.isBlank()) cleanEp else primaryIp.trim(),
                                secondaryIp = secondaryIp.trim(),
                                port = parsedPort,
                                role = role,
                                scheduleMode = scheduleMode,
                                isEnabled = existing?.isEnabled ?: true,
                                isPreset = existing?.isPreset ?: false,
                                sortOrder = existing?.sortOrder ?: 10,
                                createdAt = existing?.createdAt ?: System.currentTimeMillis(),
                                updatedAt = System.currentTimeMillis()
                            )
                        )
                    }
                    .padding(horizontal = 18.dp, vertical = 11.dp)
            ) {
                Text("Save", fontFamily = CherryHostGrotesk, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.onAccent)
            }
        }
    }
}

@Composable
private fun ColumnLabelField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    mono: Boolean = false,
    numeric: Boolean = false
) {
    val p = LocalLemonPalette.current
    androidx.compose.foundation.layout.Column(modifier = modifier) {
        Text(label, fontFamily = AzeretMono, fontSize = 10.sp, color = p.textMuted)
        Spacer(Modifier.height(5.dp))
        LemonParityInputField(
            value = value,
            onValueChange = onValueChange,
            placeholder = placeholder,
            mono = mono,
            keyboardOptions = if (numeric) KeyboardOptions(keyboardType = KeyboardType.Number) else KeyboardOptions.Default
        )
    }
}
