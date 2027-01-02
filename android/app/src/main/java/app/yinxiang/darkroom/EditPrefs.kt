package app.yinxiang.darkroom

import android.content.Context
import org.json.JSONObject

/**
 * Tiny persistent edit state: selected film/paper, the user's parameter
 * overrides (only keys that differ from schema defaults), the last opened
 * source and the debug-overlay preference. Kept in SharedPreferences so the
 * edit survives process death without a database.
 */
class EditPrefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("edit_state", Context.MODE_PRIVATE)

    data class SavedSource(val kind: String, val uri: String?, val label: String?)

    fun loadFilm(): String? = sp.getString("film", null)
    fun loadPaper(): String? = sp.getString("paper", null)

    fun saveFilmPaper(film: String, paper: String) {
        sp.edit().putString("film", film).putString("paper", paper).apply()
    }

    var showDebug: Boolean
        get() = sp.getBoolean("debug_overlay", false)
        set(v) { sp.edit().putBoolean("debug_overlay", v).apply() }

    fun loadOverrides(schema: ParamSchema): Map<String, Any> {
        val raw = sp.getString("overrides", null) ?: return emptyMap()
        val out = LinkedHashMap<String, Any>()
        runCatching {
            val o = JSONObject(raw)
            for (k in o.keys()) {
                if (k.startsWith("geometry_")) continue
                val spec = schema.byName[k] ?: continue
                if (!schema.isSupported(spec)) continue
                val v = normalizeValue(spec, o.opt(k)) ?: continue
                out[k] = v
            }
        }
        return out
    }

    fun saveOverrides(map: Map<String, Any>) {
        val o = JSONObject()
        for ((k, v) in map) o.put(k, v)
        sp.edit().putString("overrides", o.toString()).apply()
    }

    fun loadSource(): SavedSource? {
        val kind = sp.getString("source_kind", null) ?: return null
        return SavedSource(kind, sp.getString("source_uri", null), sp.getString("source_label", null))
    }

    fun saveSource(kind: String, uri: String?, label: String?) {
        sp.edit()
            .putString("source_kind", kind)
            .putString("source_uri", uri)
            .putString("source_label", label)
            .apply()
    }

    /**
     * Ends the previous session: the task was removed (swiped from recents or
     * exited), so the next launch starts clean. Keeps app-level preferences
     * such as [showDebug] only. In-memory prefs are updated synchronously even
     * though the disk write is async.
     */
    fun clearSession() {
        sp.edit()
            .remove("film").remove("paper")
            .remove("overrides").remove("geometry")
            .remove("source_kind").remove("source_uri").remove("source_label")
            .apply()
    }

    fun loadGeometry(): Geometry {
        val raw = sp.getString("geometry", null) ?: return Geometry()
        return runCatching { Geometry.fromJson(JSONObject(raw)) }.getOrNull() ?: Geometry()
    }

    fun saveGeometry(g: Geometry) {
        sp.edit().putString("geometry", g.toJson().toString()).apply()
    }
}
