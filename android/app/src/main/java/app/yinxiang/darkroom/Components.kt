package app.yinxiang.darkroom

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Round tonal icon button for undo/redo, share, view and other secondary actions. */
@Composable
fun IconAction(
    icon: Painter,
    contentDescription: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    active: Boolean = false,
    size: Dp = 44.dp,
    iconSize: Dp = 20.dp,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val container by animateColorAsState(
        if (active) cs.primaryContainer else cs.surfaceContainerHigh,
        label = "iconActionContainer",
    )
    val content by animateColorAsState(
        when {
            !enabled -> cs.onSurface.copy(alpha = 0.28f)
            active -> cs.onPrimaryContainer
            else -> cs.onSurface.copy(alpha = 0.92f)
        },
        label = "iconActionContent",
    )
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(if (enabled) container else container.copy(alpha = 0.5f))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = contentDescription, tint = content, modifier = Modifier.size(iconSize))
    }
}

/** Rounded pill chip used for film / paper / crop presets, with colour animation. */
@Composable
fun SelectChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    enabled: Boolean = true,
    dotColor: Color? = null,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val bg by animateColorAsState(
        if (selected) cs.primary else cs.surfaceContainerHigh,
        label = "chipBg",
    )
    val fg by animateColorAsState(
        when {
            selected -> cs.onPrimary
            enabled -> cs.onSurface.copy(alpha = 0.92f)
            else -> cs.onSurface.copy(alpha = 0.38f)
        },
        label = "chipFg",
    )
    val border by animateColorAsState(
        if (selected) cs.primary else cs.outlineVariant,
        label = "chipBorder",
    )
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(50),
        color = bg,
        contentColor = fg,
        border = BorderStroke(1.dp, border),
        modifier = modifier.height(32.dp),
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (dotColor != null) {
                Box(
                    Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(if (selected) cs.onPrimary.copy(alpha = 0.85f) else dotColor)
                )
                Spacer(Modifier.width(6.dp))
            }
            Text(
                label,
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
            )
        }
    }
}

/** Square-ish icon tile with a caption, used in the geometry and crop toolbars. */
@Composable
fun ToolTile(
    icon: Painter,
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    active: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val bg by animateColorAsState(
        if (active) cs.primaryContainer else cs.surfaceContainerHigh,
        label = "tileBg",
    )
    val fg by animateColorAsState(
        when {
            !enabled -> cs.onSurface.copy(alpha = 0.3f)
            active -> cs.onPrimaryContainer
            else -> cs.onSurface.copy(alpha = 0.9f)
        },
        label = "tileFg",
    )
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (enabled) bg else bg.copy(alpha = 0.45f))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(3.dp))
        Text(label, fontSize = 11.sp, color = fg, maxLines = 1)
    }
}

/** Small tinted badge (e.g. "实时", "推荐", tier tags). */
@Composable
fun Tag(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = color.copy(alpha = 0.16f),
        contentColor = color,
        modifier = modifier,
    ) {
        Text(
            text,
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            lineHeight = 12.sp,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
        )
    }
}

/** Row of small metadata tags / label used inside sections. */
@Composable
fun SectionBar(
    title: String,
    modifier: Modifier = Modifier,
    trailing: @Composable () -> Unit = {},
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth(),
    ) {
        Text(
            title,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f),
        )
        trailing()
    }
}

/** Brand-tinted dot colour for a film or paper stock id. */
fun brandColor(stockId: String): Color = when {
    stockId.startsWith("kodak_tri_x") || stockId.startsWith("kodak_tmax") ||
        stockId.startsWith("ilford") || stockId.startsWith("fujifilm_neopan") -> Color(0xFFB8B0A4)
    stockId.startsWith("kodak") -> Color(0xFFE0A04A)
    stockId.startsWith("fujifilm") -> Color(0xFF62B07A)
    stockId.startsWith("cinestill") -> Color(0xFFE0665C)
    else -> Color(0xFF8AB4F8)
}

/** Human label for an export tier stored in the record. */
fun tierName(tier: String): String = when (tier) {
    "preview" -> "标准"
    "full" -> "高清"
    else -> tier
}

/**
 * Slim darkroom slider replacing the chunky default Material one:
 *  - 3dp track that grows slightly under the finger, with a soft amber halo while scrubbing;
 *  - ivory knob + muted fill at the schema default, amber knob + amber fill once adjusted,
 *    so "touched vs untouched" reads at a glance;
 *  - bipolar ranges (min < 0 < max) fill outward from zero instead of from the left edge;
 *  - a tiny notch below the track marks where the default value sits;
 *  - taps jump to the tapped position, horizontal drags scrub absolutely, and vertical
 *    drags are left to the parent scroll container.
 */
@Composable
fun DarkSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    enabled: Boolean = true,
    overridden: Boolean = true,
    origin: Float? = null,
    defaultValue: Float? = null,
    contentDescription: String? = null,
) {
    val cs = MaterialTheme.colorScheme
    var pressed by remember { mutableStateOf(false) }
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    val currentOnFinished by rememberUpdatedState(onValueChangeFinished)

    val span = (valueRange.endInclusive - valueRange.start).let { if (it > 0f) it else 1f }
    val fraction = ((value - valueRange.start) / span).coerceIn(0f, 1f)
    val originFraction = origin?.let { ((it - valueRange.start) / span).coerceIn(0f, 1f) } ?: 0f
    val defaultFraction = defaultValue?.let { ((it - valueRange.start) / span).coerceIn(0f, 1f) }

    val active by animateFloatAsState(
        if (pressed && enabled) 1f else 0f,
        tween(140),
        label = "sliderPressed",
    )
    val accent by animateColorAsState(
        if (overridden) cs.primary else cs.onSurface,
        tween(180),
        label = "sliderAccent",
    )
    val fillColor by animateColorAsState(
        if (overridden) cs.primary else cs.onSurface.copy(alpha = 0.55f),
        tween(180),
        label = "sliderFill",
    )
    val trackColor = cs.onSurface.copy(alpha = 0.13f)
    val notchColor = cs.onSurfaceVariant.copy(alpha = 0.8f)

    Box(
        modifier
            .fillMaxWidth()
            .height(32.dp)
            .then(
                if (enabled) {
                    Modifier.pointerInput(enabled, valueRange.start, valueRange.endInclusive) {
                        val pad = 10.dp.toPx()
                        val usable = (size.width - 2 * pad).coerceAtLeast(1f)
                        fun valueAt(x: Float): Float =
                            valueRange.start + ((x - pad) / usable).coerceIn(0f, 1f) * span
                        val slop = viewConfiguration.touchSlop
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val startX = down.position.x
                            val startY = down.position.y
                            var decided = false
                            var scrubbing = false
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) {
                                    if (!decided) {
                                        // A plain tap on the track jumps straight to that position.
                                        currentOnValueChange(valueAt(startX))
                                        currentOnFinished()
                                    }
                                    break
                                }
                                if (!decided) {
                                    val dx = change.position.x - startX
                                    val dy = change.position.y - startY
                                    if (abs(dx) > slop && abs(dx) >= abs(dy)) {
                                        decided = true
                                        scrubbing = true
                                        pressed = true
                                    } else if (abs(dy) > slop) {
                                        decided = true // vertical gesture: leave it to the scroll container
                                        break
                                    }
                                }
                                if (scrubbing) {
                                    change.consume()
                                    currentOnValueChange(valueAt(change.position.x))
                                }
                            }
                            if (scrubbing) {
                                pressed = false
                                currentOnFinished()
                            }
                        }
                    }
                } else {
                    Modifier
                }
            )
            .semantics {
                contentDescription?.let { this.contentDescription = it }
                progressBarRangeInfo = ProgressBarRangeInfo(value, valueRange)
                if (enabled) {
                    setProgress { target ->
                        currentOnValueChange(target.coerceIn(valueRange.start, valueRange.endInclusive))
                        currentOnFinished()
                        true
                    }
                }
            }
    ) {
        Canvas(
            Modifier
                .matchParentSize()
                .graphicsLayer { alpha = if (enabled) 1f else 0.35f }
        ) {
            val pad = 10.dp.toPx()
            val usable = (size.width - 2 * pad).coerceAtLeast(1f)
            val cy = size.height / 2f
            fun xOf(f: Float) = pad + usable * f
            val trackH = (3f + active).dp.toPx()
            val corner = CornerRadius(trackH / 2f)

            // Inactive track.
            drawRoundRect(
                color = trackColor,
                topLeft = Offset(pad, cy - trackH / 2f),
                size = Size(usable, trackH),
                cornerRadius = corner,
            )
            // Active fill, from zero for bipolar ranges, from the left edge otherwise.
            val from = xOf(originFraction)
            val to = xOf(fraction)
            val left = min(from, to)
            val right = max(from, to)
            if (right - left > 0.5f) {
                drawRoundRect(
                    color = fillColor,
                    topLeft = Offset(left, cy - trackH / 2f),
                    size = Size(right - left, trackH),
                    cornerRadius = corner,
                )
            }
            // Default-position notch below the track (only while the value is adjusted).
            if (defaultFraction != null && overridden && abs(defaultFraction - fraction) > 0.03f) {
                val nx = xOf(defaultFraction)
                val top = cy + trackH / 2f + 3.dp.toPx()
                drawLine(
                    color = notchColor,
                    start = Offset(nx, top),
                    end = Offset(nx, top + 3.5.dp.toPx()),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }
            // Thumb: soft halo while scrubbing, dark seat ring, coloured knob with a dial hole.
            val tx = xOf(fraction)
            if (active > 0.01f) {
                drawCircle(
                    color = accent.copy(alpha = 0.18f * active),
                    radius = 16.dp.toPx(),
                    center = Offset(tx, cy),
                )
            }
            val radius = 8.dp.toPx() * (1f + 0.14f * active)
            drawCircle(
                color = Color(0x59000000),
                radius = radius + 1.5.dp.toPx(),
                center = Offset(tx, cy),
            )
            drawCircle(color = accent, radius = radius, center = Offset(tx, cy))
            drawCircle(
                color = cs.surfaceContainer,
                radius = radius * 0.27f,
                center = Offset(tx, cy),
            )
        }
    }
}
