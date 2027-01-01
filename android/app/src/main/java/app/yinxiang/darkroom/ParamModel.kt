package app.yinxiang.darkroom

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.ln
import kotlin.math.pow

/**
 * One engine parameter as advertised by `spk_params_schema()`: the UI ranges,
 * defaults and the `live` flag all come from the engine, never hard-coded.
 */
data class ParamSpec(
    val name: String,
    val path: String,
    val type: String,
    val default: Any,
    val min: Double?,
    val max: Double?,
    val live: Boolean,
    val layer: String,
)

class ParamSchema(val fields: List<ParamSpec>, val unsupported: Set<String>) {
    val byName: Map<String, ParamSpec> = fields.associateBy { it.name }

    /** Features the backend rejects hide their whole family of fields (e.g. `contrast_mask_*`). */
    fun isSupported(spec: ParamSpec): Boolean =
        unsupported.none { f -> spec.name == f || spec.name.startsWith(f + "_") }

    companion object {
        fun parse(schemaJson: String, unsupported: List<String>): ParamSchema {
            val list = ArrayList<ParamSpec>()
            runCatching {
                val arr = JSONObject(schemaJson).optJSONArray("fields") ?: return@runCatching
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val name = o.optString("name")
                    if (name.isEmpty()) continue
                    val type = o.optString("type")
                    val range = o.optJSONArray("range")
                    val def = coerceValue(type, o.opt("default")) ?: when (type) {
                        "bool" -> false
                        "str" -> ""
                        "int" -> 0
                        else -> 0.0
                    }
                    list.add(
                        ParamSpec(
                            name = name,
                            path = o.optString("path"),
                            type = type,
                            default = def,
                            min = range?.optDouble(0),
                            max = range?.optDouble(1),
                            live = o.optBoolean("live", false),
                            layer = o.optString("layer"),
                        )
                    )
                }
            }
            return ParamSchema(list, unsupported.toSet())
        }

        fun unsupportedFrom(capabilities: JSONObject?): List<String> {
            val arr: JSONArray = capabilities?.optJSONObject("backend")
                ?.optJSONArray("unsupported_features") ?: return emptyList()
            val out = ArrayList<String>()
            for (i in 0 until arr.length()) arr.optString(i).takeIf { it.isNotEmpty() }?.let { out.add(it) }
            return out
        }
    }
}

fun coerceValue(type: String, raw: Any?): Any? = when (type) {
    "bool" -> when (raw) {
        is Boolean -> raw
        is Number -> raw.toDouble() != 0.0
        is String -> raw.equals("true", ignoreCase = true)
        else -> null
    }
    "int" -> when (raw) {
        is Number -> raw.toInt()
        is String -> raw.toIntOrNull()
        else -> null
    }
    "float" -> when (raw) {
        is Number -> raw.toDouble()
        is String -> raw.toDoubleOrNull()
        else -> null
    }
    "str" -> raw?.toString()
    else -> null
}

fun clampValue(spec: ParamSpec, v: Any): Any = when (v) {
    is Double -> {
        var x: Double = v
        if (!x.isFinite()) x = (spec.default as? Double) ?: 0.0
        spec.min?.let { if (x < it) x = it }
        spec.max?.let { if (x > it) x = it }
        Math.round(x * 10000.0) / 10000.0
    }
    is Int -> {
        var x: Int = v
        spec.min?.let { if (x < it) x = it.toInt() }
        spec.max?.let { if (x > it) x = it.toInt() }
        x
    }
    else -> v
}

fun normalizeValue(spec: ParamSpec, raw: Any?): Any? {
    val c = coerceValue(spec.type, raw) ?: return null
    return clampValue(spec, c)
}

fun valuesEqual(a: Any?, b: Any?): Boolean = when {
    a is Number && b is Number -> kotlin.math.abs(a.toDouble() - b.toDouble()) < 1e-6
    else -> a == b
}

fun deltaJson(delta: Map<String, Any>): String {
    val o = JSONObject()
    for ((k, v) in delta) {
        when (v) {
            is Boolean -> o.put(k, v)
            is Int -> o.put(k, v)
            is Long -> o.put(k, v.toInt())
            is Float -> o.put(k, v.toDouble())
            is Double -> o.put(k, v)
            is String -> o.put(k, v)
            else -> o.put(k, v.toString())
        }
    }
    return o.toString()
}

// ---- panel definition (controls are filtered through the runtime schema) ----

sealed interface PanelControl {
    val name: String
    val label: String
}

class SliderControl(
    override val name: String,
    override val label: String,
    val log: Boolean = false,
    val step: Double = 0.01,
    val format: (Double) -> String,
) : PanelControl

class ToggleControl(override val name: String, override val label: String) : PanelControl

data class PanelGroup(val id: String, val title: String, val controls: List<PanelControl>)

object PanelSpecs {
    private const val LN2 = 0.6931471805599453

    val groups: List<PanelGroup> = listOf(
        PanelGroup(
            "tone", "曝光与色彩", listOf(
                ToggleControl("auto_exposure", "自动曝光"),
                SliderControl("exposure_compensation_ev", "曝光补偿", step = 0.05) { "%+.2f EV".format(it) },
                SliderControl("print_exposure", "相纸曝光", log = true, step = 0.05) {
                    "%+.1f EV".format(ln(it.coerceAtLeast(1e-6)) / LN2)
                },
                SliderControl("preflash_exposure", "预闪曝光", step = 0.01) { "%.2f".format(it) },
                SliderControl("m_filter_shift", "品红偏移 M", step = 0.01) { "%+.2f".format(it) },
                SliderControl("y_filter_shift", "黄偏移 Y", step = 0.01) { "%+.2f".format(it) },
                SliderControl("filter_shift_scale", "偏移强度 CC", step = 1.0) { "%.0f".format(it) },
            )
        ),
        PanelGroup(
            "fx", "效果（重建管线）", listOf(
                ToggleControl("grain_active", "胶片颗粒"),
                SliderControl("grain_amount", "颗粒强度", step = 0.01) { "%.2f".format(it) },
                ToggleControl("halation_active", "光晕"),
                SliderControl("halation_amount", "光晕强度", step = 0.01) { "%.2f".format(it) },
                SliderControl("halation_boost_ev", "光晕提亮", step = 0.1) { "%+.1f EV".format(it) },
                ToggleControl("glare_active", "眩光"),
                SliderControl("glare_amount", "眩光强度", step = 0.5) { "%.1f".format(it) },
                SliderControl("lens_blur_um", "镜头柔化", step = 1.0) { "%.0f µm".format(it) },
                ToggleControl("antihalation_removed", "去除抗光晕层"),
            )
        ),
        PanelGroup(
            "adv", "高级", listOf(
                ToggleControl("scanner_white_correction", "扫描仪白校正"),
                ToggleControl("scanner_black_correction", "扫描仪黑校正"),
                SliderControl("scanner_lens_blur", "扫描仪模糊", step = 0.5) { "%.1f".format(it) },
                ToggleControl("dir_couplers_active", "DIR 偶联"),
                SliderControl("dir_couplers_amount", "DIR 强度", step = 0.01) { "%.2f".format(it) },
                SliderControl("density_curve_gamma", "密度曲线 γ", step = 0.01) { "%.2f".format(it) },
            )
        ),
    )

    fun groupById(id: String): PanelGroup? = groups.firstOrNull { it.id == id }

    /** Controls of [group] that the engine schema actually exposes and the backend supports. */
    fun visibleControls(group: PanelGroup, schema: ParamSchema): List<Pair<PanelControl, ParamSpec>> {
        val out = ArrayList<Pair<PanelControl, ParamSpec>>()
        for (c in group.controls) {
            val spec = schema.byName[c.name] ?: continue
            if (!schema.isSupported(spec)) continue
            if (c is SliderControl && (spec.min == null || spec.max == null)) continue
            if (c is SliderControl && spec.type != "float" && spec.type != "int") continue
            if (c is ToggleControl && spec.type != "bool") continue
            out.add(c to spec)
        }
        return out
    }
}

// ---- slider mapping helpers ----

fun sliderToValue(t: Float, spec: ParamSpec, c: SliderControl): Double {
    val min = spec.min ?: 0.0
    val max = spec.max ?: 1.0
    if (max <= min) return min
    val raw = if (c.log) {
        val lo = min.coerceAtLeast(1e-6)
        lo * (max / lo).pow(t.toDouble().coerceIn(0.0, 1.0))
    } else {
        min + (max - min) * t.toDouble().coerceIn(0.0, 1.0)
    }
    return snapSliderValue(raw, spec, c)
}

fun valueToSlider(v: Double, spec: ParamSpec, c: SliderControl): Float {
    val min = spec.min ?: 0.0
    val max = spec.max ?: 1.0
    if (max <= min) return 0f
    val t = if (c.log) {
        val lo = min.coerceAtLeast(1e-6)
        ln(v.coerceAtLeast(lo) / lo) / ln(max / lo)
    } else {
        (v - min) / (max - min)
    }
    return t.toFloat().coerceIn(0f, 1f)
}

/** Snap to the control's step: value-space for linear sliders, EV-space for the log exposure one. */
fun snapSliderValue(raw: Double, spec: ParamSpec, c: SliderControl): Double {
    val min = spec.min ?: 0.0
    val max = spec.max ?: 1.0
    var v = raw.coerceIn(min, max)
    val step = c.step
    if (step > 0) {
        if (c.log) {
            val ev = ln(v.coerceAtLeast(1e-6)) / 0.6931471805599453
            val snapped = Math.round(ev / step) * step
            v = 2.0.pow(snapped)
        } else {
            v = Math.round(v / step) * step
        }
    }
    return v.coerceIn(min, max)
}
