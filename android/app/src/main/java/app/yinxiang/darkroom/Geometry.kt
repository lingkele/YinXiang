package app.yinxiang.darkroom

import org.json.JSONObject
import kotlin.math.min

/** Normalized rectangle inside a frame: [x, x+w] x [y, y+h] within [0,1]. */
data class CropRect(val x: Double, val y: Double, val w: Double, val h: Double)

/**
 * Output geometry, mirroring the engine's `io.geometry.*` parameters:
 *  - the crop rectangle is normalized in *source* (unrotated, unflipped) coordinates;
 *  - the engine crops first, then applies quarter turns, then flips in the display frame;
 *  - `rotationDeg` is the engine's `rotation_deg` (-45..45). A positive engine angle
 *    turns the picture counter-clockwise on screen, so the UI's clockwise-positive
 *    "旋转微调" slider stores the negated value here.
 *
 * All display-frame helpers below ([sourceToDisplay], [displayToSource], ...) are the
 * exact inverses of the engine's resample shader (`spk_geometry_resample_df.comp`), so
 * the crop overlay sits on the same pixels the engine crops.
 */
data class Geometry(
    val cropX: Double = 0.0,
    val cropY: Double = 0.0,
    val cropW: Double = 1.0,
    val cropH: Double = 1.0,
    val quarterTurns: Int = 0,
    val flipH: Boolean = false,
    val flipV: Boolean = false,
    val rotationDeg: Double = 0.0,
) {
    val rect: CropRect get() = CropRect(cropX, cropY, cropW, cropH)

    /** True when the engine would treat this as identity (`is_identity()` in params.hpp). */
    val isIdentity: Boolean
        get() = cropX == 0.0 && cropY == 0.0 && cropW == 1.0 && cropH == 1.0 &&
            ((quarterTurns % 4) + 4) % 4 == 0 && !flipH && !flipV && rotationDeg == 0.0

    fun clamped(): Geometry {
        val q = ((quarterTurns % 4) + 4) % 4
        val w = cropW.coerceIn(MIN_CROP, 1.0)
        val h = cropH.coerceIn(MIN_CROP, 1.0)
        val x = cropX.coerceIn(0.0, 1.0 - w)
        val y = cropY.coerceIn(0.0, 1.0 - h)
        val rot = if (rotationDeg.isFinite()) rotationDeg.coerceIn(-45.0, 45.0) else 0.0
        return copy(
            cropX = round6(x), cropY = round6(y), cropW = round6(w), cropH = round6(h),
            quarterTurns = q, rotationDeg = round6(rot),
        )
    }

    fun withCrop(r: CropRect): Geometry =
        copy(cropX = r.x, cropY = r.y, cropW = r.w, cropH = r.h).clamped()

    /** Crop rect in the displayed frame (after quarter turns and flips), normalized. */
    fun displayRect(): CropRect = sourceToDisplay(rect, quarterTurns, flipH, flipV)

    /** The crop rect expressed in image pixels of a display-oriented frame of [imgW] x [imgH]. */
    fun displayPixelRect(imgW: Double, imgH: Double): CropRect {
        val d = displayRect()
        return CropRect(d.x * imgW, d.y * imgH, d.w * imgW, d.h * imgH)
    }

    /** Replaces the crop from a display-frame rectangle given in image pixels. */
    fun withDisplayPixelRect(r: CropRect, imgW: Double, imgH: Double): Geometry {
        if (imgW <= 0.0 || imgH <= 0.0) return this
        val nd = CropRect(r.x / imgW, r.y / imgH, r.w / imgW, r.h / imgH)
        return withCrop(displayToSource(nd, quarterTurns, flipH, flipV))
    }

    /** Engine parameter delta for the current geometry (all 8 keys). */
    fun engineDelta(): Map<String, Any> = linkedMapOf(
        "geometry_crop_x" to round6(cropX),
        "geometry_crop_y" to round6(cropY),
        "geometry_crop_w" to round6(cropW),
        "geometry_crop_h" to round6(cropH),
        "geometry_rotation_deg" to round6(rotationDeg),
        "geometry_quarter_turns" to (((quarterTurns % 4) + 4) % 4),
        "geometry_flip_h" to flipH,
        "geometry_flip_v" to flipV,
    )

    /** True when a preview rendered with [p] is the full-frame crop-editing view for [draft]. */
    fun matchesCropPreview(draft: Geometry): Boolean =
        cropX == 0.0 && cropY == 0.0 && cropW == 1.0 && cropH == 1.0 && rotationDeg == 0.0 &&
            (((quarterTurns % 4) + 4) % 4) == (((draft.quarterTurns % 4) + 4) % 4) &&
            flipH == draft.flipH && flipV == draft.flipV

    fun toJson(): JSONObject = JSONObject().apply {
        put("crop_x", round6(cropX))
        put("crop_y", round6(cropY))
        put("crop_w", round6(cropW))
        put("crop_h", round6(cropH))
        put("quarter_turns", ((quarterTurns % 4) + 4) % 4)
        put("flip_h", flipH)
        put("flip_v", flipV)
        put("rotation_deg", round6(rotationDeg))
    }

    companion object {
        const val MIN_CROP = 0.02

        fun fromJson(o: JSONObject?): Geometry? {
            if (o == null) return null
            return runCatching {
                Geometry(
                    cropX = o.optDouble("crop_x", 0.0),
                    cropY = o.optDouble("crop_y", 0.0),
                    cropW = o.optDouble("crop_w", 1.0),
                    cropH = o.optDouble("crop_h", 1.0),
                    quarterTurns = o.optInt("quarter_turns", 0),
                    flipH = o.optBoolean("flip_h", false),
                    flipV = o.optBoolean("flip_v", false),
                    rotationDeg = o.optDouble("rotation_deg", 0.0),
                ).clamped()
            }.getOrNull()
        }
    }
}

private fun round6(v: Double): Double = if (v.isFinite()) Math.round(v * 1e6) / 1e6 else 0.0

/**
 * Source-normalized rect -> displayed-normalized rect, matching the engine:
 * forward = quarter turns, then horizontal / vertical flip in the display frame.
 */
fun sourceToDisplay(r: CropRect, turns: Int, flipH: Boolean, flipV: Boolean): CropRect {
    val t = ((turns % 4) + 4) % 4
    var d = when (t) {
        1 -> CropRect(1.0 - r.y - r.h, r.x, r.h, r.w)
        2 -> CropRect(1.0 - r.x - r.w, 1.0 - r.y - r.h, r.w, r.h)
        3 -> CropRect(r.y, 1.0 - r.x - r.w, r.h, r.w)
        else -> r
    }
    if (flipH) d = CropRect(1.0 - d.x - d.w, d.y, d.w, d.h)
    if (flipV) d = CropRect(d.x, 1.0 - d.y - d.h, d.w, d.h)
    return d
}

/** Inverse of [sourceToDisplay]: displayed-normalized rect -> source-normalized rect. */
fun displayToSource(r: CropRect, turns: Int, flipH: Boolean, flipV: Boolean): CropRect {
    var d = r
    if (flipH) d = CropRect(1.0 - d.x - d.w, d.y, d.w, d.h)
    if (flipV) d = CropRect(d.x, 1.0 - d.y - d.h, d.w, d.h)
    val t = ((turns % 4) + 4) % 4
    return when (t) {
        1 -> CropRect(d.y, 1.0 - d.x - d.w, d.h, d.w)
        2 -> CropRect(1.0 - d.x - d.w, 1.0 - d.y - d.h, d.w, d.h)
        3 -> CropRect(1.0 - d.y - d.h, d.x, d.h, d.w)
        else -> d
    }
}

/**
 * Re-centers the crop around its current center and fits the given display pixel
 * aspect ratio (width / height in the displayed, post-turn frame). Pass null for free.
 */
fun Geometry.withDisplayAspect(aspect: Double?, imgW: Double, imgH: Double): Geometry {
    if (aspect == null || aspect <= 0.0 || imgW <= 0.0 || imgH <= 0.0) return this
    val d = displayPixelRect(imgW, imgH)
    var cx = d.x + d.w / 2.0
    var cy = d.y + d.h / 2.0
    var w = d.w
    var h = d.h
    if (w / h > aspect) w = h * aspect else h = w / aspect
    if (w > imgW) {
        w = imgW
        h = w / aspect
    }
    if (h > imgH) {
        h = imgH
        w = h * aspect
    }
    val minS = min(imgW, imgH) * Geometry.MIN_CROP
    if (w < minS) {
        w = minS
        h = w / aspect
    }
    if (h < minS) {
        h = minS
        w = h * aspect
    }
    if (w > imgW) {
        w = imgW
        h = w / aspect
    }
    if (h > imgH) {
        h = imgH
        w = h * aspect
    }
    cx = cx.coerceIn(w / 2.0, imgW - w / 2.0)
    cy = cy.coerceIn(h / 2.0, imgH - h / 2.0)
    return withDisplayPixelRect(CropRect(cx - w / 2.0, cy - h / 2.0, w, h), imgW, imgH)
}

/** Moves a display-pixel crop rect by (dx, dy), staying inside the image. */
fun moveCropRectPx(start: CropRect, dx: Double, dy: Double, imgW: Double, imgH: Double): CropRect {
    val x = (start.x + dx).coerceIn(0.0, (imgW - start.w).coerceAtLeast(0.0))
    val y = (start.y + dy).coerceIn(0.0, (imgH - start.h).coerceAtLeast(0.0))
    return CropRect(x, y, start.w, start.h)
}

/**
 * Drags one corner of a display-pixel crop rect. [corner]: 0=TL, 1=TR, 2=BL, 3=BR.
 * The opposite corner is the anchor. [aspect] (width/height) locks the ratio when set.
 */
fun dragCropCornerPx(
    start: CropRect,
    corner: Int,
    px: Double,
    py: Double,
    imgW: Double,
    imgH: Double,
    aspect: Double?,
    minFrac: Double = 0.04,
): CropRect {
    val minS = min(imgW, imgH) * minFrac
    val ax = if (corner == 0 || corner == 2) start.x + start.w else start.x
    val ay = if (corner == 0 || corner == 1) start.y + start.h else start.y
    val dxSign = if (corner == 0 || corner == 2) -1.0 else 1.0
    val dySign = if (corner == 0 || corner == 1) -1.0 else 1.0
    val cpx = px.coerceIn(0.0, imgW)
    val cpy = py.coerceIn(0.0, imgH)
    val aw = (cpx - ax) * dxSign
    val ah = (cpy - ay) * dySign
    val maxW = if (dxSign < 0) ax else imgW - ax
    val maxH = if (dySign < 0) ay else imgH - ay
    if (maxW <= 0.0 || maxH <= 0.0) return start
    var w: Double
    var h: Double
    if (aspect == null || aspect <= 0.0) {
        val capW = maxW.coerceAtLeast(min(minS, maxW))
        val capH = maxH.coerceAtLeast(min(minS, maxH))
        w = aw.coerceIn(min(minS, capW), capW)
        h = ah.coerceIn(min(minS, capH), capH)
    } else {
        if (aw <= 0.0 && ah <= 0.0) {
            w = minS.coerceAtMost(maxW)
            h = w / aspect
        } else if (aw / aspect >= ah) {
            w = aw
            h = w / aspect
        } else {
            h = ah
            w = h * aspect
        }
        if (w < minS) {
            w = minS
            h = w / aspect
        }
        if (h < minS) {
            h = minS
            w = h * aspect
        }
        if (w > maxW) {
            w = maxW
            h = w / aspect
        }
        if (h > maxH) {
            h = maxH
            w = h * aspect
        }
        if (w > maxW) w = maxW
        if (h > maxH) h = maxH
    }
    val x = if (dxSign < 0) ax - w else ax
    val y = if (dySign < 0) ay - h else ay
    return CropRect(x, y, w, h)
}
