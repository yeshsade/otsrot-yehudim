package com.yeshsade.otzarot.reader.data

import org.junit.Assert.*
import org.junit.Test

class ColumnsTest {
    private fun check(topic: String, day: String, page: Int, column: Int, n: Int, l: Float, t: Float, r: Float, b: Float) =
        ProgressMap.Check("$topic$day$page$column$n", "$topic$day$page$column$n", topic, day, n, listOf(page), column = column, rect = ProgressMap.Rect(l, t, r, b))
    private val map = ProgressMap(emptyList(), emptyList(), listOf(
        // two pages of two columns on Sunday, the first column in two parts; Monday follows
        check("z", "sun", 5, 1, 1, 500f, 40f, 633f, 100f), check("z", "sun", 5, 1, 2, 500f, 100f, 633f, 280f),
        check("z", "sun", 5, 2, 1, 358f, 40f, 491f, 280f), check("z", "sun", 6, 1, 1, 500f, 60f, 633f, 200f),
        check("z", "mon", 20, 1, 1, 500f, 60f, 633f, 200f),
        // two studies on one page
        check("a", "sun", 9, 1, 1, 498f, 40f, 629f, 430f), check("b", "sun", 9, 1, 1, 180f, 40f, 313f, 430f),
        ProgressMap.Check("g", "g", "g", "sun", 1, listOf(2, 3))))
    private val columns = Columns(map)

    @Test fun aColumnIsAllItsParts() {
        val c = columns.on(5)
        assertEquals(listOf(1, 2), c.map { it.number })
        assertEquals(40f, c[0].top); assertEquals(280f, c[0].bottom); assertEquals(160f, c[0].middle)
    }

    @Test fun goesOnThroughTodaysStudyOnly() {
        val first = columns.on(5)[0]
        val second = columns.next(first)!!; assertEquals(2, second.column.number); assertFalse(second.newPage)
        val third = columns.next(second.column)!!; assertEquals(6, third.column.page); assertTrue(third.newPage)
        assertNull(columns.next(third.column))
        assertNull(columns.next(columns.at(9, 550f)!!))
    }

    @Test fun findsTheColumnUnderTheFinger() {
        assertEquals("a", columns.at(9, 550f)!!.topicId); assertEquals("b", columns.at(9, 250f)!!.topicId)
        assertEquals(2, columns.at(5, 480f)!!.number); assertEquals(1, columns.at(5, 650f)!!.number)
        assertNull(columns.at(2, 100f))
    }

    @Test fun theBoxesAreInTheOuterMargin() {
        val (one, two) = columns.on(5)
        assertTrue(one.framed()[1] - one.right > one.left - one.framed()[0])
        assertTrue(two.left - two.framed()[0] > two.framed()[1] - two.right)
    }

    @Test fun aStudysSizeIsKept() {
        assertEquals(StudySize(1.8f, .4f), StudySize.read(StudySize(1.8f, .4f).write()))
        assertNull(StudySize.read(null)); assertNull(StudySize.read("x")); assertNull(StudySize.read("0.5|0.5"))
    }

    /** A page whose study begins in the middle of its second column: everything before that is last week's, in grey. */
    private val grey = Columns(ProgressMap(emptyList(), emptyList(), listOf(
        check("z", "sun", 5, 2, 1, 358f, 200f, 491f, 430f), check("z", "sun", 5, 3, 1, 180f, 40f, 313f, 300f),
        check("z", "mon", 6, 1, 1, 500f, 40f, 633f, 430f), check("z", "mon", 6, 2, 1, 358f, 40f, 491f, 430f), check("z", "mon", 6, 4, 1, 40f, 40f, 170f, 430f))))

    @Test fun greyTextHasColumnsToo() {
        val one = grey.at(5, 560f)!!
        assertTrue(one.grey); assertEquals(1, one.number); assertEquals(40f, one.top); assertEquals("sun", one.dayId)
        val two = grey.at(5, 400f)!!
        assertFalse(two.grey); assertEquals(200f, two.top); assertEquals(40f, two.head)
        // from the grey one on to the second; the week's study still begins at the second
        assertEquals(two, grey.next(one)!!.column); assertEquals(two, grey.first("z", "sun")); assertEquals(listOf(2, 3), grey.on(5).map { it.number })
        // after the study's last column today: no "next", though next week's grey stands there
        assertNull(grey.next(grey.at(5, 250f)!!)); assertTrue(grey.at(5, 100f)!!.grey)
    }

    @Test fun goesBackAColumn() {
        val two = grey.at(5, 400f)!!; val one = grey.at(5, 560f)!!
        assertEquals(two, grey.previous(grey.at(5, 250f)!!)); assertEquals(one, grey.previous(two)); assertNull(grey.previous(one))
        // to the page before, in the same study today
        assertEquals(2, columns.previous(columns.on(6)[0])!!.number); assertEquals(5, columns.previous(columns.on(6)[0])!!.page)
        // another study on the same page is not "before"
        assertNull(columns.previous(columns.at(9, 250f)!!))
    }
}
