// Lean Otzarot reader. License: GPLv3.
package com.yeshsade.otzarot.reader.ui

import android.animation.ValueAnimator
import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.RectF
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.yeshsade.otzarot.reader.R
import com.yeshsade.otzarot.reader.data.OpenDay
import com.yeshsade.otzarot.reader.data.Progress
import com.yeshsade.otzarot.reader.data.ProgressMap
import com.yeshsade.otzarot.reader.data.Settings
import kotlin.random.Random

/**
 * The progress screen (stage 2; owner's decisions 2026-10-14…19): one screen with two tabs, "marking" and
 * "progress". Marking shows, for the day, each chosen topic "like the printed page": its columns side by side,
 * with their boxes inside a drawing of the page (owner, 2026-12-24; [PageDrawing]). Progress shows
 * a big gauge for the day and a small one for the week, and the details by day or by topic.
 *
 * The boxes' state lives only in the PDF: [ticked] is what the PDF holds now, and every change goes through
 * [write], which ticks the real boxes (and saves the file like a tap on the page does).
 */
class ProgressScreen(
    private val activity: Activity,
    private val ui: Ui,
    private val settings: Settings,
    private val map: ProgressMap,
    private val ticked: MutableMap<String, Boolean>,
    /** The boxes are still being read: the screen shows "קורא…" until [becameReady]. */
    waiting: Boolean = false,
    /** The day of the page the reader is on: the screen opens there (owner, 2026-10-27: "לפי המיקום הנוכחי שלי בקובץ, לא לפי התאריך"). */
    private val startDay: String? = null,
    /** The study the reader is in: the marking opens on its card (owner, 2026-12-25). */
    private val startTopic: String? = null,
    /** A study's name was tapped: back to it in the booklet, on this day. */
    private val goTo: ((topicId: String, dayId: String?) -> Unit)? = null,
    private val write: (Map<String, Boolean>) -> Unit,
) {
    var waiting = waiting
        private set

    /** The boxes are known now: fills the screen. */
    fun becameReady() {
        waiting = false
        if (!::dialog.isInitialized || !dialog.isShowing) return
        val (y, m, d) = OpenDay.today()
        day = startDay?.takeIf { s -> progress().days.any { it.id == s } }
            ?: OpenDay.choose(progress().days.map { it.id }, map.booklet.weekStart, y, m, d, ticked.values.any { it })
        firstDay = day
        render()
    }

    enum class Tab { MARK, PROGRESS }

    private lateinit var dialog: Dialog
    private lateinit var body: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var tabs: LinearLayout
    private lateinit var topicsBadge: TextView
    private lateinit var dayChips: LinearLayout
    private lateinit var overlay: FrameLayout
    private var tab = Tab.MARK
    private var day: String? = null
    /** The day the screen opened on — in "כל השבוע" its row is the one open. */
    private var firstDay: String? = null
    /** In "כל השבוע": which days are open, per topic. */
    private val openDays = HashMap<String, MutableSet<String>>()
    private var byTopics = false
    private var celebrated = mutableSetOf<String?>()
    private val colors = ui.colors

    private val chosen: Set<String> get() = settings.studyTopics.orEmpty()
    private fun progress() = Progress(map, chosen) { ticked[it] == true }

    /** The dialog (for tests). */
    val shown: Dialog get() = dialog

    fun show(start: Tab): ProgressScreen {
        tab = start
        val days = progress().days.map { it.id }
        val (y, m, d) = OpenDay.today()
        day = startDay?.takeIf { it in days } ?: OpenDay.choose(days, map.booklet.weekStart, y, m, d, ticked.values.any { it })
        firstDay = day
        build()
        // the first time: "what do you learn?" — on the next turn of the main thread, so neither window waits for the other
        if (settings.studyTopics == null) dialog.window?.decorView?.post { if (dialog.isShowing) chooseTopics(first = true) }
        return this
    }

    // ---------- frame ----------

    private fun build() {
        dialog = Dialog(activity, if (ui.night) android.R.style.Theme_Material_NoActionBar else android.R.style.Theme_Material_Light_NoActionBar)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val root = ui.column().apply { background = ui.canvasBack(); tag = "progress_screen" }
        root.addView(header(), LinearLayout.LayoutParams(-1, -2))
        // "סימון" and "הספק" at the bottom: two soft raised buttons, the chosen one deep navy (owner, 2026-10-21, ג1)
        tabs = ui.row().apply {
            setBackgroundColor(if (ui.look != null) 0 else if (ui.night) colors.canvas else BAR)
            setPadding(ui.dp(10), ui.dp(12), ui.dp(10), ui.dp(18))
            tag = "progress_bottom_bar"
        }
        // the days as letters in circles, all in one row, and "כל השבוע" under them (owner, 2026-10-21, "א")
        dayChips = ui.column().apply { tag = "progress_days" }
        root.addView(dayChips, LinearLayout.LayoutParams(-1, -2).apply { setMargins(ui.dp(10), ui.dp(12), ui.dp(10), 0) })
        scroll = ScrollView(activity).apply { isFillViewport = true; clipToPadding = false }
        body = ui.column().apply { setPadding(ui.dp(12), ui.dp(8), ui.dp(12), ui.dp(28)) }
        scroll.addView(body)
        overlay = FrameLayout(activity)
        overlay.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        root.addView(overlay, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(tabs, LinearLayout.LayoutParams(-1, -2))
        // the phone's own bars stay clear of the bottom bar
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(tabs) { v, insets ->
            val bars = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.navigationBars())
            v.setPadding(ui.dp(10), ui.dp(12), ui.dp(10), ui.dp(18) + bars.bottom)
            insets
        }
        dialog.setContentView(root)
        dialog.window?.apply {
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            statusBarColor = colors.header
            addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
        }
        // shown first: the cards are added one per turn of the main thread only while the screen is showing
        // (owner, 2026-10-22: "נכנסתי למד לא רואים כלום" — built before showing, the first card was never added)
        dialog.show()
        render()
    }

    /**
     * The header (owner, 2026-10-20): the title, and under it a white "הנושאים שלי" button with ☰ in a purple
     * circle and the number of topics chosen — so it reads as a button, and pressing it gives way a little.
     */
    private fun header(): View {
        val head = ui.column().apply {
            background = ui.rounded(colors.header, 24f, bottomOnly = true)
            setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(16))
        }
        val top = ui.row().apply { gravity = Gravity.TOP }
        val titles = ui.column()
        titles.addView(ui.label(activity.getString(R.string.pr_title), 23f, ui.headerInk, true).apply { typeface = ui.heading; maxLines = 1 })
        listOfNotNull(map.booklet.parsha, map.booklet.issue?.let { "גיליון $it" }).joinToString(" · ").takeIf { it.isNotEmpty() }?.let {
            titles.addView(ui.label(it, 13f, (ui.headerInk and 0xFFFFFF) or 0xCC000000.toInt()))
        }
        top.addView(titles, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(ui.headerButton(R.drawable.otzr_ic_close, activity.getString(R.string.pr_close)) { dialog.dismiss() }.apply { tag = "progress_close" })
        head.addView(top)
        val button = ui.row().apply {
            tag = "progress_topics"
            isClickable = true; isFocusable = true
            contentDescription = activity.getString(R.string.pr_my_topics)
            background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x225B47B8),
                ui.rounded(Color.WHITE, 22f), null)
            elevation = ui.dp(4).toFloat()
            setPadding(ui.dp(6), ui.dp(5), ui.dp(12), ui.dp(5))
            setOnClickListener { chooseTopics(first = false) }
        }
        // pressing it gives way a little
        fun scale(v: Float) = android.animation.ObjectAnimator.ofPropertyValuesHolder(button,
            android.animation.PropertyValuesHolder.ofFloat(View.SCALE_X, v), android.animation.PropertyValuesHolder.ofFloat(View.SCALE_Y, v)).setDuration(90)
        button.stateListAnimator = android.animation.StateListAnimator().apply {
            addState(intArrayOf(android.R.attr.state_pressed), scale(.96f))
            addState(intArrayOf(), scale(1f))
        }
        val circle = android.widget.ImageView(activity).apply {
            setImageResource(R.drawable.ic_menu)
            imageTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF9B8BFF.toInt(), 0xFF6A55C9.toInt())).apply { shape = GradientDrawable.OVAL }
            setPadding(ui.dp(7), ui.dp(7), ui.dp(7), ui.dp(7))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        button.addView(circle, LinearLayout.LayoutParams(ui.dp(32), ui.dp(32)))
        button.addView(ui.label(activity.getString(R.string.pr_my_topics), 15.5f, if (ui.look == null) colors.header else MY_TOPICS, true).apply { setPadding(ui.dp(9), 0, ui.dp(9), 0) })
        topicsBadge = ui.label("", 12.5f, if (ui.look == null) colors.accent else MY_TOPICS, true).apply {
            gravity = Gravity.CENTER
            minWidth = ui.dp(24)
            setPadding(ui.dp(6), ui.dp(1), ui.dp(6), ui.dp(1))
            background = ui.rounded(if (ui.look == null) colors.selection else 0xFFEEEAF9.toInt(), 11f)
        }
        button.addView(topicsBadge)
        val line = ui.row().apply { setPadding(0, ui.dp(12), 0, 0) }
        line.addView(button, LinearLayout.LayoutParams(-2, -2))
        head.addView(line)
        return head
    }

    private fun bottomItem(t: Tab, icon: Int, text: Int, tagName: String) {
        val on = t == tab
        val ink = if (ui.look != null) (if (on) colors.buttonInk else colors.ink) else if (on) Color.WHITE else if (ui.night) colors.ink else OFF_INK
        val item = ui.row().apply {
            gravity = Gravity.CENTER
            tag = tagName
            isClickable = true; isFocusable = true
            contentDescription = activity.getString(text)
            minimumHeight = ui.dp(48)
            // the chosen one: deep navy, a little lighter at the top; the other: white, floating a little
            background = if (on && ui.look != null) ui.rounded(colors.button, 16f) else if (on) GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(NAVY_TOP, NAVY, NAVY_BOTTOM))
                .apply { cornerRadius = ui.dp(16).toFloat() } else ui.rounded(colors.card, 16f)
            elevation = ui.dp(if (on) 5 else 3).toFloat()
            if (android.os.Build.VERSION.SDK_INT >= 28) { outlineSpotShadowColor = SHADOW; outlineAmbientShadowColor = SHADOW }
            setOnClickListener { if (tab != t) { tab = t; render(); scroll.scrollTo(0, 0) } }
        }
        item.addView(android.widget.ImageView(activity).apply {
            setImageResource(icon)
            imageTintList = android.content.res.ColorStateList.valueOf(ink)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(ui.dp(20), ui.dp(20)).apply { marginEnd = ui.dp(8) })
        item.addView(ui.label(activity.getString(text), 15.5f, ink, true))
        tabs.addView(item, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = ui.dp(6); marginEnd = ui.dp(6) })
    }

    private fun render() {
        tabs.removeAllViews()
        bottomItem(Tab.MARK, R.drawable.ic_check_box, R.string.pr_tab_mark, "progress_tab_mark")
        bottomItem(Tab.PROGRESS, R.drawable.ic_gauge, R.string.pr_tab_progress, "progress_tab_progress")
        // only this booklet's topics: the choice is remembered across booklets, which have other topics too
        topicsBadge.text = progress().topics.count { it.id in chosen }.toString()
        topicsBadge.visibility = if (settings.studyTopics == null) View.GONE else View.VISIBLE
        dayChips.removeAllViews()
        val p = progress()
        val letters = ui.row()
        for (d in p.days) letter(letters, d, d.id == day) { day = d.id; render() }
        dayChips.addView(letters, LinearLayout.LayoutParams(-1, -2))
        val week = ui.row().apply { gravity = Gravity.CENTER; setPadding(0, ui.dp(8), 0, 0) }
        week.addView(pill(activity.getString(R.string.pr_whole_week), day == null, "progress_day_week") { day = null; render() })
        dayChips.addView(week, LinearLayout.LayoutParams(-1, -2))
        ++renders; counters.clear()
        body.removeAllViews()
        if (waiting) {
            body.addView(ui.label(activity.getString(R.string.pr_reading), 16f, ui.onCanvasMuted).apply {
                gravity = Gravity.CENTER; setPadding(0, ui.dp(60), 0, 0); tag = "progress_waiting"
            }, LinearLayout.LayoutParams(-1, -2))
            return
        }
        if (tab == Tab.MARK) renderMarking() else renderProgress()
    }

    /** A day as its letter in a circle (the full name is read out). */
    private fun letter(row: LinearLayout, d: ProgressMap.Day, on: Boolean, action: () -> Unit) {
        val cell = FrameLayout(activity)
        cell.addView(ui.label(dayLetter(d), 17f, if (on) ui.onAccent else colors.ink, true).apply {
            tag = "progress_day_${d.id}"
            gravity = Gravity.CENTER
            contentDescription = d.label
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (on) ui.colors.accent else ui.colors.card)
                if (!on) setStroke(ui.dp(1), ui.colors.border)
            }
            setOnClickListener { action(); scroll.scrollTo(0, 0) }
        }, FrameLayout.LayoutParams(ui.dp(42), ui.dp(42), Gravity.CENTER))
        row.addView(cell, LinearLayout.LayoutParams(0, ui.dp(46), 1f))
    }

    private fun dayLetter(d: ProgressMap.Day) = DAY_LETTERS[d.id] ?: (shortDay(d.label).take(1) + "׳")

    private fun pill(text: String, on: Boolean, tagName: String, action: () -> Unit) =
        ui.label(text, 14.5f, if (on) ui.onAccent else colors.ink, on).apply {
            tag = tagName
            gravity = Gravity.CENTER
            setPadding(ui.dp(18), ui.dp(7), ui.dp(18), ui.dp(7))
            background = if (on) ui.rounded(colors.accent, 18f) else ui.rounded(colors.card, 18f, colors.border)
            setOnClickListener { action(); scroll.scrollTo(0, 0) }
        }

    private fun shortDay(label: String) = label.removePrefix("יום ").replace("שבת קודש", "שבת")

    // ---------- marking ----------

    private fun renderMarking() {
        body.addView(ui.label(activity.getString(R.string.pr_explain), 14f, ui.onCanvasMuted).apply { setPadding(ui.dp(6), ui.dp(4), ui.dp(6), ui.dp(4)) })
        val topics = progress().topics.filter { it.id in chosen }
        if (topics.isEmpty()) {
            body.addView(ui.label(activity.getString(R.string.pr_nothing_chosen), 15f, ui.onCanvas).apply { setPadding(ui.dp(6), ui.dp(16), ui.dp(6), 0) })
            return
        }
        // a card per turn of the main thread: a whole week has hundreds of boxes, and the first cards show at once
        val generation = ++renders
        val queue = topics.mapNotNull { topic ->
            map.checks.filter { it.topicId == topic.id && (day == null || it.dayId == day) }.takeIf { it.isNotEmpty() }?.let { topic to it }
        }.toMutableList()
        fun next() {
            if (generation != renders || queue.isEmpty() || !dialog.isShowing) return
            val (topic, checks) = queue.removeAt(0)
            val card = ui.column().apply {
                background = ui.rounded(colors.card, 18f)
                setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(14))
                tag = "progress_topic_${topic.id}"
            }
            fillCard(card, topic, checks)
            body.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(10) })
            // the study the reader came from: straight to its card
            if (topic.id == startTopic && !atTopic) { atTopic = true; card.post { if (card.isAttachedToWindow) scroll.scrollTo(0, (card.top - ui.dp(8)).coerceAtLeast(0)) } }
            body.post { next() }
        }
        next()
    }

    private var renders = 0
    private var atTopic = false
    /** Each card's counters, refreshed when one box changes (without building the card again). */
    private val counters = HashMap<LinearLayout, MutableList<() -> Unit>>()

    /** Whether all of the screen is built (for tests). */
    val built: Boolean get() = body.childCount > 0 && renders > 0

    private fun fillCard(card: LinearLayout, topic: ProgressMap.Topic, checks: List<ProgressMap.Check>, undo: Map<String, Boolean>? = null) {
        card.removeAllViews()
        val refresh = mutableListOf<() -> Unit>().also { counters[card] = it }
        val head = ui.row()
        head.addView(ui.label(topic.label, 17f, colors.ink, true).apply {
            typeface = ui.heading
            // the study's name leads back to it in the booklet (owner, 2026-12-25)
            if (goTo != null) {
                tag = "progress_go_${topic.id}"; isClickable = true; isFocusable = true
                setOnClickListener { val d = day ?: firstDay; dialog.dismiss(); goTo.invoke(topic.id, d) }
            }
        })
        head.addView(View(activity), LinearLayout.LayoutParams(0, 1, 1f))
        if (undo != null) {
            head.addView(textButton(activity.getString(R.string.pr_undo), colors.accent, "progress_undo") {
                change(undo); fillCard(card, topic, checks)
            })
            card.postDelayed({ if (card.isAttachedToWindow) fillCard(card, topic, checks) }, UNDO_MS)
        } else if (checks.any { ticked[it.field] != true }) {
            head.addView(textButton(activity.getString(R.string.pr_mark_all), colors.accent, "progress_mark_all") {
                val before = checks.associate { it.field to (ticked[it.field] == true) }
                change(checks.associate { it.field to true })
                fillCard(card, topic, checks, before)
            })
        }
        card.addView(head)
        if (day == null) {
            // the whole week: a bar per day that opens and closes; the day the screen opened on is open
            // (owner, 2026-10-22, "מושלם") — so a big topic is not hundreds of boxes in a row
            val open = openDays.getOrPut(topic.id) { listOfNotNull(firstDay).toMutableSet() }
            val order = map.days.associate { it.id to it.order }
            for ((dayId, ofDay) in checks.groupBy { it.dayId.orEmpty() }.toList().sortedBy { order[it.first] ?: Int.MAX_VALUE }) {
                val isOpen = dayId in open
                card.addView(fold(dayId, isOpen, refresh, ofDay) {
                    if (isOpen) open.remove(dayId) else open.add(dayId)
                    fillCard(card, topic, checks)
                }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(8) })
                if (isOpen) boxes(card, topic, checks, ofDay)
            }
        } else boxes(card, topic, checks, checks)
        refresh.forEach { it() }
    }

    /** One day's bar in "כל השבוע": its name, ✓ once it is all marked, and ▾ / ▴. */
    private fun fold(dayId: String, open: Boolean, refresh: MutableList<() -> Unit>, ofDay: List<ProgressMap.Check>, toggle: () -> Unit): View {
        val label = map.day(dayId)?.label ?: dayId
        val bar = ui.row().apply {
            tag = "progress_fold_$dayId"
            minimumHeight = ui.dp(44)
            setPadding(ui.dp(12), ui.dp(6), ui.dp(12), ui.dp(6))
            background = ui.rounded(if (open) colors.selection else if (ui.look != null) Looks.mix(colors.card, colors.selection, .5f) else if (ui.night) colors.canvas else BAR, 12f)
            isClickable = true; isFocusable = true
            contentDescription = label
            setOnClickListener { toggle() }
        }
        bar.addView(ui.label(shortDay(label), 14.5f, if (ui.night || ui.look != null) colors.ink else colors.header, true))
        val done = ui.label("✓", 15f, colors.accent, true).apply { setPadding(ui.dp(6), 0, 0, 0); tag = "progress_fold_done" }
        bar.addView(done)
        refresh += { done.visibility = if (ofDay.all { ticked[it.field] == true }) View.VISIBLE else View.GONE }
        bar.addView(View(activity), LinearLayout.LayoutParams(0, 1, 1f))
        bar.addView(ui.label(if (open) "▴" else "▾", 20f, colors.muted))
        return bar
    }

    /** The boxes of [some] (a day, or all of a chosen day's): named ones in a row, or the columns as printed. */
    private fun boxes(card: LinearLayout, topic: ProgressMap.Topic, checks: List<ProgressMap.Check>, some: List<ProgressMap.Check>) {
        val labelled = some.any { it.label != null }
        val drawn = some.any { it.rect != null }
        when {
            // gemara: each amud a page of its own, as printed, two of them an open book (owner, 2026-12-25)
            topic.id == GEMARA && labelled && !drawn -> gemara(card, topic, checks, some)
            labelled && !drawn -> card.addView(namedBoxes(card, topic, checks, some))
            some.size == 1 -> card.addView(ui.row().apply { setPadding(0, ui.dp(10), 0, 0); addView(box(card, topic, checks, some[0])) })
            else -> for ((dayId, ofDay) in some.groupBy { it.dayId }) pages(card, topic, checks, dayId, ofDay)
        }
    }

    /** The day's pages of a topic, drawn as they are printed: a book, a page by itself, or a lying page. */
    private fun pages(card: LinearLayout, topic: ProgressMap.Topic, all: List<ProgressMap.Check>, dayId: String?, ofDay: List<ProgressMap.Check>) {
        val pages = ofDay.groupBy { it.pageInDay }.toSortedMap().values.toList()
        // how the topic is printed, not only what this day has: a day may end in the middle of a page
        val across = map.checks.filter { it.topicId == topic.id }.maxOf { it.column }
        if (across == 1) {
            val line = ui.row().apply { setPadding(0, ui.dp(10), 0, 0) }
            pages.forEachIndexed { i, page -> page.sortedBy { it.order }.forEach { c -> line.addView(named(card, topic, all, c, activity.getString(R.string.pr_page_n, i + 1)), LinearLayout.LayoutParams(0, -2, 1f)) } }
            card.addView(line)
            return
        }
        // a page wider than an upright one is printed lying down (Nach: two columns on a lying page)
        val lying = across > 2 || map.checks.any { it.topicId == topic.id && (it.rect?.right ?: 0f) > UPRIGHT_WIDTH }
        val drawn = pages.mapIndexed { i, page ->
            val name = when {
                pages.size == 1 -> map.day(dayId)?.label?.let { activity.getString(R.string.pr_page_of, it) } ?: activity.getString(R.string.pr_page_n, 1)
                page[0].group != null -> page[0].group!!
                !lying && pages.size == 2 -> activity.getString(if (i == 0) R.string.pr_page_a else R.string.pr_page_b)
                else -> activity.getString(R.string.pr_page_n, i + 1)
            }
            // how much of the page the study takes; under it, a commentary in smaller letters
            val rects = page.mapNotNull { it.rect }
            val study = if (rects.isEmpty()) 1f else {
                val height = if (lying) UPRIGHT_WIDTH else UPRIGHT_HEIGHT
                val top = rects.minOf { it.top }
                ((rects.maxOf { it.bottom } - top) / (height - top - PAGE_FOOT)).coerceIn(.2f, 1f)
            }
            val columns = (1..across).map { column ->
                page.filter { it.column == column }.sortedBy { it.order }.mapIndexed { n, c ->
                    c to PageDrawing.Part(ticked[c.field] == true, activity.getString(R.string.pr_part_name, topic.label, i + 1, column, n + 1)) { view ->
                        val now = !view.checked
                        change(mapOf(c.field to now))
                        view.checked = now
                        counters[card]?.forEach { it() }
                    }
                }
            }
            // as printed (owner, 2026-12-25): each part where it is, so the parts follow on without a gap; other text pale
            val printed = printedPage(page.firstOrNull()?.pages?.singleOrNull(), lying, columns.flatten())
            PageDrawing.Page(name, study = study, columns = columns.map { col -> col.map { it.second } },
                width = printed?.first?.first ?: 0f, height = printed?.first?.second ?: 0f,
                placed = printed?.second ?: emptyList(), texts = printed?.third?.first ?: emptyList(), commentary = printed?.third?.second)
        }
        fun put(view: View) = card.addView(view, LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = ui.dp(12); bottomMargin = ui.dp(4) })
        card.clipChildren = false; card.clipToPadding = false
        if (lying) drawn.forEach { put(PageDrawing.lying(activity, ui, it)) }
        else drawn.chunked(2).forEach { two -> put(if (two.size == 2) PageDrawing.book(activity, ui, two[0], two[1]) else PageDrawing.upright(activity, ui, two[0])) }
    }

    /**
     * Where everything is on a printed page: its size, today's parts (a column's parts share its rectangle, one under
     * the other), the columns' text of other days and studies, and the commentary under the text. Null: not known.
     */
    private fun printedPage(number: Int?, lying: Boolean, parts: List<Pair<ProgressMap.Check, PageDrawing.Part>>):
        Triple<Pair<Float, Float>, List<PageDrawing.Placed>, Pair<List<RectF>, RectF?>>? {
        if (number == null || parts.isEmpty() || parts.any { it.first.rect == null }) return null
        val w = if (lying) UPRIGHT_HEIGHT else UPRIGHT_WIDTH_EXACT
        val h = if (lying) UPRIGHT_WIDTH_EXACT else UPRIGHT_HEIGHT
        val placed = parts.groupBy { it.first.rect!! }.flatMap { (r, some) ->
            val n = some.size; val step = (r.bottom - r.top) / n
            some.sortedBy { it.first.order }.mapIndexed { k, (c, part) ->
                PageDrawing.Placed(part, RectF(r.left - 4f, r.top + k * step, r.right + 4f, r.top + (k + 1) * step), c.column % 2 == 1)
            }
        }
        // every column printed on this page, whatever its study or day: its whole height is text
        val all = map.checks.filter { it.pages.singleOrNull() == number }.mapNotNull { it.rect }
        val columns = mutableListOf<RectF>()
        for (r in all.sortedBy { it.left }) {
            val same = columns.firstOrNull { r.left < it.right - 6f && r.right > it.left + 6f }
            if (same == null) columns += RectF(r.left, r.top, r.right, r.bottom) else same.union(r.left, r.top, r.right, r.bottom)
        }
        val bottom = all.maxOfOrNull { it.bottom } ?: return null
        val left = all.minOf { it.left }; val right = all.maxOf { it.right }
        val commentary = if (h - PAGE_FOOT - bottom > h * .12f) RectF(left, bottom + 10f, right, h - PAGE_FOOT) else null
        return Triple(w to h, placed, columns to commentary)
    }

    /** The day's amudim of gemara, each drawn as its printed page, two of them an open book. */
    private fun gemara(card: LinearLayout, topic: ProgressMap.Topic, all: List<ProgressMap.Check>, some: List<ProgressMap.Check>) {
        val drawn = some.sortedBy { it.order }.mapIndexed { i, c ->
            val name = shownLabel(c.label)
            PageDrawing.Page(name, vilna = true, columns = listOf(listOf(
                PageDrawing.Part(ticked[c.field] == true, activity.getString(R.string.pr_part_name, topic.label, i + 1, 1, 1)) { view ->
                    val now = !view.checked
                    change(mapOf(c.field to now))
                    view.checked = now
                    counters[card]?.forEach { it() }
                })))
        }
        card.clipChildren = false; card.clipToPadding = false
        drawn.chunked(2).forEach { two ->
            card.addView(if (two.size == 2) PageDrawing.book(activity, ui, two[0], two[1]) else PageDrawing.upright(activity, ui, two[0]),
                LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = ui.dp(12); bottomMargin = ui.dp(4) })
        }
    }

    private fun namedBoxes(card: LinearLayout, topic: ProgressMap.Topic, checks: List<ProgressMap.Check>, some: List<ProgressMap.Check>): View {
        val line = ui.row().apply { setPadding(0, ui.dp(10), 0, 0) }
        for (c in some.sortedBy { it.order }) line.addView(named(card, topic, checks, c, shownLabel(c.label)), LinearLayout.LayoutParams(0, -2, 1f))
        return line
    }

    private fun named(card: LinearLayout, topic: ProgressMap.Topic, checks: List<ProgressMap.Check>, c: ProgressMap.Check, name: String) = ui.column().apply {
        gravity = Gravity.CENTER_HORIZONTAL
        addView(box(card, topic, checks, c), boxParams())
        addView(ui.label(name, 13f, colors.ink).apply { gravity = Gravity.CENTER })
    }

    /**
     * A box's name as shown. In נביאים וכתובים the booklet calls its boxes "חלק 1–4", but each is a page of the
     * book (two to a booklet page, no columns): "עמוד 1–4" (owner, 2026-10-22). The booklet is not changed.
     */
    private fun shownLabel(label: String?): String {
        if (label == null) return ""
        val n = Regex("^חלק (\\d+)$").matchEntire(label)?.groupValues?.get(1)?.toIntOrNull() ?: return label
        return activity.getString(R.string.pr_page_n, n)
    }

    private fun boxParams() = LinearLayout.LayoutParams(ui.dp(40), ui.dp(40)).apply { topMargin = ui.dp(6); gravity = Gravity.CENTER_HORIZONTAL }

    /** A real check box: an empty rounded square, or filled with a ✓ — so it reads as "tick here". */
    private fun box(card: LinearLayout, topic: ProgressMap.Topic, all: List<ProgressMap.Check>, c: ProgressMap.Check): View =
        Box(activity, ui, ticked[c.field] == true, c.label?.let { shownLabel(it) } ?: topic.label).apply {
            setOnClickListener {
                val now = !checked
                change(mapOf(c.field to now))
                checked = now
                counters[card]?.forEach { it() }
            }
        }

    /** A check box drawn by hand (hundreds of them in a week): an empty rounded square, or filled with a ✓. */
    private class Box(context: Context, private val ui: Ui, on: Boolean, private val name: String) : View(context) {
        var checked = on
            set(v) { field = v; contentDescription = name + if (v) " ✓" else ""; invalidate() }
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        private val tick = android.graphics.Path()
        init { tag = "progress_box"; isClickable = true; isFocusable = true; contentDescription = name + if (on) " ✓" else "" }
        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat(); val h = height.toFloat(); val r = ui.dp(9).toFloat(); val line = ui.dp(2).toFloat()
            if (checked) {
                paint.style = Paint.Style.FILL; paint.color = ui.colors.accent
                canvas.drawRoundRect(0f, 0f, w, h, r, r, paint)
                paint.style = Paint.Style.STROKE; paint.color = ui.onAccent; paint.strokeWidth = line * 1.4f
                tick.reset(); tick.moveTo(w * .27f, h * .52f); tick.lineTo(w * .44f, h * .68f); tick.lineTo(w * .74f, h * .35f)
                canvas.drawPath(tick, paint)
            } else {
                paint.style = Paint.Style.FILL; paint.color = ui.colors.card
                canvas.drawRoundRect(0f, 0f, w, h, r, r, paint)
                paint.style = Paint.Style.STROKE; paint.color = ui.colors.accent; paint.strokeWidth = line
                canvas.drawRoundRect(line / 2, line / 2, w - line / 2, h - line / 2, r, r, paint)
            }
        }
    }

    private fun change(changes: Map<String, Boolean>) {
        val real = changes.filter { (f, v) -> (ticked[f] == true) != v }
        if (real.isEmpty()) return
        val wasComplete = day?.let { progress().day(it).complete } ?: progress().week().complete
        real.forEach { (f, v) -> ticked[f] = v }
        write(real)
        val nowComplete = day?.let { progress().day(it).complete } ?: progress().week().complete
        // confetti once, when the day is done (owner: "קונפטי ב־100%")
        if (!wasComplete && nowComplete && day !in celebrated) { celebrated += day; confetti() }
    }

    // ---------- progress ----------

    private fun renderProgress() {
        val p = progress()
        val today = day?.let { p.day(it) } ?: p.week()
        val dayGauge = Gauge(activity, ui, big = true).apply {
            tag = "progress_gauge_day"
            title = day?.let { map.day(it)?.label } ?: activity.getString(R.string.pr_whole_week)
            fraction = today.fraction
        }
        body.addView(card { it.addView(dayGauge, LinearLayout.LayoutParams(-1, -2)) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(10) })
        if (day != null) {
            val week = p.week()
            val weekGauge = Gauge(activity, ui, big = false).apply {
                tag = "progress_gauge_week"
                title = activity.getString(R.string.pr_week)
                fraction = week.fraction
            }
            body.addView(card { it.addView(weekGauge, LinearLayout.LayoutParams(-1, -2)) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(10) })
        }
        // details: by day or by topic
        val details = card { c ->
            val toggle = ui.row().apply { background = ui.rounded(colors.selection, 12f); setPadding(ui.dp(3), ui.dp(3), ui.dp(3), ui.dp(3)) }
            for ((topics, text) in listOf(false to R.string.pr_by_days, true to R.string.pr_by_topics)) {
                val on = topics == byTopics
                toggle.addView(ui.label(activity.getString(text), 14f, if (on) colors.accent else colors.muted, true).apply {
                    gravity = Gravity.CENTER; minimumHeight = ui.dp(34)
                    background = if (on) ui.rounded(colors.card, 10f) else null
                    tag = if (topics) "progress_by_topics" else "progress_by_days"
                    setOnClickListener { byTopics = topics; render() }
                }, LinearLayout.LayoutParams(0, -2, 1f))
            }
            c.addView(toggle)
            if (byTopics) {
                p.topics.filter { it.id in chosen }.forEach { t ->
                    c.addView(barRow(t.label, day?.let { p.topicInDay(t.id, it) } ?: p.topicInWeek(t.id)))
                }
            } else {
                p.days.forEach { d -> c.addView(barRow(d.label, p.day(d.id))) }
            }
        }
        body.addView(details, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(10) })
    }

    private fun barRow(label: String, count: Progress.Count): View = ui.column().apply {
        setPadding(ui.dp(2), ui.dp(12), ui.dp(2), 0)
        val top = ui.row()
        top.addView(ui.label(label, 15f, colors.ink), LinearLayout.LayoutParams(0, -2, 1f))
        addView(top)
        val bar = FrameLayout(activity).apply { background = ui.rounded(colors.selection, 4f) }
        val fill = View(activity).apply { background = ui.rounded(if (count.fraction < Gauge.CALM_FROM) Gauge.PINK else Gauge.CALM, 4f) }
        bar.addView(fill, FrameLayout.LayoutParams(0, -1, Gravity.START))
        bar.post { fill.layoutParams = (fill.layoutParams as FrameLayout.LayoutParams).apply { width = (bar.width * count.fraction).toInt() }; fill.requestLayout() }
        addView(bar, LinearLayout.LayoutParams(-1, ui.dp(8)).apply { topMargin = ui.dp(6) })
    }

    private fun card(fill: (LinearLayout) -> Unit) = ui.column().apply {
        background = ui.rounded(colors.card, 18f)
        setPadding(ui.dp(14), ui.dp(14), ui.dp(14), ui.dp(16))
        fill(this)
    }

    // ---------- "מה אתה לומד?" ----------

    /**
     * Approved (2026-10-14): like the iPhone's settings — a big title, a white rounded group, a switch for each
     * topic, "select all" at the top and "save" at the bottom. Remembered from booklet to booklet; a topic the
     * reader has not met before starts off.
     */
    private fun chooseTopics(first: Boolean) {
        val topics = Progress(map, emptySet()) { false }.topics
        val selected = chosen.intersect(topics.map { it.id }.toSet()).toMutableSet()
        val d = Dialog(activity, if (ui.night) android.R.style.Theme_Material_NoActionBar else android.R.style.Theme_Material_Light_NoActionBar)
        val root = ui.column().apply { background = ui.canvasBack(); setPadding(ui.dp(18), ui.dp(26), ui.dp(18), ui.dp(18)); tag = "study_topics" }
        root.addView(ui.label(activity.getString(R.string.pr_study_title), 30f, ui.onCanvas, true).apply { typeface = ui.heading })
        root.addView(ui.label(activity.getString(R.string.pr_study_note), 14f, ui.onCanvasMuted).apply { setPadding(0, ui.dp(4), 0, ui.dp(12)) })
        val group = ui.column().apply { background = ui.rounded(colors.card, 16f) }
        val switches = mutableListOf<Toggle>()
        val all = textButton(activity.getString(R.string.pr_select_all), ui.onCanvasAccent, "study_all") {
            switches.forEach { it.isChecked = true }
        }
        root.addView(ui.row().apply { gravity = Gravity.END; addView(all) })
        topics.forEachIndexed { i, t ->
            if (i > 0) group.addView(View(activity).apply { setBackgroundColor(colors.border) }, LinearLayout.LayoutParams(-1, 1).apply { marginStart = ui.dp(16) })
            val row = ui.row().apply { setPadding(ui.dp(16), ui.dp(4), ui.dp(12), ui.dp(4)); minimumHeight = ui.dp(54) }
            row.addView(ui.label(t.label, 16.5f, colors.ink), LinearLayout.LayoutParams(0, -2, 1f))
            val sw = Toggle(activity, ui, t.id in selected) { on -> if (on) selected += t.id else selected -= t.id }.apply {
                tag = "study_${t.id}"; contentDescription = t.label
            }
            switches += sw
            row.addView(sw, LinearLayout.LayoutParams(ui.dp(51), ui.dp(31)))
            row.setOnClickListener { sw.toggle() }
            group.addView(row)
        }
        val list = ScrollView(activity).apply { addView(group) }
        root.addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(ui.label(activity.getString(R.string.pr_save), 17f, colors.buttonInk, true).apply {
            gravity = Gravity.CENTER; minimumHeight = ui.dp(54); tag = "study_save"
            background = ui.rounded(colors.button, 16f)
            setOnClickListener {
                // topics of other booklets keep what the reader chose for them
                val others = settings.studyTopics.orEmpty() - topics.map { it.id }.toSet()
                settings.studyTopics = others + selected
                d.dismiss()
                render()
            }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(14) })
        d.setContentView(root)
        d.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        if (first) d.setCancelable(false)
        lastStudy = d
        d.show()
    }

    /** The "what do you learn?" window (for tests). */
    var lastStudy: Dialog? = null
        private set

    // ---------- small parts ----------

    private fun textButton(text: String, color: Int, tagName: String, action: () -> Unit) = ui.label(text, 15f, color, true).apply {
        tag = tagName
        gravity = Gravity.CENTER
        setPadding(ui.dp(12), ui.dp(8), ui.dp(12), ui.dp(8))
        background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x22000000), null, ui.rounded(Color.WHITE, 12f))
        setOnClickListener { action() }
    }

    /**
     * A switch like the iPhone's (the approved sketch), drawn by hand: the system's switch is built from dozens
     * of pictures and opening a list of them is slow on weak phones.
     */
    class Toggle(context: Context, private val ui: Ui, on: Boolean, private val changed: (Boolean) -> Unit) : View(context) {
        var isChecked = on
            set(v) { if (field != v) { field = v; invalidate(); changed(v); sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_VIEW_CLICKED) } }
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        init {
            isClickable = true; isFocusable = true
            setOnClickListener { toggle() }
        }
        fun toggle() { isChecked = !isChecked }
        override fun onInitializeAccessibilityNodeInfo(info: android.view.accessibility.AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(info)
            info.className = android.widget.Switch::class.java.name
            info.isCheckable = true; info.isChecked = isChecked
        }
        override fun onDraw(canvas: Canvas) {
            val h = height.toFloat(); val w = width.toFloat(); val r = h / 2
            paint.color = if (isChecked) Color.parseColor("#34C759") else ui.colors.border
            canvas.drawRoundRect(0f, 0f, w, h, r, r, paint)
            val pad = ui.dp(2).toFloat()
            val cx = if (isChecked) w - r else r
            paint.color = Color.WHITE
            paint.setShadowLayer(pad, 0f, pad / 2, 0x33000000)
            canvas.drawCircle(cx, r, r - pad, paint)
            paint.clearShadowLayer()
        }
    }

    private fun confetti() {
        val view = Confetti(activity, ui)
        overlay.addView(view, FrameLayout.LayoutParams(-1, -1))
        view.play { overlay.removeView(view) }
    }

    /** Confetti once at 100% — the only animation on this screen. */
    private class Confetti(context: Context, private val ui: Ui) : View(context) {
        private val pieces = List(70) { floatArrayOf(Random.nextFloat(), -Random.nextFloat() * 0.3f, 0.6f + Random.nextFloat(), Random.nextFloat() * 360f) }
        private val palette = intArrayOf(Gauge.PINK, Gauge.ORANGE, Gauge.PURPLE, Gauge.CALM, Color.parseColor("#3CC8A0"))
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var t = 0f
        init { isClickable = false; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
        fun play(done: () -> Unit) {
            ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 1700
                addUpdateListener { t = it.animatedValue as Float; invalidate() }
                addListener(object : android.animation.AnimatorListenerAdapter() { override fun onAnimationEnd(animation: android.animation.Animator) = done() })
                start()
            }
        }
        override fun onDraw(canvas: Canvas) {
            pieces.forEachIndexed { i, p ->
                paint.color = palette[i % palette.size]
                paint.alpha = (255 * (1f - t)).toInt().coerceIn(0, 255)
                val x = p[0] * width
                val y = (p[1] + t * p[2]) * height
                canvas.save(); canvas.rotate(p[3] + t * 540f, x, y)
                canvas.drawRect(x - ui.dp(4), y - ui.dp(2), x + ui.dp(4), y + ui.dp(2), paint)
                canvas.restore()
            }
        }
    }

    companion object {
        private const val GEMARA = "gemara"
        /** The booklet's page in points: 467.7 wide, 680.3 tall when upright; the margin under the text. */
        private const val UPRIGHT_WIDTH = 470f
        private const val UPRIGHT_HEIGHT = 680.3f
        private const val UPRIGHT_WIDTH_EXACT = 467.7f
        private const val PAGE_FOOT = 28f
        const val UNDO_MS = 6000L
        private val BAR = Color.parseColor("#F7F5FC")
        private val OFF_INK = Color.parseColor("#4A3F86")
        private val NAVY_TOP = Color.parseColor("#544BA3")
        private val NAVY = Color.parseColor("#4A4196")
        private val NAVY_BOTTOM = Color.parseColor("#352E73")
        /** The white "הנושאים שלי" button keeps its own ink in every theme. */
        private val MY_TOPICS = Color.parseColor("#342C69")
        private val SHADOW = Color.parseColor("#1E1446")
        private val DAY_LETTERS = mapOf("sunday" to "א׳", "monday" to "ב׳", "tuesday" to "ג׳", "wednesday" to "ד׳",
            "thursday" to "ה׳", "friday" to "ו׳", "saturday" to "ש׳")
    }
}
