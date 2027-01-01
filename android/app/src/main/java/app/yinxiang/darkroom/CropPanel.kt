package app.yinxiang.darkroom

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.hypot
import kotlin.math.min

/** Aspect presets for the crop overlay; ratios are display width / height. */
val CROP_ASPECTS: List<Pair<String, Double?>> = listOf(
    "自由" to null,
    "1:1" to 1.0,
    "4:5" to 4.0 / 5.0,
    "3:4" to 3.0 / 4.0,
    "5:4" to 5.0 / 4.0,
    "4:3" to 4.0 / 3.0,
    "3:2" to 3.0 / 2.0,
    "2:3" to 2.0 / 3.0,
    "16:9" to 16.0 / 9.0,
    "9:16" to 9.0 / 16.0,
)

/** Bottom controls shown while the crop overlay is active (cancel / apply live in the header). */
@Composable
fun CropPanel(
    ui: EditorUi,
    aspectLabel: String,
    onAspect: (String, Double?) -> Unit,
    onRotate: (Int) -> Unit,
    onFlipH: () -> Unit,
    onFlipV: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val g = ui.cropDraft
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(CROP_ASPECTS) { (label, ratio) ->
                SelectChip(
                    label = label,
                    selected = aspectLabel == label,
                    onClick = { onAspect(label, ratio) },
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ToolTile(
                icon = painterResource(R.drawable.ic_rotate_left),
                label = "左转",
                onClick = { onRotate(-1) },
                modifier = Modifier.weight(1f),
            )
            ToolTile(
                icon = painterResource(R.drawable.ic_rotate_right),
                label = "右转",
                onClick = { onRotate(1) },
                modifier = Modifier.weight(1f),
            )
            ToolTile(
                icon = painterResource(R.drawable.ic_flip_h),
                label = "水平翻",
                onClick = onFlipH,
                active = g.flipH,
                modifier = Modifier.weight(1f),
            )
            ToolTile(
                icon = painterResource(R.drawable.ic_flip_v),
                label = "垂直翻",
                onClick = onFlipV,
                active = g.flipV,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/**
 * Draggable crop rectangle drawn over the full-frame preview. The geometry passed in
 * is the draft ([EditorUi.cropDraft]); the overlay maps its source-normalized crop rect
 * through the same quarter-turn / flip transform the engine uses, so what is drawn is
 * exactly what `cropApply()` sends to the engine.
 */
@Composable
fun CropOverlay(
    geom: Geometry,
    imgW: Int,
    imgH: Int,
    aspect: Double?,
    onRect: (CropRect) -> Unit,
    modifier: Modifier = Modifier,
) {
    var box by remember { mutableStateOf(IntSize.Zero) }
    val fit = remember(box, imgW, imgH) { fitRectPx(box, imgW, imgH) }
    val latestGeom by rememberUpdatedState(geom)
    val latestFit by rememberUpdatedState(fit)
    val latestAspect by rememberUpdatedState(aspect)
    val latestOnRect by rememberUpdatedState(onRect)
    val latestImgW by rememberUpdatedState(imgW.toDouble())
    val latestImgH by rememberUpdatedState(imgH.toDouble())
    var active by remember { mutableStateOf(-1) }
    var startPx by remember { mutableStateOf<CropRect?>(null) }
    var startPtr by remember { mutableStateOf(Offset.Zero) }

    Canvas(
        modifier
            .fillMaxSize()
            .onSizeChanged { box = it }
            .pointerInput(Unit) {
                val touch = 30.dp.toPx()
                detectDragGestures(
                    onDragStart = { pos ->
                        val f = latestFit
                        if (f.width <= 0f || f.height <= 0f) {
                            active = -1
                            return@detectDragGestures
                        }
                        val g = latestGeom
                        val iw = latestImgW
                        val ih = latestImgH
                        val dr = g.displayPixelRect(iw, ih)
                        val l = f.left + (dr.x / iw).toFloat() * f.width
                        val t = f.top + (dr.y / ih).toFloat() * f.height
                        val r = l + (dr.w / iw).toFloat() * f.width
                        val b = t + (dr.h / ih).toFloat() * f.height
                        val corners = listOf(
                            Offset(l, t), Offset(r, t), Offset(l, b), Offset(r, b)
                        )
                        var best = -1
                        var bestD = touch
                        corners.forEachIndexed { i, c ->
                            val d = hypot(pos.x - c.x, pos.y - c.y)
                            if (d <= bestD) {
                                bestD = d
                                best = i
                            }
                        }
                        if (best < 0 && pos.x in l..r && pos.y in t..b) best = 4
                        active = best
                        if (best >= 0) {
                            startPx = dr
                            startPtr = pos
                        }
                    },
                    onDrag = { change, _ ->
                        val h = active
                        val start = startPx
                        val f = latestFit
                        if (h < 0 || start == null || f.width <= 0f || f.height <= 0f) {
                            return@detectDragGestures
                        }
                        change.consume()
                        val g = latestGeom
                        val iw = latestImgW
                        val ih = latestImgH
                        val newPx: CropRect = if (h == 4) {
                            val dx = (change.position.x - startPtr.x) / f.width * iw
                            val dy = (change.position.y - startPtr.y) / f.height * ih
                            moveCropRectPx(start, dx.toDouble(), dy.toDouble(), iw, ih)
                        } else {
                            val px = ((change.position.x - f.left) / f.width * iw).toDouble()
                            val py = ((change.position.y - f.top) / f.height * ih).toDouble()
                            dragCropCornerPx(start, h, px, py, iw, ih, latestAspect)
                        }
                        val next = g.withDisplayPixelRect(newPx, iw, ih)
                        if (next.rect != latestGeom.rect) latestOnRect(next.rect)
                    },
                    onDragEnd = {
                        active = -1
                        startPx = null
                    },
                    onDragCancel = {
                        active = -1
                        startPx = null
                    },
                )
            }
    ) {
        val f = fit
        if (f.width <= 0f || f.height <= 0f || imgW <= 0 || imgH <= 0) return@Canvas
        val dr = geom.displayPixelRect(imgW.toDouble(), imgH.toDouble())
        val l = f.left + (dr.x / imgW).toFloat() * f.width
        val t = f.top + (dr.y / imgH).toFloat() * f.height
        val r = l + (dr.w / imgW).toFloat() * f.width
        val b = t + (dr.h / imgH).toFloat() * f.height
        val accent = Color(0xFFF0B45A)
        val dim = Color.Black.copy(alpha = 0.58f)
        drawRect(dim, topLeft = Offset(f.left, f.top), size = Size(f.width, (t - f.top).coerceAtLeast(0f)))
        drawRect(dim, topLeft = Offset(f.left, b), size = Size(f.width, (f.bottom - b).coerceAtLeast(0f)))
        drawRect(
            dim, topLeft = Offset(f.left, t),
            size = Size((l - f.left).coerceAtLeast(0f), (b - t).coerceAtLeast(0f))
        )
        drawRect(
            dim, topLeft = Offset(r, t),
            size = Size((f.right - r).coerceAtLeast(0f), (b - t).coerceAtLeast(0f))
        )
        val grid = Color.White.copy(alpha = 0.42f)
        for (i in 1..2) {
            val gx = l + (r - l) * i / 3f
            val gy = t + (b - t) * i / 3f
            drawLine(grid, Offset(gx, t), Offset(gx, b), strokeWidth = 1f)
            drawLine(grid, Offset(l, gy), Offset(r, gy), strokeWidth = 1f)
        }
        drawRect(
            if (active >= 0) accent else Color.White,
            topLeft = Offset(l, t),
            size = Size(r - l, b - t),
            style = Stroke(2.5f),
        )
        val corners = listOf(Offset(l, t), Offset(r, t), Offset(l, b), Offset(r, b))
        corners.forEachIndexed { i, c ->
            val hot = active == i
            drawCircle(
                if (hot) accent else Color.White,
                radius = if (hot) 11.dp.toPx() else 9.dp.toPx(),
                center = c,
            )
            drawCircle(
                if (hot) Color(0xFF2B1C06) else Color.Black.copy(alpha = 0.6f),
                radius = if (hot) 5.5.dp.toPx() else 4.5.dp.toPx(),
                center = c,
            )
        }
    }
}

private fun fitRectPx(box: IntSize, imgW: Int, imgH: Int): Rect {
    if (box.width <= 0 || box.height <= 0 || imgW <= 0 || imgH <= 0) return Rect.Zero
    val scale = min(box.width.toFloat() / imgW, box.height.toFloat() / imgH)
    val w = imgW * scale
    val h = imgH * scale
    val l = (box.width - w) / 2f
    val t = (box.height - h) / 2f
    return Rect(l, t, l + w, t + h)
}
