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
    // Both film and paper looks are sampled from the engine's own renders of this
    // same swatch scene (fixed exposure): films on their paired print stock, papers
    // with Portra 400 (Tri-X 400 for the B&W paper) — see
    // app/src/debug/.../CalibrateActivity.kt. They track real output, not guesses.
    // ---- colour negative ----
    "kodak_portra_160" to film(0xFF83B2C9, 0xFFD2C6B6, 0xFFD1C9B0, 0xFF857A4B, 0xFF615A35),
    "kodak_portra_400" to film(0xFF7FB0C8, 0xFFD4C7B4, 0xFFD4C9AE, 0xFF827B4A, 0xFF605A2F),
    "kodak_portra_800" to film(0xFF7FACC3, 0xFFD1C5B2, 0xFFD0C7AE, 0xFF807C4D, 0xFF5E5D33),
    "kodak_ektar_100" to film(0xFF7DB1CA, 0xFFD4C6B6, 0xFFD2C8AF, 0xFF847A43, 0xFF5D582B),
    "kodak_gold_200" to film(0xFF82AFC5, 0xFFD2C6B5, 0xFFD2C9B0, 0xFF7D7B4B, 0xFF5A5A30),
    "kodak_ultramax_400" to film(0xFF7FACC4, 0xFFD2C6B3, 0xFFD1C8AE, 0xFF7F7D4D, 0xFF5D5D33),
    "fujifilm_c200" to film(0xFF83B2D0, 0xFFDCCCBB, 0xFFD8CDB5, 0xFF8A7F3C, 0xFF605C28),
    "fujifilm_pro_400h" to film(0xFF84ACC6, 0xFFD3C6B6, 0xFFD2C8B1, 0xFF867C47, 0xFF635C2D),
    "fujifilm_xtra_400" to film(0xFF83B4D5, 0xFFDECEBF, 0xFFD9CFB6, 0xFF8D8136, 0xFF625D25),
    // ---- colour reversal ----
    "kodak_ektachrome_100" to film(0xFF8DA7B7, 0xFFD2C8B6, 0xFFD1CAB6, 0xFF848157, 0xFF65633B),
    "kodak_kodachrome_64" to film(0xFF8DA6AC, 0xFFC9BEB0, 0xFFC7C1B1, 0xFF81815C, 0xFF636640),
    "fujifilm_provia_100f" to film(0xFF90ACBD, 0xFFDAD0C3, 0xFFD5D1C2, 0xFF82845E, 0xFF5F6343),
    "fujifilm_velvia_100" to film(0xFF94B2C5, 0xFFD8D0BF, 0xFFD2D0BF, 0xFF858651, 0xFF606232),
    // ---- cinema ----
    "kodak_vision3_50d" to film(0xFF81ABC2, 0xFFCDC7B2, 0xFFCDC9AD, 0xFF807E51, 0xFF605F39),
    "kodak_vision3_200t" to film(0xFF88A9BE, 0xFFC8C5AF, 0xFFCAC7AA, 0xFF827D4A, 0xFF645E32),
    "kodak_vision3_250d" to film(0xFF7FA9BD, 0xFFCAC3B0, 0xFFCBC6AC, 0xFF807C4E, 0xFF615D35),
    "kodak_vision3_500t" to film(0xFF8AAABD, 0xFFC8C3B1, 0xFFCAC6AC, 0xFF817B4C, 0xFF635C34),
    "cinestill_800t" to film(0xFFAAC5CF, 0xFFE4DFD9, 0xFFDBDBD8, 0xFF847B4C, 0xFF635C34),
    // ---- black & white ----
    "kodak_tri_x_400" to film(0xFFD7D7D7, 0xFFDADADA, 0xFFDADBDB, 0xFF979797, 0xFF616161),
    "kodak_tmax_100" to film(0xFFD6D7D7, 0xFFD9D9D9, 0xFFDADADA, 0xFF939393, 0xFF5B5B5B),
    "fujifilm_neopan_acros_100_ii" to film(0xFFD5D5D5, 0xFFDBDBDB, 0xFFDCDCDC, 0xFFA9A9A9, 0xFF727272),
    "ilford_hp5_plus_400" to film(0xFFD6D6D6, 0xFFDBDBDB, 0xFFDCDCDC, 0xFFAAAAAA, 0xFF6A6A6A),
    // ---- papers & print stocks ----
    "kodak_endura_premier" to paper(0xFF85C1DC, 0xFFE1D3C4, 0xFFD9D3BD, 0xFF867D3B, 0xFF575222),
    "kodak_portra_endura" to paper(0xFF7FB0C8, 0xFFD4C7B4, 0xFFD4C9AE, 0xFF827B4A, 0xFF605A2F),
    "kodak_supra_endura" to paper(0xFF81B1C5, 0xFFDAC9AF, 0xFFD9CCA9, 0xFF837B44, 0xFF5E5827),
    "kodak_ultra_endura" to paper(0xFF8AB9CD, 0xFFCFC2BC, 0xFFCBC2B6, 0xFF8A6F35, 0xFF5E481D),
    "kodak_ektacolor_edge" to paper(0xFF84B9CF, 0xFFDACEBB, 0xFFD4CEB5, 0xFF857F44, 0xFF5D572C),
    "fujifilm_crystal_archive_typeii" to paper(0xFF83B2C2, 0xFFDACAAF, 0xFFD8CCAB, 0xFF82804D, 0xFF5C5D2F),
    "kodak_2383" to paper(0xFF86ACBB, 0xFFDBC3AB, 0xFFD9C6A6, 0xFF827B4A, 0xFF5A5A2A),
    "kodak_2393" to paper(0xFF80ABBE, 0xFFDAC4AD, 0xFFD8C6A6, 0xFF7D7543, 0xFF565423),
    "ilford_multigrade_iv_rc" to paper(0xFFD7D7D7, 0xFFDADADA, 0xFFDADBDB, 0xFF979797, 0xFF616161),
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
