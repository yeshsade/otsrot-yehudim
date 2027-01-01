// Lean Otzarot reader. License: GPLv3.
package com.yeshsade.otzarot.reader.ui

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.yeshsade.otzarot.reader.data.FramePolicy
import com.github.barteksc.pdfviewer.PDFView
import com.github.barteksc.pdfviewer.util.FitPolicy
import com.shockwave.pdfium.PdfDocument
import com.yeshsade.otzarot.reader.R
import com.yeshsade.otzarot.reader.ReaderApp
import com.yeshsade.otzarot.reader.app
import com.yeshsade.otzarot.reader.data.Doc
import com.yeshsade.otzarot.reader.data.Files
import com.yeshsade.otzarot.reader.data.Identity
import com.yeshsade.otzarot.reader.data.Intake
import com.yeshsade.otzarot.reader.data.SaveState
import com.yeshsade.otzarot.reader.data.UndoStack
import java.io.File
import java.util.concurrent.Executors

/**
 * Reading screen. Marks are saved by themselves into the PDF: ~1.5 s after the last tap, and at once
 * when leaving or going to the background. No save button, no "save?" question.
 *
 * Safety: the engine reads its file lazily, so the screen shows a private snapshot of the document and
 * saves write the real file. The file being displayed is never overwritten under the engine.
 */
class ReaderActivity : AppCompatActivity() {
    private lateinit var ui: Ui
    private lateinit var pdfView: PDFView
    private lateinit var pageTurn: PageTurn
    private lateinit var dayName: DayName
    /** The booklet's hidden map (stage 2), once read; null for a file without one. */
    private var map: com.yeshsade.otzarot.reader.data.ProgressMap? = null
    /** The map's boxes in the file: field name → its widgets (page, annotation), and whether each field is ticked. */
    private var widgets: Map<String, List<Pair<Int, Int>>> = emptyMap()
    private var fieldOf: Map<Long, String> = emptyMap()
    private val ticked = HashMap<String, Boolean>()
    private lateinit var undoButton: ImageButton
    private lateinit var redoButton: ImageButton
    private lateinit var bookmarks: Bookmarks
    private lateinit var header: View
    private lateinit var barTitle: TextView
    private lateinit var barPage: TextView
    private lateinit var toolbar: View
    private lateinit var scrubber: Scrubber
    private lateinit var infoLine: InfoLine
    private lateinit var chrome: Chrome
    /** The target button: today's topics of the booklet (owner, 2026-12-22). */
    private lateinit var todayButton: TodayButton
    /** One column on the whole screen (version 3). */
    lateinit var reading: ColumnReader
        private set
    /** The pages move by themselves to a column: that is not the reader skipping. */
    private var selfMoving = false
    private val sizeSettled = Runnable { if (!isDestroyed && pageCount > 0) { reading.remember(); maybeExplainHold() } }
    private var skip = com.yeshsade.otzarot.reader.data.SkipWatch()
    private val scroll = com.yeshsade.otzarot.reader.data.ScrollWatch()
    private var scrollShown = 0L
    private var dayStarts: Set<Int> = emptySet()
    /** The page the button was looked at for, so a report of the same page twice is one move. */
    private var todayPage = -1
    /** The phone's own bars (measured even while hidden), for the page handle's track. */
    private var statusInset = 0
    private var navInset = 0
    /**
     * While the frame is hidden the phone's bars are hidden too, so a swipe from the top (to pull down the
     * notifications) or from the bottom starts on the page. Such a swipe belongs to the phone, not to the
     * pages: without this the booklet flew back pages every time the notifications were pulled down.
     */
    private var edgeStart: android.graphics.PointF? = null
    private var edgeTop = 0
    private var edgeBottom = 0
    private var edgeSwipe = false
    /** Frame and handle settings this screen was built with; a change rebuilds it. */
    private var builtWith = ""
    private val main = Handler(Looper.getMainLooper())
    private val saveRunnable = Runnable { saveNow() }

    private var doc: Doc? = null
    private var snapshot: File? = null
    private val saveState = SaveState()
    private val undo = UndoStack()
    private var pageCount = 0
    private var failureShown = false

    /**
     * Every change to the open document, and every capture of it for saving, runs here in order — never on
     * the main thread. A capture holds the engine for the whole file (seconds for a big booklet), so a tap
     * on a box is shown at once and applied here when the engine is free; the screen never freezes.
     */
    private val docThread = Executors.newSingleThreadExecutor { r -> Thread(r, "otzarot-doc") }

    /** Guards capturing the document so the screen can't be torn down in the middle of a capture. */
    private val captureLock = Any()
    private var destroyed = false
    @Volatile private var capturedGeneration = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = Ui(this)
        builtWith = layoutSettings()
        buildScreen()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { if (viewPanel?.open == true) viewPanel?.close() else if (!todayButton.close()) leave() }
        })
        rebuilt = savedInstanceState != null
        handle(intent, savedInstanceState?.getString(STATE_DOC))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        rebuilt = false
        saveNow()
        handle(intent, null)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        doc?.let { outState.putString(STATE_DOC, it.id) }
        super.onSaveInstanceState(outState)
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        (application as ReaderApp).windowPolicy.touched(this)
    }

    override fun onResume() {
        super.onResume()
        if (layoutSettings() != builtWith) { recreate(); return }
        infoLine.listen(true)
        // back on the page: a clean screen
        if (viewPanel?.open != true) chrome.start()
    }

    override fun onPause() {
        reading.endWatch()
        infoLine.listen(false)
        chrome.stop()
        super.onPause()
    }

    private fun layoutSettings() = app.settings.run { "$frameMode|$scrubberSide|$scrubberHoldMillis|$scrubberAlways|$scroll|$pages|$columnNext" }

    override fun onStop() {
        if (::pageTurn.isInitialized) pageTurn.release()
        if (saveState.dirty) saveNow()
        super.onStop()
    }

    override fun onDestroy() {
        main.removeCallbacks(saveRunnable)
        main.removeCallbacks(tapHintLater)
        // After the marks still waiting for the engine: a mark made after the last capture must not be lost
        // when the screen closes. The capture runs on the document's thread, in the background (review finding 6:
        // waiting for it here froze the screen for a moment on "back" right after a mark in a big booklet), and
        // only after it is the engine let go. (The view does not let it go by itself when the window closes.)
        val generation = saveState.generation
        val pages = pageCount
        val target = doc
        val view = pdfView
        // the screen stays in the list of open documents until its last marks are queued for saving: a screen
        // opening the same booklet in the meantime waits for that (closing and opening again quickly lost marks)
        fun release() {
            view.release()
            released = true
            if (target != null && app.readers[target.id] === this) app.readers.remove(target.id)
            afterRelease.toList().forEach { it() }
            afterRelease.clear()
        }
        val finished = runCatching {
            docThread.execute {
                synchronized(captureLock) {
                    if (generation != capturedGeneration && pages > 0) {
                        val file = captureLocked(generation)
                        if (target != null && file != null) app.saves.execute { write(target, file) }
                    }
                    destroyed = true
                }
                // the last capture's write is queued on the saves' thread now; the screen taking over loads after it
                main.post { release() }
            }
            docThread.shutdown()
        }.isSuccess
        if (!finished) release()
        super.onDestroy()
    }

    // ---------- screen ----------

    private fun buildScreen() {
        val settings = app.settings
        val root = ui.column().apply { setBackgroundColor(ui.colors.canvas) }
        // On the left ☰ and the arrow; on the right undo and redo, outside the menu (owner, 2026-10-17/18:
        // "not in such a crude design" — "but delicate"): quiet arrows, dimmed while there is nothing to do.
        val (header, left, extras) = ui.menuBar(this) { openMenu() }
        // the arrow where the moon was: the page modes and the size (owner, 2026-12-24)
        lateinit var arrow: View
        arrow = ui.arrowButton { openView(arrow) }
        left.addView(arrow)
        if (ViewPanel.wasOpen(this)) arrow.post { if (!isDestroyed) openView(arrow) }
        this.header = header
        undoButton = ui.quietButton(R.drawable.ic_undo, getString(R.string.reader_undo)) { undoLast() }.apply { tag = "undo" }
        redoButton = ui.quietButton(R.drawable.ic_redo, getString(R.string.reader_redo)) { redoLast() }.apply { tag = "redo" }
        extras.addView(undoButton)
        extras.addView(redoButton)
        updateUndoButtons()
        // the booklet's name in the middle, and under it the page (owner, 2026-10-22: "התכוונתי לכפתורים" —
        // the empty bar of 18.10 meant no buttons, not no name). A long name is cut with "…".
        val titles = ui.column().apply {
            gravity = Gravity.CENTER
            layoutDirection = View.LAYOUT_DIRECTION_LOCALE
            setPadding(ui.dp(4), 0, ui.dp(4), 0)
        }
        barTitle = ui.label("", 16f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; tag = "bar_title"
            textDirection = View.TEXT_DIRECTION_LOCALE
        }
        barPage = ui.label("", 12f, 0xC0FFFFFF.toInt()).apply {
            gravity = Gravity.CENTER; maxLines = 1; tag = "bar_page"; visibility = View.GONE
        }
        titles.addView(barTitle, LinearLayout.LayoutParams(-1, -2))
        titles.addView(barPage, LinearLayout.LayoutParams(-1, -2))
        header.removeViewAt(1)
        header.addView(titles, 1, LinearLayout.LayoutParams(0, -2, 1f))
        header.elevation = ui.dp(4).toFloat()

        // The frame can hide: then the top bar floats over the page, so hiding it never resizes (and moves) the page.
        val hides = FramePolicy.canHide(settings.frameMode)
        if (!hides) root.addView(header)

        val body = FrameLayout(this)
        frame = body
        pdfView = PDFView(this, null).apply {
            setBackgroundColor(ui.colors.canvas)
            // two-finger zoom reaches 20 times the whole page, like Xodo (measured from the owner's screenshots,
            // 2026-10-19); a double tap still has one step and then back to the whole page
            maxZoom = MAX_ZOOM
        }
        body.addView(pdfView, FrameLayout.LayoutParams(-1, -1))
        pageTurn = PageTurn(body, pdfView, { if (settings.singlePage) settings.pageTurn else "slide" },
            horizontal = settings.scrollHorizontal, rtl = ui.rtl(settings.language))
        bookmarks = Bookmarks(this, pdfView, ui, settings, app.quick) { step ->
            undo.push(step)
            marked()
        }
        // always in the middle of the screen; the setting turns it off (owner, 2026-10-25: "במרכז")
        dayName = DayName(pdfView, Fonts.heading(this), ui.night).apply {
            allowed = { settings.dayNamePlace != "off" }
            place = { settings.dayNamePlace }
            topInset = { maxOf(statusInset, runCatching { infoLine.bottom }.getOrDefault(0)) + ui.dp(6) }
            bottomInset = { navInset + runCatching { toolbar.height }.getOrDefault(0) + ui.dp(28) }
        }
        val tint = PaperTint(pdfView).apply { mode = { settings.readingMode } }
        pdfView.setOverlayDrawer { canvas -> tint.draw(canvas); bookmarks.draw(canvas); dayName.draw(canvas) }
        body.addView(Bookmarks.TouchLayer(this, bookmarks), FrameLayout.LayoutParams(-1, -1))

        val toolbar = toolbar()
        this.toolbar = toolbar
        scrubber = Scrubber(this, ui, settings.scrubberSide, horizontal = settings.scrollHorizontal,
            holdMillis = settings.scrubberHoldMillis,
            // the handle runs the whole height the page has: under the top bar only while the bar is up, and
            // past the toolbar (which sits in the middle, not at the edge) — "it doesn't go down to the end"
            topInset = { if (hides && (!::chrome.isInitialized || chrome.shown)) header.height else if (hides) statusInset else 0 },
            bottomInset = {
                if (settings.scrollHorizontal) toolbar.height + (toolbar.layoutParams as FrameLayout.LayoutParams).bottomMargin
                else navInset
            },
            listener = object : Scrubber.Listener {
                override fun scrubTo(fraction: Float): String {
                    pdfView.setPositionOffset(fraction, false)
                    val page = if (pageCount > 0) pdfView.currentPage else 0
                    return getString(R.string.reader_page, page + 1, pageCount)
                }
                override fun scrubStarted() { scrubbing = true; chrome.hold(); todayButton.show(TodayButton.SKIP_MS) }
                override fun scrubEnded() { scrubbing = false; chrome.used() }
            })
        body.addView(scrubber, FrameLayout.LayoutParams(-1, -1))
        if (hides) body.addView(header, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        body.addView(toolbar, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = ui.dp(14)
        })
        // on the side the page handle is not on
        val targetLeft = settings.scrollHorizontal || settings.scrubberSide != "left"
        todayButton = TodayButton(this, ui, onLeft = targetLeft, listener = object : TodayButton.Listener {
            override fun topics() = todayTopics()
            override fun current() = parsedMap?.pageInfo(pdfView.currentPage)?.topicId
            override fun go(entry: com.yeshsade.otzarot.reader.data.DayTopics.Entry) = goToTopic(entry)
            override fun menu(button: View) = openStudy(button, right = !targetLeft)
            override fun held() = ::chrome.isInitialized && chrome.buttons
            override fun opened() = chrome.hold()
            override fun closed() = chrome.used()
            // above the reading bar, and above the bubbles that show over it
            override fun bottomInset() = navInset + toolbar.height + ui.dp(14) + ui.dp(76)
            override fun topInset() = if (hides && chrome.shown) header.height else if (hides) maxOf(statusInset, infoLine.bottom) else 0
        })
        body.addView(todayButton, FrameLayout.LayoutParams(-1, -1))
        reading = ColumnReader(this, ui, pdfView, settings, object : ColumnReader.Host {
            override fun topic(page: Int) = parsedMap?.pageInfo(page)?.takeIf { it.dayId != null }?.topicId
            // above the reading bar while it shows, and above a bubble
            override fun bottomInset() = (if (!::chrome.isInitialized || chrome.shown) navInset + toolbar.height + ui.dp(28) else navInset + ui.dp(28)) +
                (offer?.let { ui.dp(66) } ?: 0)
            override fun topInset() = if (hides && chrome.shown) header.height else if (hides) maxOf(statusInset, infoLine.bottom) else 0
            override fun buttons() = ::chrome.isInitialized && chrome.buttons
            override fun used() = chrome.hide()
            override fun moving() { scroll.reset(); selfMoving = true }
            override fun moved(page: Int) { todayPage = page; skip.reset(page); scroll.reset(); selfMoving = false }
            override fun onward(topicId: String, dayId: String?): ColumnReader.Onward? {
                val m = parsedMap ?: return null
                val order = m.topics.sortedBy { it.order }
                val at = order.indexOfFirst { it.id == topicId }.takeIf { it >= 0 } ?: return null
                for (t in order.drop(at + 1)) {
                    val first = m.pages.filter { it.topicId == t.id && it.dayId == dayId && it.weekOffset == 0 }.minByOrNull { it.page } ?: continue
                    return ColumnReader.Onward(t.label, t.id, first.page, reading.columns?.first(t.id, dayId))
                }
                return null
            }
        })
        body.addView(reading.button, reading.buttonParams)
        pdfView.addOnLayoutChangeListener { _, l, _, r, _, ol, _, or, _ -> if (or > ol && r - l != or - ol) pdfView.post { if (!isDestroyed) reading.resized() } }
        infoLine = InfoLine(this, settings)
        body.addView(infoLine, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        root.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))

        if (hides) installFloating(root, header, toolbar) else ui.install(this, root, header)
        chrome = Chrome(window, root, top = header, bottom = toolbar,
            faders = if (settings.scrubberAlways) emptyList() else listOf(scrubber), info = infoLine, settings = settings)
        chrome.changed = { readOn = 0f; readAt = Float.NaN; scrubber.invalidate(); reading.follow(); todayButton.follow() }
        scrubber.frameShown = { settings.scrubberAlways || chrome.shown }
        chrome.start()
        // a dark page built the screen anew, chosen from the target button: its choices are open again
        if (ViewPanel.studyWasOpen(this)) main.post { if (!isDestroyed) { chrome.tapped(); todayButton.findViewWithTag<View>("today_button")?.let { openStudy(it, right = !targetLeft) } } }
    }
    private var scrubbing = false
    /** How far the page moved since the buttons came up, in pixels. */
    private var readOn = 0f
    private var readAt = Float.NaN

    /**
     * Window insets when the frame can hide. Uses the phone's bars' size even while they are hidden, so the
     * layout stays the same when they come and go (the page never jumps).
     */
    private var infoCutout: Pair<Int, List<android.graphics.Rect>> = 0 to emptyList()

    /**
     * The thin line at the top of the screen (owner, 2026-12-02): with a camera in the middle of the top edge — most
     * phones — the line starts at the very top and the camera sits between its two sides; with a camera in a corner
     * the line goes under it, as before, so the camera never covers the time or the page.
     */
    private fun placeInfoLine() {
        if (!::infoLine.isInitialized) return
        val width = window.decorView.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        val (top, rects) = infoCutout
        val atTop = rects.filter { it.top <= 0 && it.bottom > 0 }
        val middle = top > 0 && atTop.isNotEmpty() && atTop.all { it.left >= width * .3f && it.right <= width * .7f }
        val side = if (middle) minOf(atTop.minOf { it.left }, width - atTop.maxOf { it.right }) else 0
        val lp = infoLine.layoutParams as FrameLayout.LayoutParams
        if (middle && side > ui.dp(80)) {
            lp.topMargin = 0
            infoLine.aroundCamera(top, side)
        } else {
            lp.topMargin = top
            infoLine.aroundCamera(0, 0)
        }
        infoLine.requestLayout()
    }

    private fun installFloating(root: LinearLayout, header: View, toolbar: View) {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.systemBars())
            val cutout = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
            header.setPadding(header.paddingLeft, bars.top + ui.dp(8), header.paddingRight, header.paddingBottom)
            root.setPadding(bars.left, 0, bars.right, 0)
            (toolbar.layoutParams as FrameLayout.LayoutParams).bottomMargin = ui.dp(14) + bars.bottom
            statusInset = bars.top
            navInset = bars.bottom
            val gestures = insets.getInsets(WindowInsetsCompat.Type.systemGestures())
            edgeTop = maxOf(bars.top, gestures.top, ui.dp(24))
            edgeBottom = maxOf(bars.bottom, gestures.bottom, ui.dp(20))
            toolbar.requestLayout()
            infoCutout = cutout.top to (insets.displayCutout?.boundingRects ?: emptyList())
            placeInfoLine()
            insets
        }
        root.addOnLayoutChangeListener { _, l, _, r, _, ol, _, or, _ -> if (r - l != or - ol) root.post { placeInfoLine() } }
        setContentView(root)
        // the phone's own top line shows the header's own colours, gradient and all, never one flat colour over it
        // (owner, 2026-12-25 "ברור"; 2026-12-27: a band showed in every look)
        @Suppress("DEPRECATION")
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        WindowCompat.getInsetsController(window, root).isAppearanceLightStatusBars = ui.headerInk != android.graphics.Color.WHITE
        WindowCompat.getInsetsController(window, root).isAppearanceLightNavigationBars = !ui.night
        ViewCompat.requestApplyInsets(root)
    }

    /** Touching the top bar, the toolbar or the handle keeps the frame up for its full time again. */
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN && ::pageTurn.isInitialized) pageTurn.finish()
        if (event.actionMasked == MotionEvent.ACTION_DOWN && ::reading.isInitialized) reading.stop()
        // the day's name at every touch, if that is what the reader chose (owner, 2026-10-27)
        if (event.actionMasked == MotionEvent.ACTION_DOWN && ::dayName.isInitialized && app.settings.dayNameWhen == "touch") dayName.touched()
        if (event.actionMasked == MotionEvent.ACTION_DOWN && ::chrome.isInitialized) {
            edgeSwipe = false
            edgeStart = if (!chrome.shown && FramePolicy.canHide(app.settings.frameMode) && fromPhoneEdge(event))
                android.graphics.PointF(event.rawX, event.rawY) else null
            if (chrome.shown && (inside(header, event) || inside(toolbar, event))) chrome.used()
        }
        // A drag that starts at the top or bottom edge belongs to the phone (its notifications, its home gesture):
        // the pages don't move. But a tap there is the reader's — a booklet's "העמוד הבא" often sits right at the
        // top of the page (owner, 2026-10-20: the buttons "felt strange").
        val start = edgeStart
        if (!edgeSwipe && start != null && event.actionMasked == MotionEvent.ACTION_MOVE &&
            kotlin.math.hypot(event.rawX - start.x, event.rawY - start.y) > android.view.ViewConfiguration.get(this).scaledTouchSlop) {
            edgeSwipe = true
            val cancel = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
            super.dispatchTouchEvent(cancel)
            cancel.recycle()
        }
        if (edgeSwipe) {
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) { edgeSwipe = false; edgeStart = null }
            return true
        }
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) edgeStart = null
        // a long touch on a column spreads it over the screen; three taps, which did it before, explain that
        if (::reading.isInitialized) {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) { swallow = false; hint?.leave() }
            if (swallow) return true
            if (pageCount > 0 && viewPanel?.open != true && !todayButton.open) {
                if (event.actionMasked == MotionEvent.ACTION_DOWN) { heldX = event.x; heldY = event.y }
                reading.watch(event, allowed = { reading.columns != null && onPage(event) }) { heldAt(heldX, heldY) }
                if (reading.thirdTap(event) && onPage(event) && reading.columns?.at(pdfView.currentPage, 0f) != null) {
                    cancelTouch(event.x, event.y)
                    explainHold()
                    return true
                }
            } else reading.endWatch()
        }
        return super.dispatchTouchEvent(event)
    }

    /**
     * The touch is measured inside this window, not on the whole screen: in a split screen the window starts in the
     * middle of the screen, and every touch in the lower window counted as "from the phone's bottom edge" — the pages
     * would not move at all (owner, 2026-11-28).
     */
    private fun fromPhoneEdge(event: MotionEvent): Boolean {
        val decor = window.decorView
        val height = decor.height
        if (height <= 0) return false
        // a window in a split screen may not reach the phone's top or bottom: no phone pull starts at that side
        val at = IntArray(2); decor.getLocationOnScreen(at)
        val screen = android.graphics.Point().also { @Suppress("DEPRECATION") windowManager.defaultDisplay.getRealSize(it) }
        val atTop = at[1] <= ui.dp(2)
        val atBottom = at[1] + height >= screen.y - ui.dp(2)
        return (atTop && event.y < edgeTop) || (atBottom && event.y > height - edgeBottom)
    }

    private var swallow = false
    private var heldX = 0f
    private var heldY = 0f

    /** The finger's touch ends here for the views; what is left of it does nothing. */
    private fun cancelTouch(x: Float, y: Float) {
        val now = android.os.SystemClock.uptimeMillis()
        val cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, x, y, 0)
        super.dispatchTouchEvent(cancel)
        cancel.recycle()
    }

    /** A long touch on the page: its column over the whole screen (owner, 2026-12-29). */
    private fun heldAt(x: Float, y: Float) {
        if (isDestroyed || edgeSwipe || viewPanel?.open == true || todayButton.open) return
        val at = IntArray(2); pdfView.getLocationInWindow(at)
        cancelTouch(x, y)
        swallow = true
        when (reading.held(x - at[0], y - at[1])) {
            ColumnReader.Held.FITTED -> { app.settings.holdDone = true; pdfView.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS) }
            ColumnReader.Held.ALREADY -> app.settings.holdDone = true
            ColumnReader.Held.NO_COLUMNS -> showOffer(getString(R.string.column_none), emptyList(), SOON_MS, "offer_column_none")
            ColumnReader.Held.NOTHING -> {}
        }
    }

    // ---------- the two explanations on the page (owner, 2026-12-31) ----------

    /** The explanation on the page now (also for tests). */
    var hint: Hint? = null
        private set
    private var holdExplained = false
    private val tapHintLater = Runnable { explainTap() }

    private fun quiet() = !isDestroyed && pageCount > 0 && hint?.shown != true && viewPanel?.open != true && !todayButton.open &&
        lastProgress?.shown?.isShowing != true && hasWindowFocus()

    private fun explainHold() {
        hint?.leave()
        hint = Hint(this, ui, getString(R.string.hint_hold), long = true).also { it.tag = "hint_hold"; it.show(frame) }
    }

    /** At the opening of a booklet, on its first page that has columns, until the reader did it once (three times at the most). */
    private fun maybeExplainHold() {
        val s = app.settings
        if (holdExplained || rebuilt || s.holdDone || s.holdHints >= 3 || !quiet() || chrome.buttons) return
        if (reading.current != null || reading.columns?.on(pdfView.currentPage).isNullOrEmpty()) return
        holdExplained = true
        s.holdHints++
        explainHold()
    }

    /** Once, when the target button that showed at the opening has gone and the reader has never tapped the page. */
    private fun explainTap() {
        val s = app.settings
        if (isDestroyed || s.tapDone) return
        if (!quiet() || chrome.buttons || todayButton.shown || parsedMap == null && mapState == MapState.LOADING) { main.postDelayed(tapHintLater, 1500); return }
        s.tapDone = true
        hint = Hint(this, ui, getString(R.string.hint_tap), long = false).also { it.tag = "hint_tap"; it.show(frame) }
    }

    /** Not on a bar, a button, the handle, a bookmark or a bubble. */
    private fun onPage(event: MotionEvent) = IntArray(2).let { at ->
        // both lie exactly over the pages
        pdfView.getLocationInWindow(at); val x = event.x - at[0]; val y = event.y - at[1]
        bookmarks.hit(x, y) == null && !scrubber.holds(x, y)
    } && listOfNotNull(if (chrome.shown) header else null, if (chrome.shown) toolbar else null, offer,
        reading.button, todayButton.findViewWithTag("today_button")).none { inside(it, event) }

    private fun inside(view: View, event: MotionEvent): Boolean {
        if (view.visibility != View.VISIBLE) return false
        val at = IntArray(2); view.getLocationOnScreen(at)
        return event.rawX >= at[0] && event.rawX < at[0] + view.width && event.rawY >= at[1] && event.rawY < at[1] + view.height
    }

    /** Floating reading bar. Reading and bookmarks work; the marker and pen come next. */
    private fun toolbar(): View {
        val bar = ui.row().apply {
            background = ui.rounded(ui.colors.card, 26f, border = ui.colors.border)
            elevation = ui.dp(6).toFloat()
            setPadding(ui.dp(8), ui.dp(6), ui.dp(8), ui.dp(6))
        }
        class Tool(val icon: Int, val label: Int, val selected: Boolean, val enabled: Boolean,
                   val tap: (() -> Unit)? = null, val hold: (() -> Unit)? = null)
        listOf(
            Tool(R.drawable.ic_book, R.string.tool_read, selected = true, enabled = true),
            // not built yet: a tap says so in a bubble (owner, 2026-12-16: "שייכתב בבועה. \"בבניה\"")
            Tool(R.drawable.ic_marker, R.string.tool_marker, selected = false, enabled = false, tap = { comingSoon() }),
            Tool(R.drawable.ic_pen, R.string.tool_pen, selected = false, enabled = false, tap = { comingSoon() }),
            Tool(R.drawable.ic_bookmark, R.string.tool_bookmark, selected = false, enabled = true,
                tap = { addBookmark() }, hold = { bookmarks.showList(); Unit }),
            // owner, 2026-10-21: "התקדמות", a small live gauge with today's percentage ("שעון קטן חי")
            Tool(R.drawable.ic_gauge, R.string.tool_progress, selected = false, enabled = true,
                tap = { openProgress(ProgressScreen.Tab.MARK) }),
        ).forEach { tool ->
            val ink = when {
                tool.selected -> ui.colors.accent
                else -> ui.colors.ink
            }
            val item = ui.column().apply {
                gravity = Gravity.CENTER
                setPadding(ui.dp(8), ui.dp(6), ui.dp(8), ui.dp(6))
                minimumWidth = ui.dp(62)
                if (tool.label == R.string.tool_progress) tag = "tool_progress"
                if (tool.selected) background = ui.rounded(ui.colors.selection, 18f)
                alpha = if (tool.enabled) 1f else .4f
                contentDescription = getString(tool.label)
                tool.tap?.let { action -> setOnClickListener { action() } }
                tool.hold?.let { action -> setOnLongClickListener { action(); true } }
            }
            val icon = ImageView(this).apply {
                setImageResource(tool.icon)
                imageTintList = ColorStateList.valueOf(if (tool.enabled) ink else ui.colors.muted)
            }
            if (tool.label == R.string.tool_progress) {
                // the plain icon until the booklet's boxes are known, then the gauge in its place
                val box = FrameLayout(this)
                box.addView(icon, FrameLayout.LayoutParams(ui.dp(24), ui.dp(24), Gravity.CENTER))
                val gauge = Gauge(this, ui, big = false).apply { mini = true; miniNumber = true; visibility = View.GONE; tag = "tool_progress_gauge" }
                box.addView(gauge, FrameLayout.LayoutParams(ui.dp(30), ui.dp(26), Gravity.CENTER))
                toolbarGauge = gauge; toolbarGaugeIcon = icon
                item.addView(box, LinearLayout.LayoutParams(ui.dp(30), ui.dp(26)))
            } else item.addView(icon, LinearLayout.LayoutParams(ui.dp(24), ui.dp(24)))
            item.addView(ui.label(getString(tool.label), 12f, if (tool.enabled) ink else ui.colors.muted).apply {
                gravity = Gravity.CENTER
                maxLines = 1
            }, LinearLayout.LayoutParams(-2, -2))
            bar.addView(item, LinearLayout.LayoutParams(-2, -2))
        }
        return bar
    }

    /** The panel of the arrow (also for tests). */
    var viewPanel: ViewPanel? = null
        private set

    private fun openView(arrow: View) {
        viewPanel?.takeIf { it.open }?.let { it.close(); return }
        chrome.show(); chrome.hold()
        viewPanel = ViewPanel.forReader(this, ui, arrow, closed = { chrome.used() }, rebuild = { saveNow(); recreate() })
    }

    /** The target button: what belongs to studying (owner, 2026-12-27). In a file that is no booklet, only the size and the paper. */
    private fun openStudy(button: View, right: Boolean) {
        viewPanel?.takeIf { it.open }?.let { it.close(); return }
        // the booklet's map is read a moment after its pages: wait for it, so its topics are not missing
        if ((pageCount == 0 || mapState == MapState.LOADING && parsedMap == null) && viewWaits < 25) {
            viewWaits++; main.postDelayed({ if (!isDestroyed) openStudy(button, right) }, 100); return
        }
        viewWaits = 0
        chrome.hold(); todayButton.hold()
        viewPanel = ViewPanel.forStudy(this, ui, button, right,
            topics = if (todayTopics() == null) null else ({ todayButton.openList() }),
            zoom = object : ViewPanel.Zoom {
                override val now get() = pdfView.zoom
                override val max get() = pdfView.maxZoom
                override fun to(zoom: Float) = pdfView.zoomWithAnimation(zoom)
            },
            // to a clean screen first, so the column takes its place under nothing
            fit = reading.offer()?.let { f -> ViewPanel.Fit(f.on, f.can) { chrome.hide(); f.tap() } },
            closed = { chrome.used(); todayButton.letGo() },
            refused = { showOffer(getString(R.string.column_none), emptyList(), SOON_MS, "offer_column_none") }) { mode -> choosePage(mode) }
    }
    private var viewWaits = 0

    /** Between light papers only the page changes, at once; to or from a dark one the bars change too, so the screen is built anew. */
    private fun choosePage(mode: com.yeshsade.otzarot.reader.data.PageMode) {
        val settings = app.settings
        val before = settings.readingMode
        if (mode == before) return
        val night = settings.night
        settings.readingMode = mode
        if (!mode.dark && !before.dark) { pdfView.invalidate(); return }
        saveNow()
        ViewPanel.keepStudyOpen(this)
        if (settings.night != night) ReaderApp.applyTheme(settings) else recreate()
    }

    private fun comingSoon() = showOffer(getString(R.string.reader_soon), emptyList(), SOON_MS, "offer_soon")

    // ---------- opening ----------

    private fun handle(intent: Intent, restoredId: String?) {
        val library = app.library
        val id = restoredId ?: intent.getStringExtra(EXTRA_DOC)
        if (id != null) {
            library.get(id)?.let { show(it); return }
        }
        val uri = incomingUri(intent) ?: run { finish(); return }
        val from = referrer
        app.io.execute {
            val opened = runCatching { Intake(this, library, app.settings).open(uri, from) }.getOrNull()
            main.post {
                if (isFinishing || isDestroyed) return@post
                if (opened == null) openFailed() else show(opened)
            }
        }
    }

    /**
     * The file can't be shown (empty, broken, locked with a password...): say so, and close the screen after the
     * notice has been read, instead of leaving an empty screen (security review, 2026-11-04).
     */
    private fun openFailed() {
        if (isFinishing || isDestroyed) return
        Messages.notice(this, getString(R.string.open_failed))
        main.postDelayed({ if (!isDestroyed) finish() }, 3000)
    }

    @Suppress("DEPRECATION")
    private fun incomingUri(intent: Intent): Uri? = when (intent.action) {
        Intent.ACTION_VIEW -> intent.data
        Intent.ACTION_SEND -> if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            else intent.getParcelableExtra(Intent.EXTRA_STREAM)
        else -> intent.data
    }?.takeUnless { ownPrivateFile(it) }

    /**
     * Another app may name a file inside this app's own private folder (the list, the working copies): that is
     * never a PDF someone shares, and opening it could let marks be written over the app's own files (security
     * review, 2026-11-04).
     */
    private fun ownPrivateFile(uri: Uri): Boolean {
        if (uri.scheme != "file") return false
        val path = uri.path ?: return true
        return runCatching {
            val file = File(path).canonicalPath
            val own = listOfNotNull(applicationInfo.dataDir, filesDir.parent, cacheDir.parent)
                .map { File(it).canonicalPath + File.separator }
            own.any { file.startsWith(it) }
        }.getOrDefault(true)
    }

    private fun show(target: Doc) {
        if (doc?.id == target.id && pageCount > 0) return
        doc = target
        barTitle.text = target.name
        readingDay = null
        offered = false
        offer?.let { frame.removeView(it) }; offer = null
        bookmarks.clear()
        reading.columns = null
        hint?.leave(); holdExplained = false
        todayButton.gone(); dayStarts = emptySet(); todayPage = -1; scroll.reset()
        // where every swipe is a page, one page is reading and two at once are not
        skip = com.yeshsade.otzarot.reader.data.SkipWatch(pages = if (app.settings.singlePage) 2 else 3)
        // undo and redo belong to the document they were made in
        undo.clear()
        updateUndoButtons()
        // The document is held by one screen at a time: an older screen showing it saves, closes, and only
        // then is it loaded here (owner's review finding, 2026-10-19).
        claim(target) { load(target) }
    }

    private fun load(target: Doc) {
        if (isFinishing || isDestroyed || doc?.id != target.id) return
        // On the saves' thread: a save of this document still running from a moment ago finishes first (so the
        // copy has its marks), but opening never waits behind scans of the device.
        app.saves.execute {
            // a save that was cut off last time (the phone died in the middle) is finished first
            runCatching {
                val last = (app.library.get(target.id) ?: target).identity
                Files.finishPending(this, Uri.parse(target.uri), target.id, last)?.let { done ->
                    app.library.update(target.id) { it.copy(identity = done) }
                }
            }
            val file = snapshotFile(target)
            val ok = runCatching { prepareSnapshot(target, Uri.parse(target.uri), file); true }.getOrDefault(false)
            main.post {
                if (isFinishing || isDestroyed) return@post
                if (!ok) { openFailed(); return@post }
                snapshot = file
                display(target, file)
            }
        }
    }

    /** Takes [target] for this screen. When another screen holds it, that screen hands it over first. */
    private fun claim(target: Doc, then: () -> Unit) {
        val readers = app.readers
        readers.entries.removeAll { it.value === this && it.key != target.id }
        val previous = readers[target.id]
        readers[target.id] = this
        if (previous == null || previous === this || previous.released) { then(); return }
        var started = false
        val go = { if (!started) { started = true; then() } }
        previous.handOff(go)
        // never wait for ever: a screen that does not close within this time loses the document anyway
        main.postDelayed(go, HANDOFF_WAIT_MS)
    }

    /** Another screen opens this document: close, and say when its last marks are queued for saving. */
    private var released = false
    private val afterRelease = mutableListOf<() -> Unit>()

    fun handOff(done: () -> Unit) {
        if (released) { done(); return }
        afterRelease += done
        if (!isFinishing && !isDestroyed) finish()
    }

    /**
     * The private copy the screen shows. It is not copied again when it is known to match the document:
     * a file on the device whose size and time did not change, or the app's own working copy whose content
     * is what the app last saved. After a save the saved capture itself becomes this copy, so opening the
     * booklet again never copies it (copying a big booklet on every opening is what made opening slow).
     */
    private fun prepareSnapshot(target: Doc, source: Uri, file: File) {
        val stamp = File(file.path + ".stamp")
        val now = currentStamp(target, source)
        if (now != null && file.isFile && runCatching { stamp.readText() }.getOrNull() == now) return
        stamp.delete()
        val partial = File(file.path + ".part")
        contentResolver.openInputStream(source)!!.use { input -> partial.outputStream().use { input.copyTo(it) } }
        if (!partial.renameTo(file)) { file.delete(); check(partial.renameTo(file)) }
        if (now != null) stamp.writeText(now)
    }

    private fun snapshotFile(target: Doc) = File(File(cacheDir, "open").apply { mkdirs() }, target.id + ".pdf")

    /**
     * What the document is now, cheaply, to tell whether the private copy still matches it; null when it
     * can't be told without reading the whole file (then the copy is always refreshed).
     * - a file on the device: its size and time;
     * - the app's own working copy (only the app writes it): the content identity the app last saved,
     *   checked against the file's current size.
     */
    private fun currentStamp(target: Doc, source: Uri): String? {
        if (source.scheme == "file") {
            return File(source.path ?: return null).takeIf { it.isFile }?.let { "${it.length()}:${it.lastModified()}" }
        }
        if (target.kind != Doc.Kind.COPY) return null
        val identity = (app.library.get(target.id) ?: target).identity.ifEmpty { return null }
        val size = runCatching {
            contentResolver.query(source, arrayOf(android.provider.OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null
            }
        }.getOrNull() ?: return null
        return if (identity.startsWith("s1-$size-")) "copy:$identity" else null
    }

    /**
     * After a verified save: the capture is exactly what the document now holds, so it becomes the private
     * copy for the next opening (instead of being deleted and the booklet copied again). The screen keeps
     * reading the file it opened — renaming over it doesn't change what the engine has open.
     */
    private fun adoptAsSnapshot(target: Doc, source: Uri, capture: File, identity: String): Boolean {
        val file = snapshotFile(target)
        val stamp = File(file.path + ".stamp")
        stamp.delete()
        if (!capture.renameTo(file)) return false
        val now = if (source.scheme == "file") currentStamp(target, source)
            else if (target.kind == Doc.Kind.COPY) "copy:$identity" else null
        if (now != null) runCatching { stamp.writeText(now) }
        return true
    }

    private fun display(target: Doc, file: File) {
        val settings = app.settings
        val startPage = if (settings.resume == "last") target.page else 0
        settings.readingMode.takeIf { it.dark }?.let { pdfView.setNightColors(it.paper, it.ink) }
        pdfView.fromFile(file)
            .defaultPage(startPage)
            .swipeHorizontal(settings.scroll == "horizontal")
            .horizontalReadingDirectionRtl(ui.rtl(settings.language))
            .pageFitPolicy(FitPolicy.BOTH) // the whole page is visible on opening (owner's decision)
            .fitEachPage(true)
            .nightMode(settings.readingMode.dark)
            .enableAnnotationRendering(true)
            .enableDoubleTap(true)
            .spacing(8)
            // "עמוד אחד": every page fills one screen and a swipe brings exactly the next one, like a book.
            // "גלילה רציפה": the free feed the reader always had.
            .autoSpacing(settings.singlePage)
            .pageSnap(settings.singlePage)
            .pageFling(settings.singlePage)
            .onTap { event -> tap(event) }
            .onPageScroll { _, offset ->
                scrubber.follow(offset); scrubber.pagesMoved()
                readingOn()
                pagesScrolled()
                reading.follow()
                main.removeCallbacks(sizeSettled); main.postDelayed(sizeSettled, 500)
                // a new day in the middle of the screen: its name shows, and the bars say it
                val now = dayName.moved()
                if (now != barDay) showPage(pdfView.currentPage)
            }
            .onLoad { pages ->
                pageCount = pages
                readMap(target)
                showPage(pdfView.currentPage)
                bookmarks.load(pages)
                main.removeCallbacks(tapHintLater)
                if (!app.settings.tapDone) main.postDelayed(tapHintLater, TAP_HINT_MS)
                app.io.execute { app.library.update(target.id) { it.copy(pages = pages, lastOpened = System.currentTimeMillis()) } }
            }
            .onPageChange { page, pages ->
                pageCount = pages
                // a jump reports the move before the new page: the day is looked at again now
                dayName.moved()
                pageMoved(page)
                showPage(page)
                app.io.execute { app.library.update(target.id) { it.copy(page = page) } }
            }
            .onError { openFailed() }
            // let go of the engine only after the last capture (see onDestroy), not when the window closes
            .autoReleasingWhenDetachedFromWindow(false)
            .load()
    }

    /**
     * Reads the booklet's hidden map, on the document's thread (the engine is not shared between threads), and
     * hands it to what uses it. A file without a map, or with one that can't be trusted, simply has none.
     */
    private fun readMap(target: Doc) {
        map = null
        parsedMap = null
        mapState = MapState.LOADING
        dayName.map = null
        widgets = emptyMap(); fieldOf = emptyMap(); ticked.clear()
        refreshProgressViews()
        val generation = ++mapGeneration
        val cacheKey = com.yeshsade.otzarot.reader.data.ProgressCache.keyOf(snapshot)
        runCatching {
            docThread.execute {
                docIndex = null; docWidgets = emptyMap(); docTicked.clear(); docMarks.clear(); docMapHash = null
                val bytes = runCatching { pdfView.getAttachment(com.yeshsade.otzarot.reader.data.ProgressMap.FILE_NAME) }.getOrNull()
                val parsed = bytes?.let { com.yeshsade.otzarot.reader.data.ProgressMap.parse(String(it, Charsets.UTF_8)) }
                val read = (parsed as? com.yeshsade.otzarot.reader.data.ProgressMap.Result.Ok)?.map
                if (read == null || bytes == null) { noMap(target, generation); return@execute }
                val mapHash = com.yeshsade.otzarot.reader.data.ProgressCache.hash(bytes)
                docMapHash = mapHash
                // the day's name needs only which page is which day, and the screen can open (with "קורא…")
                main.post {
                    if (isDestroyed || doc?.id != target.id || generation != mapGeneration) return@post
                    dayName.map = read
                    parsedMap = read
                    reading.columns = com.yeshsade.otzarot.reader.data.Columns(read)
                    dayStarts = com.yeshsade.otzarot.reader.data.DayTopics.dayStarts(read)
                    val (y, mo, d) = com.yeshsade.otzarot.reader.data.OpenDay.today()
                    showTodayWhenReady(target, first = app.settings.firstOpeningToday(target.id, "$y-$mo-$d"))
                    dayName.moved()
                    if (pageCount > 0) showPage(pdfView.currentPage)
                    // once the place the reader stopped at is shown: offer today's day if that is elsewhere
                    main.postDelayed({ if (!isDestroyed && doc?.id == target.id) offerToday(read) }, OFFER_DELAY_MS)
                    refreshProgressViews()
                    main.postDelayed({ if (!isDestroyed && doc?.id == target.id) maybeExplainHold() }, HOLD_HINT_MS)
                    // the list knows from it when the booklet's week is over
                    val week = read.booklet.weekStart ?: ""
                    app.io.execute { app.library.setWeeks(mapOf(target.id to week)) }
                }
                // the same file as last time: what is known about its boxes is used as is
                val cached = cacheKey?.let { com.yeshsade.otzarot.reader.data.ProgressCache.load(this, target.id) }
                    ?.takeIf { it.key == cacheKey && it.mapHash == mapHash }
                mapFromCache = cached != null
                if (cached != null) {
                    adoptMap(target, generation, read, cached.widgets, cached.ticked.associateWith { true }, cacheKey, false)
                    return@execute
                }
                // the boxes really in the file, a page per turn of the document's thread, so a tap on a box
                // never waits for the whole booklet; a box missing → no marking screen at all
                val pages = read.checks.flatMap { it.pages }.toSortedSet().toList()
                val found = HashMap<Int, List<com.github.barteksc.pdfviewer.model.CheckField>>()
                fun next(i: Int) {
                    if (generation != mapGeneration || destroyed) return
                    if (i < pages.size) {
                        found[pages[i]] = pdfView.getCheckFields(pages[i])
                        runCatching { docThread.execute { next(i + 1) } }
                        return
                    }
                    finishMap(target, generation, read, found, cacheKey)
                }
                next(0)
            }
        }
    }

    enum class MapState { LOADING, READY, NONE }

    /** Whether this booklet's boxes are known yet (main thread). */
    var mapState = MapState.LOADING
        private set
    private var parsedMap: com.yeshsade.otzarot.reader.data.ProgressMap? = null

    @Volatile private var mapGeneration = 0
    /** Whether the boxes came from what was remembered (for tests). */
    @Volatile var mapFromCache = false
        private set

    // The document thread's own view of the boxes: what the file in the engine holds. A save copies it, so the
    // next opening knows the boxes without reading every page (ProgressCache).
    private var docIndex: Map<Long, String>? = null
    private var docWidgets: Map<String, List<Pair<Int, Int>>> = emptyMap()
    private val docTicked = HashMap<String, Boolean>()
    private val docMarks = ArrayList<Triple<Int, Int, Boolean>>()
    private var docMapHash: String? = null
    private val captureTicked = java.util.concurrent.ConcurrentHashMap<String, com.yeshsade.otzarot.reader.data.ProgressCache.Entry>()

    /** Document thread: a box changed in the engine. */
    private fun docMarked(page: Int, annotation: Int, checked: Boolean) {
        val index = docIndex
        if (index == null) docMarks += Triple(page, annotation, checked)
        else index[key(page, annotation)]?.let { docTicked[it] = checked }
    }

    private fun noMap(target: Doc, generation: Int) {
        main.post {
            if (isDestroyed || doc?.id != target.id || generation != mapGeneration) return@post
            mapState = MapState.NONE
            refreshProgressViews()
            lastProgress?.takeIf { it.waiting }?.let { it.shown.dismiss(); Messages.notice(this, getString(R.string.pr_no_map)) }
        }
    }

    /** Document thread: every page read; checks the map against the real boxes. */
    private fun finishMap(target: Doc, generation: Int, read: com.yeshsade.otzarot.reader.data.ProgressMap,
                          found: Map<Int, List<com.github.barteksc.pdfviewer.model.CheckField>>, cacheKey: String?) {
        val verified = com.yeshsade.otzarot.reader.data.ProgressMap.verify(read) { p -> found[p].orEmpty().mapNotNull { it.name }.toSet() }
        if (verified !is com.yeshsade.otzarot.reader.data.ProgressMap.Result.Ok) {
            android.util.Log.w("OtzarotReader", "progress map refused: $verified")
            noMap(target, generation)
            return
        }
        val names = read.checks.map { it.field }.toSet()
        val byName = HashMap<String, MutableList<Pair<Int, Int>>>()
        val state = HashMap<String, Boolean>()
        for (f in found.values.flatten()) {
            val name = f.name ?: continue
            if (name !in names) continue
            byName.getOrPut(name) { mutableListOf() } += f.page to f.annotationIndex
            state[name] = (state[name] ?: false) || f.checked
        }
        // remembered only when nothing was ticked while reading: then it is exactly what the file holds
        adoptMap(target, generation, read, byName, state, cacheKey, docMarks.isEmpty())
    }

    /** Document thread: the boxes are known; hands them to the screen. */
    private fun adoptMap(target: Doc, generation: Int, read: com.yeshsade.otzarot.reader.data.ProgressMap,
                         byName: Map<String, List<Pair<Int, Int>>>, state: Map<String, Boolean>, cacheKey: String?, remember: Boolean) {
        val index = byName.flatMap { (n, w) -> w.map { key(it.first, it.second) to n } }.toMap()
        docWidgets = byName
        docTicked.clear(); docTicked.putAll(state)
        // boxes ticked while the map was being read, in order (each only sets a value, so order is enough)
        for ((page, annotation, on) in docMarks) index[key(page, annotation)]?.let { docTicked[it] = on }
        docMarks.clear()
        docIndex = index
        val now = HashMap(docTicked)
        if (remember && cacheKey != null) {
            val hash = docMapHash
            if (hash != null) app.io.execute {
                com.yeshsade.otzarot.reader.data.ProgressCache.save(this, target.id,
                    com.yeshsade.otzarot.reader.data.ProgressCache.Entry(cacheKey, hash, byName, now.filterValues { it }.keys))
            }
        }
        main.post {
            if (isDestroyed || doc?.id != target.id || generation != mapGeneration) return@post
            map = read
            parsedMap = read
            widgets = byName
            fieldOf = index
            ticked.clear(); ticked.putAll(now)
            mapState = MapState.READY
            refreshProgressViews()
            lastProgress?.takeIf { it.waiting }?.becameReady()
        }
    }

    private fun key(page: Int, annotation: Int) = (page.toLong() shl 32) or (annotation.toLong() and 0xffffffffL)

    /** The progress screen ("מד התקדמות" / "סימון מהיר"). */
    var lastProgress: ProgressScreen? = null
        private set

    /**
     * Opens the progress screen. The button is there from the first moment (owner, 2026-10-20): while the boxes
     * are still being read the screen opens with "קורא…" and fills in; a file without a map says so.
     */
    private fun openProgress(tab: ProgressScreen.Tab, tries: Int = 0) {
        when (mapState) {
            MapState.NONE -> { Messages.notice(this, getString(R.string.pr_no_map)); return }
            MapState.LOADING -> if (parsedMap == null) {
                // the map itself is read in a moment; try again shortly
                if (tries < 40 && !isDestroyed) main.postDelayed({ openProgress(tab, tries + 1) }, 150)
                return
            }
            MapState.READY -> {}
        }
        val m = map ?: parsedMap ?: return
        chrome.hold()
        lastProgress = ProgressScreen(this, Ui(this, themed = true), app.settings, m, ticked, waiting = mapState != MapState.READY, startDay = readingDay,
            startTopic = m.pageInfo(pdfView.currentPage)?.topicId,
            goTo = { topic, day ->
                m.pages.firstOrNull { it.topicId == topic && it.dayId == day && it.weekOffset == 0 }?.let { p ->
                    reading.goTo(topic, day, p.page)
                }
            }) { changes ->
            for ((name, on) in changes) widgets[name]?.forEach { (page, annotation) -> mark(page, annotation, on) }
        }.show(tab)
        lastProgress?.shown?.setOnDismissListener { chrome.used(); pdfView.invalidate(); refreshProgressViews(); reading.resume() }
    }

    /** Today's part of the booklet that is done, for the small gauge in the toolbar; null while not known. */
    private fun todayFraction(): Float? {
        val m = map ?: return null
        if (mapState != MapState.READY) return null
        val chosen = app.settings.studyTopics.orEmpty()
        val p = com.yeshsade.otzarot.reader.data.Progress(m, chosen) { ticked[it] == true }
        val (y, mo, d) = com.yeshsade.otzarot.reader.data.OpenDay.today()
        // the day of the page the reader is on; before any day was read, the phone's date (owner, 2026-10-27)
        val day = readingDay?.takeIf { r -> p.days.any { it.id == r } }
            ?: com.yeshsade.otzarot.reader.data.OpenDay.choose(p.days.map { it.id }, m.booklet.weekStart, y, mo, d, ticked.values.any { it })
        return (day?.let { p.day(it) } ?: p.week()).fraction
    }

    // ---------- the target button: today's topics (owner, 2026-12-22) ----------

    /** The day's name and its topics; null for a file that is not one of the booklets (it has no map). */
    private fun todayTopics(): Pair<String, List<com.yeshsade.otzarot.reader.data.DayTopics.Entry>>? {
        val m = parsedMap ?: return null
        if (pageCount == 0) return null
        val (y, mo, d) = com.yeshsade.otzarot.reader.data.OpenDay.today()
        val day = com.yeshsade.otzarot.reader.data.DayTopics.day(m, dayName.currentDay(pdfView.currentPage) ?: readingDay, y, mo, d) ?: return null
        val topics = com.yeshsade.otzarot.reader.data.DayTopics.of(m, day).filter { it.page < pageCount }
        return if (topics.isEmpty()) null else (m.day(day)?.label ?: "") to topics
    }

    /** Once the pages are on the screen: the button is there, and on the [first] opening of the day it stands out. */
    private fun showTodayWhenReady(target: Doc, first: Boolean, tries: Int = 0) {
        if (isDestroyed || doc?.id != target.id) return
        if (pageCount > 0 && toolbar.height > 0) { if (first) todayButton.show(TodayButton.FIRST_MS) else todayButton.rest() }
        else if (tries < 40) main.postDelayed({ showTodayWhenReady(target, first, tries + 1) }, 250)
    }

    /** Reading on clears the screen: whatever a tap brought up goes (owner, 2026-12-27). */
    private fun readingOn() {
        if (!chrome.buttons || scrubbing || selfMoving || viewPanel?.open == true || todayButton.open) { readAt = Float.NaN; return }
        val at = if (app.settings.scrollHorizontal) pdfView.currentXOffset else pdfView.currentYOffset
        if (!readAt.isNaN()) readOn += kotlin.math.abs(at - readAt)
        readAt = at
        if (readOn > ui.dp(24)) chrome.hide()
    }

    /** Every scroll stronger than reading brings the button, while it still runs (owner, 2026-12-22). */
    private fun pagesScrolled() {
        if (app.settings.singlePage || parsedMap == null || selfMoving) return
        val across = app.settings.scrollHorizontal
        val screen = if (across) pdfView.width else pdfView.height
        if (screen == 0) return
        val now = android.os.SystemClock.uptimeMillis()
        val at = (if (across) pdfView.currentXOffset else pdfView.currentYOffset) / screen
        // asked for at most twice a second, so a long scroll stays light
        if (scroll.moved(at, pdfView.zoom, now) && now - scrollShown > 500) { scrollShown = now; todayButton.show(TodayButton.SKIP_MS) }
    }

    /** Another page came: paging fast (or a jump), or the first page of a day, brings the button up. */
    private fun pageMoved(page: Int) {
        if (page == todayPage || selfMoving) return
        val first = todayPage < 0
        todayPage = page
        val skipping = skip.moved(page, android.os.SystemClock.uptimeMillis())
        if (first) return
        if (skipping) todayButton.show(TodayButton.SKIP_MS)
        else if (page in dayStarts) todayButton.show(TodayButton.DAY_START_MS)
    }

    /** To the topic's page of today, from the top of the screen, with the usual way back. */
    private fun goToTopic(entry: com.yeshsade.otzarot.reader.data.DayTopics.Entry) {
        if (entry.page == pdfView.currentPage) return
        offerBack(pdfView.positionOffset, pdfView.currentPage, dayName.currentDay(pdfView.currentPage))
        // this move is not the reader skipping: the button has done its work
        todayPage = entry.page
        skip.reset(entry.page); scroll.reset()
        pdfView.jumpTo(entry.page, false)
        chrome.hide()
    }

    private lateinit var frame: FrameLayout
    private var offer: View? = null
    private var offered = false
    private var rebuilt = false

    /**
     * The booklet opens where the reader stopped. If today (by the phone's date, within the booklet's week) is
     * another day, a bubble offers to go there, for half a minute; after going, it turns into "ביטול" for ten
     * seconds (owner, 2026-10-27).
     */
    private fun offerToday(m: com.yeshsade.otzarot.reader.data.ProgressMap, tries: Int = 0) {
        // the screen was only built anew (another page colour, a turn of the phone): it was asked already
        if (offered || rebuilt) return
        // the pages may still be opening: try again shortly
        if (pageCount == 0) { if (tries < 40 && !isDestroyed) main.postDelayed({ offerToday(m, tries + 1) }, 250); return }
        offered = true
        val (y, mo, d) = com.yeshsade.otzarot.reader.data.OpenDay.today()
        val start = m.booklet.weekStart
        if (start != null) {
            val (sy, sm, sd) = runCatching { start.split("-").map { it.toInt() } }.getOrNull()?.takeIf { it.size == 3 } ?: return
            val diff = com.yeshsade.otzarot.reader.data.OpenDay.epochDay(y, mo, d) - com.yeshsade.otzarot.reader.data.OpenDay.epochDay(sy, sm, sd)
            if (diff !in 0..6) return
        }
        val today = com.yeshsade.otzarot.reader.data.OpenDay.choose(m.days.map { it.id }, start, y, mo, d, false) ?: return
        if (today == dayName.currentDay(pdfView.currentPage)) return
        val label = m.day(today)?.label ?: return
        val first = m.pages.filter { it.dayId == today && it.weekOffset == 0 }.minOfOrNull { it.page }
            ?: m.checks.filter { it.dayId == today }.flatMap { it.pages }.minOrNull() ?: return
        showOffer(getString(R.string.reader_go_day, label), listOf(
            getString(R.string.reader_go) to {
                val back = pdfView.positionOffset
                pdfView.jumpTo(first, false)
                showOffer(null, listOf(getString(R.string.reader_go_undo) to { pdfView.setPositionOffset(back, true) }), UNDO_OFFER_MS, "offer_undo")
            },
            getString(R.string.reader_ignore) to null), OFFER_MS, "offer_go")
    }

    /**
     * A dark bubble above the reading bar: a line (or none) and its buttons, gone after [millis]. Every bubble
     * can be dismissed with "התעלם" (owner, 2026-11-03), except "ביטול", which is its own way out.
     */
    private fun showOffer(text: String?, buttons: List<Pair<String, (() -> Unit)?>>, millis: Long, tagName: String) {
        offer?.let { frame.removeView(it) }
        val pill = ui.row().apply {
            tag = tagName
            gravity = Gravity.CENTER
            background = ui.rounded(OFFER_BG, 24f)
            elevation = ui.dp(8).toFloat()
            // the same on both sides, so a bubble of one button has it in the middle (owner: "לא ממורכז")
            setPadding(ui.dp(if (text != null) 18 else 6), ui.dp(6), ui.dp(if (buttons.isEmpty()) 18 else 6), ui.dp(6))
        }
        if (text != null) pill.addView(ui.label(text, 15f, Color.WHITE).apply {
            setPadding(0, if (buttons.isEmpty()) ui.dp(8) else 0, if (buttons.isEmpty()) 0 else ui.dp(8), if (buttons.isEmpty()) ui.dp(8) else 0)
            tag = "${tagName}_text"
        })
        buttons.forEachIndexed { i, (label, action) ->
            pill.addView(ui.label(label, 15f, if (action == null) OFFER_IGNORE else OFFER_BUTTON, action != null).apply {
                gravity = Gravity.CENTER
                minimumHeight = ui.dp(40)
                setPadding(ui.dp(12), 0, ui.dp(12), 0)
                tag = "${tagName}_$i"
                background = android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), null, ui.rounded(Color.WHITE, 18f))
                setOnClickListener { frame.removeView(pill); if (offer === pill) offer = null; action?.invoke() }
            })
        }
        frame.addView(pill, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = ui.dp(14) + navInset + toolbar.height + ui.dp(14)
        })
        offer = pill
        reading.follow()
        pill.postDelayed({ if (offer === pill) { frame.removeView(pill); offer = null } }, millis)
    }

    /**
     * A booklet button took the reader to another page: a bubble offers the way back, for half a minute
     * ("חזרה ליום שני" · "התעלם", owner 2026-10-29 / 11-03).
     */
    private fun offerBack(fromOffset: Float, fromPage: Int, fromDay: String?) {
        main.postDelayed({
            if (isDestroyed || pdfView.currentPage == fromPage) return@postDelayed
            val label = fromDay?.let { parsedMap?.day(it)?.label }
            val back = if (label != null) getString(R.string.reader_back_day, label) else getString(R.string.reader_back_page, fromPage + 1)
            showOffer(null, listOf(back to { pdfView.setPositionOffset(fromOffset, true) }, getString(R.string.reader_ignore) to null),
                OFFER_MS, "offer_back")
        }, BACK_DELAY_MS)
    }

    /** The day of the last page read that belongs to a day (a cover or contents page keeps the one before). */
    private var readingDay: String? = null

    private fun weekFraction(): Float? {
        val m = map ?: return null
        if (mapState != MapState.READY) return null
        return com.yeshsade.otzarot.reader.data.Progress(m, app.settings.studyTopics.orEmpty()) { ticked[it] == true }.week().fraction
    }

    /** Redraws what shows the progress outside its screen (the toolbar's gauge). Cheap: one small drawing. */
    private fun refreshProgressViews() {
        val gauge = toolbarGauge ?: return
        val f = todayFraction()
        gauge.visibility = if (f != null) View.VISIBLE else View.GONE
        toolbarGaugeIcon?.visibility = if (f != null) View.GONE else View.VISIBLE
        if (f != null) gauge.fraction = f
    }

    private var toolbarGauge: Gauge? = null
    private var toolbarGaugeIcon: View? = null

    /** The day the bars name now (so they change only when it does). */
    private var barDay: String? = null

    /** "יום ראשון · עמוד 26 מתוך 175" — or only the page, on a page that is no day's (owner, 2026-10-25). */
    private fun showPage(page: Int) {
        barDay = if (::dayName.isInitialized) dayName.currentDay(page) else null
        if (barDay != null && barDay != readingDay) { readingDay = barDay; refreshProgressViews() }
        val label = barDay?.let { parsedMap?.day(it)?.label }
        val text = if (label != null) getString(R.string.reader_day_page, label, page + 1, pageCount)
            else getString(R.string.reader_page, page + 1, pageCount)
        infoLine.setPage(text)
        barPage.text = text
        barPage.visibility = View.VISIBLE
        scrubber.follow(pdfView.positionOffset)
    }

    // ---------- marking ----------

    private fun tap(event: MotionEvent): Boolean {
        // a tap on a booklet button (link) follows it; a tap on a check box only marks it;
        // any other tap on the page shows or hides the frame.
        // Boxes are found from what the screen already knows, so a tap never waits for a save in progress.
        val known = pdfView.canPeekFormFieldAt(event.x, event.y)
        val field = (if (known) pdfView.peekFormFieldAt(event.x, event.y) else pdfView.findFormFieldAt(event.x, event.y)) ?: run {
            val linkTap = pdfView.findLinkAt(event.x, event.y)
            if (linkTap != null) {
                // a jump inside the booklet: offer the way back
                if (linkTap.link.destPageIdx != null) offerBack(pdfView.positionOffset, pdfView.currentPage, dayName.currentDay(pdfView.currentPage))
                // a booklet button: the page it opens starts at the top of the screen, not under the floating
                // top bar (owner, 2026-10-20: the buttons felt like they landed "at the bottom of the page")
                chrome.hide()
                return false
            }
            if (app.settings.dayNameWhen == "tap") dayName.touched()
            app.settings.tapDone = true
            chrome.tapped(); return true
        }
        if (field.readOnly) return false
        val checked = when (field.type) {
            PdfDocument.FormField.TYPE_CHECKBOX -> !field.checked
            PdfDocument.FormField.TYPE_RADIO_BUTTON -> if (field.checked) return true else true
            else -> return false
        }
        val step = UndoStack.Mark(field.pageIndex, field.annotationIndex, field.checked)
        undo.push(step)
        mark(field.pageIndex, field.annotationIndex, checked) { ok -> if (!ok) undo.remove(step) }
        return true
    }

    /** Shows the box's new state now, and changes the document on [docThread]. */
    private fun mark(page: Int, annotation: Int, checked: Boolean, done: (Boolean) -> Unit = {}) {
        pdfView.showPendingCheck(page, annotation, checked)
        marked()
        runCatching {
            docThread.execute {
                val ok = pdfView.setFormFieldCheckedInBackground(page, annotation, checked)
                if (ok) docMarked(page, annotation, checked)
                main.post {
                    if (isDestroyed) return@post
                    pdfView.formFieldApplied(page, annotation, ok)
                    val now = if (ok) checked else !checked
                    fieldOf[key(page, annotation)]?.let { name ->
                        ticked[name] = now
                        // one box shown on two pages (a Gemara amud that runs over two pages): the engine changed
                        // the field, so the other page shows it too
                        if (ok) widgets[name]?.forEach { (p, a) -> if (p != page || a != annotation) pdfView.formFieldApplied(p, a, true) }
                        refreshProgressViews()
                    }
                    done(ok)
                    updateUndoButtons()
                }
            }
        }
    }

    private fun undoLast() {
        when (val step = undo.pop() ?: return) {
            is UndoStack.Mark -> mark(step.page, step.annotation, step.before)
            is UndoStack.BookmarkChange -> { bookmarks.revert(step); marked() }
        }
    }

    /** Applies again the last step that was undone. */
    private fun redoLast() {
        when (val step = undo.redo() ?: return) {
            is UndoStack.Mark -> mark(step.page, step.annotation, !step.before)
            is UndoStack.BookmarkChange -> { bookmarks.revert(UndoStack.BookmarkChange(step.after, step.before)); marked() }
        }
    }

    private fun updateUndoButtons() {
        if (!::undoButton.isInitialized) return
        undoButton.alpha = if (undo.isEmpty) .38f else 1f
        undoButton.isEnabled = !undo.isEmpty
        redoButton.alpha = if (undo.canRedo) 1f else .38f
        redoButton.isEnabled = undo.canRedo
    }

    // ---------- the menu (☰), in the owner's order (drawer board, 2026-10-17) ----------

    /** The open menu and the last go-to-page / file-details windows (for tests). */
    var lastMenu: Drawer.Shown? = null
        private set
    var lastWindow: android.app.Dialog? = null
        private set

    private fun openMenu() {
        chrome.hold()
        val target = doc
        val page = if (pageCount > 0) getString(R.string.reader_page, pdfView.currentPage + 1, pageCount) else null
        val files = Drawer.Item(R.drawable.ic_list, getString(R.string.menu_files), "menu_files") { leave() }
        val goTo = Drawer.Item(R.drawable.ic_goto, getString(R.string.menu_goto), "menu_goto") { goToPage() }
        val marks = Drawer.Item(R.drawable.ic_bookmark, getString(R.string.menu_bookmarks), "menu_bookmarks") { bookmarks.showList() }
        val info = Drawer.Item(R.drawable.ic_info, getString(R.string.menu_info), "menu_info") { fileDetails() }
        val quick = Drawer.Item(R.drawable.ic_check_box, getString(R.string.menu_quick_mark), "menu_quick_mark") { openProgress(ProgressScreen.Tab.MARK) }
        // always there, from the first moment (owner, 2026-10-20); while the boxes are read, without a percentage
        // still to come, in the owner's place: "share the file" (in More)
        lastMenu = Drawer.show(this, Ui(this, themed = true), target?.name, page,
            top = listOfNotNull(quick.takeIf { target != null }, AppMenu.rotationLock(this), files, goTo.takeIf { pageCount > 0 }),
            more = listOfNotNull(marks.takeIf { pageCount > 0 }, info.takeIf { target != null }),
            pinned = listOf(AppMenu.faq(this), AppMenu.settings(this)),
            progress = if (target != null) Drawer.ProgressButton(weekFraction()) { openProgress(ProgressScreen.Tab.PROGRESS) } else null)
        lastMenu?.dialog?.setOnDismissListener { chrome.used() }
    }

    private fun goToPage() {
        if (pageCount == 0) return
        val dialog = android.app.Dialog(this)
        val sheet = Messages.sheet(ui)
        val group = Messages.group(ui)
        group.addView(Messages.header(ui, getString(R.string.goto_title), null, null))
        val input = android.widget.EditText(this).apply {
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            hint = getString(R.string.goto_hint, pageCount)
            textSize = 20f
            gravity = Gravity.CENTER
            setTextColor(ui.colors.ink)
            setHintTextColor(ui.colors.muted)
            typeface = ui.font
            background = ui.rounded(ui.colors.canvas, 14f)
            setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12))
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_GO
            tag = "goto_input"
        }
        group.addView(input, LinearLayout.LayoutParams(-1, -2).apply { setMargins(ui.dp(20), 0, ui.dp(20), ui.dp(16)) })
        fun go() {
            val n = input.text.toString().trim().toIntOrNull() ?: return
            dialog.dismiss()
            pdfView.jumpTo((n - 1).coerceIn(0, pageCount - 1))
        }
        input.setOnEditorActionListener { _, _, _ -> go(); true }
        group.addView(Messages.divider(ui))
        group.addView(Messages.action(ui, getString(R.string.goto_go), ui.colors.accent, bold = true) { go() }.apply { tag = "goto_go" })
        sheet.addView(group)
        sheet.addView(Messages.cancel(ui, getString(R.string.action_cancel)) { dialog.dismiss() }, Messages.gap(ui))
        Messages.show(dialog, sheet, ui, cancelable = true)
        dialog.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        input.requestFocus()
        lastWindow = dialog
    }

    private fun fileDetails() {
        val target = app.library.get(doc?.id ?: return) ?: doc ?: return
        val dialog = android.app.Dialog(this)
        val sheet = Messages.sheet(ui)
        val group = Messages.group(ui)
        val place = if (target.kind == Doc.Kind.COPY) getString(R.string.info_place_copy)
            else Uri.parse(target.uri).let { it.path?.substringBeforeLast('/') ?: it.toString() }
        val lines = listOfNotNull(
            getString(R.string.info_name, android.text.BidiFormatter.getInstance().unicodeWrap(target.name)),
            if (pageCount > 0) getString(R.string.info_pages, pageCount) else null,
            target.size.takeIf { it > 0 }?.let { getString(R.string.info_size, android.text.format.Formatter.formatShortFileSize(this, it)) },
            getString(R.string.info_place, place),
            target.receivedAt.takeIf { it > 0 }?.let { getString(R.string.info_received,
                android.text.format.DateFormat.getMediumDateFormat(this).format(java.util.Date(it))) },
        )
        group.addView(Messages.header(ui, getString(R.string.info_title), null, lines.joinToString("\n")))
        sheet.addView(group)
        sheet.addView(Messages.cancel(ui, getString(R.string.action_close)) { dialog.dismiss() }.apply { tag = "info_close" }, Messages.gap(ui))
        Messages.show(dialog, sheet, ui, cancelable = true)
        lastWindow = dialog
    }

    /** The last bookmark hint shown (for tests and screenshots). */
    var lastHint: Messages.Ask? = null
        private set

    private fun addBookmark() {
        if (pageCount == 0) return
        bookmarks.add { added ->
            if (added == null || isDestroyed) return@add
            val settings = app.settings
            if (!settings.bookmarkHintNever && !app.bookmarkHintShown) {
                app.bookmarkHintShown = true
                chrome.hold()
                lastHint = Messages.info(this, ui, getString(R.string.bm_hint_title), getString(R.string.bm_hint_heading),
                    listOf(getString(R.string.bm_hint_drag), getString(R.string.bm_hint_menu), getString(R.string.bm_hint_list)),
                    never = getString(R.string.bm_hint_never), ok = getString(R.string.action_ok)) { never ->
                    if (never) settings.bookmarkHintNever = true
                    chrome.used()
                }
            }
        }
    }

    private fun marked() {
        saveState.edit()
        updateUndoButtons()
        main.removeCallbacks(saveRunnable)
        main.postDelayed(saveRunnable, SAVE_DELAY_MS)
    }

    // ---------- saving ----------

    private fun saveNow() {
        main.removeCallbacks(saveRunnable)
        val target = doc ?: return
        val covered = saveState.begin() ?: return
        app.saves.execute {
            // the capture waits, on the document's thread, for the marks tapped before it
            val file = runCatching {
                docThread.submit<File?> { synchronized(captureLock) { if (destroyed) null else captureLocked(covered) } }.get()
            }.getOrNull()
            val ok = file != null && write(target, file)
            main.post {
                val again = saveState.finish(ok)
                if (!ok && !failureShown && !isDestroyed) {
                    failureShown = true
                    Messages.notice(this, getString(R.string.save_failed), long = true)
                }
                if (ok && again && !isDestroyed) main.postDelayed(saveRunnable, RETRY_DELAY_MS)
            }
        }
    }

    /**
     * Writes the current document (with marks) to a private temp file. Runs on [docThread], after every mark
     * up to [generation] (they were queued before it). Caller holds [captureLock].
     */
    private fun captureLocked(generation: Long): File? {
        val file = File(cacheDir, "save-${System.nanoTime()}.pdf")
        val ok = runCatching { pdfView.saveAsCopy(file) }.getOrDefault(false)
        if (!ok) { file.delete(); return null }
        capturedGeneration = generation
        val hash = docMapHash
        if (docIndex != null && hash != null)
            captureTicked[file.path] = com.yeshsade.otzarot.reader.data.ProgressCache.Entry("", hash, docWidgets, docTicked.filterValues { it }.keys.toSet())
        return file
    }

    /** Runs on the io thread. Writes the capture into the document's real file and verifies it. */
    private fun write(target: Doc, file: File): Boolean {
        val uri = Uri.parse(target.uri)
        // A document Android can only overwrite by emptying it first: the new version waits, complete, in the
        // app's own storage until it is safely in the document (a cut-off write is finished at the next opening).
        var data = file
        if (uri.scheme != "file") {
            val pending = Files.pendingFile(this, target.id)
            if (!Files.keep(file, pending)) { file.delete(); return false }
            data = pending
        }
        var kept = false
        var written: String? = null
        try {
            // A file found on the device: remember what the original was before the first marks change it,
            // so the same original arriving again (e.g. from WhatsApp) opens this entry.
            val current = app.library.get(target.id) ?: target
            if (current.originIdentity.isEmpty()) {
                Identity.of(this, uri)?.let { origin ->
                    app.library.update(target.id) { it.copy(originIdentity = origin, identity = it.identity.ifEmpty { origin }) }
                }
            }
            val size = data.length()
            written = Files.writeVerified(this, uri, data) ?: return false
            app.library.update(target.id) { it.copy(identity = written, size = size) }
            kept = runCatching { adoptAsSnapshot(target, uri, data, written) }.getOrDefault(false)
            // the saved file is the private copy now: remember its boxes for the next opening
            val boxes = captureTicked.remove(file.path)
            val key = if (kept) com.yeshsade.otzarot.reader.data.ProgressCache.keyOf(snapshotFile(target)) else null
            if (boxes != null && key != null) com.yeshsade.otzarot.reader.data.ProgressCache.save(this, target.id, boxes.copy(key = key))
            else com.yeshsade.otzarot.reader.data.ProgressCache.forget(this, target.id)
            return true
        } finally {
            // a pending copy stays only while its write has not been verified
            if (!kept && (written != null || data === file)) data.delete()
        }
    }

    // ---------- navigation ----------

    private fun leave() {
        saveNow()
        if (isTaskRoot) {
            // The list becomes the base of the app's task. Otherwise Android would treat opening the same
            // file again from WhatsApp as "return to this task" and show the list instead of the document.
            startActivity(Intent(this, LibraryActivity::class.java)
                .putExtra(LibraryActivity.EXTRA_STAY, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        }
        finish()
    }


    companion object {
        const val OFFER_DELAY_MS = 900L
        const val OFFER_MS = 30_000L
        const val UNDO_OFFER_MS = 10_000L
        const val SOON_MS = 2_500L
        const val HOLD_HINT_MS = 1_500L
        const val TAP_HINT_MS = 4_000L
        const val BACK_DELAY_MS = 700L
        private val OFFER_IGNORE = Color.parseColor("#D9D6E3")
        private val OFFER_BG = Color.parseColor("#2E2A3D")
        private val OFFER_BUTTON = Color.parseColor("#C5B8FF")
        /** Two-finger zoom limit, relative to the whole page (Xodo allows about the same). */
        const val MAX_ZOOM = 20f
        const val EXTRA_DOC = "doc"
        private const val STATE_DOC = "doc"
        private const val SAVE_DELAY_MS = 1500L
        private const val RETRY_DELAY_MS = 300L
        private const val HANDOFF_WAIT_MS = 25_000L

        fun open(activity: android.app.Activity, doc: Doc) {
            activity.startActivity(Intent(activity, ReaderActivity::class.java).putExtra(EXTRA_DOC, doc.id))
        }
    }
}
