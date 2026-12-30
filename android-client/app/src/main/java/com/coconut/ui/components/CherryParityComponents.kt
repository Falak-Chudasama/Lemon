package com.coconut.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.coconut.ui.theme.AzeretMono
import com.coconut.ui.theme.CherryHostGrotesk
import com.coconut.ui.theme.LemonParityShapes
import com.coconut.ui.theme.LocalLemonPalette
import com.coconut.ui.theme.lemonCard
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Exact Cherry-grade spring-animated draggable SegmentedPills.
 * - Guarantees zero text clipping via maxLines=1, softWrap=false, ellipsis, and Host Grotesk sizing.
 */
@Composable
fun LemonParitySegmentedPills(
    options: List<String>,
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    activeColors: Map<String, Color> = emptyMap()
) {
    if (options.isEmpty()) return

    val p = LocalLemonPalette.current
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val defaultActiveBg = if (p.isDark) Color(0xFFF4F3EF) else Color(0xFF171715)
    val defaultActiveFg = if (p.isDark) Color(0xFF121211) else Color.White

    val count = options.size
    val maxIdx = (count - 1).coerceAtLeast(0).toFloat()
    val selectedIndex = options.indexOf(selected).coerceAtLeast(0)

    val springSpec = remember {
        spring<Float>(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.82f)
    }

    var trackWidthPx by remember { mutableFloatStateOf(0f) }
    var trackHeightPx by remember { mutableFloatStateOf(0f) }
    var isDragging by remember { mutableStateOf(false) }
    var lastHapticIdx by remember { mutableIntStateOf(selectedIndex) }
    val indicatorPos = remember { Animatable(selectedIndex.toFloat()) }

    val currentOptions by rememberUpdatedState(options)
    val currentSelectedIndex by rememberUpdatedState(selectedIndex)
    val currentOnSelect by rememberUpdatedState(onSelect)

    LaunchedEffect(selectedIndex, count) {
        if (!isDragging) {
            val target = selectedIndex.toFloat().coerceIn(0f, maxIdx)
            indicatorPos.animateTo(target, springSpec)
            lastHapticIdx = selectedIndex
        }
    }

    val gapPx = with(density) { 2.dp.toPx() }
    val segWidthPx = if (trackWidthPx > 0f) {
        ((trackWidthPx - gapPx * (count - 1)) / count).coerceAtLeast(1f)
    } else 0f
    val stridePx = segWidthPx + gapPx

    fun activeBgFor(idx: Int): Color {
        val opt = options[idx.coerceIn(0, options.lastIndex)]
        return activeColors[opt] ?: defaultActiveBg
    }

    fun activeFgFor(idx: Int): Color {
        val opt = options[idx.coerceIn(0, options.lastIndex)]
        val bg = activeColors[opt] ?: return defaultActiveFg
        val bgLum = bg.luminance()
        val contrastWhite = 1.05f / (bgLum + 0.05f)
        val contrastDark = (bgLum + 0.05f) / (Color(0xFF121211).luminance() + 0.05f)
        return if (contrastDark > contrastWhite) Color(0xFF121211) else Color.White
    }

    val pos = indicatorPos.value.coerceIn(0f, maxIdx)
    val lowIdx = floor(pos).toInt().coerceIn(0, options.lastIndex)
    val highIdx = ceil(pos).toInt().coerceIn(0, options.lastIndex)
    val frac = (pos - lowIdx).coerceIn(0f, 1f)
    val pillBg = lerp(activeBgFor(lowIdx), activeBgFor(highIdx), frac)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(50))
            .background(p.surfaceElevated)
            .border(1.dp, p.border, RoundedCornerShape(50))
            .padding(3.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .onSizeChanged {
                    trackWidthPx = it.width.toFloat()
                    trackHeightPx = it.height.toFloat()
                }
                .pointerInput(count) {
                    if (count <= 1) return@pointerInput
                    var anchorWithinPillPx = 0f
                    var dragOriginX = 0f
                    var dragAccumX = 0f
                    var dragPosFloat = 0f

                    detectHorizontalDragGestures(
                        onDragStart = { startOffset ->
                            val w = size.width.toFloat()
                            val segW = ((w - gapPx * (count - 1)) / count).coerceAtLeast(1f)
                            val stride = segW + gapPx
                            val pillLeft = indicatorPos.value * stride
                            val grabbedPill = startOffset.x in pillLeft..(pillLeft + segW)
                            anchorWithinPillPx = if (grabbedPill) startOffset.x - pillLeft else segW / 2f
                            dragOriginX = startOffset.x
                            dragAccumX = 0f
                            dragPosFloat = indicatorPos.value.coerceIn(0f, (count - 1).toFloat())
                            lastHapticIdx = dragPosFloat.roundToInt().coerceIn(0, count - 1)
                            isDragging = true
                            if (!grabbedPill) {
                                val nextPos = ((startOffset.x - anchorWithinPillPx) / stride)
                                    .coerceIn(0f, (count - 1).toFloat())
                                dragPosFloat = nextPos
                                scope.launch { indicatorPos.snapTo(nextPos) }
                                val crossed = nextPos.roundToInt().coerceIn(0, count - 1)
                                if (crossed != lastHapticIdx) {
                                    lastHapticIdx = crossed
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                            }
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            val w = size.width.toFloat()
                            val segW = ((w - gapPx * (count - 1)) / count).coerceAtLeast(1f)
                            val stride = segW + gapPx
                            dragAccumX += dragAmount
                            val targetLeft = (dragOriginX + dragAccumX) - anchorWithinPillPx
                            val nextPos = (targetLeft / stride).coerceIn(0f, (count - 1).toFloat())
                            dragPosFloat = nextPos
                            scope.launch { indicatorPos.snapTo(nextPos) }
                            val crossed = nextPos.roundToInt().coerceIn(0, count - 1)
                            if (crossed != lastHapticIdx) {
                                lastHapticIdx = crossed
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        },
                        onDragEnd = {
                            val target = dragPosFloat.roundToInt().coerceIn(0, count - 1)
                            isDragging = false
                            scope.launch { indicatorPos.animateTo(target.toFloat(), springSpec) }
                            if (target != currentSelectedIndex) {
                                currentOnSelect(currentOptions[target])
                            }
                        },
                        onDragCancel = {
                            isDragging = false
                            scope.launch {
                                indicatorPos.animateTo(currentSelectedIndex.toFloat(), springSpec)
                            }
                        }
                    )
                }
        ) {
            if (segWidthPx > 0f && trackHeightPx > 0f) {
                Box(
                    modifier = Modifier
                        .offset { IntOffset((pos * stridePx).roundToInt(), 0) }
                        .width(with(density) { segWidthPx.toDp() })
                        .height(with(density) { trackHeightPx.toDp() })
                        .clip(RoundedCornerShape(50))
                        .background(pillBg)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                options.forEachIndexed { idx, opt ->
                    val proximity = (1f - abs(idx - pos)).coerceIn(0f, 1f)
                    val fg = lerp(p.textMuted, activeFgFor(idx), proximity)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(50))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {
                                if (idx != selectedIndex) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                onSelect(opt)
                            }
                            .padding(horizontal = 6.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = opt,
                            fontFamily = CherryHostGrotesk,
                            fontSize = 12.5.sp,
                            fontWeight = if (proximity > 0.5f) FontWeight.SemiBold else FontWeight.Medium,
                            color = fg,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}

/**
 * Exact Cherry-style single unified 20dp Telemetry Bar with icon wells and 1dp hairline dividers.
 */
data class LemonTelemetryItem(
    val icon: ImageVector,
    val label: String,
    val value: String,
    val tint: Color,
    val wellBg: Color,
    val cellBg: Color = Color.Transparent,
    val progressFraction: Float? = null,
    val onClick: (() -> Unit)? = null
)

@Composable
fun LemonTelemetryBar(
    items: List<LemonTelemetryItem>,
    modifier: Modifier = Modifier
) {
    val p = LocalLemonPalette.current
    val shape = LemonParityShapes.card
    Box(
        modifier = modifier
            .fillMaxWidth()
            .lemonCard(p, shape, lightElevationDp = 4f)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .height(IntrinsicSize.Min),
            verticalAlignment = Alignment.CenterVertically
        ) {
            items.forEachIndexed { idx, item ->
                val clickMod = if (item.onClick != null) {
                    Modifier.clickable(role = Role.Button, onClick = item.onClick)
                } else Modifier
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(item.cellBg)
                        .heightIn(min = 78.dp)
                        .then(clickMod)
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.Start,
                    verticalArrangement = Arrangement.spacedBy(7.dp, Alignment.Top)
                ) {
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(item.wellBg),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = null,
                            tint = item.tint,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = item.label,
                            fontFamily = CherryHostGrotesk,
                            fontSize = 11.sp,
                            lineHeight = 13.sp,
                            fontWeight = FontWeight.Medium,
                            letterSpacing = 0.25.sp,
                            color = p.textMuted,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = item.value,
                            fontFamily = AzeretMono,
                            fontSize = 14.sp,
                            lineHeight = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = item.tint,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            style = TextStyle(fontFeatureSettings = "tnum")
                        )
                        if (item.progressFraction != null) {
                            Box(
                                modifier = Modifier
                                    .padding(top = 2.dp)
                                    .fillMaxWidth()
                                    .height(3.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(item.wellBg)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(item.progressFraction.coerceIn(0f, 1f))
                                        .fillMaxHeight()
                                        .clip(RoundedCornerShape(50))
                                        .background(item.tint)
                                )
                            }
                        }
                    }
                }
                if (idx < items.lastIndex) {
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .fillMaxHeight()
                            .padding(vertical = 12.dp)
                            .background(p.border)
                    )
                }
            }
        }
    }
}

enum class LemonPillVariant { PRIMARY, SECONDARY, GHOST, DESTRUCTIVE }

@Composable
fun LemonPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    variant: LemonPillVariant = LemonPillVariant.SECONDARY,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    compact: Boolean = false
) {
    val p = LocalLemonPalette.current
    val bg = when (variant) {
        LemonPillVariant.PRIMARY -> p.accent
        LemonPillVariant.SECONDARY -> p.iconButtonBg
        LemonPillVariant.GHOST -> Color.Transparent
        LemonPillVariant.DESTRUCTIVE -> p.dangerSoft
    }
    val fg = when (variant) {
        LemonPillVariant.PRIMARY -> p.onAccent
        LemonPillVariant.SECONDARY -> p.textPrimary
        LemonPillVariant.GHOST -> p.textSecondary
        LemonPillVariant.DESTRUCTIVE -> p.danger
    }
    val borderColor = when (variant) {
        LemonPillVariant.SECONDARY -> p.border
        LemonPillVariant.DESTRUCTIVE -> p.danger.copy(alpha = 0.25f)
        else -> Color.Transparent
    }
    val alpha = if (enabled) 1f else 0.45f

    Row(
        modifier = modifier
            .heightIn(min = if (compact) 34.dp else 40.dp)
            .clip(RoundedCornerShape(50))
            .background(bg.copy(alpha = bg.alpha * alpha))
            .then(
                if (borderColor != Color.Transparent) {
                    Modifier.border(1.dp, borderColor, RoundedCornerShape(50))
                } else Modifier
            )
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = if (compact) 12.dp else 16.dp, vertical = if (compact) 6.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally)
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = fg.copy(alpha = fg.alpha * alpha),
                modifier = Modifier.size(if (compact) 14.dp else 15.dp)
            )
        }
        Text(
            text = text,
            fontFamily = CherryHostGrotesk,
            fontSize = if (compact) 12.sp else 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = fg.copy(alpha = fg.alpha * alpha),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Compact, tactile Cherry-proportioned Switch (44x26dp) so rows stay sleek and aligned.
 */
@Composable
fun LemonToggle(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val p = LocalLemonPalette.current
    val trackColor by animateColorAsState(
        targetValue = when {
            !enabled && checked -> p.accent.copy(alpha = 0.5f)
            checked -> p.accent
            else -> if (p.isDark) Color(0xFF343430) else Color(0xFFE0DFDA)
        },
        animationSpec = tween(160),
        label = "toggleTrack"
    )
    val thumbColor = when {
        checked -> p.onAccent
        else -> if (p.isDark) Color(0xFFD6D3CC) else Color.White
    }
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 20.dp else 3.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMedium, dampingRatio = 0.8f),
        label = "toggleThumb"
    )

    Box(
        modifier = modifier
            .size(width = 44.dp, height = 26.dp)
            .clip(CircleShape)
            .background(trackColor)
            .semantics { role = Role.Switch }
            .clickable(
                enabled = enabled,
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { onCheckedChange(!checked) },
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(20.dp)
                .shadow(elevation = if (p.isDark) 0.dp else 2.dp, shape = CircleShape)
                .clip(CircleShape)
                .background(thumbColor)
        )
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
    leadingIcon: ImageVector? = null,
    showClearButton: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default
) {
    val p = LocalLemonPalette.current
    val resolvedStyle = TextStyle(
        fontFamily = if (mono) AzeretMono else CherryHostGrotesk,
        fontSize = if (mono) 12.5.sp else 13.5.sp,
        lineHeight = 19.sp,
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
        keyboardActions = keyboardActions,
        textStyle = resolvedStyle,
        cursorBrush = SolidColor(p.accentText),
        decorationBox = { inner ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 44.dp)
                    .clip(LemonParityShapes.input)
                    .background(p.inputBg)
                    .border(1.dp, p.border, LemonParityShapes.input)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (leadingIcon != null) {
                    Icon(
                        imageVector = leadingIcon,
                        contentDescription = null,
                        tint = p.textMuted,
                        modifier = Modifier
                            .padding(top = if (singleLine) 0.dp else 2.dp)
                            .size(17.dp)
                    )
                }
                Box(modifier = Modifier.weight(1f)) {
                    if (value.isEmpty()) {
                        Text(
                            text = placeholder,
                            style = resolvedStyle.copy(color = p.textMuted),
                            maxLines = if (singleLine) 1 else 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    inner()
                }
                if (showClearButton && value.isNotEmpty()) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Clear",
                        tint = p.textMuted,
                        modifier = Modifier
                            .size(17.dp)
                            .clip(CircleShape)
                            .clickable { onValueChange("") }
                    )
                }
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
                .imePadding()
                .padding(vertical = 20.dp)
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
            .clickable(role = Role.Button, onClick = onClick),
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
    modifier: Modifier = Modifier,
    dotColor: Color? = null,
    useMono: Boolean = false
) {
    Row(
        modifier = modifier
            .height(22.dp)
            .clip(LemonParityShapes.tag)
            .background(background)
            .padding(horizontal = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (dotColor != null) {
            Box(
                modifier = Modifier
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
        }
        Text(
            text = text,
            fontFamily = if (useMono) AzeretMono else CherryHostGrotesk,
            fontSize = 11.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.Medium,
            color = color,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(fontFeatureSettings = "tnum")
        )
    }
}

@Composable
fun LemonSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    trailing: @Composable (() -> Unit)? = null
) {
    val p = LocalLemonPalette.current
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontFamily = CherryHostGrotesk,
                fontSize = 15.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.SemiBold,
                color = p.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    fontFamily = CherryHostGrotesk,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = p.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(12.dp))
            trailing()
        }
    }
}

@Composable
fun LemonIconWell(
    icon: ImageVector,
    tint: Color,
    background: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(34.dp)
            .clip(LemonParityShapes.iconWell)
            .background(background),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
fun ReliabilityRow(
    label: String,
    ok: Boolean,
    icon: ImageVector? = null,
    subtitle: String? = null,
    statusOkText: String = "On",
    statusBadText: String = "Fix",
    onClick: () -> Unit
) {
    val p = LocalLemonPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (icon != null) {
            LemonIconWell(
                icon = icon,
                tint = if (ok) p.positive else p.textSecondary,
                background = if (ok) p.positiveSoft else p.iconButtonBg
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                fontFamily = CherryHostGrotesk,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = p.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    fontFamily = CherryHostGrotesk,
                    fontSize = 12.sp,
                    color = p.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        MonoTag(
            text = if (ok) statusOkText else statusBadText,
            color = if (ok) p.positive else p.accentText,
            background = if (ok) p.positiveSoft else p.accentSoft
        )
    }
}
