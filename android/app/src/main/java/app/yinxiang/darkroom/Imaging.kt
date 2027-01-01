package app.yinxiang.darkroom

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.media.ExifInterface
import android.net.Uri
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Image decoding / pixel conversion helpers for the M1 pipeline.
 *
 * Photos are decoded once to RGBA8 sRGB (EXIF rotation applied, wide-gamut
 * converted to sRGB, downsampled under a stable-memory cap), written straight
 * into a direct ByteBuffer that nativeOpen reads without another copy.
 *
 * Caps come from the M0 device bench (docs/android-bench.md): the `full` tier
 * is reliably renderable up to 16 MP / long edge 4608 on Adreno 840.
 */
object Imaging {
    const val MAX_LONG_EDGE = 4608
    const val MAX_PIXELS = 16_000_000L

    class Decoded(
        val pixels: ByteBuffer,
        val width: Int,
        val height: Int,
        val origWidth: Int,
        val origHeight: Int,
    )

    /** Decodes a content URI to RGBA8 sRGB pixels, capped to [MAX_LONG_EDGE] / [MAX_PIXELS]. */
    fun decodeUri(ctx: Context, uri: Uri): Decoded {
        val src = ImageDecoder.createSource(ctx.contentResolver, uri)
        // ImageDecoder applies EXIF rotation itself; setTargetSize is expressed in
        // display (post-rotation) pixels, so swap the source dimensions for 90/270 types.
        val swapped = exifSwapsAxes(ctx, uri)
        var origW = 0
        var origH = 0
        var bm: Bitmap = ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
            val w0 = info.size.width
            val h0 = info.size.height
            val dw = if (swapped) h0 else w0
            val dh = if (swapped) w0 else h0
            origW = dw
            origH = dh
            val scale = targetScale(dw, dh)
            if (scale < 1.0) {
                val tw = max(1, (dw * scale).roundToInt())
                val th = max(1, (dh * scale).roundToInt())
                decoder.setTargetSize(tw, th)
            }
        }
        if (bm.config != Bitmap.Config.ARGB_8888) {
            val argb = bm.copy(Bitmap.Config.ARGB_8888, false)
            if (argb != null) {
                bm.recycle()
                bm = argb
            }
        }
        // Some codecs treat the sample size as a hint only; enforce the cap here.
        val longEdge = max(bm.width, bm.height)
        val pixels = bm.width.toLong() * bm.height
        if (longEdge > MAX_LONG_EDGE || pixels > MAX_PIXELS) {
            val scale = min(
                MAX_LONG_EDGE.toDouble() / longEdge,
                sqrt(MAX_PIXELS.toDouble() / pixels)
            )
            val nw = max(1, (bm.width * scale).roundToInt())
            val nh = max(1, (bm.height * scale).roundToInt())
            val scaled = Bitmap.createScaledBitmap(bm, nw, nh, true)
            if (scaled !== bm) {
                bm.recycle()
                bm = scaled
            }
        }
        return try {
            toDirectRgba(bm, origW, origH)
        } finally {
            bm.recycle()
        }
    }

    private fun targetScale(w: Int, h: Int): Double {
        val longEdge = max(w, h).toDouble()
        val pixels = w.toDouble() * h.toDouble()
        return min(1.0, min(MAX_LONG_EDGE / longEdge, sqrt(MAX_PIXELS / pixels)))
    }

    private fun exifSwapsAxes(ctx: Context, uri: Uri): Boolean = runCatching {
        ctx.contentResolver.openInputStream(uri)?.use { ins ->
            val o = ExifInterface(ins).getAttributeInt(
                ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
            )
            o == ExifInterface.ORIENTATION_ROTATE_90 || o == ExifInterface.ORIENTATION_ROTATE_270 ||
                o == ExifInterface.ORIENTATION_TRANSPOSE || o == ExifInterface.ORIENTATION_TRANSVERSE
        } ?: false
    }.getOrDefault(false)

    private fun toDirectRgba(bm: Bitmap, origW: Int, origH: Int): Decoded {
        val w = bm.width
        val h = bm.height
        val buf = ByteBuffer.allocateDirect(w * h * 4)
        // ARGB_8888 bitmaps are RGBA byte order in memory on little-endian Android.
        bm.copyPixelsToBuffer(buf)
        buf.rewind()
        return Decoded(buf, w, h, origW, origH)
    }

    /** RGBA8 sRGB bytes from the engine -> opaque ARGB_8888 Bitmap. */
    fun rgba8ToBitmap(bytes: ByteArray, w: Int, h: Int): Bitmap {
        val px = IntArray(w * h)
        var j = 0
        for (i in 0 until w * h) {
            val r = bytes[j].toInt() and 0xFF
            val g = bytes[j + 1].toInt() and 0xFF
            val b = bytes[j + 2].toInt() and 0xFF
            px[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            j += 4
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    // ---- A/B original preview (M3) --------------------------------------

    /** Downscaled source kept for the hold-to-compare "original" image. */
    class Thumb(val bitmap: Bitmap, val pixels: IntArray, val width: Int, val height: Int)

    /** Builds a long-edge [longEdge] ARGB thumbnail from decoded RGBA8 pixels (bilinear). */
    fun makeOriginalThumb(decoded: Decoded, longEdge: Int = 1280): Thumb {
        val sw = decoded.width
        val sh = decoded.height
        val scale = min(1.0, longEdge.toDouble() / max(sw, sh))
        val tw = max(1, (sw * scale).roundToInt())
        val th = max(1, (sh * scale).roundToInt())
        val src = decoded.pixels.duplicate()
        src.position(0)
        val bytes = ByteArray(sw * sh * 4)
        src.get(bytes)
        val out = IntArray(tw * th)
        for (ty in 0 until th) {
            val fy = ((ty + 0.5) * sh / th - 0.5).coerceIn(0.0, (sh - 1).toDouble())
            val y0 = fy.toInt().coerceIn(0, sh - 1)
            val y1 = (y0 + 1).coerceAtMost(sh - 1)
            val wy = fy - y0
            for (tx in 0 until tw) {
                val fx = ((tx + 0.5) * sw / tw - 0.5).coerceIn(0.0, (sw - 1).toDouble())
                val x0 = fx.toInt().coerceIn(0, sw - 1)
                val x1 = (x0 + 1).coerceAtMost(sw - 1)
                val wx = fx - x0
                val i00 = (y0 * sw + x0) * 4
                val i10 = (y0 * sw + x1) * 4
                val i01 = (y1 * sw + x0) * 4
                val i11 = (y1 * sw + x1) * 4
                val r = bilin(bytes[i00].i(), bytes[i10].i(), bytes[i01].i(), bytes[i11].i(), wx, wy)
                val g = bilin(bytes[i00 + 1].i(), bytes[i10 + 1].i(), bytes[i01 + 1].i(), bytes[i11 + 1].i(), wx, wy)
                val b = bilin(bytes[i00 + 2].i(), bytes[i10 + 2].i(), bytes[i01 + 2].i(), bytes[i11 + 2].i(), wx, wy)
                out[ty * tw + tx] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        val bmp = Bitmap.createBitmap(out, tw, th, Bitmap.Config.ARGB_8888)
        return Thumb(bmp, out, tw, th)
    }

    private fun Byte.i(): Int = this.toInt() and 0xFF

    private fun bilin(v00: Int, v10: Int, v01: Int, v11: Int, wx: Double, wy: Double): Int {
        val top = v00 * (1.0 - wx) + v10 * wx
        val bot = v01 * (1.0 - wx) + v11 * wx
        return (top * (1.0 - wy) + bot * wy + 0.5).toInt().coerceIn(0, 255)
    }

    /**
     * Renders the unprocessed source ("original") at [outW] x [outH] with the same
     * geometry the engine applies to the film render, using the exact inverse
     * mapping of `spk_geometry_resample_df.comp`:
     * output pixel -> flips -> inverse quarter turns -> crop frame -> rotation -> source.
     * Used for hold-to-compare A/B so the two images line up pixel for pixel.
     */
    fun renderOriginal(thumb: Thumb, outW: Int, outH: Int, g: Geometry): Bitmap {
        val tw = thumb.width
        val th = thumb.height
        val px = thumb.pixels
        val turns = ((g.quarterTurns % 4) + 4) % 4
        val cropPixW = g.cropW * tw
        val cropPixH = g.cropH * th
        val cx = (g.cropX + g.cropW / 2.0) * tw
        val cy = (g.cropY + g.cropH / 2.0) * th
        val a = Math.toRadians(g.rotationDeg)
        val ca = Math.cos(a)
        val sa = Math.sin(a)
        val uDiv = if (turns % 2 == 1) outH.toDouble() else outW.toDouble()
        val vDiv = if (turns % 2 == 1) outW.toDouble() else outH.toDouble()
        val ow = outW.toDouble()
        val oh = outH.toDouble()
        val out = IntArray(outW * outH)
        var i = 0
        for (oy in 0 until outH) {
            var v0 = oy + 0.5
            if (g.flipV) v0 = oh - v0
            for (ox in 0 until outW) {
                var u = ox + 0.5
                if (g.flipH) u = ow - u
                var v = v0
                when (turns) {
                    1 -> {
                        val t = u
                        u = v
                        v = ow - t
                    }
                    2 -> {
                        u = ow - u
                        v = oh - v
                    }
                    3 -> {
                        val t = u
                        u = oh - v
                        v = t
                    }
                }
                val normU = u / uDiv
                val normV = v / vDiv
                val qx = cropPixW * (normU - 0.5)
                val qy = cropPixH * (normV - 0.5)
                val sx = cx + qx * ca - qy * sa - 0.5
                val sy = cy + qx * sa + qy * ca - 0.5
                out[i++] = sampleBilinear(px, tw, th, sx, sy)
            }
        }
        return Bitmap.createBitmap(out, outW, outH, Bitmap.Config.ARGB_8888)
    }

    private fun sampleBilinear(px: IntArray, w: Int, h: Int, fx: Double, fy: Double): Int {
        val cx = fx.coerceIn(0.0, (w - 1).toDouble())
        val cy = fy.coerceIn(0.0, (h - 1).toDouble())
        val x0 = cx.toInt().coerceIn(0, w - 1)
        val y0 = cy.toInt().coerceIn(0, h - 1)
        val x1 = (x0 + 1).coerceAtMost(w - 1)
        val y1 = (y0 + 1).coerceAtMost(h - 1)
        val wx = cx - x0
        val wy = cy - y0
        val p00 = px[y0 * w + x0]
        val p10 = px[y0 * w + x1]
        val p01 = px[y1 * w + x0]
        val p11 = px[y1 * w + x1]
        val r = chan(p00, 16, p10, p01, p11, wx, wy)
        val g = chan(p00, 8, p10, p01, p11, wx, wy)
        val b = chan(p00, 0, p10, p01, p11, wx, wy)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun chan(p00: Int, shift: Int, p10: Int, p01: Int, p11: Int, wx: Double, wy: Double): Int {
        val v00 = (p00 ushr shift) and 0xFF
        val v10 = (p10 ushr shift) and 0xFF
        val v01 = (p01 ushr shift) and 0xFF
        val v11 = (p11 ushr shift) and 0xFF
        return bilin(v00, v10, v01, v11, wx, wy)
    }

    private fun srgbEncode(v: Float): Int {
        val c = v.coerceIn(0f, 1f)
        val e = if (c <= 0.0031308f) c * 12.92f else 1.055f * c.toDouble().pow(1.0 / 2.4).toFloat() - 0.055f
        return (e * 255f + 0.5f).toInt().coerceIn(0, 255)
    }

    /**
     * Synthetic stand-in for a decoded photo (demo scene, no gallery photo
     * needed): the same sky/sea/sun/colour-chart scene as the P0 smoke test,
     * encoded to RGBA8 sRGB so it travels the same pipeline a real photo does.
     */
    fun makeScene(w: Int, h: Int): Decoded {
        val buf = ByteBuffer.allocateDirect(w * h * 4)
        val patch = arrayOf(
            floatArrayOf(0.60f, 0.10f, 0.08f), floatArrayOf(0.12f, 0.42f, 0.10f),
            floatArrayOf(0.08f, 0.14f, 0.55f), floatArrayOf(0.72f, 0.62f, 0.10f),
            floatArrayOf(0.06f, 0.50f, 0.55f), floatArrayOf(0.42f, 0.42f, 0.42f)
        )
        for (y in 0 until h) {
            val fy = (y + 0.5f) / h
            for (x in 0 until w) {
                val fx = (x + 0.5f) / w
                var r: Float
                var g: Float
                var b: Float
                if (fy < 0.72f) {
                    val t = fy / 0.72f
                    r = 0.20f + 0.75f * t * t
                    g = 0.32f + 0.42f * t * t
                    b = 0.72f - 0.30f * t
                } else {
                    val t = (fy - 0.72f) / 0.28f
                    r = 0.10f * (1.0f - t) + 0.015f
                    g = 0.16f * (1.0f - t) + 0.02f
                    b = 0.26f * (1.0f - t) + 0.03f
                }
                val dx = fx - 0.68f
                val dy = (fy - 0.30f) * 0.8f
                val d2 = dx * dx + dy * dy
                if (d2 < 0.055f * 0.055f) {
                    val edge = sqrt(d2) / 0.055f
                    val k = if (edge > 0.82f) (1.0f - edge) / 0.18f else 1.0f
                    r += 6.0f * k; g += 5.2f * k; b += 3.6f * k
                }
                if (fy > 0.80f && fy < 0.92f && fx > 0.04f) {
                    val idx = ((fx - 0.04f) / 0.152f).toInt()
                    if (idx in 0..5) {
                        val lit = 0.75f + 0.25f * (1.0f - (fy - 0.80f) / 0.12f)
                        r = patch[idx][0] * lit
                        g = patch[idx][1] * lit
                        b = patch[idx][2] * lit
                    }
                }
                buf.put(srgbEncode(r).toByte())
                buf.put(srgbEncode(g).toByte())
                buf.put(srgbEncode(b).toByte())
                buf.put(0xFF.toByte())
            }
        }
        buf.rewind()
        return Decoded(buf, w, h, w, h)
    }
}
