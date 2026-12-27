package com.coconut.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.coconut.ui.theme.AzeretMono
import com.coconut.ui.theme.CherryHostGrotesk
import com.coconut.ui.theme.LemonParityShapes
import com.coconut.ui.theme.LocalLemonPalette

@Composable
fun LemonParitySegmentedPills(
    options: List<String>,
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val p = LocalLemonPalette.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(LemonParityShapes.pill)
            .background(p.inputBg)
            .border(1.dp, p.border, LemonParityShapes.pill)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        options.forEach { option ->
            val isActive = option == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(LemonParityShapes.pill)
                    .background(if (isActive) p.surface else Color.Transparent)
                    .then(
                        if (isActive) {
                            Modifier.border(
                                width = if (p.isDark) 1.dp else 0.75.dp,
                                color = if (p.isDark) p.borderStrong else p.border,
                                shape = LemonParityShapes.pill
                            )
                        } else Modifier
                    )
                    .clickable { onSelect(option) }
                    .padding(vertical = 8.dp, horizontal = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = option,
                    fontFamily = CherryHostGrotesk,
                    fontSize = 12.5.sp,
                    fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (isActive) p.textPrimary else p.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun LemonParityInputField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    minLines: Int = 1,
    mono: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default
) {
    val p = LocalLemonPalette.current
    val resolvedStyle = TextStyle(
        fontFamily = if (mono) AzeretMono else CherryHostGrotesk,
        fontSize = if (mono) 12.5.sp else 13.5.sp,
        fontWeight = FontWeight.Normal,
        color = p.textPrimary,
        fontFeatureSettings = if (mono) "tnum" else null
    )
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        singleLine = singleLine,
        minLines = minLines,
        keyboardOptions = keyboardOptions,
        textStyle = resolvedStyle,
        cursorBrush = SolidColor(p.accentText),
        decorationBox = { inner ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 44.dp)
                    .clip(LemonParityShapes.input)
                    .background(p.inputBg)
                    .border(1.dp, p.border, LemonParityShapes.input)
                    .padding(horizontal = 14.dp, vertical = 11.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = resolvedStyle.copy(color = p.textMuted),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                inner()
            }
        }
    )
}

@Composable
fun LemonParityModalDialog(
    onDismiss: () -> Unit,
    content: @Composable () -> Unit
) {
    val p = LocalLemonPalette.current
    val shape = LemonParityShapes.modal
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .padding(vertical = 24.dp)
                .shadow(
                    elevation = if (p.isDark) 4.dp else 16.dp,
                    shape = shape,
                    ambientColor = p.ambientShadow,
                    spotColor = p.spotShadow,
                    clip = false
                )
                .background(p.surface, shape)
                .border(if (p.isDark) 1.dp else 0.5.dp, p.cardRim, shape)
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp)
            ) {
                content()
            }
        }
    }
}

@Composable
fun ModalCloseButton(onClick: () -> Unit) {
    val p = LocalLemonPalette.current
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(p.iconButtonBg)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(Icons.Rounded.Close, "Close", tint = p.textSecondary, modifier = Modifier.size(18.dp))
    }
}

@Composable
fun MonoTag(
    text: String,
    color: Color,
    background: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(LemonParityShapes.tag)
            .background(background)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            fontFamily = AzeretMono,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.2.sp,
            color = color,
            maxLines = 1,
            style = TextStyle(fontFeatureSettings = "tnum")
        )
    }
}

@Composable
fun TelemetryWell(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    val p = LocalLemonPalette.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(p.inputBg)
            .border(1.dp, p.border, RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = value,
            fontFamily = AzeretMono,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            color = valueColor,
            maxLines = 1,
            style = TextStyle(fontFeatureSettings = "tnum")
        )
        Text(
            text = label,
            fontFamily = AzeretMono,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.4.sp,
            color = p.textMuted,
            maxLines = 1
        )
    }
}

@Composable
fun ReliabilityRow(
    label: String,
    ok: Boolean,
    statusOkText: String = "ON",
    statusBadText: String = "FIX",
    onClick: () -> Unit
) {
    val p = LocalLemonPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontFamily = CherryHostGrotesk,
            fontSize = 13.5.sp,
            color = p.textPrimary
        )
        Text(
            text = if (ok) statusOkText else statusBadText,
            fontFamily = AzeretMono,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (ok) p.positive else p.accentText
        )
    }
}
