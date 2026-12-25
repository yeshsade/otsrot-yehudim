// Lean Otzarot reader. License: GPLv3.
package com.yeshsade.otzarot.reader.data

/**
 * The columns of the day's study, for reading one column on the whole screen (version 3; owner, 2026-12-24). Told by
 * the booklet's map: where each box's part of the text is. Only the study itself is known, not a commentary under it.
 * Pure logic; unit-tested.
 */
class Columns(map: ProgressMap) {
    /** [number] 1 is the rightmost. The rectangle is the study part, in points of the page as shown. */
    data class Column(val topicId: String, val dayId: String?, val page: Int, val number: Int,
                      val left: Float, val top: Float, val right: Float, val bottom: Float) {
        val middle get() = (top + bottom) / 2
        /** The boxes are printed in the outer margin: on the right of a right column, on the left of a left one. */
        fun framed(outer: Float = 20f, inner: Float = 5f) =
            if (number % 2 == 1) floatArrayOf(left - inner, right + outer) else floatArrayOf(left - outer, right + inner)
    }
    /** [newPage]: the study goes on in the first column of another page. */
    data class Next(val column: Column, val newPage: Boolean)

    private val all: List<Column> = map.checks.filter { it.rect != null && it.pages.size == 1 }
        .groupBy { listOf(it.topicId, it.dayId, it.pages[0], it.column) }
        .map { (_, checks) ->
            val c = checks[0]; val r = checks.map { it.rect!! }
            Column(c.topicId, c.dayId, c.pages[0], c.column, r.minOf { it.left }, r.minOf { it.top }, r.maxOf { it.right }, r.maxOf { it.bottom })
        }.sortedWith(compareBy({ it.page }, { it.number }))
    private val byPage = all.groupBy { it.page }

    fun on(page: Int): List<Column> = byPage[page].orEmpty()

    /** The column at a place on the page: the one holding [x], or the nearest to it. */
    fun at(page: Int, x: Float): Column? = on(page).minByOrNull { if (x in it.left..it.right) 0f else minOf(kotlin.math.abs(x - it.left), kotlin.math.abs(x - it.right)) }

    /** What the reader goes on to: the next column of the same study today; null when today's study is done. */
    fun next(column: Column): Next? {
        val study = all.filter { it.topicId == column.topicId && it.dayId == column.dayId }
        val at = study.indexOfFirst { it.page == column.page && it.number == column.number }
        val next = study.getOrNull(at + 1)?.takeIf { at >= 0 } ?: return null
        return Next(next, next.page != column.page)
    }

    /** The first column of a study on a day, if its columns are known. */
    fun first(topicId: String, dayId: String?): Column? = all.firstOrNull { it.topicId == topicId && it.dayId == dayId }
}

/** The size a reader chose for a study whose columns are not known (Gemara): remembered, so one tap brings it back. */
data class StudySize(val zoom: Float, val center: Float) {
    fun write() = "$zoom|$center"
    companion object {
        fun read(text: String?): StudySize? {
            val p = text?.split('|')?.mapNotNull { it.toFloatOrNull() } ?: return null
            return if (p.size == 2 && p[0] > 1f && p[1] in 0f..1f) StudySize(p[0], p[1]) else null
        }
    }
}
