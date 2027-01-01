package app.yinxiang.darkroom

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** How the little sample picture on a stock chip is framed. */
enum class StockFrame { Film, Paper }

/**
 * Palette for the mini "same scene, different stock" swatch: sky gradient, a low sun,
 * a far hill and a near lawn. Keeping one scene across all stocks lets the palettes be
 * compared at a glance — warm Portra skin tones, vivid Ektar, cool CineStill and so on.
 */
data class StockLook(
    val frame: StockFrame,
    val skyTop: Color,
    val skyBottom: Color,
    val hill: Color,
    val ground: Color,
    val sun: Color,
)

fun stockLook(id: String): StockLook = STOCK_LOOKS[id] ?: DEFAULT_LOOK

private val DEFAULT_LOOK = StockLook(
    StockFrame.Film,
    Color(0xFF7FA8C4), Color(0xFFE5D9BE),
    Color(0xFF7C835E), Color(0xFF626A4B),
    Color(0xFFF7E8BE),
)

private fun film(
    skyTop: Long, skyBottom: Long, hill: Long, ground: Long, sun: Long,
) = StockLook(StockFrame.Film, Color(skyTop), Color(skyBottom), Color(hill), Color(ground), Color(sun))

private fun paper(
    skyTop: Long, skyBottom: Long, hill: Long, ground: Long, sun: Long,
) = StockLook(StockFrame.Paper, Color(skyTop), Color(skyBottom), Color(hill), Color(ground), Color(sun))

private val STOCK_LOOKS: Map<String, StockLook> = mapOf(
    // ---- colour negative ----
    "kodak_portra_160" to film(0xFFA9C4D0, 0xFFE8E4D7, 0xFFA8AE99, 0xFF999E82, 0xFFFBF2DA),
    "kodak_portra_400" to film(0xFF9FBCC6, 0xFFE7DCC5, 0xFFA8A583, 0xFFA98A5F, 0xFFFCE3B4),
    "kodak_portra_800" to film(0xFF8FB0BC, 0xFFF0D2A6, 0xFFB39566, 0xFF8F6A44, 0xFFFFD28C),
    "kodak_ektar_100" to film(0xFF2D86C4, 0xFFBFE0ED, 0xFFB8552F, 0xFF9C3F24, 0xFFFFE27A),
    "kodak_gold_200" to film(0xFF9EC2D6, 0xFFF4D99A, 0xFFC39A52, 0xFF9A7434, 0xFFFFE083),
    "kodak_ultramax_400" to film(0xFF6FA9D2, 0xFFF0D6AC, 0xFFB5714A, 0xFF8E5433, 0xFFFFDB8F),
    "fujifilm_c200" to film(0xFF9BC2C6, 0xFFE3E0C2, 0xFF7E9367, 0xFF657A4F, 0xFFF5EBBE),
    "fujifilm_pro_400h" to film(0xFFC3DEDC, 0xFFF0EEDC, 0xFFA7BEAB, 0xFF8FA895, 0xFFFFF6E0),
    "fujifilm_xtra_400" to film(0xFF8CBBD3, 0xFFEADFBE, 0xFF8C9C68, 0xFF708254, 0xFFF7EBC0),
    // ---- colour reversal ----
    "kodak_ektachrome_100" to film(0xFF2079BC, 0xFFB9E2F5, 0xFF356E56, 0xFF255443, 0xFFFFF4C9),
    "kodak_kodachrome_64" to film(0xFF1D5C95, 0xFFD8B890, 0xFF8C3D2A, 0xFF662A1D, 0xFFFFD596),
    "fujifilm_provia_100f" to film(0xFF3E8AC6, 0xFFD8E6E2, 0xFF5A7C56, 0xFF446343, 0xFFFBF4D2),
    "fujifilm_velvia_100" to film(0xFF1168AE, 0xFFDCE4C6, 0xFF1F7A3C, 0xFF14562B, 0xFFFFEE72),
    // ---- cinema ----
    "kodak_vision3_50d" to film(0xFF6DA7C8, 0xFFE9DCC0, 0xFF77805D, 0xFF5D6649, 0xFFF9EBC4),
    "kodak_vision3_200t" to film(0xFF5B96C2, 0xFFCBDBDF, 0xFF5F7D6C, 0xFF496255, 0xFFE9E4D2),
    "kodak_vision3_250d" to film(0xFF6BA2C4, 0xFFEADABB, 0xFF7C855F, 0xFF636B4B, 0xFFF8EAC2),
    "kodak_vision3_500t" to film(0xFF2D6F90, 0xFFD9A26E, 0xFF2F5C58, 0xFF214440, 0xFFFFAE5C),
    "cinestill_800t" to film(0xFF14425F, 0xFFC94E3C, 0xFF1C4A55, 0xFF10303C, 0xFFFF6A4D),
    // ---- black & white ----
    "kodak_tri_x_400" to film(0xFF9E9E9E, 0xFFDAD9D6, 0xFF6F6F6F, 0xFF4A4A4A, 0xFFF2F2F2),
    "kodak_tmax_100" to film(0xFFA8A8A8, 0xFFE6E6E6, 0xFF7E7E7E, 0xFF5C5C5C, 0xFFF5F5F5),
    "fujifilm_neopan_acros_100_ii" to film(0xFF8C8C8C, 0xFFE0E0E0, 0xFF666666, 0xFF3E3E3E, 0xFFF7F7F7),
    "ilford_hp5_plus_400" to film(0xFF9A9894, 0xFFDDD9D0, 0xFF6E6A63, 0xFF4A4640, 0xFFF0EBE0),
    // ---- papers & print stocks ----
    "kodak_endura_premier" to paper(0xFF89B4CC, 0xFFEFE3CB, 0xFF8A8B62, 0xFF6E6F4C, 0xFFFBF0CE),
    "kodak_portra_endura" to paper(0xFF9DBBC4, 0xFFF0DEC2, 0xFFA38F6B, 0xFF8A6F4B, 0xFFFDE6BE),
    "kodak_supra_endura" to paper(0xFF3E87BC, 0xFFE3D6B8, 0xFF8E5F3E, 0xFF6E4429, 0xFFFFDCA0),
    "kodak_ultra_endura" to paper(0xFF4291D0, 0xFFE9E0C0, 0xFF4F8A4F, 0xFF36673A, 0xFFFFEC9E),
    "kodak_ektacolor_edge" to paper(0xFF7FAEC9, 0xFFE9E1CE, 0xFF7C8360, 0xFF5F6649, 0xFFF9EFD0),
    "fujifilm_crystal_archive_typeii" to paper(0xFF63A5CE, 0xFFDCEAF0, 0xFF5F8873, 0xFF456A58, 0xFFF8F6E6),
    "kodak_2383" to paper(0xFF2B6F8E, 0xFFD8A56E, 0xFF30564C, 0xFF1F3C36, 0xFFFFB066),
    "kodak_2393" to paper(0xFF174A6B, 0xFFC47F4D, 0xFF1C3E3B, 0xFF102A28, 0xFFFF9E4F),
    "ilford_multigrade_iv_rc" to paper(0xFF9B9B9B, 0xFFE2E2E2, 0xFF737373, 0xFF4A4A4A, 0xFFF4F4F4),
)

/** Small framed sample picture: a perforated film frame, or a white-bordered print. */
@Composable
fun StockSwatch(look: StockLook, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        when (look.frame) {
            StockFrame.Film -> drawFilmFrame(look)
            StockFrame.Paper -> drawPaperPrint(look)
        }
    }
}

private fun DrawScope.drawScene(look: StockLook, rect: Rect, radius: Float) {
    val clip = Path().apply {
        addRoundRect(RoundRect(rect, CornerRadius(radius, radius)))
    }
    clipPath(clip) {
        val x0 = rect.left
        val y0 = rect.top
        val w = rect.width
        val h = rect.height
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(look.skyTop, look.skyBottom),
                startY = y0,
                endY = y0 + h * 0.64f,
            ),
            topLeft = Offset(x0, y0),
            size = Size(w, h),
        )
        // Low sun with a soft halo.
        val sx = x0 + w * 0.70f
        val sy = y0 + h * 0.34f
        val sr = h * 0.16f
        drawCircle(look.sun.copy(alpha = 0.32f), radius = sr * 2.1f, center = Offset(sx, sy))
        drawCircle(look.sun, radius = sr, center = Offset(sx, sy))
        // Far hills.
        val far = Path().apply {
            moveTo(x0, y0 + h * 0.68f)
            quadraticBezierTo(x0 + w * 0.30f, y0 + h * 0.47f, x0 + w * 0.60f, y0 + h * 0.63f)
            quadraticBezierTo(x0 + w * 0.82f, y0 + h * 0.74f, x0 + w, y0 + h * 0.58f)
            lineTo(x0 + w, y0 + h)
            lineTo(x0, y0 + h)
            close()
        }
        drawPath(far, look.hill)
        // Near meadow.
        val near = Path().apply {
            moveTo(x0, y0 + h * 0.78f)
            quadraticBezierTo(x0 + w * 0.42f, y0 + h * 0.64f, x0 + w, y0 + h * 0.80f)
            lineTo(x0 + w, y0 + h)
            lineTo(x0, y0 + h)
            close()
        }
        drawPath(near, look.ground)
    }
}

/** 35 mm film frame: dark base bands with light sprocket holes, scene between them. */
private fun DrawScope.drawFilmFrame(look: StockLook) {
    val w = size.width
    val h = size.height
    val r = 5.dp.toPx()
    val base = Path().apply { addRoundRect(RoundRect(0f, 0f, w, h, CornerRadius(r, r))) }
    clipPath(base) {
        drawRect(color = Color(0xFF14110E), topLeft = Offset.Zero, size = Size(w, h))
        val band = h * 0.145f
        drawScene(look, Rect(0f, band, w, h - band), 0f)
        drawRect(color = Color(0xFF14110E), topLeft = Offset(0f, 0f), size = Size(w, band))
        drawRect(color = Color(0xFF14110E), topLeft = Offset(0f, h - band), size = Size(w, band))
        val slots = 5
        val slotW = w / slots
        val holeW = slotW * 0.46f
        val holeH = band * 0.46f
        val holeR = CornerRadius(holeH * 0.32f)
        for (i in 0 until slots) {
            val cx = slotW * (i + 0.5f)
            val inset = (band - holeH) / 2f
            drawRoundRect(
                color = Color(0xFFEDE4D6),
                topLeft = Offset(cx - holeW / 2f, inset),
                size = Size(holeW, holeH),
                cornerRadius = holeR,
            )
            drawRoundRect(
                color = Color(0xFFEDE4D6),
                topLeft = Offset(cx - holeW / 2f, h - band + inset),
                size = Size(holeW, holeH),
                cornerRadius = holeR,
            )
        }
    }
    drawRoundRect(
        color = Color.White.copy(alpha = 0.10f),
        topLeft = Offset.Zero,
        size = Size(w, h),
        cornerRadius = CornerRadius(r, r),
        style = Stroke(1.dp.toPx()),
    )
}

/** White-bordered photo print on paper: ivory margin around the scene. */
private fun DrawScope.drawPaperPrint(look: StockLook) {
    val w = size.width
    val h = size.height
    val lift = 1.2.dp.toPx()
    val r = 3.5.dp.toPx()
    // Contact shadow under the sheet.
    drawRoundRect(
        color = Color.Black.copy(alpha = 0.42f),
        topLeft = Offset(0f, lift),
        size = Size(w, h - lift),
        cornerRadius = CornerRadius(r, r),
    )
    val sheetH = h - lift
    drawRoundRect(
        color = Color(0xFFF1E9DC),
        topLeft = Offset.Zero,
        size = Size(w, sheetH),
        cornerRadius = CornerRadius(r, r),
    )
    val m = 2.8.dp.toPx()
    val innerR = 1.6.dp.toPx()
    drawScene(look, Rect(m, m, w - m, sheetH - m), innerR)
    drawRoundRect(
        color = Color.Black.copy(alpha = 0.16f),
        topLeft = Offset(m, m),
        size = Size(w - 2 * m, sheetH - 2 * m),
        cornerRadius = CornerRadius(innerR, innerR),
        style = Stroke(0.7.dp.toPx()),
    )
}

/**
 * Film / paper card for the 胶片 tab: framed swatch on the left, stock name and a
 * one-line style summary (e.g. "彩负 · 暖调人像") on the right.
 */
@Composable
fun StockChip(
    stock: Stock,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val look = remember(stock.id) { stockLook(stock.id) }
    val bg by animateColorAsState(
        if (selected) cs.primary.copy(alpha = 0.15f) else cs.surfaceContainerHigh,
        tween(160),
        label = "stockBg",
    )
    val border by animateColorAsState(
        if (selected) cs.primary else cs.outlineVariant,
        tween(160),
        label = "stockBorder",
    )
    val title by animateColorAsState(
        when {
            !enabled -> cs.onSurface.copy(alpha = 0.4f)
            selected -> cs.primary
            else -> cs.onSurface
        },
        tween(160),
        label = "stockTitle",
    )
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(14.dp),
        color = bg,
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, border),
        modifier = modifier.height(48.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Start,
            modifier = Modifier.padding(start = 5.dp, end = 10.dp, top = 5.dp, bottom = 5.dp),
        ) {
            StockSwatch(
                look = look,
                modifier = Modifier
                    .width(46.dp)
                    .height(38.dp),
            )
            Spacer(Modifier.width(8.dp))
            Column(verticalArrangement = Arrangement.Center) {
                Text(
                    stock.label,
                    fontSize = 12.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    stock.meta,
                    fontSize = 10.sp,
                    lineHeight = 12.sp,
                    color = cs.onSurfaceVariant.copy(alpha = if (enabled) 1f else 0.5f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
