package app.yinxiang.darkroom

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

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
