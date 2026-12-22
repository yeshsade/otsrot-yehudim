// Lean Otzarot reader. License: GPLv3.
package com.yeshsade.otzarot.reader.data

/**
 * "The topic of today" (owner, 2026-12-22): from the target button a list of the day's topics rolls out, and a tap
 * on one goes to its page of that day — in every edition, by days and by topics. Pure logic; unit-tested.
 */
object DayTopics {
    /** [page] is 0-based: where the day's reading of this topic starts. */
    data class Entry(val topicId: String, val label: String, val page: Int)

    /** Parts of the booklet that are not something one learns on a day. */
    private val NOT_LEARNED = setOf("cover", "contents", "hareni_mekasher", "day_note", "introduction", "supplements")

    fun of(map: ProgressMap, dayId: String): List<Entry> = map.topics.filter { it.id !in NOT_LEARNED }
        .mapNotNull { topic -> pageOf(map, topic.id, dayId)?.let { Entry(topic.id, topic.label, it) } }

    private fun pageOf(map: ProgressMap, topicId: String, dayId: String): Int? {
        val pages = map.pages.filter { it.topicId == topicId && it.weekOffset == 0 }
        return pages.filter { it.dayId == dayId }.minOfOrNull { it.page }
            // Tehillim in the topics edition: a page split between two days belongs to both
            ?: pages.filter { p -> p.dayId == null && p.regions.any { it.dayId == dayId } }.minOfOrNull { it.page }
            // two topics on one page (ספר המידות / שמות הצדיקים): the page is filed under the first, the boxes under each
            ?: map.checksOf(topicId, dayId).flatMap { it.pages }.minOrNull()
    }

    /** The first page of each day in the booklet: where the button shows by itself. */
    fun dayStarts(map: ProgressMap): Set<Int> = map.days.mapNotNull { day ->
        map.pages.filter { it.dayId == day.id && it.weekOffset == 0 }.minOfOrNull { it.page }
    }.toSet()

    /**
     * The day the list is for: today by the phone's date while the booklet is this week's; in a booklet of another
     * week, the day the reader is at. [reading] is that day, if known.
     */
    fun day(map: ProgressMap, reading: String?, y: Int, m: Int, d: Int): String? {
        val days = map.days.map { it.id }
        val today = if (inWeek(map.booklet.weekStart, y, m, d)) OpenDay.choose(days, map.booklet.weekStart, y, m, d, false) else null
        return listOf(today, reading, OpenDay.choose(days, map.booklet.weekStart, y, m, d, false))
            .firstOrNull { it != null && of(map, it).isNotEmpty() }
            ?: days.firstOrNull { of(map, it).isNotEmpty() }
    }

    /** True when the date is in the booklet's own week; a booklet that does not say its week counts as this week's. */
    fun inWeek(weekStart: String?, y: Int, m: Int, d: Int): Boolean {
        if (weekStart == null) return true
        val (sy, sm, sd) = weekStart.split("-").map { it.toInt() }
        return OpenDay.epochDay(y, m, d) - OpenDay.epochDay(sy, sm, sd) in 0..6
    }
}

/** Paging fast or jumping: enough pages passed in a short time. Pure logic; unit-tested. */
class SkipWatch(private val pages: Int = 3, private val withinMs: Long = 1500) {
    private val moves = ArrayDeque<Pair<Long, Int>>()
    private var last: Int? = null

    /** The page on the screen changed; true when the reader is skipping through the booklet. */
    fun moved(page: Int, now: Long): Boolean {
        val from = last
        last = page
        if (from == null) return false
        moves.addLast(now to kotlin.math.abs(page - from))
        while (moves.isNotEmpty() && now - moves.first().first > withinMs) moves.removeFirst()
        return moves.sumOf { it.second } >= pages
    }

    /** A jump the reader did not page through (opening, or going to a topic): starts counting again from [page]. */
    fun reset(page: Int?) { moves.clear(); last = page }
}

/**
 * A scroll that is more than the usual movement of reading (owner, 2026-12-22): over half a screen in half a second,
 * so a throw of the page counts while it still runs, and moving a few lines with the finger does not.
 * Pure logic; unit-tested.
 */
class ScrollWatch(private val screens: Float = .5f, private val withinMs: Long = 500) {
    private val moves = ArrayDeque<Pair<Long, Float>>()
    private var last: Float? = null
    private var zoom = 0f

    /** The pages are at [at] (in screens from the start of the document); true while scrolling faster than reading. */
    fun moved(at: Float, zoom: Float, now: Long): Boolean {
        val step = last?.let { at - it }
        last = at
        // enlarging moves everything by itself, and a step this big is a jump (a "next page" button) and not a scroll
        if (step == null || zoom != this.zoom || kotlin.math.abs(step) > JUMP) { this.zoom = zoom; moves.clear(); return false }
        // a change of direction starts over: small movements up and down do not add up
        if (moves.isNotEmpty() && step * moves.last().second < 0) moves.clear()
        if (step != 0f) moves.addLast(now to step)
        while (moves.isNotEmpty() && now - moves.first().first > withinMs) moves.removeFirst()
        return kotlin.math.abs(moves.sumOf { it.second.toDouble() }) > screens
    }

    fun reset() { moves.clear(); last = null }

    private companion object { const val JUMP = .5f }
}
