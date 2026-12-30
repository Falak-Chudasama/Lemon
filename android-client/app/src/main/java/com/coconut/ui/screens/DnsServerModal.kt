package com.coconut.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coconut.data.DnsProtocol
import com.coconut.data.DnsScheduleMode
import com.coconut.data.DnsServerEntity
import com.coconut.data.DnsServerRole
import com.coconut.ui.components.LemonParityInputField
import com.coconut.ui.components.LemonParityModalDialog
import com.coconut.ui.components.LemonParitySegmentedPills
import com.coconut.ui.components.LemonPillButton
import com.coconut.ui.components.LemonPillVariant
import com.coconut.ui.components.ModalCloseButton
import com.coconut.ui.components.MonoTag
import com.coconut.ui.theme.CherryHostGrotesk
import com.coconut.ui.theme.LocalLemonPalette
import java.util.UUID

private data class QuickDnsTemplate(
    val label: String,
    val name: String,
    val endpoint: String,
    val primaryIp: String,
    val secondaryIp: String,
    val protocol: String,
    val port: Int,
    val defaultMode: String
)

private val QUICK_TEMPLATES = listOf(
    QuickDnsTemplate("AdGuard Family", "AdGuard Family", "https://family.adguard-dns.com/dns-query", "94.140.14.15", "94.140.15.16", DnsProtocol.DOH, 443, DnsScheduleMode.FOCUS_NIGHT),
    QuickDnsTemplate("AdGuard", "AdGuard DNS", "https://dns.adguard-dns.com/dns-query", "94.140.14.14", "94.140.15.15", DnsProtocol.DOH, 443, DnsScheduleMode.FREE_TIME),
    QuickDnsTemplate("CleanBrowsing", "CleanBrowsing Family", "https://doh.cleanbrowsing.org/doh/family-filter/", "185.228.168.168", "185.228.169.168", DnsProtocol.DOH, 443, DnsScheduleMode.FOCUS_NIGHT),
    QuickDnsTemplate("Cloudflare Sec", "Cloudflare Security", "https://security.cloudflare-dns.com/dns-query", "1.1.1.2", "1.0.0.2", DnsProtocol.DOH, 443, DnsScheduleMode.ALWAYS),
    QuickDnsTemplate("Quad9", "Quad9 Security", "https://dns.quad9.net/dns-query", "9.9.9.9", "149.112.112.112", DnsProtocol.DOH, 443, DnsScheduleMode.ALWAYS),
    QuickDnsTemplate("Cloudflare", "Cloudflare 1.1.1.1", "https://cloudflare-dns.com/dns-query", "1.1.1.1", "1.0.0.1", DnsProtocol.DOH, 443, DnsScheduleMode.FREE_TIME),
    QuickDnsTemplate("Control D", "Control D No-Adult", "https://freedns.controld.com/p3", "76.76.2.3", "76.76.10.3", DnsProtocol.DOH, 443, DnsScheduleMode.FOCUS_NIGHT),
    QuickDnsTemplate("Google", "Google DNS", "https://dns.google/dns-query", "8.8.8.8", "8.8.4.4", DnsProtocol.DOH, 443, DnsScheduleMode.ALWAYS)
)

private val IPV4_REGEX = Regex("""^\d{1,3}(\.\d{1,3}){3}(:\d{1,5})?$""")

private fun detectProtocol(input: String): Triple<String, String, Int> {
    val clean = input.trim()
    return when {
        clean.startsWith("http://", true) || clean.startsWith("https://", true) ->
            Triple(DnsProtocol.DOH, "HTTPS (DoH)", 443)
        clean.startsWith("tls://", true) ->
            Triple(DnsProtocol.DOT, "TLS (DoT)", 853)
        IPV4_REGEX.matches(clean) || (clean.contains(":") && !clean.contains(".")) -> {
            val port = if (clean.contains(":") && IPV4_REGEX.matches(clean)) {
                clean.substringAfterLast(":").toIntOrNull() ?: 53
            } else 53
            Triple(DnsProtocol.UDP, "IP (UDP)", port)
        }
        clean.contains(".") ->
            Triple(DnsProtocol.DOT, "TLS (DoT)", 853)
        else ->
            Triple(DnsProtocol.DOH, "HTTPS (DoH)", 443)
    }
}

@Composable
fun DnsServerModal(
    existing: DnsServerEntity?,
    onDismiss: () -> Unit,
    onSave: (DnsServerEntity) -> Unit,
    onDelete: (() -> Unit)? = null
) {
    val p = LocalLemonPalette.current

    var endpoint by remember { mutableStateOf(existing?.endpoint.orEmpty()) }
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var scheduleMode by remember { mutableStateOf(existing?.scheduleMode ?: DnsScheduleMode.ALWAYS) }
    var protocolOverride by remember { mutableStateOf(if (existing != null) existing.protocol else "AUTO") }
    var primaryIp by remember { mutableStateOf(existing?.primaryIp.orEmpty()) }
    var secondaryIp by remember { mutableStateOf(existing?.secondaryIp.orEmpty()) }
    var portStr by remember { mutableStateOf(existing?.port?.toString().orEmpty()) }
    var role by remember { mutableStateOf(existing?.role ?: DnsServerRole.FILTER) }
    var showAdvanced by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val (autoProto, autoLabel, autoPort) = remember(endpoint) { detectProtocol(endpoint) }
    val resolvedProtocol = if (protocolOverride == "AUTO") autoProto else protocolOverride

    LemonParityModalDialog(onDismiss = onDismiss) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (existing == null) "Add DNS" else "Edit DNS",
                fontFamily = CherryHostGrotesk,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = p.textPrimary
            )
            ModalCloseButton(onClick = onDismiss)
        }

        if (existing == null) {
            Spacer(Modifier.height(14.dp))
            Text(
                text = "Quick presets",
                fontFamily = CherryHostGrotesk,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = p.textMuted
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                QUICK_TEMPLATES.forEach { tpl ->
                    val isPicked = endpoint.equals(tpl.endpoint, ignoreCase = true)
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (isPicked) p.accentSoft else p.iconButtonBg)
                            .border(
                                width = 1.dp,
                                color = if (isPicked) p.accent else p.border,
                                shape = RoundedCornerShape(50)
                            )
                            .clickable {
                                name = tpl.name
                                endpoint = tpl.endpoint
                                primaryIp = tpl.primaryIp
                                secondaryIp = tpl.secondaryIp
                                protocolOverride = tpl.protocol
                                portStr = tpl.port.toString()
                                scheduleMode = tpl.defaultMode
                                errorMsg = null
                            }
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                    ) {
                        Text(
                            text = tpl.label,
                            fontFamily = CherryHostGrotesk,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (isPicked) p.accentText else p.textPrimary,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        Text(
            text = "DNS address (IP, hostname, or DoH URL)",
            fontFamily = CherryHostGrotesk,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = p.textMuted
        )
        Spacer(Modifier.height(6.dp))
        LemonParityInputField(
            value = endpoint,
            onValueChange = {
                endpoint = it
                if (existing == null && protocolOverride != "AUTO") {
                    protocolOverride = "AUTO"
                }
                errorMsg = null
            },
            placeholder = "94.140.14.14 or dns.nextdns.io",
            leadingIcon = Icons.Rounded.Dns,
            showClearButton = true,
            mono = true
        )
        if (endpoint.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                MonoTag(
                    text = if (protocolOverride == "AUTO") "Auto: $autoLabel" else protocolOverride,
                    color = p.info,
                    background = p.infoSoft
                )
            }
        }

        Spacer(Modifier.height(14.dp))
        Text(
            text = "Label (optional)",
            fontFamily = CherryHostGrotesk,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = p.textMuted
        )
        Spacer(Modifier.height(6.dp))
        LemonParityInputField(
            value = name,
            onValueChange = { name = it },
            placeholder = "e.g. NextDNS Home"
        )

        Spacer(Modifier.height(14.dp))
        Text(
            text = "When to run",
            fontFamily = CherryHostGrotesk,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = p.textMuted
        )
        Spacer(Modifier.height(6.dp))
        LemonParitySegmentedPills(
            options = listOf("Always", "Free time", "Focus"),
            selected = when (scheduleMode) {
                DnsScheduleMode.FREE_TIME -> "Free time"
                DnsScheduleMode.FOCUS_NIGHT -> "Focus"
                else -> "Always"
            },
            onSelect = { sel ->
                scheduleMode = when (sel) {
                    "Free time" -> DnsScheduleMode.FREE_TIME
                    "Focus" -> DnsScheduleMode.FOCUS_NIGHT
                    else -> DnsScheduleMode.ALWAYS
                }
            }
        )

        Spacer(Modifier.height(14.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable { showAdvanced = !showAdvanced }
                .padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Advanced options",
                fontFamily = CherryHostGrotesk,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = p.textSecondary
            )
            Icon(
                imageVector = if (showAdvanced) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = p.textMuted,
                modifier = Modifier.size(18.dp)
            )
        }

        AnimatedVisibility(visible = showAdvanced) {
            Column(
                modifier = Modifier.padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Protocol", fontFamily = CherryHostGrotesk, fontSize = 12.sp, color = p.textMuted)
                    LemonParitySegmentedPills(
                        options = listOf("Auto", "DoH", "DoT", "UDP"),
                        selected = when (protocolOverride) {
                            DnsProtocol.DOH -> "DoH"
                            DnsProtocol.DOT -> "DoT"
                            DnsProtocol.UDP -> "UDP"
                            else -> "Auto"
                        },
                        onSelect = { sel ->
                            protocolOverride = if (sel == "Auto") "AUTO" else sel.uppercase()
                        }
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text("Backup IP", fontFamily = CherryHostGrotesk, fontSize = 12.sp, color = p.textMuted)
                        LemonParityInputField(
                            value = primaryIp,
                            onValueChange = { primaryIp = it },
                            placeholder = "Optional",
                            mono = true
                        )
                    }
                    Column(modifier = Modifier.weight(0.55f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text("Port", fontFamily = CherryHostGrotesk, fontSize = 12.sp, color = p.textMuted)
                        LemonParityInputField(
                            value = portStr,
                            onValueChange = { portStr = it },
                            placeholder = autoPort.toString(),
                            mono = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                        )
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Role", fontFamily = CherryHostGrotesk, fontSize = 12.sp, color = p.textMuted)
                    LemonParitySegmentedPills(
                        options = listOf("Filter", "Fallback"),
                        selected = if (role == DnsServerRole.FALLBACK) "Fallback" else "Filter",
                        onSelect = { sel ->
                            role = if (sel == "Fallback") DnsServerRole.FALLBACK else DnsServerRole.FILTER
                        }
                    )
                }
            }
        }

        if (errorMsg != null) {
            Spacer(Modifier.height(8.dp))
            Text(errorMsg!!, fontFamily = CherryHostGrotesk, fontSize = 12.5.sp, color = p.danger)
        }

        Spacer(Modifier.height(20.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (onDelete != null) {
                LemonPillButton(
                    text = "Delete",
                    onClick = onDelete,
                    variant = LemonPillVariant.DESTRUCTIVE
                )
            }
            Spacer(Modifier.weight(1f))
            LemonPillButton(
                text = "Cancel",
                onClick = onDismiss,
                variant = LemonPillVariant.SECONDARY
            )
            LemonPillButton(
                text = "Save",
                onClick = {
                    val rawEp = endpoint.trim()
                    if (rawEp.isBlank()) {
                        errorMsg = "Enter a DNS IP, hostname, or URL"
                        return@LemonPillButton
                    }
                    val cleanEp = if (resolvedProtocol == DnsProtocol.UDP && rawEp.contains(":") && IPV4_REGEX.matches(rawEp)) {
                        rawEp.substringBefore(":")
                    } else if (resolvedProtocol == DnsProtocol.DOT) {
                        rawEp.removePrefix("tls://").substringBefore("/")
                    } else {
                        rawEp
                    }
                    val cleanName = name.trim().ifBlank {
                        cleanEp.removePrefix("https://").removePrefix("http://").substringBefore("/")
                    }
                    val finalPort = portStr.toIntOrNull()?.takeIf { it in 1..65535 } ?: when (resolvedProtocol) {
                        DnsProtocol.DOH -> 443
                        DnsProtocol.DOT -> 853
                        else -> autoPort
                    }
                    onSave(
                        DnsServerEntity(
                            id = existing?.id ?: "custom_${UUID.randomUUID().toString().take(8)}",
                            name = cleanName,
                            protocol = resolvedProtocol,
                            endpoint = cleanEp,
                            primaryIp = if (resolvedProtocol == DnsProtocol.UDP && primaryIp.isBlank()) cleanEp else primaryIp.trim(),
                            secondaryIp = secondaryIp.trim(),
                            port = finalPort,
                            role = role,
                            scheduleMode = scheduleMode,
                            isEnabled = existing?.isEnabled ?: true,
                            isPreset = existing?.isPreset ?: false,
                            sortOrder = existing?.sortOrder ?: 10,
                            createdAt = existing?.createdAt ?: System.currentTimeMillis(),
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                },
                variant = LemonPillVariant.PRIMARY
            )
        }
    }
}
