package app.yinxiang.darkroom

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

/** Bottom controls shown while the crop overlay is active. */
@Composable
fun CropPanel(
    ui: EditorUi,
    aspectLabel: String,
    onAspect: (String, Double?) -> Unit,
    onRotate: (Int) -> Unit,
    onFlipH: () -> Unit,
    onFlipV: () -> Unit,
    onCancel: () -> Unit,
    onApply: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val g = ui.cropDraft
    val ready = ui.preview != null && ui.previewGeom?.matchesCropPreview(g) == true
    Column(modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "调整裁剪",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            Text(
                if (ready) "拖动角点缩放 · 框内移动" else "渲染中…",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
            items(CROP_ASPECTS) { (label, ratio) ->
                val active = aspectLabel == label
                Button(
                    onClick = { onAspect(label, ratio) },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (active) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = if (active) MaterialTheme.colorScheme.onPrimary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                ) { Text(label, fontSize = 12.sp) }
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(top = 6.dp)
        ) {
            OutlinedButton(
                onClick = { onRotate(-1) },
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                modifier = Modifier.weight(1f)
            ) { Text("↺ 左转", fontSize = 12.sp) }
            OutlinedButton(
                onClick = { onRotate(1) },
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                modifier = Modifier.weight(1f)
            ) { Text("↻ 右转", fontSize = 12.sp) }
            OutlinedButton(
                onClick = onFlipH,
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = if (g.flipH) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                    contentColor = if (g.flipH) MaterialTheme.colorScheme.onPrimaryContainer
                    else MaterialTheme.colorScheme.onSurface,
                )
            ) { Text(if (g.flipH) "水平✓" else "水平翻", fontSize = 12.sp) }
            OutlinedButton(
                onClick = onFlipV,
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = if (g.flipV) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                    contentColor = if (g.flipV) MaterialTheme.colorScheme.onPrimaryContainer
                    else MaterialTheme.colorScheme.onSurface,
                )
            ) { Text(if (g.flipV) "垂直✓" else "垂直翻", fontSize = 12.sp) }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(top = 6.dp)
        ) {
            OutlinedButton(onClick = onCancel, modifier = Modifier.weight(1f)) { Text("取消") }
            Spacer(Modifier.width(8.dp))
            Button(onClick = onApply, modifier = Modifier.weight(1f)) { Text("应用裁剪") }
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
        val dim = Color.Black.copy(alpha = 0.55f)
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
        val grid = Color.White.copy(alpha = 0.45f)
        for (i in 1..2) {
            val gx = l + (r - l) * i / 3f
            val gy = t + (b - t) * i / 3f
            drawLine(grid, Offset(gx, t), Offset(gx, b), strokeWidth = 1f)
            drawLine(grid, Offset(l, gy), Offset(r, gy), strokeWidth = 1f)
        }
        drawRect(Color.White, topLeft = Offset(l, t), size = Size(r - l, b - t), style = Stroke(2.5f))
        val corners = listOf(Offset(l, t), Offset(r, t), Offset(l, b), Offset(r, b))
        corners.forEachIndexed { i, c ->
            drawCircle(Color.White, radius = 8.dp.toPx(), center = c)
            drawCircle(
                if (active == i) Color(0xFF29B6F6) else Color.Black.copy(alpha = 0.55f),
                radius = 4.5.dp.toPx(), center = c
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
