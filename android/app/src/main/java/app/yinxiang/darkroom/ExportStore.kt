package app.yinxiang.darkroom

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Writes exported JPEGs into the shared gallery (MediaStore, API 29+ needs no
 * storage permission) and keeps a small local export record + thumbnail under
 * filesDir/edits/ for the history view (M3).
 */
object ExportStore {
    /** Album folder under Pictures/. */
    const val ALBUM = "印相"
    private const val DIR = "edits"
    private const val THUMB_EDGE = 320

    data class Saved(val id: String, val uri: Uri, val name: String, val record: File)

    /** One saved export, as listed in the history screen. */
    data class ExportRecord(
        val id: String,
        val createdMs: Long,
        val outputUri: String,
        val name: String,
        val width: Int,
        val height: Int,
        val tier: String,
        val film: String,
        val paper: String,
        val sourceLabel: String,
        val sourceUri: String?,
        val sourceKind: String,
        val thumbFile: File?,
        /** JSON: {overrides:{...}, geometry:{...}} for "重新编辑". */
        val stateJson: String?,
    )

    fun queryDisplayName(ctx: Context, uri: Uri): String? = runCatching {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    fun saveJpeg(
        ctx: Context,
        bmp: Bitmap,
        film: Stock,
        paper: Stock,
        tier: String,
        sourceLabel: String,
        sourceUri: String?,
        state: JSONObject? = null,
        quality: Int = 92,
    ): Saved {
        val now = System.currentTimeMillis()
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(now))
        val name = "YinXiang_$stamp.jpg"
        val resolver = ctx.contentResolver
        val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/" + ALBUM)
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: throw IOException("MediaStore insert returned null")
        try {
            resolver.openOutputStream(uri)?.use { out ->
                if (!bmp.compress(Bitmap.CompressFormat.JPEG, quality, out)) {
                    throw IOException("JPEG encode failed")
                }
            } ?: throw IOException("MediaStore openOutputStream returned null")
            val publish = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
            resolver.update(uri, publish, null, null)
        } catch (t: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw t
        }

        val id = "e$now"
        val dir = File(ctx.filesDir, DIR).apply { mkdirs() }
        val thumbName = "$id.jpg"
        runCatching {
            val longEdge = max(bmp.width, bmp.height)
            val scale = THUMB_EDGE.toFloat() / longEdge
            val tw = max(1, (bmp.width * scale).roundToInt())
            val th = max(1, (bmp.height * scale).roundToInt())
            val thumb = Bitmap.createScaledBitmap(bmp, tw, th, true)
            try {
                File(dir, thumbName).outputStream().use { out ->
                    thumb.compress(Bitmap.CompressFormat.JPEG, 80, out)
                }
            } finally {
                if (thumb !== bmp) thumb.recycle()
            }
        }
        val record = JSONObject().apply {
            put("id", id)
            put("created_ms", now)
            put("output_uri", uri.toString())
            put("output_name", name)
            put("width", bmp.width)
            put("height", bmp.height)
            put("tier", tier)
            put("film", film.id)
            put("paper", paper.id)
            put("source_label", sourceLabel)
            if (sourceUri != null) put("source_uri", sourceUri)
            put("thumb", thumbName)
            if (state != null) put("state", state)
        }
        val file = File(dir, "$id.json")
        file.writeText(record.toString())
        return Saved(id, uri, name, file)
    }

    /** All saved records, newest first. Malformed files are skipped. */
    fun listRecords(ctx: Context): List<ExportRecord> {
        val dir = File(ctx.filesDir, DIR)
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".json") } ?: return emptyList()
        val out = ArrayList<ExportRecord>()
        for (f in files) {
            val rec = runCatching {
                val o = JSONObject(f.readText())
                val thumbName = o.optString("thumb")
                val thumb = if (thumbName.isNotEmpty()) File(dir, thumbName).takeIf { it.isFile } else null
                ExportRecord(
                    id = o.optString("id", f.nameWithoutExtension),
                    createdMs = o.optLong("created_ms", f.lastModified()),
                    outputUri = o.optString("output_uri"),
                    name = o.optString("output_name"),
                    width = o.optInt("width"),
                    height = o.optInt("height"),
                    tier = o.optString("tier"),
                    film = o.optString("film"),
                    paper = o.optString("paper"),
                    sourceLabel = o.optString("source_label"),
                    sourceUri = o.optString("source_uri").takeIf { it.isNotEmpty() },
                    sourceKind = o.optString("source_kind").takeIf { it.isNotEmpty() }
                        ?: if (o.optString("source_uri").isNotEmpty()) "photo" else "scene",
                    thumbFile = thumb,
                    stateJson = o.optJSONObject("state")?.toString(),
                )
            }.getOrNull()
            if (rec != null) out.add(rec)
        }
        out.sortByDescending { it.createdMs }
        return out
    }

    fun deleteRecordFiles(ctx: Context, rec: ExportRecord) {
        runCatching { File(File(ctx.filesDir, DIR), "${rec.id}.json").delete() }
        runCatching { rec.thumbFile?.delete() }
    }
}
