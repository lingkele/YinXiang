package app.yinxiang.darkroom

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.Bundle
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Debug-only calibration harness: renders the same synthetic swatch scene used by
 * StockChip through the real engine for every film stock and samples the final
 * colours (sky top/bottom, sun, far hill, meadow). Results go to files/calib.json.
 *
 * Launch: adb shell am start -n app.yinxiang.darkroom.debug/app.yinxiang.darkroom.CalibrateActivity
 */
class CalibrateActivity : Activity() {
    private val tag = "YXCalib"
    private val renderTier: String by lazy { intent?.getStringExtra("tier") ?: "preview" }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Thread {
            try {
                run()
            } catch (t: Throwable) {
                Log.e(tag, "calibration failed", t)
                File(filesDir, "calib_error.txt").writeText(t.stackTraceToString())
            } finally {
                finish()
            }
        }.start()
    }

    /** Same geometry, brushes and colours as StockChip.drawScene / DEFAULT_LOOK. */
    private fun sceneBitmap(w: Int, h: Int): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // sky: vertical gradient top -> 0.64h
        p.shader = LinearGradient(
            0f, 0f, 0f, h * 0.64f,
            Color.parseColor("#7FA8C4"), Color.parseColor("#E5D9BE"), Shader.TileMode.CLAMP,
        )
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        p.shader = null
        // low sun: flat halo (alpha 0.32, radius 2.1*sr) then disc
        val sx = w * 0.70f
        val sy = h * 0.34f
        val sr = h * 0.16f
        val sun = Color.parseColor("#F7E8BE")
        p.style = Paint.Style.FILL
        p.color = Color.argb((0.32f * 255).toInt(), Color.red(sun), Color.green(sun), Color.blue(sun))
        c.drawCircle(sx, sy, sr * 2.1f, p)
        p.color = sun
        c.drawCircle(sx, sy, sr, p)
        // far hills
        p.color = Color.parseColor("#7C835E")
        val far = Path().apply {
            moveTo(0f, h * 0.68f)
            quadTo(w * 0.30f, h * 0.47f, w * 0.60f, h * 0.63f)
            quadTo(w * 0.82f, h * 0.74f, w.toFloat(), h * 0.58f)
            lineTo(w.toFloat(), h.toFloat())
            lineTo(0f, h.toFloat())
            close()
        }
        c.drawPath(far, p)
        // near meadow
        p.color = Color.parseColor("#626A4B")
        val near = Path().apply {
            moveTo(0f, h * 0.78f)
            quadTo(w * 0.42f, h * 0.64f, w.toFloat(), h * 0.80f)
            lineTo(w.toFloat(), h.toFloat())
            lineTo(0f, h.toFloat())
            close()
        }
        c.drawPath(near, p)
        return bmp
    }

    private fun copyAsset(assetPath: String, dest: File) {
        val children = assets.list(assetPath)
        if (children.isNullOrEmpty()) {
            dest.parentFile?.mkdirs()
            assets.open(assetPath).use { input ->
                dest.outputStream().buffered().use { output -> input.copyTo(output) }
            }
            return
        }
        dest.mkdirs()
        for (child in children) copyAsset("$assetPath/$child", File(dest, child))
    }

    private fun ensureEngineDir(): String {
        val dir = File(filesDir, "engine")
        val stamp = File(dir, ".stamp")
        if (!(stamp.exists() && stamp.readText() == "spk-res-1" && File(dir, "vulkan").isDirectory)) {
            if (dir.exists()) dir.deleteRecursively()
            copyAsset("engine", dir)
            stamp.writeText("spk-res-1")
        }
        return dir.absolutePath
    }

    private fun toRgba(bmp: Bitmap): ByteBuffer {
        val w = bmp.width
        val h = bmp.height
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        val buf = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
        for (v in px) {
            buf.put(((v shr 16) and 0xFF).toByte())
            buf.put(((v shr 8) and 0xFF).toByte())
            buf.put((v and 0xFF).toByte())
            buf.put(0xFF.toByte())
        }
        buf.rewind()
        return buf
    }

    private data class Box(val x0: Double, val x1: Double, val y0: Double, val y1: Double)

    private fun mean(bytes: ByteArray, w: Int, h: Int, box: Box): DoubleArray {
        val xa = (box.x0 * w).toInt().coerceIn(0, w - 1)
        val xb = (box.x1 * w).toInt().coerceIn(xa + 1, w)
        val ya = (box.y0 * h).toInt().coerceIn(0, h - 1)
        val yb = (box.y1 * h).toInt().coerceIn(ya + 1, h)
        var r = 0.0; var g = 0.0; var b = 0.0; var n = 0
        for (y in ya until yb) {
            for (x in xa until xb) {
                val i = (y * w + x) * 4
                r += (bytes[i].toInt() and 0xFF)
                g += (bytes[i + 1].toInt() and 0xFF)
                b += (bytes[i + 2].toInt() and 0xFF)
                n++
            }
        }
        return doubleArrayOf(r / n, g / n, b / n)
    }

    private fun hex(c: DoubleArray): String {
        val r = c[0].toInt().coerceIn(0, 255)
        val g = c[1].toInt().coerceIn(0, 255)
        val b = c[2].toInt().coerceIn(0, 255)
        return String.format("#%02X%02X%02X", r, g, b)
    }

    private fun probe() {
        val resDir = ensureEngineDir()
        val created = JSONObject(NativeEngine.nativeCreate(resDir))
        if (!created.optBoolean("ok")) { Log.e(tag, "create failed: $created"); return }
        val filmId = intent?.getStringExtra("film") ?: "kodak_portra_160"
        val paperId = intent?.getStringExtra("paper") ?: PAPERS[1].id
        val extra = intent?.getStringExtra("overrides") ?: ""
        val film = FILMS.firstOrNull { it.id == filmId } ?: FILMS[0]
        val paper = PAPERS.firstOrNull { it.id == paperId } ?: PAPERS[1]
        val w = 720; val h = 540
        val buf = toRgba(sceneBitmap(w, h))
        val delta = JSONObject(baseDelta(film, paper))
        if (extra.isNotEmpty()) {
            val o = JSONObject(extra)
            for (k in o.keys()) delta.put(k, o.get(k))
        }
        Log.i(tag, "probe delta=$delta")
        val reply = JSONObject(NativeEngine.nativeOpen(buf, w, h, delta.toString()))
        if (!reply.optBoolean("ok")) { Log.e(tag, "probe open failed: $reply"); return }
        val sid = reply.getInt("session")
        val op = reply.optJSONObject("open")
        Log.i(tag, "probe open params=" + (op?.optJSONObject("params")?.toString()?.take(3000) ?: "none"))
        val bytes = NativeEngine.nativeRender(sid, renderTier)
        if (bytes == null) { Log.e(tag, "probe render failed: ${NativeEngine.nativeLastError()}"); return }
        val meta = JSONObject(NativeEngine.nativeLastResult(sid))
        Log.i(tag, "probe meta=$meta")
        val rw = meta.optInt("width", w); val rh = meta.optInt("height", h)
        val bmp = Bitmap.createBitmap(rw, rh, Bitmap.Config.ARGB_8888)
        bmp.copyPixelsFromBuffer(ByteBuffer.wrap(bytes))
        val f = File(filesDir, "probe_${film.id}_${paper.id}.png")
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        Log.i(tag, "probe saved ${f.length()} bytes, top=" + hex(mean(bytes, rw, rh, Box(0.04, 0.22, 0.03, 0.09))) +
            " sun=" + hex(mean(bytes, rw, rh, Box(0.695, 0.705, 0.335, 0.345))) +
            " hill=" + hex(mean(bytes, rw, rh, Box(0.48, 0.58, 0.655, 0.695))) +
            " ground=" + hex(mean(bytes, rw, rh, Box(0.40, 0.60, 0.86, 0.94))))
        runCatching { NativeEngine.nativeClose(sid) }
        runCatching { NativeEngine.nativeDestroy() }
    }

    /** Pair a paper with the film it is actually used with in the editor. */
    private fun paperRefFilm(paperId: String): Stock =
        if (paperId == BW_PAPER_ID) FILMS.first { it.id == "kodak_tri_x_400" }
        else FILMS.first { it.id == "kodak_portra_400" }

    /** Calibrate the 9 print stocks: same scene, fixed exposure, reference film per paper. */
    private fun runPapers() {
        val resDir = ensureEngineDir()
        val created = JSONObject(NativeEngine.nativeCreate(resDir))
        if (!created.optBoolean("ok")) {
            File(filesDir, "calib_error.txt").writeText("create failed: $created")
            return
        }
        val w = 720
        val h = 540
        val scene = sceneBitmap(w, h)
        val buf = toRgba(scene)
        val outDir = File(filesDir, "calib_papers").apply { mkdirs() }
        File(outDir, "_input.png").outputStream().use { scene.compress(Bitmap.CompressFormat.PNG, 100, it) }

        val skyTopBox = Box(0.04, 0.22, 0.03, 0.09)
        val skyLowBox = Box(0.03, 0.14, 0.48, 0.56)
        val sunBox = Box(0.695, 0.705, 0.335, 0.345)
        val hillBox = Box(0.48, 0.58, 0.655, 0.695)
        val groundBox = Box(0.40, 0.60, 0.86, 0.94)
        val tTop = ((0.03 + 0.09) / 2) / 0.64
        val tLow = ((0.48 + 0.56) / 2) / 0.64

        val arr = JSONArray()
        for (paper in PAPERS) {
            val film = paperRefFilm(paper.id)
            val t0 = System.nanoTime()
            val delta = JSONObject(baseDelta(film, paper)).put("auto_exposure", false)
            val reply = JSONObject(NativeEngine.nativeOpen(buf, w, h, delta.toString()))
            if (!reply.optBoolean("ok")) {
                arr.put(JSONObject().put("id", paper.id).put("error", reply.optString("error")))
                continue
            }
            val sid = reply.getInt("session")
            val bytes = NativeEngine.nativeRender(sid, renderTier)
            if (bytes == null) {
                Log.e(tag, "render ${paper.id} failed: ${NativeEngine.nativeLastError()}")
                arr.put(JSONObject().put("id", paper.id).put("error", NativeEngine.nativeLastError()))
                runCatching { NativeEngine.nativeClose(sid) }
                continue
            }
            val meta = JSONObject(NativeEngine.nativeLastResult(sid))
            val rw = meta.optInt("width", w)
            val rh = meta.optInt("height", h)
            val bmp = Bitmap.createBitmap(rw, rh, Bitmap.Config.ARGB_8888)
            bmp.copyPixelsFromBuffer(ByteBuffer.wrap(bytes))
            File(outDir, "${paper.id}.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }

            val mTop = mean(bytes, rw, rh, skyTopBox)
            val mLow = mean(bytes, rw, rh, skyLowBox)
            val mSun = mean(bytes, rw, rh, sunBox)
            val mHill = mean(bytes, rw, rh, hillBox)
            val mGround = mean(bytes, rw, rh, groundBox)
            val k = tLow - tTop
            val skyTop = DoubleArray(3) { i -> mTop[i] - (mLow[i] - mTop[i]) * tTop / k }
            val skyBottom = DoubleArray(3) { i -> mLow[i] + (mLow[i] - mTop[i]) * (1.0 - tLow) / k }
            val ms = (System.nanoTime() - t0) / 1e6
            val obj = JSONObject()
                .put("id", paper.id)
                .put("name", paper.label)
                .put("film", film.id)
                .put("w", rw).put("h", rh)
                .put("ms", ms)
                .put("skyTop", hex(skyTop))
                .put("skyBottom", hex(skyBottom))
                .put("sun", hex(mSun))
                .put("hill", hex(mHill))
                .put("ground", hex(mGround))
                .put("rawTop", hex(mTop)).put("rawLow", hex(mLow))
                .put("elapsed", meta.optDouble("elapsed_ms"))
            arr.put(obj)
            Log.i(tag, "paper ${paper.id} (${film.id}) -> skyTop=${obj.getString("skyTop")} low=${obj.getString("skyBottom")} sun=${obj.getString("sun")} hill=${obj.getString("hill")} ground=${obj.getString("ground")} ${ms.toInt()}ms")
            runCatching { NativeEngine.nativeClose(sid) }
        }
        runCatching { NativeEngine.nativeDestroy() }
        File(filesDir, "calib_papers.json").writeText(JSONObject().put("papers", arr).toString(2))
        Log.i(tag, "ALL DONE ${arr.length()} papers")
    }

    private fun run() {
        if (intent?.hasExtra("film") == true) { probe(); return }
        if (intent?.getStringExtra("mode") == "papers") { runPapers(); return }
        val resDir = ensureEngineDir()
        val created = JSONObject(NativeEngine.nativeCreate(resDir))
        if (!created.optBoolean("ok")) {
            File(filesDir, "calib_error.txt").writeText("create failed: $created")
            return
        }
        val w = 720
        val h = 540
        val scene = sceneBitmap(w, h)
        val buf = toRgba(scene)
        val autoExp = intent?.getBooleanExtra("auto", false) == true
        val outDir = File(filesDir, if (autoExp) "calib_auto" else "calib").apply { mkdirs() }
        File(outDir, "_input.png").outputStream().use { scene.compress(Bitmap.CompressFormat.PNG, 100, it) }

        val skyTopBox = Box(0.04, 0.22, 0.03, 0.09)
        val skyLowBox = Box(0.03, 0.14, 0.48, 0.56)
        val sunBox = Box(0.695, 0.705, 0.335, 0.345)
        val hillBox = Box(0.48, 0.58, 0.655, 0.695)
        val groundBox = Box(0.40, 0.60, 0.86, 0.94)
        val tTop = ((0.03 + 0.09) / 2) / 0.64
        val tLow = ((0.48 + 0.56) / 2) / 0.64
        val bwPaper = PAPERS.first { it.id == "ilford_multigrade_iv_rc" }
        val colorPaper = PAPERS[1]

        val arr = JSONArray()
        for (film in FILMS) {
            val paper = if (isBwFilm(film.id)) bwPaper else colorPaper
            val t0 = System.nanoTime()
            val delta = JSONObject(baseDelta(film, paper)).put("auto_exposure", autoExp)
            val reply = JSONObject(NativeEngine.nativeOpen(buf, w, h, delta.toString()))
            if (!reply.optBoolean("ok")) {
                arr.put(JSONObject().put("id", film.id).put("error", reply.optString("error")))
                continue
            }
            val sid = reply.getInt("session")
            val bytes = NativeEngine.nativeRender(sid, renderTier)
            if (bytes == null) {
                Log.e(tag, "render ${film.id} failed: ${NativeEngine.nativeLastError()}")
                arr.put(JSONObject().put("id", film.id).put("error", NativeEngine.nativeLastError()))
                runCatching { NativeEngine.nativeClose(sid) }
                continue
            }
            val meta = JSONObject(NativeEngine.nativeLastResult(sid))
            val rw = meta.optInt("width", w)
            val rh = meta.optInt("height", h)
            val bmp = Bitmap.createBitmap(rw, rh, Bitmap.Config.ARGB_8888)
            bmp.copyPixelsFromBuffer(ByteBuffer.wrap(bytes))
            File(outDir, "${film.id}.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }

            val mTop = mean(bytes, rw, rh, skyTopBox)
            val mLow = mean(bytes, rw, rh, skyLowBox)
            val mSun = mean(bytes, rw, rh, sunBox)
            val mHill = mean(bytes, rw, rh, hillBox)
            val mGround = mean(bytes, rw, rh, groundBox)
            val k = tLow - tTop
            val skyTop = DoubleArray(3) { i -> mTop[i] - (mLow[i] - mTop[i]) * tTop / k }
            val skyBottom = DoubleArray(3) { i -> mLow[i] + (mLow[i] - mTop[i]) * (1.0 - tLow) / k }
            val ms = (System.nanoTime() - t0) / 1e6
            val obj = JSONObject()
                .put("id", film.id)
                .put("name", film.label)
                .put("paper", paper.id)
                .put("w", rw).put("h", rh)
                .put("ms", ms)
                .put("skyTop", hex(skyTop))
                .put("skyBottom", hex(skyBottom))
                .put("sun", hex(mSun))
                .put("hill", hex(mHill))
                .put("ground", hex(mGround))
                .put("rawTop", hex(mTop)).put("rawLow", hex(mLow))
                .put("elapsed", meta.optDouble("elapsed_ms"))
            arr.put(obj)
            Log.i(tag, "done ${film.id} -> skyTop=${obj.getString("skyTop")} low=${obj.getString("skyBottom")} sun=${obj.getString("sun")} hill=${obj.getString("hill")} ground=${obj.getString("ground")} top=${obj.getString("rawTop")} lowRaw=${obj.getString("rawLow")} ${ms.toInt()}ms")
            runCatching { NativeEngine.nativeClose(sid) }
        }
        runCatching { NativeEngine.nativeDestroy() }
        val result = JSONObject().put("films", arr)
        File(filesDir, if (autoExp) "calib_auto.json" else "calib.json").writeText(result.toString(2))
        Log.i(tag, "ALL DONE ${arr.length()} films")
    }

}
