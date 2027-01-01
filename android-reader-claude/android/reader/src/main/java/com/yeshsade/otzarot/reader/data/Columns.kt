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
                      val left: Float, val top: Float, val right: Float, val bottom: Float,
                      /** Where the printed column begins: above [top] there may be text of another week, in grey. */
                      val head: Float = top,
                      /** All of it is text of another week: the map has no boxes here, so its place is told by its neighbours. */
                      val grey: Boolean = false) {
        val middle get() = (top + bottom) / 2
        /** The boxes are printed in the outer margin: on the right of a right column, on the left of a left one. */
        fun framed(outer: Float = 20f, inner: Float = 5f) =
            if (number % 2 == 1) floatArrayOf(left - inner, right + outer) else floatArrayOf(left - outer, right + inner)
    }
    /** [newPage]: the study goes on in the first column of another page. */
    data class Next(val column: Column, val newPage: Boolean)

    private val known: List<Column> = map.checks.filter { it.rect != null && it.pages.size == 1 }
        .groupBy { listOf(it.topicId, it.dayId, it.pages[0], it.column) }
        .map { (_, checks) ->
            val c = checks[0]; val r = checks.map { it.rect!! }
            Column(c.topicId, c.dayId, c.pages[0], c.column, r.minOf { it.left }, r.minOf { it.top }, r.maxOf { it.right }, r.maxOf { it.bottom })
        }
    /** Where a study prints its columns, by number: the same places on all its pages. */
    private val places: Map<String, Map<Int, Column>> = known.groupBy { it.topicId }.mapValues { (_, c) ->
        c.groupBy { it.number }.mapValues { (_, same) -> same.sortedBy { it.left }[same.size / 2] } }
    private val heads: Map<String, Float> = known.groupBy { it.topicId }.mapValues { (_, c) -> c.minOf { it.top } }
    private val feet: Map<String, Float> = known.groupBy { it.topicId }.mapValues { (_, c) -> c.maxOf { it.bottom } }
    private val all: List<Column> = known.map { it.copy(head = minOf(it.top, heads.getValue(it.topicId))) }
        .sortedWith(compareBy({ it.page }, { it.number }))
    private val byPage = all.groupBy { it.page }
    /** Last week's or next week's text on this week's pages (owner, 2026-12-29: the grey part "ran away"). */
    private val greyOn: Map<Int, List<Column>> = all.map { Triple(it.page, it.topicId, it.dayId) }
        .plus(map.pages.filter { it.weekOffset == 0 && it.topicId != null }.map { Triple(it.page, it.topicId!!, it.dayId) }).distinctBy { it.first to it.second }
        .flatMap { (page, topic, day) ->
            val here = byPage[page].orEmpty()
            places[topic].orEmpty().values.filter { p -> here.none { it.topicId == topic && it.number == p.number || it.left < p.right && p.left < it.right } }
                .map { Column(topic, day, page, it.number, it.left, heads.getValue(topic), it.right, feet.getValue(topic), grey = true) }
        }.groupBy { it.page }
    private val whole: Map<Int, List<Column>> = (byPage.keys + greyOn.keys)
        .associateWith { p -> (byPage[p].orEmpty() + greyOn[p].orEmpty()).sortedByDescending { it.left } }

    /** The columns of this week's study on the page. */
    fun on(page: Int): List<Column> = byPage[page].orEmpty()

    /** The column at a place on the page, grey ones too: the one holding [x], or the nearest to it. */
    fun at(page: Int, x: Float): Column? = whole[page].orEmpty().minByOrNull { if (x in it.left..it.right) 0f else minOf(kotlin.math.abs(x - it.left), kotlin.math.abs(x - it.right)) }

    /** What the reader goes on to: the next column of the same study today; null when today's study is done. */
    fun next(column: Column): Next? {
        if (column.grey) return beside(column, 1)?.let { Next(it, false) }
        val study = all.filter { it.topicId == column.topicId && it.dayId == column.dayId }
        val at = study.indexOfFirst { it.page == column.page && it.number == column.number }
        val next = study.getOrNull(at + 1)?.takeIf { at >= 0 } ?: return null
        return Next(next, next.page != column.page)
    }

    /** The column before this one in the same study today; before its first one, a grey one on the same page. */
    fun previous(column: Column): Column? {
        if (column.grey) return beside(column, -1)
        val study = all.filter { it.topicId == column.topicId && it.dayId == column.dayId }
        val at = study.indexOfFirst { it.page == column.page && it.number == column.number }
        return study.getOrNull(at - 1) ?: beside(column, -1)
    }

    /** The same study's next (or previous) printed column on this page. */
    private fun beside(column: Column, step: Int): Column? {
        val page = whole[column.page].orEmpty().filter { it.topicId == column.topicId }
        return page.getOrNull(page.indexOfFirst { it.number == column.number } + step)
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
