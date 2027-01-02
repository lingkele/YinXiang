package app.yinxiang.darkroom

/**
 * Maps the engine's internal export progress stage identifiers (the pipeline
 * node labels reported by `spk_session_progress`, e.g. `filming.expose.halation`,
 * see upstream `pipeline.cpp` / `contrast_mask.cpp`) to user-facing Chinese
 * labels. Unknown keys fall back to a generic label, so raw engine identifiers
 * never reach the export dialog.
 */
internal object ProgressStage {
    fun label(raw: String): String = when {
        raw.isEmpty() || raw == "queued" -> "准备中…"
        raw.startsWith("preprocess.decode") || raw.startsWith("preprocess.input_cast") -> "读取图像"
        raw.startsWith("preprocess.geometry") || raw.startsWith("preprocess.crop") -> "构图预处理"
        raw.startsWith("preprocess.auto_exposure") -> "测光"
        raw.startsWith("scanning.") -> "底片扫描校正"
        raw.startsWith("filming.expose.") -> "胶片曝光"
        raw.startsWith("filming.develop.") -> "胶片显影"
        raw.startsWith("printing.expose.") || raw.startsWith("printing.overscan.") -> "相纸曝光"
        raw.startsWith("printing.develop.") -> "相纸显影"
        raw == "film" -> "胶片成像"
        raw == "print" -> "相纸成像"
        else -> "成像中…"
    }
}
