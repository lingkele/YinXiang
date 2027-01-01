package app.yinxiang.darkroom

/**
 * Stock pairing rules mirrored from the engine profiles (`info.type`,
 * `info.target_print`) and the desktop app's session policy:
 *
 *  - slide (positive) films are already a positive, so they bypass
 *    negative-to-paper printing (`scan_film`), as the desktop app does;
 *  - black-and-white negative films print on the black-and-white paper;
 *    everything else prints on colour paper (default Portra Endura).
 */
val REVERSAL_FILM_IDS = setOf(
    "kodak_ektachrome_100",
    "kodak_kodachrome_64",
    "fujifilm_provia_100f",
    "fujifilm_velvia_100",
)

val BW_FILM_IDS = setOf(
    "kodak_tri_x_400",
    "kodak_tmax_100",
    "fujifilm_neopan_acros_100_ii",
    "ilford_hp5_plus_400",
)

const val BW_PAPER_ID = "ilford_multigrade_iv_rc"

fun isReversalFilm(id: String): Boolean = id in REVERSAL_FILM_IDS

fun isBwFilm(id: String): Boolean = id in BW_FILM_IDS

/** Paper the editor keeps paired with [filmId] when the current one does not fit. */
fun pairedPaper(filmId: String, current: Stock): Stock = when {
    isBwFilm(filmId) && current.id != BW_PAPER_ID ->
        PAPERS.firstOrNull { it.id == BW_PAPER_ID } ?: current
    !isBwFilm(filmId) && current.id == BW_PAPER_ID ->
        PAPERS[1]
    else -> current
}
