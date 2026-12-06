package com.paisa.app

import android.content.res.AssetManager
import android.graphics.Typeface

/**
 * "Thermal Roll": a receipt that prints out of a slot. The paper and its ink are the same in both schemes;
 * only the chrome around the paper (ground, top bar, nav) follows [mode] (0 = follow system, 1 = light, 2 = dark).
 */
object T {
    var dark = false  // resolved in MainActivity from [mode] and the system night mode
    var mode = 0

    private fun c(l: Long, d: Long) = (if (dark) d else l).toInt()

    // chrome: follows the scheme
    /** Ground behind the paper (the counter). */
    fun bg() = c(0xFFDCDCD5, 0xFF26282C)
    fun chromeInk() = c(0xFF1C1C1A, 0xFFECECE6)
    fun chromeSub() = c(0xFF5C5C56, 0xFFA3A39C)
    fun navBg() = c(0xFFEDEDE8, 0xFF1B1C1F)
    /** The printer slot the paper comes out of. */
    fun slot() = c(0xFF2B2B2B, 0xFF0F1012)

    // paper: fixed, so dark mode never puts light text on the white roll
    fun surface() = 0xFFFBFBF8.toInt()
    fun surfaceHi() = 0xFFEDEDE6.toInt()
    fun ink() = 0xFF1C1C1A.toInt()
    fun sub() = 0xFF5C5C56.toInt()
    fun divider() = 0xFFE2E2DC.toInt()
    /** Dotted leaders and tile edges. */
    fun outline() = 0xFFA3A39C.toInt()
    fun ripple() = 0x1F1C1C1A

    /** Printed accent (bars, links): plain ink, as a thermal printer has one colour. */
    fun accent() = ink()
    /** Fill of buttons and the add button: highlighter yellow. */
    fun primary() = 0xFFFFD45C.toInt()
    fun onPrimary() = ink()
    fun fab() = primary()
    fun onFab() = onPrimary()
    /** Highlight (new-entry mark, selected tile). */
    fun selected() = 0xFFFFE9A8.toInt()
    fun onSelected() = ink()
    /** Glyph on a solid category tile. */
    fun onTile() = surface()

    /** One ink: "+", "CR" and bold say money in. */
    fun income() = ink()
    fun expense() = ink()
    /** Red: only for "spent more than income" and an account past its limit. */
    fun warn() = 0xFFB3261E.toInt()

    // Category inks: black, yellow and greys first (the donut in the mockup), then darker tints so 12 slices stay apart.
    private val chart = longArrayOf(
        0xFF1C1C1A, 0xFFE8A400, 0xFF6E6E68, 0xFFA3A39C, 0xFF8A6A00, 0xFF45453F,
        0xFFC9B27A, 0xFF5E4A1A, 0xFFD2D2CB, 0xFF85857E, 0xFFBDBDB5, 0xFF3A3220
    )

    /** Colour index for a category: income shifts by 5 so Salary is not the first expense colour. Other/Ignore are neutral. */
    // Expense order is ... Cash, Investment, Ignore, Other: Ignore and Other keep the two neutral swatches (9, 10); Investment takes 11.
    fun catIdx(kind: String, i: Int) = if (kind == "income") i + 5 else when (i) { 9 -> 11; 10 -> 9; 11 -> 10; else -> i }

    /** Chart index for a named category: Other and Ignore are always the neutral greys, whatever order the list has. */
    fun catIdxOf(kind: String, name: String, names: List<String>) = when (name) {
        "Other", "Other income" -> 9; "Ignore" -> 10; else -> catIdx(kind, names.indexOf(name).coerceAtLeast(0))
    }

    fun chartColor(i: Int): Int {
        return chart[((i % chart.size) + chart.size) % chart.size].toInt()
    }
}

/** Space Mono (SIL OFL), Regular and Bold, for all text: a receipt prints in one mono face. Has the rupee sign; mono digits are tabular. */
object Fonts {
    lateinit var body: Typeface
    lateinit var semi: Typeface
    lateinit var display: Typeface
    lateinit var mono: Typeface

    fun init(am: AssetManager) {
        if (::body.isInitialized) return
        body = Typeface.createFromAsset(am, "mono.ttf")
        semi = Typeface.createFromAsset(am, "mono-bold.ttf")
        display = semi
        mono = body
    }
}
