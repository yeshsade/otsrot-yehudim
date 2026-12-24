// Lean Otzarot reader. License: GPLv3.
package com.yeshsade.otzarot.reader.data

/**
 * How the page is shown while reading (owner, 2026-12-24: "כמו מצב לילה ... גם מצב ספיה"). The light ones are a colour
 * of paper multiplied over the page, so black text stays black; the dark ones turn the page over: [paper] behind,
 * [ink] for the text. Values follow what the known reading apps use; every one keeps at least 11:1 contrast.
 */
enum class PageMode(val key: String, val paper: Int, val ink: Int, val dark: Boolean) {
    WHITE("white", 0xFFFFFFFF.toInt(), 0xFF000000.toInt(), false),
    /** The booklet's own paper, as measured on 2026-11-03; what everyone starts with. */
    CREAM("cream", 0xFFFEFAF1.toInt(), 0xFF000000.toInt(), false),
    SEPIA("sepia", 0xFFF3E3C3.toInt(), 0xFF000000.toInt(), false),
    GREEN("green", 0xFFE1EDDA.toInt(), 0xFF000000.toInt(), false),
    GRAY("gray", 0xFF2A2C31.toInt(), 0xFFECECEC.toInt(), true),
    /** The night mode the reader always had: black and white turned over. */
    NIGHT("night", 0xFF000000.toInt(), 0xFFFFFFFF.toInt(), true);

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key }
    }
}

/** The magnifiers of the arrow's panel: whole steps of 10%, 100% being the whole page on the screen. */
object ZoomSteps {
    fun percent(zoom: Float) = Math.round(zoom * 100)

    /** The next step from [zoom] up or down: from 137% up is 140%, down is 130%. Never under the whole page. */
    fun next(zoom: Float, up: Boolean, max: Float): Float {
        val now = percent(zoom)
        val step = if (up) now / 10 * 10 + 10 else (now + 9) / 10 * 10 - 10
        return (step / 100f).coerceIn(1f, max)
    }
}
