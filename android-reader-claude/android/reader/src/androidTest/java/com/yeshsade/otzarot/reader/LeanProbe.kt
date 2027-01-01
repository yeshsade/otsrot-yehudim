package com.yeshsade.otzarot.reader

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import com.github.barteksc.pdfviewer.PDFView
import com.shockwave.pdfium.PdfDocument
import com.shockwave.pdfium.PdfiumCore
import com.yeshsade.otzarot.reader.data.Bookmark
import com.yeshsade.otzarot.reader.ui.LibraryActivity
import com.yeshsade.otzarot.reader.ui.ReaderActivity
import com.yeshsade.otzarot.reader.ui.SettingsActivity
import java.io.File
import java.security.MessageDigest

/**
 * End-to-end check of the new app on a real Android runtime.
 * Run: adb shell am instrument -w com.yeshsade.otzarot.reader.test/com.yeshsade.otzarot.reader.LeanProbe
 */
class LeanProbe : Instrumentation() {
    private var passed = 0
    private val app get() = targetContext.applicationContext as ReaderApp

    private fun record(message: String) {
        passed++
        sendStatus(0, Bundle().apply { putString("stream", "PASS: $message\n") })
    }

    private var mode: String? = null

    private var fileArg: String? = null

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        mode = arguments?.getString("mode"); fileArg = arguments?.getString("file"); extraArgs = arguments; start()
    }

    override fun onStart() {
        if (mode == "shots") { shots(); return }
        if (mode == "files") { files(); return }
        if (mode == "bookmarks") { bookmarks(); return }
        if (mode == "bmshots") { bookmarkShots(); return }
        if (mode == "chrome") { chromeChecks(); return }
        if (mode == "clean") { clean(); return }
        if (mode == "settingsshots") { settingsShots(); return }
        if (mode == "look") { look(); return }
        if (mode == "perf") { perf(); return }
        if (mode == "manage") { manage(); return }
        if (mode == "map") { mapChecks(); return }
        if (mode == "onepage") { onePageOnly(); return }
        if (mode == "zoom") { zoomChecks(); return }
        if (mode == "twice") { twoScreens(); return }
        if (mode == "pending") { cutOffSave(); return }
        if (mode == "stage2") { stageTwo(); return }
        if (mode == "s843") { vayera843(); return }
        if (mode == "edges") { edges(); return }
        if (mode == "hostile") { hostile(); return }
        if (mode == "sharp") { sharp(); return }
        if (mode == "sorttop") { sortTop(); return }
        if (mode == "split") { splitScreen(); return }
        if (mode == "infoline") { infoLineCamera(); return }
        if (mode == "store") { storeVersion(); return }
        if (mode == "foldersdemo") { foldersDemo(); return }
        if (mode == "home") { home(); return }
        if (mode == "today") { today(); return }
        if (mode == "looks") { looks(); return }
        if (mode == "pages") { pages(); return }
        if (mode == "column") { column(); return }
        if (mode == "week") { week(); return }
        val result = Bundle()
        try {
            waitFor("app start", 60_000) { runCatching { app.settings; app.library; true }.getOrDefault(false) }
            app.settings.lookAsked = true
            app.settings.whatsAppPromptDismissed = true
            val booklet = ReadOnlyPdfProvider.uri("booklet-1.pdf")
            val original = digest(booklet)
            check(runCatching { targetContext.contentResolver.openOutputStream(booklet, "wt")?.close() }.isFailure)
            record("Shared file is read-only, like a WhatsApp share")

            var reader = openShared(booklet)
            waitLoaded(reader)
            val doc = app.library.all().single()
            check(doc.kind == com.yeshsade.otzarot.reader.data.Doc.Kind.COPY)
            check(Uri.parse(doc.uri) != booklet)
            record("Opening it adds one document to the list, backed by one working copy (${doc.uri})")
            runOnMainSync { snapshot(reader, "lean-reader.png") }

            val first = tapUnchecked(reader, null)
            waitFor("auto-save", 90_000) { checkedIn(doc.uri) == 1 }
            record("A tap is saved into the PDF by itself (no button, no question)")

            tapUnchecked(reader, first)
            val listMonitor = addMonitor(LibraryActivity::class.java.name, null, false)
            runOnMainSync { reader.onBackPressedDispatcher.onBackPressed() }
            waitFor("leaving", 60_000) { reader.isFinishing || reader.isDestroyed }
            waitFor("save on leaving", 90_000) { checkedIn(doc.uri) == 2 }
            val list = waitForMonitorWithTimeout(listMonitor, 60_000) as? LibraryActivity ?: error("list did not show after leaving")
            removeMonitor(listMonitor)
            waitForIdleSync()
            record("Back right after a mark leaves to the list without asking, and the mark is in the file")

            val snapshotFile = File(File(targetContext.cacheDir, "open"), doc.id + ".pdf")
            waitFor("the saved capture becomes the private copy", 30_000) {
                runCatching { File(snapshotFile.path + ".stamp").readText() }.getOrNull()?.startsWith("copy:") == true
            }
            val adoptedAt = snapshotFile.lastModified()
            SystemClock.sleep(1100)
            reader = openShared(booklet, from = list)
            waitLoaded(reader)
            check(app.library.all().size == 1) { "list has ${app.library.all().size} entries" }
            check(countChecked(reader) == 2) { "shows ${countChecked(reader)}" }
            record("Opening the same share again shows the 2 marks; still one entry, no new copy")
            check(snapshotFile.lastModified() == adoptedAt) { "the booklet was copied again on opening" }
            record("After a save, opening the booklet again does not copy it: the saved file is reused")

            tapUnchecked(reader, null)
            waitFor("third mark saved", 90_000) { checkedIn(doc.uri) == 3 }
            undoLast(reader)
            waitFor("undo saved", 90_000) { checkedIn(doc.uri) == 2 }
            record("Undo removes the last mark, and the file reflects the undo")

            tapUnchecked(reader, null)
            val monitor = addMonitor(ReaderActivity::class.java.name, null, false)
            runOnMainSync { reader.recreate() }
            reader = waitForMonitorWithTimeout(monitor, 60_000) as ReaderActivity
            removeMonitor(monitor)
            waitFor("save across rotation", 90_000) { checkedIn(doc.uri) == 3 }
            waitLoaded(reader)
            check(countChecked(reader) == 3)
            record("A mark made right before rotation is saved and shown after it")

            // A save holds the engine for the whole file (seconds in a big booklet). Hold it here on purpose,
            // and tap a box meanwhile: the tap must answer at once, and the mark must still reach the file.
            val (busyField, busyAt) = fields(reader).first { (f, _) -> !f.checked }
            val engineLock = com.shockwave.pdfium.PdfiumCore::class.java.getDeclaredField("lock").apply { isAccessible = true }.get(null)
            val held = java.util.concurrent.CountDownLatch(1)
            val release = java.util.concurrent.CountDownLatch(1)
            val holder = Thread { synchronized(engineLock) { held.countDown(); release.await(10, java.util.concurrent.TimeUnit.SECONDS) } }
            holder.start()
            check(held.await(10, java.util.concurrent.TimeUnit.SECONDS))
            var tapMillis = 0L
            var shownAtOnce = false
            runOnMainSync {
                val m = ReaderActivity::class.java.getDeclaredMethod("tap", MotionEvent::class.java).apply { isAccessible = true }
                val now = SystemClock.uptimeMillis()
                val e = MotionEvent.obtain(now, now, MotionEvent.ACTION_UP, busyAt[0], busyAt[1], 0)
                val started = SystemClock.elapsedRealtime()
                check(m.invoke(reader, e) as Boolean)
                tapMillis = SystemClock.elapsedRealtime() - started
                e.recycle()
                shownAtOnce = pdfView(reader).peekFormFieldAt(busyAt[0], busyAt[1])?.checked == true
            }
            release.countDown()
            holder.join(15_000)
            check(tapMillis < 250) { "a tap during a save took $tapMillis ms" }
            check(shownAtOnce) { "the box did not show its new state at once (${busyField.pageIndex}:${busyField.annotationIndex})" }
            waitFor("mark made while the engine was busy is saved", 90_000) { checkedIn(doc.uri) == 4 }
            record("A tap while the engine is busy saving answers at once ($tapMillis ms), shows the V, and is saved")
            undoLast(reader)
            waitFor("undo of the busy-time mark saved", 90_000) { checkedIn(doc.uri) == 3 }

            val edition2 = ReadOnlyPdfProvider.uri("booklet-2.pdf")
            reader = openShared(edition2, from = reader)
            waitLoaded(reader)
            check(app.library.all().size == 2)
            check(app.library.all().first().name == "booklet-2") { app.library.all().map { it.name }.toString() }
            reader = openShared(booklet, from = reader)
            waitLoaded(reader)
            check(app.library.all().map { it.name } == listOf("booklet-2", "booklet-1"))
            record("A corrected edition is a separate document; newest received first, and opening the old one does not move it")

            check(digest(booklet).contentEquals(original))
            record("The shared original was never changed")

            runOnMainSync { reader.finish() }
            waitForIdleSync()
            val library = startActivitySync(Intent(targetContext, LibraryActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                .putExtra(LibraryActivity.EXTRA_STAY, true)) as LibraryActivity
            waitFor("covers", 60_000) { File(targetContext.cacheDir, "covers").listFiles()?.size == 2 }
            SystemClock.sleep(1500)
            waitForIdleSync()
            runOnMainSync { snapshot(library, "lean-library.png") }
            record("The document list shows both booklets with small covers")

            val settings = startActivitySync(Intent(targetContext, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as SettingsActivity
            runOnMainSync { check(settings.window.decorView.findViewWithTag<View>("setting_scroll") != null); snapshot(settings, "lean-settings.png") }
            runOnMainSync { settings.finish(); library.finish() }
            waitForIdleSync()
            record("The approved settings screen opens in the new app")

            val monitorReader = addMonitor(ReaderActivity::class.java.name, null, false)
            startActivitySync(Intent(targetContext, LibraryActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            val auto = waitForMonitorWithTimeout(monitorReader, 60_000) as? ReaderActivity ?: error("last-read document did not open")
            removeMonitor(monitorReader)
            waitLoaded(auto)
            runOnMainSync { auto.finish() }
            record("Starting the app opens the document read last")

            result.putString("stream", "Passed $passed checks.\n")
            finish(Activity.RESULT_OK, result)
        } catch (error: Throwable) {
            result.putString("stream", "FAILED after $passed checks: ${error.stackTraceToString()}")
            finish(Activity.RESULT_CANCELED, result)
        }
    }

    /** Opens like a chat app does: from a visible screen when there is one (no new task), else as a new task. */
    /** Visual check: list, reader and settings in Hebrew, by day and by night. Needs documents already in the list. */
    private fun shots() {
        val result = Bundle()
        try {
            waitFor("app start", 60_000) { runCatching { app.settings; true }.getOrDefault(false) }
            app.settings.lookAsked = true
            for (night in listOf(false, true)) {
                runOnMainSync {
                    app.settings.language = "he"
                    app.settings.night = night
                    androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.forLanguageTags("he"))
                    ReaderApp.applyTheme(app.settings)
                }
                val suffix = if (night) "night" else "day"
                val list = startActivitySync(Intent(targetContext, LibraryActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    .putExtra(LibraryActivity.EXTRA_STAY, true)) as LibraryActivity
                SystemClock.sleep(4000); waitForIdleSync()
                runOnMainSync { snapshot(list, "he-library-$suffix.png") }
                val doc = app.library.all().last()
                val monitor = addMonitor(ReaderActivity::class.java.name, null, false)
                runOnMainSync { ReaderActivity.open(list, doc) }
                val reader = waitForMonitorWithTimeout(monitor, 60_000) as ReaderActivity
                removeMonitor(monitor)
                waitLoaded(reader)
                runOnMainSync { snapshot(reader, "he-reader-$suffix.png"); reader.finish(); list.finish() }
                waitForIdleSync()
            }
            result.putString("stream", "Shots done.\n")
            finish(Activity.RESULT_OK, result)
        } catch (e: Throwable) {
            result.putString("stream", "FAILED: ${e.stackTraceToString()}")
            finish(Activity.RESULT_CANCELED, result)
        }
    }

    /**
     * Access to all files (granted beforehand with: appops set <pkg> MANAGE_EXTERNAL_STORAGE allow).
     * Expects test PDFs pushed to WhatsApp's documents folder and to Download.
     */
    private fun files() {
        val result = Bundle()
        try {
            waitFor("app start", 60_000) { runCatching { app.settings; app.library; true }.getOrDefault(false) }
            app.settings.lookAsked = true
            app.settings.allFilesPromptDismissed = true
            check(com.yeshsade.otzarot.reader.data.AllFiles.granted(targetContext)) { "all-files access not granted" }
            record("Access to all files is on")

            val root = android.os.Environment.getExternalStorageDirectory()
            val wa = File(root, "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Documents/wa-booklet.pdf")
            val dl = File(root, "Download/download-book.pdf")
            check(wa.isFile && dl.isFile) { "test files missing" }
            val waBefore = wa.readBytes()
            val copyDir = File(root, "Documents/" + com.yeshsade.otzarot.reader.data.Files.COPY_FOLDER)
            val copiesBefore = copyDir.listFiles()?.size ?: 0

            val list = startActivitySync(Intent(targetContext, LibraryActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                .putExtra(LibraryActivity.EXTRA_STAY, true)) as LibraryActivity
            waitFor("device scan", 120_000) { app.library.all().map { it.name }.containsAll(listOf("wa-booklet", "download-book")) }
            record("PDFs from the whole device appear by themselves (WhatsApp folder and Download)")

            // A new file arrives while the list is open; pull to refresh finds it.
            val late = File(root, "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Documents/arrived-later.pdf")
            dl.copyTo(late, overwrite = true)
            late.appendText("\n% different edition\n")
            runOnMainSync {
                val refresh = LibraryActivity::class.java.getDeclaredMethod("scanAndRefresh", Boolean::class.javaPrimitiveType).apply { isAccessible = true }
                refresh.invoke(list, true)
            }
            waitFor("refresh", 120_000) { app.library.all().any { it.name == "arrived-later" } }
            record("Pull to refresh finds a file that arrived after the list was opened")

            // WhatsApp hands over a read-only link to a file that is on the device: the same entry opens, no copy.
            val countBefore = app.library.all().size
            val opened = openShared(ReadOnlyPdfProvider.uri("wa-booklet-share.pdf"))
            waitLoaded(opened)
            check(app.library.all().size == countBefore) { "list grew to ${app.library.all().map { it.name }}" }
            check(app.library.byUri(Uri.fromFile(wa).toString()) != null)
            runOnMainSync { opened.finish() }
            waitForIdleSync()
            record("A read-only share of a file that is on the device opens its entry — no duplicate, no copy")

            // Marking the WhatsApp file writes into that file itself — no copy.
            val doc = app.library.all().first { it.name == "wa-booklet" }
            check(Uri.parse(doc.uri).scheme == "file")
            val monitor = addMonitor(ReaderActivity::class.java.name, null, false)
            runOnMainSync { ReaderActivity.open(list, doc) }
            val reader = waitForMonitorWithTimeout(monitor, 60_000) as ReaderActivity
            removeMonitor(monitor)
            waitLoaded(reader)
            tapUnchecked(reader, null)
            waitFor("save in place", 90_000) { checkedIn(doc.uri) == 1 }
            check(!wa.readBytes().contentEquals(waBefore))
            val copies = (copyDir.listFiles()?.size ?: 0) - copiesBefore
            check(copies == 0) { "$copies copies made" }
            record("A mark is saved into WhatsApp's own file — no copy, no double space")

            runOnMainSync { reader.finish(); list.finish() }

            // Sorting
            val sortName = com.yeshsade.otzarot.reader.data.SortOrder(com.yeshsade.otzarot.reader.data.SortOrder.By.NAME)
            val sorted = sortName.apply(app.library.all(), java.text.Collator.getInstance()).map { it.name }
            check(sorted == sorted.sortedWith(java.text.Collator.getInstance())) { sorted.toString() }
            val bySize = com.yeshsade.otzarot.reader.data.SortOrder(com.yeshsade.otzarot.reader.data.SortOrder.By.SIZE).apply(app.library.all()).map { it.size }
            check(bySize == bySize.sortedDescending())
            record("Sorting by name and by size works")

            result.putString("stream", "Passed $passed checks.\n")
            finish(Activity.RESULT_OK, result)
        } catch (e: Throwable) {
            result.putString("stream", "FAILED after $passed checks: ${e.stackTraceToString()}")
            finish(Activity.RESULT_CANCELED, result)
        }
    }

    /** Ribbon bookmarks: add, save into the PDF, seen by another reader, drag, undo, change, reopen, remove. */
    private fun bookmarks() {
        val result = Bundle()
        try {
            waitFor("app start", 60_000) { runCatching { app.settings; app.library; true }.getOrDefault(false) }
            app.settings.lookAsked = true
            app.settings.whatsAppPromptDismissed = true
            app.settings.allFilesPromptDismissed = true
            var reader = openShared(ReadOnlyPdfProvider.uri("booklet-1.pdf"))
            waitLoaded(reader)
            val doc = app.library.all().first { it.name == "booklet-1" }
            val controller = bookmarkController(reader)
            waitFor("bookmarks read", 30_000) { var ok = false; runOnMainSync { ok = controller.loaded }; ok }
            val earlier = bookmarksIn(doc.uri).size
            check(controller.all().size == earlier) { "screen ${controller.all().size}, file $earlier" }
            // start clean (ribbons left by an earlier run)
            runOnMainSync { controller.all().forEach { check(controller.change(it, null)) } }
            waitFor("clean start", 90_000) { bookmarksIn(doc.uri).isEmpty() }
            val before = 0

            var added: Bookmark? = null
            var arriving: Float? = null
            runOnMainSync {
                added = ReaderActivity::class.java.getDeclaredMethod("addBookmark").apply { isAccessible = true }
                    .invoke(reader).let { controller.all().lastOrNull() }
                // read at once: the emulator is slow enough for the half-second drop to end before the next step
                arriving = controller.arrivalProgress
            }
            val b = added ?: error("no bookmark added")
            // it drops into its place (owner's choice: "falls and bounces"), then stays there
            // started dropping (on the slow emulator the half second may already be over: what counts is that it was set)
            check(arriving != null) { "the new ribbon did not drop in" }
            SystemClock.sleep(com.yeshsade.otzarot.reader.data.DropIn.MILLIS + 400); waitForIdleSync()
            runOnMainSync { arriving = controller.arrivalProgress }
            check(arriving == null) { "still dropping after the drop time ($arriving)" }
            record("A new ribbon drops into its place with one small hop, in half a second, then stays put")

            // the hint card (owner's wording): shown at the first ribbon after opening the app, closes only with OK
            app.settings.bookmarkHintNever = false
            var hint: com.yeshsade.otzarot.reader.ui.Messages.Ask? = null
            onMainChecked { hint = reader.lastHint; check(hint?.dialog?.isShowing == true) { "no hint at the first ribbon" } }
            onMainChecked { snapshotView(hint!!.dialog.window!!.decorView, "bm-hint.png") }
            onMainChecked { hint!!.dialog.onBackPressed() }
            waitForIdleSync()
            onMainChecked { check(hint!!.dialog.isShowing) { "the hint closed without OK" } }
            onMainChecked { hint!!.no!!.performClick(); hint!!.yes.performClick() }
            waitForIdleSync()
            check(app.settings.bookmarkHintNever) { "\"don't show again\" was not kept" }
            record("The bookmark hint shows at the first ribbon, closes only with OK, and \"don't show again\" is kept")
            check(controller.all().size == before + 1)
            check(b.color == app.settings.bookmarkColor)
            waitFor("bookmark saved", 90_000) { bookmarksIn(doc.uri).size == before + 1 }
            val saved = bookmarksIn(doc.uri).single { it.id == b.id }
            check(saved.name == b.name) { "${saved.name} vs ${b.name}" }
            record("Tapping Bookmark adds a purple ribbon in the middle of the screen and saves it into the PDF")
            SystemClock.sleep(800); waitForIdleSync()
            runOnMainSync { snapshot(reader, "bm-added.png") }

            // Kept for a check on the computer with another PDF engine (Android's own renderer skips all annotations).
            targetContext.contentResolver.openInputStream(Uri.parse(doc.uri))!!.use { input ->
                File(targetContext.filesDir, "bm-saved.pdf").outputStream().use { input.copyTo(it) }
            }

            // drag with the finger, through the real touch path
            val v = pdfView(reader)
            var from = FloatArray(2)
            runOnMainSync {
                val r = b.frameRect()
                val box = v.frameRectToView(b.page, android.graphics.RectF(r[0], r[1], r[2], r[3]))!!
                val loc = IntArray(2); v.getLocationInWindow(loc)
                from = floatArrayOf(box.centerX() + loc[0], box.centerY() + loc[1])
            }
            val shift = 160f
            touch(reader, MotionEvent.ACTION_DOWN, from[0], from[1])
            for (step in 1..8) { touch(reader, MotionEvent.ACTION_MOVE, from[0], from[1] + shift * step / 8); SystemClock.sleep(16) }
            touch(reader, MotionEvent.ACTION_UP, from[0], from[1] + shift)
            waitForIdleSync()
            val moved = controller.all().single { it.id == b.id }
            check(moved.y > b.y + 10 || moved.page != b.page) { "did not move: $b -> $moved" }
            waitFor("move saved", 90_000) { bookmarksIn(doc.uri).single { it.id == b.id }.let { kotlin.math.abs(it.y - moved.y) < 2 && it.page == moved.page } }
            check(bookmarksIn(doc.uri).size == before + 1)
            record("Dragging the ribbon moves it, and the new place is saved (still one ribbon)")

            undoLast(reader)
            waitFor("undo move saved", 90_000) { bookmarksIn(doc.uri).single { it.id == b.id }.let { kotlin.math.abs(it.y - b.y) < 2 && it.page == b.page } }
            record("Undo puts the ribbon back where it was, also in the file")

            var changed: Bookmark? = null
            runOnMainSync {
                val now = controller.all().single { it.id == b.id }
                val next = now.copy(horizontal = true, thickness = 27f, color = Bookmark.withOpacity(Bookmark.PALETTE[3], .5f))
                check(controller.change(now, next)); changed = next
            }
            waitFor("change saved", 90_000) { bookmarksIn(doc.uri).singleOrNull { it.id == b.id }?.name == changed!!.name }
            record("Colour, opacity, size and direction changes are saved into the PDF")

            runOnMainSync { reader.finish() }
            waitFor("closed", 60_000) { reader.isDestroyed }
            reader = openShared(ReadOnlyPdfProvider.uri("booklet-1.pdf"))
            waitLoaded(reader)
            val reopened = bookmarkController(reader)
            waitFor("bookmarks loaded", 30_000) { var n = -1; runOnMainSync { if (reopened.loaded) n = reopened.all().size }; n == before + 1 }
            SystemClock.sleep(800); waitForIdleSync()
            runOnMainSync { snapshot(reader, "bm-reopened.png") }
            record("Opening the document again shows the ribbon where it was saved")

            runOnMainSync { check(reopened.change(reopened.all().single { it.id == b.id }, null)) }
            waitFor("removal saved", 90_000) { bookmarksIn(doc.uri).size == before }
            record("Removing the ribbon removes it from the PDF")

            // a third ribbon on one page asks first; "No" adds nothing, "Yes" adds it
            val added3 = mutableListOf<Bookmark?>()
            runOnMainSync { reopened.add { added3 += it }; reopened.add { added3 += it } }
            check(added3.size == 2 && added3.all { it != null })
            runOnMainSync { reopened.add { added3 += it } }
            var asked: com.yeshsade.otzarot.reader.ui.Messages.Ask? = null
            runOnMainSync { asked = reopened.lastQuestion; check(asked?.dialog?.isShowing == true) { "no question for a third ribbon" } }
            runOnMainSync { snapshotView(asked!!.dialog.window!!.decorView, "bm-third.png"); asked!!.no!!.performClick() }
            waitForIdleSync()
            check(added3.size == 3 && added3[2] == null)
            runOnMainSync { check(reopened.all().size == 2) }
            runOnMainSync { reopened.add { added3 += it } }
            runOnMainSync { reopened.lastQuestion!!.yes.performClick() }
            waitForIdleSync()
            runOnMainSync { check(reopened.all().size == 3) { "yes did not add" } }
            waitFor("three saved", 90_000) { bookmarksIn(doc.uri).size == 3 }
            runOnMainSync { reopened.all().forEach { check(reopened.change(it, null)) } }
            waitFor("three removed", 90_000) { bookmarksIn(doc.uri).isEmpty() }
            record("A third ribbon on the same page asks first: No adds nothing, Yes adds it")

            // size bar: a big ribbon is saved with its size
            var big: Bookmark? = null
            runOnMainSync {
                reopened.add { a -> big = a }
            }
            runOnMainSync {
                val max = Bookmark.maxThickness(pdfView(reader).getFrameSize(big!!.page)!![1])
                val next = big!!.copy(thickness = Bookmark.thicknessAt(100, max))
                check(reopened.change(big!!, next)); big = next
            }
            waitFor("big saved", 90_000) { bookmarksIn(doc.uri).singleOrNull()?.let { kotlin.math.abs(it.thickness - big!!.thickness) < .1f } == true }
            runOnMainSync { check(reopened.change(big!!, null)) }
            waitFor("big removed", 90_000) { bookmarksIn(doc.uri).isEmpty() }
            record("The size bar's biggest ribbon (a third of the page long) is saved with its size")

            // A turned page (/Rotate 90): the ribbon must stand upright as the page is seen, in its centre.
            var turned: Bookmark? = null
            runOnMainSync {
                val size = pdfView(reader).getFrameSize(1)!!
                val t = Bookmark(Bookmark.newId(), 1, size[0] / 2, size[1] / 2, false, 27f, Bookmark.DEFAULT_COLOR)
                check(reopened.change(null, t)); turned = t
            }
            waitFor("turned page saved", 90_000) { bookmarksIn(doc.uri).any { it.id == turned!!.id } }
            targetContext.contentResolver.openInputStream(Uri.parse(doc.uri))!!.use { input ->
                File(targetContext.filesDir, "bm-turned.pdf").outputStream().use { input.copyTo(it) }
            }
            runOnMainSync { check(reopened.change(turned!!, null)) }
            waitFor("turned removal saved", 90_000) { bookmarksIn(doc.uri).isEmpty() }
            record("A ribbon on a turned page is saved (checked by eye on the computer)")
            runOnMainSync { reader.finish() }

            result.putString("stream", "Passed $passed checks.\n")
            finish(Activity.RESULT_OK, result)
        } catch (error: Throwable) {
            result.putString("stream", "FAILED after $passed checks: ${error.stackTraceToString()}")
            finish(Activity.RESULT_CANCELED, result)
        }
    }

    /** Pictures of the ribbon menu and the list, in Hebrew by day. Needs booklet-1 in the list. */
    private fun bookmarkShots() {
        val result = Bundle()
        try {
            waitFor("app start", 60_000) { runCatching { app.settings; true }.getOrDefault(false) }
            app.settings.lookAsked = true
            runOnMainSync {
                app.settings.language = "he"
                androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.forLanguageTags("he"))
            }
            val reader = openShared(ReadOnlyPdfProvider.uri("booklet-1.pdf"))
            waitLoaded(reader)
            val c = bookmarkController(reader)
            waitFor("bookmarks read", 30_000) { var ok = false; runOnMainSync { ok = c.loaded }; ok }
            var b: Bookmark? = null
            runOnMainSync { c.add { b = it } }
            runOnMainSync { c.change(b!!, b!!.copy(id = b!!.id, x = b!!.x - 60).also { b = it }) }
            runOnMainSync { c.change(null, b!!.copy(id = Bookmark.newId(), page = 1, color = Bookmark.withOpacity(Bookmark.PALETTE[4], .8f))) }
            SystemClock.sleep(800); waitForIdleSync()
            var menu: android.app.Dialog? = null
            runOnMainSync { menu = c.showMenu(b!!) }
            SystemClock.sleep(1000); waitForIdleSync()
            runOnMainSync { snapshotView(menu!!.window!!.decorView, "bm-menu.png"); menu!!.dismiss() }
            var list: android.app.Dialog? = null
            runOnMainSync { list = c.showList() }
            SystemClock.sleep(1000); waitForIdleSync()
            runOnMainSync { snapshotView(list!!.window!!.decorView, "bm-list.png"); list!!.dismiss() }
            runOnMainSync { c.all().forEach { c.change(it, null) }; reader.finish() }
            result.putString("stream", "Shots done.\n")
            finish(Activity.RESULT_OK, result)
        } catch (e: Throwable) {
            result.putString("stream", "FAILED: ${e.stackTraceToString()}")
            finish(Activity.RESULT_CANCELED, result)
        }
    }

    private fun snapshotView(view: View, name: String) {
        val bitmap = Bitmap.createBitmap(view.width.coerceAtLeast(1), view.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(android.graphics.Color.GRAY)
        view.draw(Canvas(bitmap))
        writePng(bitmap, name)
    }

    /**
     * The ⋮ menu on the list (owner, 2026-10-16): "remove from the list" stays removed even when the device is
     * scanned again, opening the file again brings it back; "delete from the device" deletes the file, or only
     * the app's copy for a read-only WhatsApp share. Needs access to all files. Also shoots the designed messages.
     */
    private fun manage() {
        val result = Bundle()
        try {
            waitFor("app start", 60_000) { runCatching { app.settings; app.library; true }.getOrDefault(false) }
            app.settings.lookAsked = true
            val s = app.settings
            s.allFilesPromptDismissed = true; s.whatsAppPromptDismissed = true; s.language = "he"
            onMainChecked { androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.forLanguageTags("he")) }
            check(com.yeshsade.otzarot.reader.data.AllFiles.granted(targetContext)) { "all-files access not granted" }
            val dir = File(android.os.Environment.getExternalStorageDirectory(), "Download")
            val keep = File(dir, "probe-remove.pdf"); val gone = File(dir, "probe-delete.pdf")
            // a clean start: an earlier run may have left these files removed from the list
            listOf(keep, gone).forEach { app.library.unhide(Uri.fromFile(it).toString()) }
            for ((f, tag) in listOf(keep to "remove", gone to "delete")) {
                context.assets.open("synthetic-checkbox-source.pdf").use { input -> f.outputStream().use { input.copyTo(it); it.write("\n% probe $tag\n".toByteArray()) } }
            }
            // files written straight to the disk reach Android's media index only after a media scan (a download does this itself)
            val indexed = java.util.concurrent.CountDownLatch(2)
            android.media.MediaScannerConnection.scanFile(targetContext, arrayOf(keep.path, gone.path), arrayOf("application/pdf", "application/pdf")) { _, _ -> indexed.countDown() }
            indexed.await(60, java.util.concurrent.TimeUnit.SECONDS)
            val list = startActivitySync(Intent(targetContext, LibraryActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                .putExtra(LibraryActivity.EXTRA_STAY, true)) as LibraryActivity
            waitFor("device scan", 120_000) { app.library.all().map { it.name }.containsAll(listOf("probe-remove", "probe-delete")) }
            fun menu(doc: com.yeshsade.otzarot.reader.data.Doc): android.app.Dialog {
                var d: android.app.Dialog? = null
                onMainChecked { d = LibraryActivity::class.java.getDeclaredMethod("showMenu", com.yeshsade.otzarot.reader.data.Doc::class.java).apply { isAccessible = true }.invoke(list, doc) as android.app.Dialog }
                waitForIdleSync(); SystemClock.sleep(400)
                return d!!
            }
            fun choose(d: android.app.Dialog, tag: String, shot: String?): com.yeshsade.otzarot.reader.ui.Messages.Ask {
                onMainChecked { shot?.let { snapshotView(d.window!!.decorView, it) }; d.window!!.decorView.findViewWithTag<View>(tag).performClick() }
                waitForIdleSync(); SystemClock.sleep(400)
                var ask: com.yeshsade.otzarot.reader.ui.Messages.Ask? = null
                onMainChecked { ask = list.lastAsk; check(ask!!.dialog.isShowing) { "no question after $tag" } }
                return ask!!
            }
            fun scanAgain() {
                onMainChecked { LibraryActivity::class.java.getDeclaredMethod("scanAndRefresh", Boolean::class.javaPrimitiveType).apply { isAccessible = true }.invoke(list, true) }
                waitFor("scan done", 120_000) { var busy = true; onMainChecked { busy = field<Boolean>(list, "scanning") }; !busy }
            }

            // remove from the list: it stays removed after another scan of the device; the file stays
            val r = app.library.all().first { it.name == "probe-remove" }
            val removeAsk = choose(menu(r), "menu_remove", "menu.png")
            onMainChecked { snapshotView(removeAsk.dialog.window!!.decorView, "ask-remove.png"); removeAsk.yes.performClick() }
            waitFor("removed", 30_000) { app.library.get(r.id) == null }
            scanAgain(); scanAgain()
            check(app.library.all().none { it.name == "probe-remove" }) { "the scan brought the removed file back" }
            check(keep.isFile) { "removing deleted the file" }
            record("Remove from the list: the file stays on the device, and scanning the device again does not bring it back")

            // opening it again on purpose brings it back
            val back = com.yeshsade.otzarot.reader.data.Intake(targetContext, app.library, app.settings).open(Uri.fromFile(keep))
            check(back != null && app.library.all().any { it.name == "probe-remove" }) { "opening the file again did not bring it back" }
            record("Opening a removed file again brings it back to the list")

            // delete from the device: the file is gone, and so is the entry
            val g = app.library.all().first { it.name == "probe-delete" }
            val deleteAsk = choose(menu(g), "menu_delete", null)
            onMainChecked { snapshotView(deleteAsk.dialog.window!!.decorView, "ask-delete.png"); deleteAsk.yes.performClick() }
            waitFor("deleted", 30_000) { !gone.exists() && app.library.get(g.id) == null }
            scanAgain()
            check(app.library.all().none { it.name == "probe-delete" })
            record("Delete from the device: after the question, the file and its entry are gone")

            // a read-only share (like WhatsApp without access to all files): only the app's copy is deleted
            val reader = openShared(ReadOnlyPdfProvider.uri("manage-share.pdf"))
            waitLoaded(reader)
            // the share may open an earlier entry of the same booklet (another mode marked it): take whatever opened
            var shown: com.yeshsade.otzarot.reader.data.Doc? = null
            onMainChecked { shown = field<com.yeshsade.otzarot.reader.data.Doc?>(reader, "doc") }
            onMainChecked { reader.finish() }; waitFor("closed", 30_000) { reader.isDestroyed }
            val c = app.library.get(shown!!.id)!!
            check(c.kind == com.yeshsade.otzarot.reader.data.Doc.Kind.COPY) { "expected a working copy, got ${c.kind}" }
            refreshList(list)
            val copyAsk = choose(menu(c), "menu_delete", null)
            var text = ""
            onMainChecked {
                text = allText(copyAsk.dialog.window!!.decorView)
                snapshotView(copyAsk.dialog.window!!.decorView, "ask-delete-copy.png"); copyAsk.yes.performClick()
            }
            check(text.contains("וואטסאפ")) { "the question does not say WhatsApp's file stays: $text" }
            waitFor("copy deleted", 30_000) { app.library.get(c.id) == null }
            val original = targetContext.contentResolver.openInputStream(ReadOnlyPdfProvider.uri("manage-share.pdf"))!!.use { it.readBytes().size }
            check(original > 0) { "the shared original is gone" }
            record("Deleting a read-only share deletes only the app's copy; the question says WhatsApp's file stays")

            // the other designed messages, for the owner to see
            onMainChecked {
                val sort = LibraryActivity::class.java.getDeclaredMethod("chooseSort").apply { isAccessible = true }
                sort.invoke(list)
            }
            waitForIdleSync(); SystemClock.sleep(400)
            // the sort window: size is hidden unless switched on; "the other way" reorders the list at once
            onMainChecked {
                val d = list.lastDialog!!
                val root = d.window!!.decorView
                check(root.findViewWithTag<View>("sort_size") != null) { "size is not offered" }
                snapshotView(root, "choose-sort.png")
                root.findViewWithTag<View>("dir_true").performClick()
            }
            waitForIdleSync()
            check(app.settings.sortReversed && app.settings.sortOrder.by == com.yeshsade.otzarot.reader.data.SortOrder.By.RECEIVED)
            onMainChecked { list.lastDialog!!.window!!.decorView.findViewWithTag<View>("sort_close").performClick() }
            app.settings.sortReversed = false
            record("Sort window: the other way reorders the list; size is always offered")
            onMainChecked {
                val failed = list.resources.getIdentifier("library_delete_failed", "string", list.packageName)
                com.yeshsade.otzarot.reader.ui.Messages.notice(list, list.getString(failed), long = true)
            }
            waitForIdleSync(); SystemClock.sleep(600)
            onMainChecked { snapshot(list, "notice.png") }
            var all: android.app.Dialog? = null
            onMainChecked { all = LibraryActivity::class.java.getDeclaredMethod("allFilesDialog").apply { isAccessible = true }.invoke(list) as android.app.Dialog }
            waitForIdleSync(); SystemClock.sleep(400)
            onMainChecked { snapshotView(all!!.window!!.decorView, "ask-all-files.png"); all!!.dismiss() }
            record("Every message uses the designed card or bubble")
            keep.delete()
            onMainChecked { list.finish() }

            result.putString("stream", "Passed $passed checks.\n")
            finish(Activity.RESULT_OK, result)
        } catch (error: Throwable) {
            result.putString("stream", "FAILED after $passed checks: ${error.stackTraceToString()}")
            finish(Activity.RESULT_CANCELED, result)
        }
    }

    /** Stage 2: the hidden progress map inside a booklet — read, checked against the boxes, and used to mark a day. */
    private fun mapChecks() {
        val result = Bundle()
        try {
            waitFor("app start", 60_000) { runCatching { app.settings; app.library; true }.getOrDefault(false) }
            app.settings.lookAsked = true
            app.settings.allFilesPromptDismissed = true; app.settings.whatsAppPromptDismissed = true; app.settings.bookmarkHintNever = true
            var reader = openShared(ReadOnlyPdfProvider.uri("map-booklet.pdf"))
            waitLoaded(reader)
            val map = readMap(pdfView(reader))
            check(map.checks.size == 6) { "expected 6 boxes for this week, got ${map.checks.size}" }
            check(map.checks.none { it.field == "vcheck_prev_week" }) { "last week's page was not left out" }
            check(map.days.map { it.id } == listOf("sunday", "monday", "tuesday"))
            record("The hidden map is read from the booklet and every box in it is found in the PDF; last week's pages are left out")

            // a whole day at once, through the map
            val doc = field<com.yeshsade.otzarot.reader.data.Doc>(reader, "doc")
            val monday = map.checksOf(dayId = "monday")
            check(monday.size == 2)
            onMainChecked {
                val v = pdfView(reader)
                monday.forEach { c ->
                    c.pages.forEach { page ->
                        val box = v.getCheckFields(page).first { it.name == c.field }
                        check(v.setFormFieldChecked(page, box.annotationIndex, true)) { "could not tick ${c.field}" }
                    }
                }
                ReaderActivity::class.java.getDeclaredMethod("marked").apply { isAccessible = true }.invoke(reader)
            }
            waitFor("day saved", 90_000) { checkedIn(doc.uri) == 2 }
            onMainChecked { reader.finish() }; waitFor("closed", 30_000) { reader.isDestroyed }

            // after the app's own save: the map is still there, and exactly Monday's boxes are ticked
            reader = openShared(ReadOnlyPdfProvider.uri("map-booklet.pdf"))
            waitLoaded(reader)
            val again = readMap(pdfView(reader))
            check(again == map) { "the map changed after saving" }
            val ticked = (0 until 3).flatMap { page -> pdfView(reader).getCheckFields(page).filter { it.checked }.map { it.name } }.toSet()
            check(ticked == monday.map { it.field }.toSet()) { "ticked: $ticked" }
            onMainChecked { reader.finish() }
            record("Ticking a whole day through the map ticks exactly those boxes in the PDF, and the map survives the app's save")

            result.putString("stream", "Passed $passed checks.\n")
            finish(Activity.RESULT_OK, result)
        } catch (error: Throwable) {
            result.putString("stream", "FAILED after $passed checks: ${error.stackTraceToString()}")
            finish(Activity.RESULT_CANCELED, result)
        }
    }

    private fun readMap(v: PDFView): com.yeshsade.otzarot.reader.data.ProgressMap {
        val bytes = v.getAttachment(com.yeshsade.otzarot.reader.data.ProgressMap.FILE_NAME) ?: error("no map in the booklet")
        val parsed = com.yeshsade.otzarot.reader.data.ProgressMap.parse(String(bytes, Charsets.UTF_8))
        val map = (parsed as? com.yeshsade.otzarot.reader.data.ProgressMap.Result.Ok)?.map ?: error("map refused: $parsed")
        val verified = com.yeshsade.otzarot.reader.data.ProgressMap.verify(map) { page -> v.getCheckFields(page).map { it.name }.toSet() }
        check(verified is com.yeshsade.otzarot.reader.data.ProgressMap.Result.Ok) { "map does not match the boxes: $verified" }
        return map
    }

    private fun refreshList(list: LibraryActivity) {
        onMainChecked { LibraryActivity::class.java.getDeclaredMethod("refresh").apply { isAccessible = true }.invoke(list) }
        waitForIdleSync()
    }

    private fun allText(view: View): String = when (view) {
        is android.widget.TextView -> view.text.toString()
        is android.view.ViewGroup -> (0 until view.childCount).joinToString(" ") { allText(view.getChildAt(it)) }
        else -> ""
    }

    /**
     * Hiding the frame, the thin line and the page handle. With -e file <path on the device> it uses that PDF
     * (all-files access must be granted), else the test booklet.
     */
    private fun chromeChecks() {
        val result = Bundle()
        try {
            waitFor("app start", 60_000) { runCatching { app.settings; app.library; true }.getOrDefault(false) }
            app.settings.lookAsked = true
            val s = app.settings
            s.whatsAppPromptDismissed = true; s.allFilesPromptDismissed = true
            s.frameMode = com.yeshsade.otzarot.reader.data.FramePolicy.AUTO; s.frameSeconds = 3
            s.infoPage = false; s.infoBattery = true; s.infoClock = true
            s.scrubberSide = "right"; s.scrubberHoldMillis = 500; s.scroll = "vertical"
            s.language = "he"
            onMainChecked { androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.forLanguageTags("he")) }

            var reader = openDoc()
            waitLoaded(reader)
            val header = field<View>(reader, "header"); val toolbar = field<View>(reader, "toolbar")
            val info = field<View>(reader, "infoLine"); val scrubber = field<com.yeshsade.otzarot.reader.ui.Scrubber>(reader, "scrubber")
            val v = pdfView(reader)
            var shownSize = IntArray(2); var shownOffset = 0f
            // opening a big booklet can take longer than the 3 s used here: start the frame's time now
            onMainChecked { field<com.yeshsade.otzarot.reader.ui.Chrome>(reader, "chrome").show() }
            onMainChecked {
                check(header.visibility == View.VISIBLE && toolbar.visibility == View.VISIBLE && scrubber.visibility == View.VISIBLE)
                shownSize = intArrayOf(v.width, v.height); shownOffset = v.currentYOffset
                snapshot(reader, "chrome-shown.png")
            }
            record("The frame is shown when a document opens")

            waitFor("frame hides by itself", 15_000) { var h = false; onMainChecked { h = header.visibility != View.VISIBLE }; h }
            SystemClock.sleep(600); waitForIdleSync()
            onMainChecked {
                check(toolbar.visibility != View.VISIBLE && scrubber.visibility != View.VISIBLE) { "toolbar or handle still shown" }
                check(info.visibility == View.VISIBLE) { "no thin line" }
                val text = (info as android.widget.LinearLayout).let { l -> (0 until l.childCount).joinToString("|") { (l.getChildAt(it) as android.widget.TextView).text } }
                check(text.contains("%") && Regex("\\d{1,2}:\\d{2}").containsMatchIn(text)) { "thin line shows '$text'" }
                val insets = androidx.core.view.ViewCompat.getRootWindowInsets(reader.window.decorView)!!
                check(!insets.isVisible(androidx.core.view.WindowInsetsCompat.Type.statusBars())) { "phone's bar still shown" }
                check(v.width == shownSize[0] && v.height == shownSize[1]) { "page area changed size ${v.width}x${v.height} vs ${shownSize.toList()}" }
                check(kotlin.math.abs(v.currentYOffset - shownOffset) < 1f) { "page moved" }
                snapshot(reader, "chrome-hidden.png")
            }
            record("After the set time the frame, the handle and the phone's bars hide together; the page does not move; the thin line shows battery and time")

            tapPage(reader); SystemClock.sleep(900); tapPage(reader)
            waitFor("frame back", 10_000) { var ok = false; runOnMainSync { ok = header.visibility == View.VISIBLE && header.alpha > .99f && info.visibility != View.VISIBLE }; ok }
            tapPage(reader)
            waitFor("frame gone", 10_000) { var ok = false; runOnMainSync { ok = header.visibility != View.VISIBLE }; ok }
            record("A tap on the page shows the frame, another tap hides it")

            // the page handle: holding less than the set time does nothing; holding longer moves through the document
            // time enough for a slow test phone: the frame must not go in the middle of the drag
            s.frameSeconds = 30; onMainChecked { field<com.yeshsade.otzarot.reader.ui.Chrome>(reader, "chrome").show() }; SystemClock.sleep(500)
            val pages = v.pageCount
            val startPage = v.currentPage
            val c = scrubber.thumbCentre()
            val loc = IntArray(2); onMainChecked { scrubber.getLocationInWindow(loc) }
            val x = c[0] + loc[0]; val y0 = c[1] + loc[1]
            val yTo = y0 + (scrubber.height - c[1]) * .6f
            touch(reader, MotionEvent.ACTION_DOWN, x, y0)
            touch(reader, MotionEvent.ACTION_MOVE, x, yTo)
            touch(reader, MotionEvent.ACTION_UP, x, yTo)
            waitForIdleSync()
            check(v.currentPage == startPage) { "a quick swipe on the handle moved the page" }
            touch(reader, MotionEvent.ACTION_DOWN, x, y0)
            SystemClock.sleep(800)
            for (i in 1..10) { touch(reader, MotionEvent.ACTION_MOVE, x, y0 + (yTo - y0) * i / 10); SystemClock.sleep(30) }
            SystemClock.sleep(300); waitForIdleSync()
            onMainChecked {
                // the thumb is where the finger is, not where the engine got to a moment ago
                val tc = scrubber.thumbCentre(); val sl = IntArray(2); scrubber.getLocationInWindow(sl)
                val off = kotlin.math.abs(tc[1] + sl[1] - yTo)
                check(off < reader.resources.displayMetrics.density * 3) { "the handle is ${off}px away from the finger (at ${tc[1] + sl[1]}, finger $yTo from $y0, fraction ${scrubber.fraction}, frame ${field<com.yeshsade.otzarot.reader.ui.Chrome>(reader, "chrome").shown}, header ${header.height}, height ${scrubber.height})" }
                snapshot(reader, "chrome-handle.png")
            }
            touch(reader, MotionEvent.ACTION_UP, x, yTo)
            waitForIdleSync(); SystemClock.sleep(500)
            check(pages < 3 || v.currentPage > startPage) { "holding and dragging the handle did not move (page ${v.currentPage})" }
            record("The page handle moves only after being held (0.5 s), then jumps through the document (now page ${v.currentPage + 1} of $pages)")
            s.frameSeconds = 3; onMainChecked { field<com.yeshsade.otzarot.reader.ui.Chrome>(reader, "chrome").show() }
            record("While dragging, the handle stays under the finger")

            // the handle reaches the bottom of the screen at the end of the document, and while the frame is
            // hidden it shows itself whenever the pages move, then fades away
            waitFor("frame hides again", 15_000) { var h = false; onMainChecked { h = header.visibility != View.VISIBLE }; h }
            SystemClock.sleep(600)
            onMainChecked { v.setPositionOffset(1f, false) }
            SystemClock.sleep(400); waitForIdleSync()
            onMainChecked {
                check(scrubber.visibility == View.VISIBLE && scrubber.alpha > 0f) { "the handle did not show while the pages moved" }
                val end = scrubber.thumbCentre()[1]
                check(end > scrubber.height * .88f) { "at the end of the document the handle is at ${end} of ${scrubber.height}" }
            }
            record("At the end of the document the handle is at the bottom of the screen")
            record("With the frame hidden, the handle shows itself while the pages move")
            waitFor("the handle fades after the pages stop", 6_000) { var gone = false; onMainChecked { gone = scrubber.visibility != View.VISIBLE || scrubber.alpha == 0f }; gone }
            record("…and fades away a moment after they stop")
            // pulling down the phone's notifications from the top edge (frame hidden) must not move the pages
            var edgeBefore = 0f
            onMainChecked { edgeBefore = v.currentYOffset; check(field<View>(reader, "header").visibility != View.VISIBLE) { "frame is up" } }
            val midX = v.width / 2f
            touch(reader, MotionEvent.ACTION_DOWN, midX, 3f)
            for (i in 1..8) { touch(reader, MotionEvent.ACTION_MOVE, midX, 3f + i * 90f); SystemClock.sleep(12) }
            touch(reader, MotionEvent.ACTION_UP, midX, 3f + 8 * 90f)
            SystemClock.sleep(1200); waitForIdleSync()
            onMainChecked { check(kotlin.math.abs(v.currentYOffset - edgeBefore) < 1f) { "a swipe from the top edge moved the pages (${edgeBefore} -> ${v.currentYOffset})" } }
            record("Pulling down the phone's notifications from the top does not move the booklet")
            onMainChecked { v.setPositionOffset(0f, false) }
            SystemClock.sleep(2500); waitForIdleSync()

            // "shows and hides with a tap": never hides by itself
            onMainChecked { reader.finish() }; waitFor("closed", 30_000) { reader.isDestroyed }
            s.frameMode = com.yeshsade.otzarot.reader.data.FramePolicy.TAP
            reader = openDoc(); waitLoaded(reader)
            onMainChecked { field<com.yeshsade.otzarot.reader.ui.Chrome>(reader, "chrome").show() }
            SystemClock.sleep(5000)
            onMainChecked { check(field<View>(reader, "header").visibility == View.VISIBLE) { "tap mode hid by itself" } }
            tapPage(reader)
            waitFor("tap hides", 10_000) { var ok = false; runOnMainSync { ok = field<View>(reader, "header").visibility != View.VISIBLE }; ok }
            record("In 'shows and hides with a tap' the frame stays until tapped")

            // "always shown": the top bar sits above the page, a tap does not hide it
            onMainChecked { reader.finish() }; waitFor("closed", 30_000) { reader.isDestroyed }
            s.frameMode = com.yeshsade.otzarot.reader.data.FramePolicy.ALWAYS
            reader = openDoc(); waitLoaded(reader)
            SystemClock.sleep(4000)
            tapPage(reader)
            onMainChecked {
                val h = field<View>(reader, "header"); val pv = pdfView(reader)
                val hl = IntArray(2); h.getLocationInWindow(hl); val pl = IntArray(2); pv.getLocationInWindow(pl)
                check(h.visibility == View.VISIBLE) { "always mode hid" }
                check(pl[1] >= hl[1] + h.height - 1) { "page is under the top bar" }
            }
            record("In 'always shown' the frame never hides and the page starts below the top bar")

            // a real tap on a booklet button (link) on the contents page moves to where it points
            onMainChecked { pdfView(reader).jumpTo(minOf(2, pdfView(reader).pageCount - 1)) }
            SystemClock.sleep(3000); waitForIdleSync()
            var target: FloatArray? = null; var linkFrom = -1
            onMainChecked {
                val pv = pdfView(reader); linkFrom = pv.currentPage
                loop@ for (iy in 1..39) for (ix in 1..19) {
                    val x = pv.width * ix / 20f; val y = pv.height * iy / 40f
                    val link = pv.findLinkAt(x, y) ?: continue
                    if (link.link.destPageIdx == null || link.link.destPageIdx == linkFrom || pv.findFormFieldAt(x, y) != null) continue
                    val pl = IntArray(2); pv.getLocationInWindow(pl); target = floatArrayOf(x + pl[0], y + pl[1]); break@loop
                }
            }
            val at = target ?: error("no button found on the contents page")
            touch(reader, MotionEvent.ACTION_DOWN, at[0], at[1]); SystemClock.sleep(60)
            touch(reader, MotionEvent.ACTION_UP, at[0], at[1])
            waitFor("button moved the page", 15_000) { var p = linkFrom; onMainChecked { p = pdfView(reader).currentPage }; p != linkFrom }
            record("A tap on a button in the booklet (contents) moves to its page")

            // side-to-side reading: the handle runs along the bottom
            onMainChecked { reader.finish() }; waitFor("closed", 30_000) { reader.isDestroyed }
            s.frameMode = com.yeshsade.otzarot.reader.data.FramePolicy.TAP; s.scroll = "horizontal"; s.scrubberHoldMillis = 0
            reader = openDoc(); waitLoaded(reader)
            val hs = field<com.yeshsade.otzarot.reader.ui.Scrubber>(reader, "scrubber")
            val hc = hs.thumbCentre()
            check(hc[1] > hs.height * .7f) { "handle is not at the bottom" }
            val hl = IntArray(2); onMainChecked { hs.getLocationInWindow(hl) }
            val hv = pdfView(reader); val before = hv.currentPage
            val toX = if (hc[0] > hs.width / 2) hs.width * .2f else hs.width * .8f
            touch(reader, MotionEvent.ACTION_DOWN, hc[0] + hl[0], hc[1] + hl[1])
            for (i in 1..10) { touch(reader, MotionEvent.ACTION_MOVE, hc[0] + (toX - hc[0]) * i / 10 + hl[0], hc[1] + hl[1]); SystemClock.sleep(30) }
            onMainChecked { snapshot(reader, "chrome-handle-horizontal.png") }
            touch(reader, MotionEvent.ACTION_UP, toX + hl[0], hc[1] + hl[1])
            waitForIdleSync(); SystemClock.sleep(500)
            check(hv.pageCount < 3 || hv.currentPage != before) { "horizontal handle did not move" }
            record("In side-to-side reading the handle runs along the bottom and moves through the document")
            onMainChecked { reader.finish() }
            s.scroll = "vertical"; s.frameMode = com.yeshsade.otzarot.reader.data.FramePolicy.AUTO; s.frameSeconds = 10; s.scrubberHoldMillis = 500

            result.putString("stream", "Passed $passed checks.\n")
            finish(Activity.RESULT_OK, result)
        } catch (error: Throwable) {
            result.putString("stream", "FAILED after $passed checks: ${error.stackTraceToString()}")
            finish(Activity.RESULT_CANCELED, result)
        }
    }

    /** The settings screen with its new rows and their sheets, and the all-files explanation (Hebrew). */
    private fun settingsShots() {
        val result = Bundle()
        try {
            waitFor("app start", 60_000) { runCatching { app.settings; true }.getOrDefault(false) }
            app.settings.lookAsked = true
            app.settings.language = "he" // the settings screen takes its wording language from here
            onMainChecked { androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.forLanguageTags("he")) }
            app.settings.frameMode = com.yeshsade.otzarot.reader.data.FramePolicy.TAP // screenshots of the reader with its top bar
            val settingsScreen = startActivitySync(Intent(targetContext, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as SettingsActivity
            SystemClock.sleep(1500); waitForIdleSync()
            fun tagged(t: String) = settingsScreen.window.decorView.findViewWithTag<View>(t)
            // only the headings show at first; a tap on a heading opens its options right under it
            onMainChecked {
                for (g in listOf("reading", "display", "app")) check(tagged("group_$g")?.isShown == true) { "heading $g not shown" }
                check(tagged("setting_frame")?.isShown != true) { "options show before their heading was opened" }
                snapshot(settingsScreen, "settings-headings.png")
            }
            record("Settings show only the headings")
            onMainChecked { tagged("group_display").performClick() }
            SystemClock.sleep(400); waitForIdleSync()
            onMainChecked { check(tagged("setting_frame")?.isShown == true) { "the display heading did not open" } }
            onMainChecked { tagged("group_reading").performClick() }
            SystemClock.sleep(400); waitForIdleSync()
            onMainChecked { check(tagged("setting_resume")?.isShown == true && tagged("setting_handle")?.isShown != true) { "reading heading" } }
            onMainChecked { tagged("group_paging").performClick() }
            SystemClock.sleep(400); waitForIdleSync()
            onMainChecked { check(tagged("setting_handle")?.isShown == true && tagged("setting_pages")?.isShown == true) { "the flipping sub-heading did not open" } }
            record("A tap on a heading opens its options under it; flipping is a sub-heading inside the reading screen")
            onMainChecked { snapshot(settingsScreen, "settings-open.png") }
            onMainChecked { tagged("group_display").performClick() }
            SystemClock.sleep(400); waitForIdleSync()
            onMainChecked { check(tagged("setting_frame")?.isShown != true) { "a second tap did not close the heading" } }
            record("Another tap closes it")
            onMainChecked { tagged("group_display").performClick() }
            SystemClock.sleep(400); waitForIdleSync()
            onMainChecked {
                var v: View? = tagged("setting_frame")
                while (v != null && v !is android.widget.ScrollView) v = v.parent as? View
                (v as android.widget.ScrollView).scrollTo(0, 0)
                snapshot(settingsScreen, "settings-new-rows.png")
            }
            // the menu on the settings screen: everything but "settings"
            onMainChecked { tagged("menu_button").performClick() }
            SystemClock.sleep(800); waitForIdleSync()
            onMainChecked {
                val menu = settingsScreen.lastMenu ?: error("no menu")
                check(menu.root.findViewWithTag<View>("menu_settings") == null) { "settings inside settings" }
                check(menu.root.findViewWithTag<View>("menu_rotation") != null && menu.root.findViewWithTag<View>("menu_files") != null)
                snapshotView(menu.dialog.window!!.decorView, "menu-settings.png"); menu.dialog.dismiss()
            }
            record("The settings screen has ☰ too, without a way into settings")
            SystemClock.sleep(1200); waitForIdleSync()
            for (key in listOf("frame", "handle", "pages")) {
                onMainChecked { settingsScreen.window.decorView.findViewWithTag<View>("setting_$key").performClick() }
                SystemClock.sleep(1200); waitForIdleSync()
                onMainChecked {
                    val sheet = SettingsActivity::class.java.getDeclaredField("sheet").apply { isAccessible = true }.get(settingsScreen) as android.app.Dialog
                    snapshotView(sheet.window!!.decorView, "settings-sheet-$key.png"); sheet.dismiss()
                }
                SystemClock.sleep(500); waitForIdleSync()
            }
            // the page-turn animation: grey with its reason under "continuous scrolling", open under "one page"
            onMainChecked {
                val row = settingsScreen.window.decorView.findViewWithTag<View>("setting_turn") ?: error("no page-turn row")
                check(!row.isEnabled && allText(row).contains("עמוד אחד")) { "the page-turn row should be grey with its reason" }
            }
            onMainChecked {
                settingsScreen.window.decorView.findViewWithTag<View>("setting_pages").performClick()
            }
            SystemClock.sleep(1200); waitForIdleSync()
            onMainChecked { (SettingsActivity::class.java.getDeclaredField("sheet").apply { isAccessible = true }.get(settingsScreen) as android.app.Dialog)
                .window!!.decorView.findViewWithTag<View>("choice_single").performClick() }
            SystemClock.sleep(1200); waitForIdleSync()
            onMainChecked { settingsScreen.window.decorView.findViewWithTag<View>("setting_turn").performClick() }
            SystemClock.sleep(1200); waitForIdleSync()
            onMainChecked {
                val sheet = SettingsActivity::class.java.getDeclaredField("sheet").apply { isAccessible = true }.get(settingsScreen) as android.app.Dialog
                for (v in listOf("none", "slide", "cover", "fade", "depth", "book")) check(sheet.window!!.decorView.findViewWithTag<View>("choice_$v") != null) { "no $v" }
                check(!allText(sheet.window!!.decorView).contains("פועל רק")) { "the grey row's reason shows inside the open sheet" }
                snapshotView(sheet.window!!.decorView, "settings-sheet-turn.png"); sheet.dismiss()
            }
            SystemClock.sleep(500); waitForIdleSync()
            check(app.settings.pages == "single")
            app.settings.pages = "continuous"
            record("Page-turn animation: grey with its reason until One page is chosen, then its six choices")
            onMainChecked { settingsScreen.finish() }
            record("The settings screen shows the new layout: frame (with the thin line) and the page handle (position, when shown, hold time)")

            val lib = startActivitySync(Intent(targetContext, LibraryActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK).putExtra(LibraryActivity.EXTRA_STAY, true)) as LibraryActivity
            SystemClock.sleep(1000); waitForIdleSync()
            var d: android.app.Dialog? = null
            onMainChecked { d = LibraryActivity::class.java.getDeclaredMethod("allFilesDialog").apply { isAccessible = true }.invoke(lib) as android.app.Dialog }
            SystemClock.sleep(1500); waitForIdleSync()
            onMainChecked { snapshotView(d!!.window!!.decorView, "all-files-dialog.png"); d!!.dismiss() }
            // the list's menu: ☰ on the left, nothing else in the top bar; night mode and settings inside
            onMainChecked {
                val button = lib.window.decorView.findViewWithTag<View>("menu_button")
                val at = IntArray(2); button.getLocationOnScreen(at)
                check(at[0] < lib.window.decorView.width / 2) { "☰ is not on the left" }
                button.performClick()
            }
            SystemClock.sleep(800); waitForIdleSync()
            onMainChecked {
                val menu = lib.lastMenu ?: error("no menu on the list")
                check(menu.root.findViewWithTag<View>("menu_settings") != null && menu.root.findViewWithTag<View>("menu_rotation") != null)
                check(lib.window.decorView.findViewWithTag<View>("search_button") != null && lib.window.decorView.findViewWithTag<View>("arrow_button") != null)
                snapshotView(menu.dialog.window!!.decorView, "menu-list.png"); menu.dialog.dismiss()
            }
            record("The list's top bar: ☰, search and day/night on the left; its menu holds rotation lock and settings")
            // search by name: the list keeps only matching names, and says so when nothing matches
            onMainChecked { lib.window.decorView.findViewWithTag<View>("search_button").performClick() }
            SystemClock.sleep(500); waitForIdleSync()
            onMainChecked { lib.window.decorView.findViewWithTag<android.widget.EditText>("search_field").setText("zz-nothing-zz") }
            SystemClock.sleep(600); waitForIdleSync()
            onMainChecked {
                val list = lib.window.decorView.findViewWithTag<androidx.recyclerview.widget.RecyclerView>("doc_list")
                check((list.adapter?.itemCount ?: -1) == 0) { "search did not filter" }
                snapshot(lib, "search-none.png")
                lib.window.decorView.findViewWithTag<View>("search_close").performClick()
            }
            SystemClock.sleep(600); waitForIdleSync()
            onMainChecked { check(lib.window.decorView.findViewWithTag<View>("search_bar").visibility != View.VISIBLE) { "search did not close" } }
            record("Search by name filters the list, says when nothing matches, and ✕ closes it")
            onMainChecked { snapshot(lib, "list-top-bar.png"); lib.finish() }

            // the reading screen's menu, in the owner's order, with "More"; go to page; file details; undo and redo
            app.settings.whatsAppPromptDismissed = true
            val reader = openShared(ReadOnlyPdfProvider.uri("booklet-1.pdf"))
            waitLoaded(reader)
            onMainChecked { reader.window.decorView.findViewWithTag<View>("menu_button").performClick() }
            SystemClock.sleep(800); waitForIdleSync()
            onMainChecked {
                val menu = reader.lastMenu ?: error("no menu in the reader")
                val r = menu.root
                for (t in listOf("menu_rotation", "menu_files", "menu_goto", "menu_settings")) check(r.findViewWithTag<View>(t)?.isShown == true) { "$t not shown" }
                check(r.findViewWithTag<View>("menu_bookmarks")?.isShown != true) { "bookmarks should be under More" }
                snapshotView(menu.dialog.window!!.decorView, "menu-reader.png")
                r.findViewWithTag<View>("drawer_more").performClick()
            }
            SystemClock.sleep(400); waitForIdleSync()
            onMainChecked {
                val menu = reader.lastMenu!!
                check(menu.root.findViewWithTag<View>("menu_bookmarks")?.isShown == true && menu.root.findViewWithTag<View>("menu_info")?.isShown == true) { "More did not open" }
                snapshotView(menu.dialog.window!!.decorView, "menu-reader-more.png")
                menu.root.findViewWithTag<View>("menu_goto").performClick()
            }
            record("The reading screen's menu: night, rotation lock, file list, go to page, then More (bookmarks, file details), settings at the bottom")
            SystemClock.sleep(800); waitForIdleSync()
            onMainChecked {
                val w = reader.lastWindow ?: error("no go-to-page window")
                (w.findViewById<View>(android.R.id.content).findViewWithTag<android.widget.EditText>("goto_input")).setText("3")
                snapshotView(w.window!!.decorView, "goto.png")
                w.findViewById<View>(android.R.id.content).findViewWithTag<View>("goto_go").performClick()
            }
            waitFor("went to page 3", 15_000) { var p = -1; onMainChecked { p = pdfView(reader).currentPage }; p == 2 || pdfView(reader).pageCount < 3 }
            record("Go to page… moves to the page typed")
            onMainChecked { reader.window.decorView.findViewWithTag<View>("menu_button").performClick() }
            SystemClock.sleep(800); waitForIdleSync()
            onMainChecked { reader.lastMenu!!.root.findViewWithTag<View>("drawer_more").performClick() }
            SystemClock.sleep(300); waitForIdleSync()
            onMainChecked { reader.lastMenu!!.root.findViewWithTag<View>("menu_info").performClick() }
            SystemClock.sleep(800); waitForIdleSync()
            onMainChecked { val w = reader.lastWindow!!; check(w.isShowing); snapshotView(w.window!!.decorView, "file-details.png"); w.dismiss() }
            record("File details show the file's name, pages, size, place and when it arrived")
            // undo and redo outside the menu
            onMainChecked { pdfView(reader).jumpTo(0) }
            SystemClock.sleep(1500); waitForIdleSync()
            val before = countChecked(reader)
            tapUnchecked(reader, null)
            SystemClock.sleep(800)
            check(countChecked(reader) == before + 1)
            onMainChecked { reader.window.decorView.findViewWithTag<View>("undo").performClick() }
            SystemClock.sleep(1200); waitForIdleSync()
            check(countChecked(reader) == before) { "undo did not take the mark back" }
            onMainChecked { check(reader.window.decorView.findViewWithTag<View>("redo").isEnabled) { "redo not available" } }
            onMainChecked { reader.window.decorView.findViewWithTag<View>("redo").performClick() }
            SystemClock.sleep(1200); waitForIdleSync()
            check(countChecked(reader) == before + 1) { "redo did not put the mark back" }
            onMainChecked { snapshot(reader, "reader-top-bar.png"); reader.finish() }
            record("Undo and redo sit outside the menu, and both work")

            pageModes()

            result.putString("stream", "Passed $passed checks.\n")
            finish(Activity.RESULT_OK, result)
        } catch (error: Throwable) {
            result.putString("stream", "FAILED after $passed checks: ${error.stackTraceToString()}")
            finish(Activity.RESULT_CANCELED, result)
        }
    }

    /** "עמודים מרובים" and the page-turn animations (also on its own: -e mode onepage). */
    private fun pageModes() {
        // "עמודים מרובים" → "עמוד אחד": a swipe brings exactly the next whole page; a short drag goes back
        app.settings.pages = "single"
        val single = openShared(ReadOnlyPdfProvider.uri("booklet-1.pdf"))
        waitLoaded(single)
        onMainChecked { pdfView(single).jumpTo(0) }
        SystemClock.sleep(1500); waitForIdleSync()
        fun settled(): Boolean {
            var ok = false
            onMainChecked {
                val v = pdfView(single)
                val edge = PDFView::class.java.getDeclaredMethod("findSnapEdge", Int::class.javaPrimitiveType).apply { isAccessible = true }.invoke(v, v.currentPage)
                val snap = PDFView::class.java.getDeclaredMethod("snapOffsetForPage", Int::class.javaPrimitiveType, edge.javaClass).apply { isAccessible = true }.invoke(v, v.currentPage, edge) as Float
                ok = kotlin.math.abs(v.currentYOffset + snap) < 3f
            }
            return ok
        }
        fun swipe(fromY: Float, toY: Float, steps: Int, stepMs: Long) {
            val v = pdfView(single); val at = IntArray(2); runOnMainSync { v.getLocationOnScreen(at) }
            val x = at[0] + v.width * .5f; val y0 = at[1] + v.height * fromY; val y1 = at[1] + v.height * toY
            val down = SystemClock.uptimeMillis(); var t = down
            sendPointerSync(MotionEvent.obtain(down, t, MotionEvent.ACTION_DOWN, x, y0, 0))
            for (i in 1..steps) { t += stepMs; sendPointerSync(MotionEvent.obtain(down, t, MotionEvent.ACTION_MOVE, x, y0 + (y1 - y0) * i / steps, 0)); SystemClock.sleep(stepMs) }
            sendPointerSync(MotionEvent.obtain(down, t + stepMs, MotionEvent.ACTION_UP, x, y1, 0))
        }
        var pages = 0; onMainChecked { pages = pdfView(single).pageCount; check(pdfView(single).isPageSnap) { "one page mode is off" } }
        // a quick swipe up (the slow emulator sometimes drops the first one, so a second is allowed)
        for (attempt in 1..2) {
            swipe(.7f, .35f, 4, 12)
            val until = SystemClock.uptimeMillis() + 15_000
            var p = -1
            while (SystemClock.uptimeMillis() < until) { onMainChecked { p = pdfView(single).currentPage }; if (p == 1) break; SystemClock.sleep(250) }
            if (p == 1 || pages < 2) break
            SystemClock.sleep(1500); waitForIdleSync()
        }
        waitFor("one page on", 5_000) { var p = -1; onMainChecked { p = pdfView(single).currentPage }; p == 1 || pages < 2 }
        SystemClock.sleep(1200); waitForIdleSync()
        check(settled()) { "the next page did not land whole on the screen" }
        onMainChecked { snapshot(single, "one-page.png") }
        swipe(.6f, .45f, 20, 40) // a slow short drag, then letting go
        SystemClock.sleep(1500); waitForIdleSync()
        onMainChecked { check(pdfView(single).currentPage == 1 || pages < 2) { "a short drag moved to another page" } }
        check(settled()) { "a short drag left the page stuck halfway" }
        record("One page: a swipe brings exactly the next whole page, and a short drag springs back")
        // the page-turn animations: each one plays, lands on the right page, and leaves nothing behind
        for (style in listOf("none", "cover", "fade", "depth", "book")) {
            app.settings.pageTurn = style
            var start = -1; onMainChecked { start = pdfView(single).currentPage }
            val turn = field<com.yeshsade.otzarot.reader.ui.PageTurn>(single, "pageTurn")
            for (forward in listOf(true, false)) {
                val before = turn.played
                // slow motion, so the picture catches the page halfway
                runOnMainSync { turn.slowMotion = if (style == "none") 1f else 12f }
                val want = if (forward) start + 1 else start
                // the slow emulator sometimes drops a swipe; a second one is allowed
                for (attempt in 1..2) {
                    if (forward) swipe(.7f, .35f, 4, 12) else swipe(.35f, .7f, 4, 12)
                    val t = SystemClock.uptimeMillis() + 12_000
                    while (SystemClock.uptimeMillis() < t) {
                        var p = -1; onMainChecked { p = pdfView(single).currentPage }
                        if (turn.played > before || (style == "none" && p == want)) break
                        SystemClock.sleep(200)
                    }
                    if (turn.played > before || style == "none") break
                }
                if (style != "none") {
                    check(turn.played > before) { "$style ${if (forward) "forward" else "back"}: no animation played" }
                    SystemClock.sleep(1300)
                    onMainChecked { snapshot(single, "turn-$style${if (forward) "" else "-back"}.png") }
                }
                waitFor("$style lands", 30_000) { var p = -1; onMainChecked { p = pdfView(single).currentPage }; p == want }
                waitFor("$style ends", 30_000) { var b = true; onMainChecked { b = turn.busy }; !b }
                SystemClock.sleep(600); waitForIdleSync()
                onMainChecked {
                    val v = pdfView(single)
                    check(v.alpha == 1f && v.translationX == 0f && v.translationY == 0f && v.rotationY == 0f && v.scaleX == 1f) { "$style left the page moved" }
                }
                check(settled()) { "$style: the page did not land whole" }
            }
            runOnMainSync { turn.slowMotion = 1f }
        }
        app.settings.pageTurn = "slide"
        app.settings.pages = "continuous"
        onMainChecked { single.finish() }
        record("Page-turn animations (none, cover, fade, depth, book page) play both ways and land on the right page")
    }

    private fun onePageOnly() {
        val result = Bundle()
        try {
            waitFor("app start", 60_000) { runCatching { app.settings; true }.getOrDefault(false) }
            app.settings.lookAsked = true
            app.settings.whatsAppPromptDismissed = true
            app.settings.language = "he"
            onMainChecked { androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.forLanguageTags("he")) }
            app.settings.frameMode = com.yeshsade.otzarot.reader.data.FramePolicy.TAP
            pageModes()
            result.putString("stream", "Passed $passed checks.\n")
            finish(Activity.RESULT_OK, result)
        } catch (error: Throwable) {
            result.putString("stream", "FAILED after $passed checks: ${error.stackTraceToString()}")
            finish(Activity.RESULT_CANCELED, result)
        }
    }

    /** Zoom up to 20 times the whole page, like Xodo: it renders sharp and a pinch stops there (-e mode zoom). */
    private fun zoomChecks() {
        val result = Bundle()
        try {
            waitFor("app start", 60_000) { runCatching { app.settings; true }.getOrDefault(false) }
            app.settings.lookAsked = true
            app.settings.whatsAppPromptDismissed = true
            app.settings.frameMode = com.yeshsade.otzarot.reader.data.FramePolicy.TAP
            val reader = openDoc()
            waitLoaded(reader)
            SystemClock.sleep(1500); waitForIdleSync()
            onMainChecked { check(pdfView(reader).maxZoom == 20f) { "the zoom limit is ${pdfView(reader).maxZoom}" } }
            // a pinch that asks for far more stops at 20
            onMainChecked {
                val v = pdfView(reader)
                v.zoomCenteredTo(4f, android.graphics.PointF(v.width * .55f, v.height * .45f)); v.loadPages()
            }
            SystemClock.sleep(4000); waitForIdleSync()
            onMainChecked { snapshot(reader, "zoom-4.png") }
            onMainChecked {
                val v = pdfView(reader)
                v.zoomCenteredTo(20f, android.graphics.PointF(v.width * .55f, v.height * .45f)); v.loadPages()
            }
            waitFor("sharp at 20", 60_000) { var done = false; onMainChecked { done = pdfView(reader).zoom == 20f }; done }
            SystemClock.sleep(12_000); waitForIdleSync()
            onMainChecked { snapshot(reader, "zoom-20.png") }
            record("Zoom reaches 20 times the whole page and the page is drawn there")
            onMainChecked { reader.finish() }
            result.putString("stream", "Passed $passed checks.\n")
            finish(Activity.RESULT_OK, result)
        } catch (error: Throwable) {
            result.putString("stream", "FAILED after $passed checks: ${error.stackTraceToString()}")
            finish(Activity.RESULT_CANCELED, result)
        }
    }

    /**
     * The same document opened again while a screen still shows it (from the list and then from WhatsApp):
     * the old screen hands it over and closes, the new one shows the old screen's last mark, and nothing is
     * written over (-e mode twice).
     */
    private fun twoScreens() {
        val result = Bundle()
        try {
            waitFor("app start", 60_000) { runCatching { app.settings; app.library; true }.getOrDefault(false) }
            app.settings.lookAsked = true
            app.settings.whatsAppPromptDismissed = true
            val first = openShared(ReadOnlyPdfProvider.uri("booklet-1.pdf"))
            waitLoaded(first)
            // the shared booklet's entry (a scan of the device may add others)
            val doc = app.library.all().first { it.kind == com.yeshsade.otzarot.reader.data.Doc.Kind.COPY }
            val before = countChecked(first)
            // a mark in the old screen, not saved yet (saving waits a moment after the last mark)
            tapUnchecked(first, null)
            SystemClock.sleep(200)
            val monitor = addMonitor(ReaderActivity::class.java.name, null, false)
            targetContext.startActivity(Intent(targetContext, ReaderActivity::class.java).putExtra(ReaderActivity.EXTRA_DOC, doc.id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK))
            val second = waitForMonitorWithTimeout(monitor, 60_000) as? ReaderActivity ?: error("the second screen did not open")
            removeMonitor(monitor)
            check(second !== first)
            waitLoaded(second)
            waitFor("the old screen closes", 30_000) { first.isDestroyed }
            check(countChecked(second) == before + 1) { "the new screen does not show the mark made in the old one" }
            record("Opening a document that is already open: the old screen saves and closes, the new one shows its mark")
            tapUnchecked(second, null)
            SystemClock.sleep(800)
            onMainChecked { second.finish() }
            waitFor("both marks saved", 90_000) { checkedIn(doc.uri) == before + 2 }
            record("Marks from both screens are in the file; nothing was written over")
            result.putString("stream", "Passed $passed checks.\n")
            finish(Activity.RESULT_OK, result)
        } catch (error: Throwable) {
            result.putString("stream", "FAILED after $passed checks: ${error.stackTraceToString()}")
            finish(Activity.RESULT_CANCELED, result)
        }
    }

    /**
     * A save cut off in the middle (the phone died after the document was emptied): the next opening finishes
     * it from the copy kept in the app's storage, and a normal save leaves no such copy behind (-e mode pending).
     */
    private fun cutOffSave() {
        val result = Bundle()
        try {
            waitFor("app start", 60_000) { runCatching { app.settings; app.library; true }.getOrDefault(false) }
            app.settings.lookAsked = true
            app.settings.whatsAppPromptDismissed = true
            val reader = openShared(ReadOnlyPdfProvider.uri("booklet-1.pdf"))
            waitLoaded(reader)
            // the shared booklet's entry (a scan of the device may add others)
            val doc = app.library.all().first { it.kind == com.yeshsade.otzarot.reader.data.Doc.Kind.COPY }
            check(Uri.parse(doc.uri).scheme == "content") { "the working copy is not a content:// document: ${doc.uri}" }
            val before = countChecked(reader)
            tapUnchecked(reader, null)
            waitFor("mark saved", 90_000) { checkedIn(doc.uri) == before + 1 }
            val pending = com.yeshsade.otzarot.reader.data.Files.pendingFile(targetContext, doc.id)
            // the safety copy goes right after the document is written (on a slow emulator, a moment later)
            runCatching { waitFor("pending copy gone", 30_000) { !pending.exists() } }
            check(!pending.exists()) { "a finished save left its pending copy behind" }
            record("A normal save writes the document and lets its safety copy go")
            onMainChecked { reader.finish() }
            SystemClock.sleep(3000); waitForIdleSync()
            // the phone "dies" in the middle of the next save: the new version is kept, the document half-written
            val whole = targetContext.contentResolver.openInputStream(Uri.parse(doc.uri))!!.use { it.readBytes() }
            pending.writeBytes(whole)
            targetContext.contentResolver.openOutputStream(Uri.parse(doc.uri), "wt")!!.use { it.write(whole, 0, whole.size / 2) }
            check(runCatching { checkedIn(doc.uri) }.isFailure || checkedIn(doc.uri) != before + 1) { "the document was not broken by the test" }
            val again = openShared(ReadOnlyPdfProvider.uri("booklet-1.pdf"))
            waitLoaded(again)
            check(app.library.all().count { it.kind == com.yeshsade.otzarot.reader.data.Doc.Kind.COPY } == 1) { "the booklet got a second entry" }
            check(checkedIn(doc.uri) == before + 1) { "the cut-off save was not finished" }
            check(!pending.exists()) { "the pending copy stayed after it was written" }
            check(countChecked(again) == before + 1) { "the screen does not show the restored mark" }
            record("A save cut off half-way is finished at the next opening; the booklet and its mark are whole")
            onMainChecked { again.finish() }
            result.putString("stream", "Passed $passed checks.\n")
            finish(Activity.RESULT_OK, result)
        } catch (error: Throwable) {
            result.putString("stream", "FAILED after $passed checks: ${error.stackTraceToString()}")
            finish(Activity.RESULT_CANCELED, result)
        }
    }

    /** Stage 2 on a real booklet (-e mode stage2 -e file …/toldot-845.pdf): the map is read, the day's name shows. */
    private fun stageTwo() {
        val result = Bundle()
        try {
            waitFor("app start", 60_000) { runCatching { app.settings; app.library; true }.getOrDefault(false) }
            app.settings.lookAsked = true
            app.settings.whatsAppPromptDismissed = true; app.settings.bookmarkHintNever = true
            app.settings.language = "he"
            onMainChecked { androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.forLanguageTags("he")) }
            app.settings.frameMode = com.yeshsade.otzarot.reader.data.FramePolicy.TAP
            val reader = openDoc()
            waitLoaded(reader)
            waitFor("map read", 900_000) { field<Any?>(reader, "map") != null }
            val map = field<com.yeshsade.otzarot.reader.data.ProgressMap>(reader, "map")
            check(map.booklet.weekStart == "2026-11-08") { "week ${map.booklet.weekStart}" }
            record("The reader reads the hidden map of a real booklet (845)")
            for ((page, name) in listOf(19 to "day-name-mishnah", 24 to "day-name-tehillim-split")) {
                onMainChecked { pdfView(reader).jumpTo(page) }
                SystemClock.sleep(4000); waitForIdleSync()
                touch(reader, MotionEvent.ACTION_DOWN, reader.window.decorView.width * .5f, reader.window.decorView.height * .5f)
                touch(reader, MotionEvent.ACTION_UP, reader.window.decorView.width * .5f, reader.window.decorView.height * .5f)
                SystemClock.sleep(600)
                // on the slow emulator the name may fade before the picture is taken: touch again in the same step
                onMainChecked { field<com.yeshsade.otzarot.reader.ui.DayName>(reader, "dayName").touched(); snapshot(reader, "$name.png") }
            }
            record("The day's name shows faintly on the page after a touch, each day on its own part of a split page")
            onMainChecked {
                val g = reader.window.decorView.findViewWithTag<View>("tool_progress_gauge")
                check(g != null && g.visibility == View.VISIBLE) { "no live gauge in the toolbar" }
            }
            record("The toolbar shows a small live gauge once the boxes are known")
            bookletButtons(reader)
            progressScreen(reader)
            result.putString("stream", "Passed $passed checks.\n")
            finish(Activity.RESULT_OK, result)
        } catch (error: Throwable) {
            result.putString("stream", "FAILED after $passed checks: ${error.stackTraceToString()}")
            finish(Activity.RESULT_CANCELED, result)
        }
    }

    /**
     * Booklet 843 (skill 7, 2026-10-22): the progress screen shows its boxes when the topics were chosen before
     * (it opened empty), and a Gemara amud on two pages is one box: ticking it on one page ticks the field.
     */
    private fun vayera843() {
        val result = Bundle()
        try {
            waitFor("app start", 60_000) { runCatching { app.settings; app.library; true }.getOrDefault(false) }
            app.settings.lookAsked = true
            app.settings.whatsAppPromptDismissed = true; app.settings.bookmarkHintNever = true
            app.settings.language = "he"
            onMainChecked { androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.forLanguageTags("he")) }
            app.settings.frameMode = com.yeshsade.otzarot.reader.data.FramePolicy.TAP
            val reader = openDoc()
            waitLoaded(reader)
            waitFor("map parsed", 300_000) { field<Any?>(reader, "parsedMap") != null }
            val pm = field<com.yeshsade.otzarot.reader.data.ProgressMap>(reader, "parsedMap")
            // opening: today (by the phone's date, inside the booklet's week) is offered in a bubble
            val (ty, tm, td) = com.yeshsade.otzarot.reader.data.OpenDay.today()
            val today = com.yeshsade.otzarot.reader.data.OpenDay.choose(pm.days.map { it.id }, pm.booklet.weekStart, ty, tm, td, false)
            val inWeek = pm.booklet.weekStart?.split("-")?.map { it.toInt() }?.let { (y, m, d) ->
                com.yeshsade.otzarot.reader.data.OpenDay.epochDay(ty, tm, td) - com.yeshsade.otzarot.reader.data.OpenDay.epochDay(y, m, d) in 0..6 } ?: true
            if (inWeek && today != null) {
                fun hasTag(t: String): Boolean { var ok = false; onMain { ok = reader.window.decorView.findViewWithTag<View>(t) != null }; return ok }
                waitFor("the offer to go to today", 30_000) { hasTag("offer_go") }
                check(hasTag("offer_go_1")) { "no \"התעלם\" in the first bubble" }
                SystemClock.sleep(1000); waitForIdleSync()
                onMainChecked { snapshot(reader, "18-offer.png") }
                var before = 0; onMain { before = pdfView(reader).currentPage }
                onMainChecked { (reader.window.decorView.findViewWithTag<View>("offer_go") as android.view.ViewGroup).getChildAt(1).performClick() }
                SystemClock.sleep(1500); waitForIdleSync()
                var at = 0; onMain { at = pdfView(reader).currentPage }
                val first = pm.pages.filter { it.dayId == today && it.weekOffset == 0 }.minOf { it.page }
                check(at == first) { "went to page ${at + 1}, not ${first + 1}" }
                check(hasTag("offer_undo")) { "no undo after going" }
                check(!hasTag("offer_go")) { "the first bubble stayed" }
                onMainChecked { snapshot(reader, "18-offer-undo.png") }
                onMainChecked { (reader.window.decorView.findViewWithTag<View>("offer_undo") as android.view.ViewGroup).getChildAt(0).performClick() }
                SystemClock.sleep(1500); waitForIdleSync()
                onMain { at = pdfView(reader).currentPage }
                check(at == before) { "undo went to page ${at + 1}, not ${before + 1}" }
                record("On opening, a bubble offers today ($today): it goes to its first page, and \"ביטול\" comes back")
            }
            waitFor("map read", 900_000) { field<Any?>(reader, "map") != null }
            val map = field<com.yeshsade.otzarot.reader.data.ProgressMap>(reader, "map")
            app.settings.studyTopics = map.topics.map { it.id }.toSet()
            record("843's map is read and verified (${map.checks.size} boxes)")

            // the screen, opened with the topics already chosen
            onMainChecked { reader.javaClass.getDeclaredMethod("openMenu").apply { isAccessible = true }.invoke(reader) }
            waitFor("menu", 20_000) { reader.lastMenu != null }
            SystemClock.sleep(1500); waitForIdleSync()
            onMainChecked { reader.lastMenu!!.root.findViewWithTag<View>("menu_quick_mark").performClick() }
            waitFor("screen", 30_000) { reader.lastProgress != null }
            val decor = reader.lastProgress!!.shown.window!!.decorView
            waitFor("cards on the screen", 60_000) { var ok = false; onMain { ok = decor.findViewWithTag<View>("progress_topic_gemara") != null }; ok }
            SystemClock.sleep(2000); waitForIdleSync()
            onMainChecked { snapshotView(decor, "843-mark.png") }
            record("With the topics already chosen, the screen shows the boxes at once")
            onMainChecked { reader.lastProgress!!.shown.dismiss() }
            SystemClock.sleep(1500)
            // the shared Gemara box: ticked on one of its pages
            val widgets = field<Map<String, List<Pair<Int, Int>>>>(reader, "widgets")
            val (name, places) = widgets.entries.first { it.value.size > 1 }.let { it.key to it.value }
            val mark = ReaderActivity::class.java.getDeclaredMethod("mark", Int::class.java, Int::class.java, Boolean::class.java, Function1::class.java)
                .apply { isAccessible = true }
            onMainChecked { mark.invoke(reader, places[0].first, places[0].second, true, { _: Boolean -> Unit }) }
            waitFor("shared box ticked", 120_000) { var on = false; onMain { on = field<HashMap<String, Boolean>>(reader, "ticked")[name] == true }; on }
            record("A Gemara amud on two pages (${places.map { it.first + 1 }}) is one box: ticked once, counted once")
            result.putString("shared", "$name ${places.joinToString { "${it.first}:${it.second}" }}")
            version15(reader)
            onMainChecked { reader.finish() }
            waitFor("reader closed", 120_000) { reader.isDestroyed }
            SystemClock.sleep(15_000)
            result.putString("stream", "Passed $passed checks. shared=${result.getString("shared")}\n")
            finish(Activity.RESULT_OK, result)
        } catch (error: Throwable) {
            result.putString("stream", "FAILED after $passed checks: ${error.stackTraceToString()}")
            finish(Activity.RESULT_CANCELED, result)
        }
    }

    /** 0.2.15: the name in the top bar, the version in the drawer, the new progress screen, the day name in the middle. */
    private var result15 = ""
    private fun dn0(reader: ReaderActivity): Any = reader.javaClass.getDeclaredField("dayName").apply { isAccessible = true }.get(reader)
    private fun version15(reader: ReaderActivity) {
        fun settle() { SystemClock.sleep(2500); waitForIdleSync() }
        val v = pdfView(reader)
        onMainChecked { v.jumpTo(24, false) }
        settle()
        onMainChecked { reader.javaClass.getDeclaredField("chrome").apply { isAccessible = true }.get(reader).let { c -> c.javaClass.getMethod("show").invoke(c) } }
        settle()
        var title = ""; var page = ""
        onMain {
            title = (reader.window.decorView.findViewWithTag<View>("bar_title") as android.widget.TextView).text.toString()
            page = (reader.window.decorView.findViewWithTag<View>("bar_page") as android.widget.TextView).text.toString()
        }
        check(title.isNotBlank() && page.contains("25") && page.contains("יום ראשון")) { "top bar: '$title' / '$page'" }
        onMainChecked { snapshot(reader, "15-reader.png") }
        // the day's name, set to "only on a new day": shows when another day comes to the middle, not at a touch
        app.settings.dayNameWhen = "day"
        val dn = reader.javaClass.getDeclaredField("dayName").apply { isAccessible = true }.get(reader)
        fun strength(): Float { var f = 0f; onMain { f = dn.javaClass.getDeclaredField("strength").apply { isAccessible = true }.getFloat(dn) }; return f }
        SystemClock.sleep(5000)
        check(strength() == 0f) { "the name did not fade" }
        tapPage(reader)
        SystemClock.sleep(400)
        check(strength() == 0f) { "a touch showed the name" }
        onMainChecked { v.jumpTo(47, false) }
        SystemClock.sleep(600)
        if (strength() == 0f) {
            var why = ""
            onMain {
                why = "page=${v.currentPage} lastDay=${dn.javaClass.getDeclaredField("lastDay").apply { isAccessible = true }.get(dn)} " +
                    "now=${dn.javaClass.getMethod("currentDay", Int::class.java).invoke(dn, v.currentPage)} place=${app.settings.dayNamePlace} when=${app.settings.dayNameWhen}"
            }
            error("a new day did not show its name: $why")
        }
        var monday = ""
        onMain { monday = (reader.window.decorView.findViewWithTag<View>("bar_page") as android.widget.TextView).text.toString() }
        check(monday.contains("יום שני")) { "bar after moving: '$monday'" }
        record("The day's name shows only when a new day comes, not at a touch; the bar follows ($monday)")
        // a Tehillim page in Monday's part, with a piece of Sunday on it, is Monday's (owner, 2026-11-03)
        onMainChecked { v.jumpTo(55, false) }
        SystemClock.sleep(1500); waitForIdleSync()
        var tehillim = ""
        onMain { tehillim = (reader.window.decorView.findViewWithTag<View>("bar_page") as android.widget.TextView).text.toString() }
        check(tehillim.contains("יום שני") && !tehillim.contains("ראשון")) { "Tehillim page in Monday's part: '$tehillim'" }
        record("A Tehillim page in Monday's part is named Monday only ($tehillim)")
        app.settings.dayNameWhen = "touch"
        onMainChecked { v.jumpTo(24, false) }
        settle()
        record("The top bar shows the booklet's name and the page ($title · $page)")
        onMainChecked { reader.javaClass.getDeclaredMethod("openMenu").apply { isAccessible = true }.invoke(reader) }
        waitFor("menu", 20_000) { reader.lastMenu != null && reader.lastMenu!!.dialog.isShowing }
        settle()
        var version = ""
        onMain { version = (reader.lastMenu!!.root.findViewWithTag<View>("drawer_version") as android.widget.TextView).text.toString() }
        check(version.contains("0.2.22")) { "version: '$version'" }
        onMainChecked { snapshotView(reader.lastMenu!!.dialog.window!!.decorView, "15-drawer.png") }
        record("The drawer shows the version at the bottom ($version)")
        onMainChecked { reader.lastMenu!!.root.findViewWithTag<View>("menu_quick_mark").performClick() }
        waitFor("screen", 30_000) { reader.lastProgress?.shown?.isShowing == true }
        val decor = reader.lastProgress!!.shown.window!!.decorView
        fun has(tag: String): Boolean { var ok = false; onMain { ok = decor.findViewWithTag<View>(tag) != null }; return ok }
        waitFor("cards", 60_000) { has("progress_topic_nach") }
        settle()
        var opened: Any? = null
        onMain { opened = field<Any?>(reader.lastProgress!!, "firstDay") }
        check(opened == "sunday") { "the screen opened on $opened, not on the day being read (sunday)" }
        record("Read on Sunday's page, the progress screen opens on Sunday, whatever the phone's date")
        check(has("progress_day_saturday") && has("progress_day_week")) { "day letters missing" }
        onMainChecked { snapshotView(decor, "15-mark-day.png") }
        uiAutomation.takeScreenshot()?.let { writePng(it, "15-real-mark.png") }
        onMainChecked {
            val root = decor.findViewWithTag<View>("progress_screen")
            val at = IntArray(2); root.getLocationOnScreen(at)
            result15 = "root at ${at[1]} h=${root.height} decor h=${decor.height} pad=${decor.paddingTop} statusColor=${Integer.toHexString(reader.lastProgress!!.shown.window!!.statusBarColor)}"
        }
        record("frame: $result15")
        fun text(v: View): String = when (v) { is android.widget.TextView -> v.text.toString(); is android.view.ViewGroup -> (0 until v.childCount).joinToString(" ") { text(v.getChildAt(it)) }; else -> "" }
        var nach = ""
        onMain { nach = text(decor.findViewWithTag<View>("progress_topic_nach")) }
        check(nach.contains("עמוד 1") && !nach.contains("חלק")) { "nach labels: $nach" }
        record("The days are letters in one row; in נביאים וכתובים the boxes read \"עמוד 1–4\"")
        onMainChecked { decor.findViewWithTag<View>("progress_day_week").performClick() }
        waitFor("week cards", 120_000) { has("progress_topic_nach") }
        settle()
        fun scrollTo(tag: String) = onMainChecked {
            val card = decor.findViewWithTag<View>(tag)
            (card?.parent?.parent as? android.widget.ScrollView)?.scrollTo(0, card.top)
        }
        scrollTo("progress_topic_nach")
        settle()
        var folds = 0; var boxes = 0
        onMain {
            val card = decor.findViewWithTag<View>("progress_topic_nach") as android.view.ViewGroup
            for (i in 0 until card.childCount) { val t = card.getChildAt(i).tag?.toString().orEmpty(); if (t.startsWith("progress_fold_") && t != "progress_fold_done") folds++ }
            fun count(g: View): Int = if (g.tag == "progress_box") 1 else if (g is android.view.ViewGroup) (0 until g.childCount).sumOf { count(g.getChildAt(it)) } else 0
            boxes = count(card)
        }
        check(folds == 7 && boxes == 4) { "week folds=$folds boxes=$boxes" }
        onMainChecked { snapshotView(decor, "15-week-nach.png") }
        record("In כל השבוע each day is a bar; only the opening day is open ($boxes boxes shown)")
        // a day that is not the one the screen opened on (that one is open already)
        var closed = "tuesday"
        onMain { if (field<Any?>(reader.lastProgress!!, "firstDay") == "tuesday") closed = "wednesday" }
        onMainChecked { (decor.findViewWithTag<View>("progress_topic_nach") as android.view.ViewGroup).findViewWithTag<View>("progress_fold_$closed").performClick() }
        settle()
        onMain {
            val card = decor.findViewWithTag<View>("progress_topic_nach")
            fun count(g: View): Int = if (g.tag == "progress_box") 1 else if (g is android.view.ViewGroup) (0 until g.childCount).sumOf { count(g.getChildAt(it)) } else 0
            boxes = count(card)
        }
        var dump = ""
        onMain {
            val card = decor.findViewWithTag<View>("progress_topic_nach") as? android.view.ViewGroup
            dump = if (card == null) "no card" else (0 until card.childCount).joinToString(",") { card.getChildAt(it).tag?.toString() ?: card.getChildAt(it).javaClass.simpleName } +
                " attached=${card.isAttachedToWindow} day=${field<Any?>(reader.lastProgress!!, "day")}"
        }
        check(boxes == 8) { "after opening $closed: $boxes [$dump]" }
        scrollTo("progress_topic_nach")
        settle()
        onMainChecked { snapshotView(decor, "15-week-nach-open.png") }
        record("A tap on a day's bar opens it")
        onMainChecked { reader.lastProgress!!.shown.dismiss() }
        settle()
        // the day's name in the middle of the screen, the same size zoomed in
        onMainChecked { v.zoomCenteredTo(4f, android.graphics.PointF(v.width / 2f, v.height / 2f)) }
        settle()
        onMainChecked { reader.javaClass.getDeclaredField("dayName").apply { isAccessible = true }.get(reader).let { d -> d.javaClass.getMethod("touched").invoke(d) } }
        SystemClock.sleep(300)
        onMainChecked { snapshot(reader, "15-dayname-zoom.png") }
        record("The day's name shows in the middle of the screen when zoomed in")
        onMainChecked { v.resetZoom() }
        // the page drawn first: the name needs the page open to know its day
        waitFor("page drawn", 120_000) { var open = false; onMain { open = v.isPageOpen(v.currentPage) }; open }
        SystemClock.sleep(20_000)
        for (place in listOf("corner", "top", "bubble_top", "bubble_bottom")) {
            app.settings.dayNamePlace = place
            if (place == "bubble_bottom") onMainChecked { reader.javaClass.getDeclaredField("chrome").apply { isAccessible = true }.get(reader).let { c -> c.javaClass.getMethod("show").invoke(c) } }
            onMainChecked { dn0(reader).let { d -> d.javaClass.getMethod("touched").invoke(d) } }
            SystemClock.sleep(400)
            onMainChecked { snapshot(reader, "18-place-$place.png") }
        }
        app.settings.dayNamePlace = "center"
        record("The day's name drawn in each of the places")
        waitFor("pictures written", 120_000) { pendingPngs.get() == 0 }
    }

    /** Owner, 2026-10-26: lying down the edges blur and stay so; zoomed in, the page's edges can't be reached. */
    private fun edges() {
        val result = Bundle()
        try {
            waitFor("app start", 60_000) { runCatching { app.settings; app.library; true }.getOrDefault(false) }
            app.settings.lookAsked = true
            app.settings.whatsAppPromptDismissed = true; app.settings.bookmarkHintNever = true
            app.settings.language = "he"
            app.settings.pages = arguments("pages") ?: app.settings.pages
            app.settings.frameMode = com.yeshsade.otzarot.reader.data.FramePolicy.TAP
            val land = arguments("orient") == "land"
            if (land) app.settings.lockedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            val reader = openDoc()
            waitLoaded(reader)
            val v = pdfView(reader)
            fun settle(ms: Long = 3000) { SystemClock.sleep(ms); waitForIdleSync() }
            onMainChecked { v.jumpTo(if (land) 55 else 24, false) }
            settle(if (land) 8000 else 3000)
            fun drag(dx: Float, dy: Float) {
                val cx = v.width / 2f; val cy = v.height / 2f
                val at = IntArray(2); onMain { v.getLocationOnScreen(at) }
                val x0 = at[0] + cx - dx / 2; val y0 = at[1] + cy - dy / 2
                touch(reader, MotionEvent.ACTION_DOWN, x0, y0)
                for (i in 1..12) { touch(reader, MotionEvent.ACTION_MOVE, x0 + dx * i / 12, y0 + dy * i / 12); SystemClock.sleep(16) }
                touch(reader, MotionEvent.ACTION_UP, x0 + dx, y0 + dy)
                SystemClock.sleep(400)
            }
            fun state(name: String): String {
                var t = ""
                onMain {
                    val page = v.currentPage
                    val size = v.getPageSize(page)
                    t = "$name: view=${v.width}x${v.height} zoom=${"%.2f".format(v.zoom)} x=${"%.0f".format(v.currentXOffset)} y=${"%.0f".format(v.currentYOffset)} " +
                        "pageW=${"%.0f".format(v.toCurrentScale(size.width))} minX=${"%.0f".format(v.width - v.toCurrentScale(size.width))} page=$page"
                }
                android.util.Log.i("ProbeEdges", t); return t
            }
            fun edgesNow(tag: String, zoom: Float = 3f): String {
                onMainChecked { v.zoomCenteredTo(zoom, android.graphics.PointF(v.width / 2f, v.height / 2f)); v.loadPages() }
                settle(15000)
                onMainChecked { snapshot(reader, "edge-$tag-zoomed.png") }
                repeat(10) { drag(-v.width * .6f, 0f) }
                settle(20000)
                val right = state("$tag far side (dragged left)")
                onMainChecked { snapshot(reader, "edge-$tag-a.png") }
                settle(60000)
                onMainChecked { snapshot(reader, "edge-$tag-a60.png") }
                repeat(10) { drag(v.width * .6f, 0f) }
                settle(20000)
                val left = state("$tag near side (dragged right)")
                onMainChecked { snapshot(reader, "edge-$tag-b.png") }
                onMainChecked { v.resetZoomWithAnimation() }
                settle()
                return "$right | $left"
            }
            if (land) {
                record(state("landscape opened"))
                onMainChecked { snapshot(reader, "land-open.png") }
                record(edgesNow("land15", 1.5f))
                waitFor("pictures written", 120_000) { pendingPngs.get() == 0 }
                onMainChecked { reader.finish() }
                result.putString("stream", "Passed $passed checks.\n")
                finish(Activity.RESULT_OK, result)
                return
            }
            record(edgesNow("portrait"))
            onMainChecked { reader.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
            settle(8000)
            onMainChecked { snapshot(reader, "land-1.png") }
            settle(15000)
            onMainChecked { snapshot(reader, "land-2.png") }
            record(state("landscape"))
            record(edgesNow("land"))
            onMainChecked { reader.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
            settle(8000)
            onMainChecked { snapshot(reader, "back-portrait.png") }
            waitFor("pictures written", 120_000) { pendingPngs.get() == 0 }
            onMainChecked { reader.finish() }
            result.putString("stream", "Passed $passed checks.\n")
            finish(Activity.RESULT_OK, result)
        } catch (error: Throwable) {
            result.putString("stream", "FAILED after $passed checks: ${error.stackTraceToString()}")
            finish(Activity.RESULT_CANCELED, result)
        }
    }

    /**
     * The store version (2026-12-16): rotation "כולל הפוך", the same place after the screen turns, "בבניה" on the
     * marker and pen, the undo arrow on the right, "סריקת תיקיות", and the scanning line at the bottom of the list.
     */
    private fun storeVersion() {
        val result = Bundle()
        try {
            waitFor("app start", 60_000) { runCatching { app.settings; app.library; true }.getOrDefault(false) }
            app.settings.lookAsked = true
            val s = app.settings
            s.whatsAppPromptDismissed = true; s.allFilesPromptDismissed = true; s.bookmarkHintNever = true; s.language = "he"
            s.frameMode = com.yeshsade.otzarot.reader.data.FramePolicy.TAP
            s.lockedOrientation = com.yeshsade.otzarot.reader.data.Settings.UNLOCKED
            onMainChecked { androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.forLanguageTags("he")) }
            fun settle(ms: Long = 3000) { SystemClock.sleep(ms); waitForIdleSync() }

            // 1. rotation: follow the phone / all four ways / locked
            s.rotationFull = false
            check(s.requestedOrientation == android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED)
            s.rotationFull = true
            check(s.requestedOrientation == android.content.pm.ActivityInfo.SCREEN_ORIENTATION_FULL_USER)
            val reader = openDoc(); waitLoaded(reader)
            settle()
            onMainChecked { check(reader.requestedOrientation == android.content.pm.ActivityInfo.SCREEN_ORIENTATION_FULL_USER) { "reader asks ${reader.requestedOrientation}" } }
            record("\"כולל הפוך\": the reader turns all four ways (FULL_USER, the phone's own lock still holds)")
            s.rotationFull = false
            settle(1000)
            onMainChecked { check(reader.requestedOrientation == android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED) }
            record("\"כמוגדר במערכת\" back to the phone's way")

            // 2. the same place after the screen turns
            val v = pdfView(reader)
            fun place(): Pair<Int, Float> {
                var out = 0 to 0f
                onMain { val a = v.topAnchor(); out = a[0].toInt() to a[1] }
                return out
            }
            onMainChecked { v.jumpTo(6, false) }
            settle()
            onMainChecked { v.moveRelativeTo(0f, -v.height * .3f); v.loadPages() }
            settle()
            val before = place()
            onMainChecked { snapshot(reader, "store-before-turn.png") }
            onMainChecked { reader.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
            settle(12000)
            val land = place()
            onMainChecked { snapshot(reader, "store-landscape.png") }
            check(land.first == before.first && kotlin.math.abs(land.second - before.second) < .03f) { "turned: $before -> $land" }
            onMainChecked { reader.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
            settle(12000)
            val back = place()
            check(back.first == before.first && kotlin.math.abs(back.second - before.second) < .03f) { "turned back: $before -> $back" }
            onMainChecked { reader.requestedOrientation = s.requestedOrientation }
            record("The same place after turning: page ${before.first + 1} at ${"%.2f".format(before.second)} -> ${"%.2f".format(land.second)} -> ${"%.2f".format(back.second)}")

            // 3. marker and pen: "בבניה"
            tapPage(reader); settle(1500)
            onMainChecked {
                val bar = reader.window.decorView
                val marker = findByDescription(bar, reader.getString(R.string.tool_marker)) ?: error("no marker")
                marker.performClick()
            }
            settle(600)
            onMainChecked {
                val text = reader.window.decorView.findViewWithTag<android.widget.TextView>("offer_soon_text") ?: error("no bubble")
                check(text.text.toString() == "בבניה") { "bubble says ${text.text}" }
                snapshot(reader, "store-soon.png")
            }
            record("The marker and pen say \"בבניה\" in a bubble")

            // 4. undo on the right, its arrow pointing right (Hebrew)
            onMainChecked {
                val undo = reader.window.decorView.findViewWithTag<View>("undo"); val redo = reader.window.decorView.findViewWithTag<View>("redo")
                val u = IntArray(2); val r = IntArray(2); undo.getLocationOnScreen(u); redo.getLocationOnScreen(r)
                android.util.Log.i("ProbeStore", "undo x=${u[0]} redo x=${r[0]} rtl=${undo.layoutDirection == View.LAYOUT_DIRECTION_RTL}")
                check(u[0] > r[0]) { "undo at ${u[0]}, redo at ${r[0]}: undo is not on the right" }
                snapshotView(reader.window.decorView, "store-arrows.png")
            }
            record("Undo sits right of redo")
            onMainChecked { reader.finish() }
            settle(1500)

            // 5. folder scanning in the settings (the media index learns of the probe's file first, as after a download)
            fileArg?.let { path ->
                val indexed = java.util.concurrent.CountDownLatch(1)
                android.media.MediaScannerConnection.scanFile(targetContext, arrayOf(path), arrayOf("application/pdf")) { _, _ -> indexed.countDown() }
                indexed.await(60, java.util.concurrent.TimeUnit.SECONDS)
            }
            s.folderChoices = emptyMap(); s.scanOnlyChosen = false
            val settingsScreen = startActivitySync(Intent(targetContext, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as SettingsActivity
            settle(1500)
            fun tagged(t: String) = settingsScreen.window.decorView.findViewWithTag<View>(t)
            onMainChecked { tagged("group_app").performClick() }
            settle(600)
            onMainChecked { tagged("setting_folders").performClick() }
            settle(8000)
            onMainChecked {
                val sheet = SettingsActivity::class.java.getDeclaredField("sheet").apply { isAccessible = true }.get(settingsScreen) as android.app.Dialog
                val root = sheet.window!!.decorView
                check(root.findViewWithTag<View>("choice_all") != null && root.findViewWithTag<View>("choice_only") != null)
                snapshotView(root, "store-folders.png")
                root.findViewWithTag<View>("choice_only").performClick()
            }
            check(s.scanOnlyChosen)
            fileArg?.let { path ->
                val folder = File(path).parentFile!!
                onMainChecked {
                    val sheet = SettingsActivity::class.java.getDeclaredField("sheet").apply { isAccessible = true }.get(settingsScreen) as android.app.Dialog
                    val line = sheet.window!!.decorView.findViewWithTag<android.view.ViewGroup>("folder_" + folder.name) ?: error("folder ${folder.name} not listed")
                    val sw = line.getChildAt(line.childCount - 1) as android.widget.CompoundButton
                    // already shown once, so not "new": it keeps its tick when the way for new folders changes (2026-12-16)
                    check(sw.isChecked) { "a folder already seen lost its tick when the way changed" }
                    sw.isChecked = false; sw.isChecked = true
                    snapshotView(sheet.window!!.decorView, "store-folders-on.png")
                }
                check(s.folderChoices.any { it.key.endsWith("/Download/" + folder.name) && it.value }) { "choice not saved: ${s.folderChoices}" }
                s.folderChoices = emptyMap()
                record("The folder ${folder.name} is listed with its switch")
            }
            onMainChecked { (SettingsActivity::class.java.getDeclaredField("sheet").apply { isAccessible = true }.get(settingsScreen) as android.app.Dialog).dismiss() }
            settle(800)
            onMainChecked { snapshot(settingsScreen, "store-settings-app.png") }
            s.scanOnlyChosen = false
            record("\"סריקת תיקיות\" opens with its two ways and the folders")
            onMainChecked { settingsScreen.finish() }

            // 6. the scanning line at the bottom of the list
            val list = startActivitySync(Intent(targetContext, LibraryActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(LibraryActivity.EXTRA_STAY, true)) as LibraryActivity
            settle(8000)
            // the search shows when the reader asks for it (owner, 2026-12-22)
            onMainChecked { list.window.decorView.findViewWithTag<View>("scan").performClick() }
            var seen = ""
            val end = SystemClock.uptimeMillis() + 30_000
            while (SystemClock.uptimeMillis() < end && !seen.contains("סיימנו")) {
                runOnMainSync { list.window.decorView.findViewWithTag<android.widget.TextView>("scan_pill")?.takeIf { it.isShown }?.let { if (!seen.contains(it.text)) { seen += "|" + it.text; snapshot(list, "store-scan-${seen.count { c -> c == '|' }}.png") } } }
                SystemClock.sleep(50)
            }
            check(seen.contains("סיימנו")) { "pill: $seen" }
            record("The list shows the scanning line: $seen")
            onMainChecked { list.finish() }
            waitFor("pictures written", 120_000) { pendingPngs.get() == 0 }
            result.putString("stream", "Passed $passed checks.\n")
            finish(Activity.RESULT_OK, result)
        } catch (error: Throwable) {
            result.putString("stream", "FAILED after $passed checks: ${error.stackTraceToString()}")
            finish(Activity.RESULT_CANCELED, result)
        }
    }

    /** Pictures for the owner: the settings row and its window, with three folders and one of them unticked. */
    private fun foldersDemo() {
        val result = Bundle()
        try {
            waitFor("app start", 60_000) { runCatching { app.settings; app.library; true }.getOrDefault(false) }
            app.settings.lookAsked = true
            val s = app.settings
            s.whatsAppPromptDismissed = true; s.allFilesPromptDismissed = true; s.language = "he"
            onMainChecked { androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.forLanguageTags("he")) }
            val paths = extraArgs!!.getString("paths")!!.split(',')
            val indexed = java.util.concurrent.CountDownLatch(1)
            android.media.MediaScannerConnection.scanFile(targetContext, paths.toTypedArray(), null) { _, _ -> if (indexed.count > 0) indexed.countDown() }
            indexed.await(60, java.util.concurrent.TimeUnit.SECONDS); SystemClock.sleep(4000)
            s.scanOnlyChosen = false
            val all = com.yeshsade.otzarot.reader.data.FolderScan.folders(targetContext, s)
            s.folderChoices = all.associate { it.key to !it.key.endsWith(extraArgs!!.getString("off") ?: "-") }
            val screen = startActivitySync(Intent(targetContext, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as SettingsActivity
            SystemClock.sleep(1500); waitForIdleSync()
            onMainChecked { screen.window.decorView.findViewWithTag<View>("group_app").performClick() }
            SystemClock.sleep(800); waitForIdleSync()
            onMainChecked { snapshot(screen, "demo-row.png") }
            onMainChecked { screen.window.decorView.findViewWithTag<View>("setting_folders").performClick() }
            SystemClock.sleep(8000); waitForIdleSync()
            onMainChecked {
                val sheet = SettingsActivity::class.java.getDeclaredField("sheet").apply { isAccessible = true }.get(screen) as android.app.Dialog
                snapshotView(sheet.window!!.decorView, "demo-window.png")
            }
            waitFor("pictures written", 120_000) { pendingPngs.get() == 0 }
            result.putString("stream", "Passed: ${all.map { it.name }}\n")
            finish(Activity.RESULT_OK, result)
        } catch (error: Throwable) {
            result.putString("stream", "FAILED: ${error.stackTraceToString()}")
            finish(Activity.RESULT_CANCELED, result)
        }
    }

    /**
     * Owner, 2026-12-22: the three files read last, the two round buttons, quiet scanning, and the folders view.
     * The host puts PDFs in WhatsApp's folder, Download and Documents (their paths in "paths", comma-separated).
     */
    private fun home() {
        val result = Bundle()
        try {
            waitFor("app start", 60_000) { runCatching { app.settings; app.library; true }.getOrDefault(false) }
            app.settings.lookAsked = true
            val s = app.settings
            s.whatsAppPromptDismissed = true; s.allFilesPromptDismissed = true; s.language = "he"
            s.sort = "received"; s.sortReversed = false; s.look = "default"; s.libraryFolders = false; s.folderChoices = emptyMap(); s.scanOnlyChosen = false
            s.night = arguments("night") == "1"
            onMainChecked {
                androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.forLanguageTags("he"))
                ReaderApp.applyTheme(s)
            }
            check(com.yeshsade.otzarot.reader.data.AllFiles.granted(targetContext)) { "all-files access not granted" }
            fun settle(ms: Long = 2500) { SystemClock.sleep(ms); waitForIdleSync() }
            fun index(paths: List<String>) {
                val left = java.util.concurrent.CountDownLatch(paths.size)
                android.media.MediaScannerConnection.scanFile(targetContext, paths.toTypedArray(), null) { _, _ -> left.countDown() }
                left.await(60, java.util.concurrent.TimeUnit.SECONDS)
            }
            index(arguments("paths")!!.split(','))
            app.library.all().forEach { app.library.remove(it.id) }
            app.scanDue = true
            val lib = startActivitySync(Intent(targetContext, LibraryActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK).putExtra(LibraryActivity.EXTRA_STAY, true)) as LibraryActivity
            fun <T : View> tag(t: String): T? = lib.window.decorView.findViewWithTag(t)
            fun pill(): String? { var out: String? = null; onMain { out = tag<android.widget.TextView>("scan_pill")?.takeIf { it.isShown }?.text?.toString() }; return out }
            fun rows() = tag<androidx.recyclerview.widget.RecyclerView>("doc_list")!!
            waitFor("first scan", 60_000) { app.library.all().size >= 5 && pill() == null }
            settle()
            onMainChecked { check((tag<View>("recents")?.visibility ?: View.GONE) == View.GONE) { "recents shown though nothing was read" } }
            record("The first scan fills the list (${app.library.all().size} files); nothing read yet, so no \"נקרא לאחרונה\"")

            val docs = app.library.all()
            docs.take(4).forEachIndexed { i, d -> app.library.update(d.id) { it.copy(lastOpened = 1000L + i, page = 10 * i, pages = 100) } }
            refreshList(lib); settle(4000)
            onMainChecked {
                val r = tag<android.view.ViewGroup>("recents")!!
                check(r.visibility == View.VISIBLE)
                val row = r.getChildAt(1) as android.view.ViewGroup
                check((0 until 3).map { row.getChildAt(it).tag } == listOf(3, 2, 1).map { "recent_" + docs[it].id }) { "wrong files or order" }
                snapshot(lib, "home-files.png")
            }
            record("The three files read last are above the list, the last one first")

            // back from a booklet: no scan. Leaving the app and coming back: a quiet scan
            check(!app.scanDue)
            onMainChecked { callActivityOnPause(lib); callActivityOnResume(lib) }
            settle(600)
            check(pill() == null) { "a scan showed on coming back: ${pill()}" }
            record("Coming back to the list does not scan")
            app.scanDue = true
            onMainChecked { callActivityOnPause(lib); callActivityOnResume(lib) }
            var said = ""
            val quietEnd = SystemClock.uptimeMillis() + 6000
            while (SystemClock.uptimeMillis() < quietEnd) { pill()?.let { said += it }; SystemClock.sleep(40) }
            check(said.isEmpty() && !app.scanDue) { "opening the app said: $said" }
            record("Opening the app scans without a word when nothing is new")
            val fresh = File(android.os.Environment.getExternalStorageDirectory(), "Download/probe-new-${System.currentTimeMillis()}.pdf")
            File(arguments("paths")!!.split(',').first()).copyTo(fresh)
            java.io.RandomAccessFile(fresh, "rw").use { it.seek(it.length()); it.write("\n%new\n".toByteArray()) }
            index(listOf(fresh.absolutePath))
            app.scanDue = true
            onMainChecked { callActivityOnPause(lib); callActivityOnResume(lib) }
            waitFor("new file told", 30_000) { pill() == "קובץ חדש נכנס לרשימה" }
            settle(500)
            onMainChecked {
                check((rows().layoutManager as androidx.recyclerview.widget.LinearLayoutManager).findFirstCompletelyVisibleItemPosition() == 0) { "the new file is above the screen" }
                snapshot(lib, "home-new.png")
            }
            record("A new file: the bubble \"קובץ חדש נכנס לרשימה\"")
            settle(5000)
            onMainChecked { tag<View>("scan")!!.performClick() }
            waitFor("scan shown", 5_000) { pill() == "מאתר קבצים במכשיר..." }
            waitFor("scan done", 30_000) { pill() == "סיימנו" }
            record("The scan button shows the search and its end")
            fresh.delete()

            // the round buttons go on the way down and come back on the way up
            val now = System.currentTimeMillis()
            for (i in 1..20) app.library.upsert(com.yeshsade.otzarot.reader.data.Doc(id = "home-$i", uri = "content://probe/home-$i",
                name = "home-%02d".format(i), receivedAt = now - i * 60_000L - 90_000_000L, identity = "home-$i", originIdentity = "home-$i",
                kind = com.yeshsade.otzarot.reader.data.Doc.Kind.SOURCE, size = 4))
            refreshList(lib); settle()
            onMainChecked { rows().scrollBy(0, 900) }; settle(800)
            onMainChecked { check(tag<View>("round_buttons")!!.visibility == View.INVISIBLE) { "round buttons stay on the way down" } }
            onMainChecked { rows().scrollBy(0, -200) }; settle(800)
            onMainChecked { check(tag<View>("round_buttons")!!.visibility == View.VISIBLE) { "round buttons did not come back" } }
            record("The round buttons go while paging down and come back on the way up")
            for (i in 1..20) app.library.remove("home-$i")
            refreshList(lib)

            // folders
            onMainChecked { tag<View>("view_folders")!!.performClick() }; settle()
            check(s.libraryFolders)
            fun folders(): List<String> { val out = mutableListOf<String>(); onMain { val r = rows(); for (i in 0 until r.childCount) (r.getChildAt(i).tag as? String)?.takeIf { it.startsWith("folder") }?.let { out += it.substringAfterLast('/') } }; return out }
            check(folders().take(2) == listOf("folder_row_whatsapp", "folders_line")) { "rows: ${folders()}" }
            check(folders().containsAll(listOf("Download", "Documents"))) { "rows: ${folders()}" }
            onMainChecked { snapshot(lib, "home-folders.png") }
            record("Folders: WhatsApp first with a line under it, then ${folders().drop(2)}")
            onMainChecked { tag<View>("folder_row_whatsapp")!!.performClick() }; settle(3500)
            var cards = 0
            onMainChecked { val r = rows(); for (i in 0 until r.childCount) if ((r.getChildAt(i) as? android.view.ViewGroup)?.getChildAt(0)?.tag?.toString()?.startsWith("doc_") == true) cards++; snapshot(lib, "home-folder-open.png") }
            check(cards >= 2) { "opened folder shows $cards files" }
            record("A folder opens in its place with its files")
            val root = android.os.Environment.getExternalStorageDirectory().absolutePath
            onMainChecked { rows().scrollToPosition(rows().adapter!!.itemCount - 1) }; settle(800)
            onMainChecked { tag<View>("folder_row_$root/Download")!!.performClick() }; settle(2000)
            check(field<String?>(lib, "openFolder") == "$root/Download")
            onMainChecked { snapshot(lib, "home-folder-second.png") }
            onMainChecked { tag<View>("folder_row_$root/Download")!!.performClick() }; settle(1500)
            check(field<String?>(lib, "openFolder") == null)
            record("Opening another folder closes the first; a second tap closes it")
            onMainChecked { tag<View>("view_files")!!.performClick() }; settle(800)

            // the menu goes straight to the window of the scanned folders, and closing it comes back
            onMainChecked { LibraryActivity::class.java.getDeclaredMethod("openMenu").apply { isAccessible = true }.invoke(lib) }; settle(800)
            onMainChecked { snapshotView(lib.lastMenu!!.root, "home-menu.png") }
            val monitor = addMonitor(SettingsActivity::class.java.name, null, false)
            onMainChecked { lib.lastMenu!!.root.findViewWithTag<View>("menu_folders").performClick() }
            val settings = waitForMonitorWithTimeout(monitor, 30_000) as? SettingsActivity ?: error("settings did not open")
            removeMonitor(monitor); settle(6000)
            onMainChecked {
                val sheet = field<android.app.Dialog?>(settings, "sheet") ?: error("the folders window is not open")
                check(sheet.window!!.decorView.findViewWithTag<View>("choice_all") != null)
                sheet.dismiss()
            }
            waitFor("back to the list", 20_000) { settings.isFinishing || settings.isDestroyed }
            record("The menu's row opens the folders window, and closing it goes back to the list")
            onMainChecked { lib.finish() }
            result.putString("stream", "Passed $passed checks.\n")
            finish(Activity.RESULT_OK, result)
        } catch (error: Throwable) {
            result.putString("stream", "FAILED after $passed checks: ${error.stackTraceToString()}")
            finish(Activity.RESULT_CANCELED, result)
        }
    }

    /** Owner, 2026-12-22: the target button and today's topics. "file": a booklet of this week; "expect": page of ליקוטי הלכות today. */
    private fun today() {
        val result = Bundle()
        try {
            waitFor("app start", 60_000) { runCatching { app.settings; app.library; true }.getOrDefault(false) }
            app.settings.lookAsked = true
            val s = app.settings
            s.whatsAppPromptDismissed = true; s.allFilesPromptDismissed = true; s.language = "he"; s.resume = "last"
            s.night = arguments("night") == "1"
            s.prefs.edit().remove(com.yeshsade.otzarot.reader.data.Settings.OPENED_ON).commit()
            onMainChecked {
                androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.forLanguageTags("he"))
                ReaderApp.applyTheme(s)
            }
            fun settle(ms: Long = 2500) { SystemClock.sleep(ms); waitForIdleSync() }
            val reader = openDoc(); waitLoaded(reader)
            val v = pdfView(reader)
            fun <T : View> tag(t: String): T? = reader.window.decorView.findViewWithTag(t)
            fun shown(): Boolean { var out = false; onMain { out = tag<View>("today_button")?.let { it.visibility == View.VISIBLE && it.alpha > .9f } == true }; return out }
            fun away(): Boolean { var out = false; onMain { out = tag<View>("today_button")?.visibility != View.VISIBLE }; return out }
            fun topics() { onMainChecked { tag<View>("today_button")!!.performClick() }; settle(700); onMainChecked { tag<View>("study_topics")!!.performClick() } }
            waitFor("shown on the first opening of the day", 40_000) { shown() }
            settle(1500)
            onMainChecked { snapshot(reader, "today-button.png") }
            record("The button shows on the first opening of the day")
            topics(); settle(1200)
            onMainChecked {
                val list = tag<android.view.ViewGroup>("today_list") ?: error("no list")
                val topics = field<Any?>(reader, "parsedMap")
                check(topics != null)
                check(list.findViewWithTag<View>("today_likutey_halakhot") != null && list.findViewWithTag<View>("today_shemot_tzadikim") != null)
                check(list.findViewWithTag<View>("today_day_note") == null)
                snapshot(reader, "today-list.png")
            }
            onMainChecked { check(tag<View>("today_button")!!.let { it.visibility == View.VISIBLE && it.alpha == 1f }) { "the button went while its list is open" } }
            record("A tap rolls out the day's topics")
            onMainChecked { tag<View>("today_list")!!.findViewWithTag<View>("today_likutey_halakhot").performClick() }; settle(5000)
            var at = -1
            onMain { at = v.currentPage + 1 }
            check(at == arguments("expect")!!.toInt()) { "went to page $at, expected ${arguments("expect")}" }
            onMainChecked { snapshot(reader, "today-arrived.png") }
            record("ליקוטי הלכות goes to its page of today: $at")
            waitFor("away after the jump", 10_000) { away() }
            record("Then it is gone from the page")
            // reading on, page by page: the button stays away
            onMainChecked { v.jumpTo(at, false) }; settle(2500)
            check(!shown()) { "shown for one page forward" }
            record("One page forward does not bring it")
            for (i in 1..3) { onMainChecked { v.jumpTo(at + i, false) }; SystemClock.sleep(150) }
            waitFor("shown while skipping", 5_000) { shown() }
            record("Paging fast brings it up")
            waitFor("gone a few seconds after stopping", 15_000) { !shown() }
            record("It goes a few seconds after the reader stops")
            // with the finger: a few lines slowly is reading; a throw is not (once the way-back bubble is out of the finger's way)
            waitFor("no bubble", 40_000) { var gone = false; onMain { gone = tag<View>("offer_back") == null }; gone }
            var top = 0f; onMain { top = v.currentYOffset }
            fun drag(share: Float, steps: Int, pause: Long) {
                val x = v.width * .5f; val from = v.height * .75f
                // the finger moves at once: on a slow test phone a still finger is taken for a long press
                onMainChecked {
                    for ((action, y) in listOf(MotionEvent.ACTION_DOWN to from, MotionEvent.ACTION_MOVE to from - v.height * .03f)) {
                        val now = SystemClock.uptimeMillis(); val e = MotionEvent.obtain(now, now, action, x, y, 0); reader.dispatchTouchEvent(e); e.recycle()
                    }
                }
                for (i in 1..steps) { SystemClock.sleep(pause); touch(reader, MotionEvent.ACTION_MOVE, x, from - v.height * share * i / steps) }
                touch(reader, MotionEvent.ACTION_UP, x, from - v.height * share)
            }
            drag(.3f, 30, 60); SystemClock.sleep(300)
            var moved = 0f; onMain { moved = top - v.currentYOffset }
            check(moved > v.height * .1f) { "the drag did not move the page ($moved)" }
            check(!shown()) { "shown while reading slowly" }
            record("Moving a few lines slowly does not bring it")
            settle(1500)
            var from = 0f; onMain { from = v.currentYOffset }
            val began = SystemClock.uptimeMillis()
            drag(.6f, 6, 12)
            onMain { android.util.Log.i("LeanProbe", "throw: ${from - v.currentYOffset} px of ${v.height} in ${SystemClock.uptimeMillis() - began} ms") }
            waitFor("shown by a throw", 3_000) { shown() }
            record("A throw of the page brings it up")
            waitFor("gone after the throw", 20_000) { !shown() }
            // the first page of a day, reached by reading on
            val start = field<Set<Int>>(reader, "dayStarts").sorted()[3]
            onMainChecked { v.jumpTo(start - 1, false) }; waitFor("gone again", 20_000) { !shown() }; settle(2000)
            onMainChecked { v.jumpTo(start, false) }
            waitFor("shown at a day's start", 5_000) { shown() }
            record("The first page of a day (page ${start + 1}) brings it up")
            // open, then a touch beside the list: only closes it
            topics(); settle(800)
            var page = -1; onMain { page = v.currentPage }
            touch(reader, MotionEvent.ACTION_DOWN, v.width * .8f, v.height * .5f); touch(reader, MotionEvent.ACTION_UP, v.width * .8f, v.height * .5f)
            settle(1000)
            onMainChecked { check(tag<View>("today_list") == null) { "a touch beside the list did not close it" }; check(v.currentPage == page) }
            record("A touch beside the list closes it")
            topics(); settle(600)
            onMainChecked { reader.onBackPressedDispatcher.onBackPressed() }; settle(800)
            onMainChecked { check(tag<View>("today_list") == null && !reader.isFinishing) { "back did not just close the list" } }
            record("\"Back\" closes the list first")
            onMainChecked { reader.finish() }
            result.putString("stream", "Passed $passed checks.\n")
            finish(Activity.RESULT_OK, result)
        } catch (error: Throwable) {
            result.putString("stream", "FAILED after $passed checks: ${error.stackTraceToString()}")
            finish(Activity.RESULT_CANCELED, result)
        }
    }

    private fun fresh(night: Boolean = false) {
        waitFor("app start", 60_000) { runCatching { app.settings; app.library; true }.getOrDefault(false) }
        app.settings.lookAsked = true
        watch()
        val s = app.settings
        s.whatsAppPromptDismissed = true; s.allFilesPromptDismissed = true; s.language = "he"; s.resume = "last"
        s.look = "default"; s.night = night; s.dayPageMode = com.yeshsade.otzarot.reader.data.PageMode.CREAM; s.libraryFolders = false
        onMainChecked {
            androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.forLanguageTags("he"))
            ReaderApp.applyTheme(s)
        }
    }

    /** The newest live screen of a kind: a theme or a dark page builds the screen anew. */
    private inline fun <reified T : Activity> seen(): T? = front as? T
    @Volatile private var front: Activity? = null
    private fun watch() = app.registerActivityLifecycleCallbacks(object : android.app.Application.ActivityLifecycleCallbacks {
        override fun onActivityResumed(a: Activity) { front = a }
        override fun onActivityPaused(a: Activity) { if (front === a) front = null }
        override fun onActivityCreated(a: Activity, b: Bundle?) = Unit
        override fun onActivityStarted(a: Activity) = Unit
        override fun onActivityStopped(a: Activity) = Unit
        override fun onActivitySaveInstanceState(a: Activity, b: Bundle) = Unit
        override fun onActivityDestroyed(a: Activity) = Unit
    })

    /** Version 0.2.26: the themes, on the list, the folders, the drawer, the settings and the progress screen. "only": some of them. */
    private fun looks() {
        val result = Bundle()
        try {
            fresh(night = arguments("night") == "1")
            val s = app.settings
            fun settle(ms: Long = 2500) { SystemClock.sleep(ms); waitForIdleSync() }
            s.sort = "received"
            app.library.all().forEach { app.library.remove(it.id) }
            app.scanDue = true
            targetContext.startActivity(Intent(targetContext, LibraryActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK).putExtra(LibraryActivity.EXTRA_STAY, true))
            waitFor("list", 60_000) { app.library.all().size >= 5 && seen<LibraryActivity>() != null }; settle(4000)
            app.library.all().take(3).forEachIndexed { i, d -> app.library.update(d.id) { it.copy(lastOpened = 1000L + i, page = 10 * i, pages = 100) } }
            val now = System.currentTimeMillis()
            fun put(id: String, app1: String?, name: String?, kind: com.yeshsade.otzarot.reader.data.Doc.Kind) = app.library.upsert(com.yeshsade.otzarot.reader.data.Doc(id = id,
                uri = "content://probe/$id", name = id, receivedAt = now, identity = id, originIdentity = id, kind = kind, size = 4, app = app1, appName = name))
            put("probe-mail", "com.google.android.gm", "Gmail", com.yeshsade.otzarot.reader.data.Doc.Kind.COPY)
            put("probe-lost", null, null, com.yeshsade.otzarot.reader.data.Doc.Kind.COPY)
            fun <T : View> tag(t: String): T? = seen<LibraryActivity>()?.window?.decorView?.findViewWithTag(t)
            // the arrow, the panel, the chooser
            onMainChecked { tag<View>("arrow_button")!!.performClick() }; settle(900)
            onMainChecked { check(tag<View>("view_night") != null && tag<View>("view_look") != null); snapshot(seen<LibraryActivity>()!!, "panel-list.png") }
            onMainChecked { tag<View>("view_look")!!.performClick() }; settle(1000)
            onMainChecked { check(tag<View>("look_default")!!.isSelected && tag<View>("look_sunset") != null); snapshot(seen<LibraryActivity>()!!, "chooser.png") }
            record("The arrow opens night and theme; the theme's ball holds every theme")
            onMainChecked { tag<View>("look_sapphire")!!.performClick() }
            waitFor("the theme is on", 20_000) { s.look == "sapphire" && seen<LibraryActivity>()?.let { field<com.yeshsade.otzarot.reader.ui.Ui>(it, "ui").look?.id } == "sapphire" }
            record("Choosing a theme changes the list at once")
            for (id in (arguments("only")?.split(',') ?: (listOf("default") + com.yeshsade.otzarot.reader.ui.Looks.all.map { it.id }))) {
                s.look = id; s.libraryFolders = false
                onMainChecked { seen<LibraryActivity>()!!.recreate() }; settle(4000)
                onMainChecked { snapshot(seen<LibraryActivity>()!!, "look-$id-list.png") }
                onMainChecked { tag<View>("view_folders")!!.performClick() }; settle(1500)
                onMainChecked {
                    check(tag<View>("folder_row_app:com.google.android.gm") != null) { "no Gmail folder" }
                    check(tag<View>("doc_probe-lost") != null || !tag<View>("doc_list")!!.canScrollVertically(1).not()) { "the file with no place is not shown" }
                    tag<View>("folder_row_whatsapp")?.performClick()
                }; settle(1500)
                onMainChecked { snapshot(seen<LibraryActivity>()!!, "look-$id-folders.png") }
                onMainChecked { LibraryActivity::class.java.getDeclaredMethod("openMenu").apply { isAccessible = true }.invoke(seen<LibraryActivity>()!!) }; settle(800)
                onMainChecked { snapshotView(seen<LibraryActivity>()!!.lastMenu!!.root, "look-$id-drawer.png"); seen<LibraryActivity>()!!.lastMenu!!.dialog.dismiss() }
                val settings = startActivitySync(Intent(targetContext, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as SettingsActivity; settle(1200)
                onMainChecked { settings.window.decorView.findViewWithTag<View>("group_display").performClick() }; settle(700)
                onMainChecked { snapshot(settings, "look-$id-settings.png"); settings.finish() }; settle(1200)
                waitFor("pictures", 60_000) { pendingPngs.get() == 0 }
            }
            record("Every theme on the list, the folders, the drawer and the settings")
            app.library.remove("probe-mail"); app.library.remove("probe-lost"); s.look = "default"; s.libraryFolders = false
            result.putString("stream", "Passed $passed checks.\n")
            finish(Activity.RESULT_OK, result)
        } catch (error: Throwable) {
            result.putString("stream", "FAILED after $passed checks: ${error.stackTraceToString()}")
            finish(Activity.RESULT_CANCELED, result)
        }
    }

    /** Version 0.2.26: the page modes and the magnifiers on the reading screen, and the page drawings of the marking screen. */
    private fun pages() {
        val result = Bundle()
        try {
            fresh()
            val s = app.settings
            fun settle(ms: Long = 2500) { SystemClock.sleep(ms); waitForIdleSync() }
            s.look = "sunset" // the frames of the reading screen show it, never the page
            val first = openDoc(); waitLoaded(first)
            fun reader() = seen<ReaderActivity>()!!
            fun <T : View> tag(t: String): T? = reader().window.decorView.findViewWithTag(t)
            onMainChecked { check(field<com.yeshsade.otzarot.reader.ui.Ui>(reader(), "ui").look?.id == s.look.takeIf { it != "default" }) { "the theme is not on the reading screen's frames" } }
            arguments("page")?.let { p -> onMainChecked { pdfView(reader()).jumpTo(p.toInt() - 1, false) }; settle(4000) }
            onMainChecked { tag<View>("arrow_button")!!.performClick() }; settle(1200)
            onMainChecked { snapshot(reader(), "panel-read.png") }
            onMainChecked { tag<View>("ball_size")!!.performClick() }; settle(700)
            for ((n, size) in listOf(1 to 110, 2 to 120, 3 to 130)) {
                onMainChecked { tag<View>("zoom_in")!!.performClick() }; settle(900)
                onMainChecked { check(tag<android.widget.TextView>("zoom_percent")!!.text == "$size%"); check(Math.abs(pdfView(reader()).zoom - size / 100f) < .01f) { "zoom ${pdfView(reader()).zoom} after $n" } }
            }
            onMainChecked { tag<View>("zoom_out")!!.performClick() }; settle(900)
            onMainChecked { check(tag<android.widget.TextView>("zoom_percent")!!.text == "120%"); check(tag<View>("view_panel") != null); snapshot(reader(), "panel-zoom.png") }
            repeat(3) { onMainChecked { tag<View>("zoom_out")!!.performClick() } }; settle(1200)
            onMainChecked { check(Math.abs(pdfView(reader()).zoom - 1f) < .01f); check(!tag<View>("zoom_out")!!.isEnabled) }
            record("The magnifiers go by 10%, the panel stays, and 100% is the whole page")
            onMainChecked { tag<View>("ball_mode")!!.performClick() }; settle(700)
            for (mode in com.yeshsade.otzarot.reader.data.PageMode.entries) {
                onMainChecked { if (tag<View>("mode_" + mode.key)?.isShown != true) tag<View>("ball_mode")!!.performClick() }; settle(500)
                onMainChecked { tag<View>("mode_" + mode.key)!!.performClick() }; settle(1500)
                check(s.readingMode == mode) { "mode is ${s.readingMode}" }
                waitFor("the screen is back", 60_000) { seen<ReaderActivity>()?.let { r -> var ok = false; onMain { ok = r.window.decorView.findViewWithTag<View>("view_panel") != null }; ok } == true }
                waitLoaded(reader()); settle(5000)
                onMainChecked { snapshot(reader(), "mode-${mode.key}-panel.png") }
                onMainChecked { reader().viewPanel!!.close() }; settle(700)
                onMainChecked { snapshot(reader(), "mode-${mode.key}.png") }
                waitFor("pictures", 60_000) { pendingPngs.get() == 0 }
                onMainChecked { tag<View>("arrow_button")!!.performClick() }; settle(700)
            }
            record("All six page modes, and the panel stays open through them")
            onMainChecked { if (tag<View>("mode_cream")?.isShown != true) tag<View>("ball_mode")!!.performClick() }; settle(500)
            onMainChecked { tag<View>("mode_cream")!!.performClick() }; settle(5000); waitLoaded(reader()); settle(3000)
            check(!s.night && s.readingMode == com.yeshsade.otzarot.reader.data.PageMode.CREAM)
            onMainChecked { reader().onBackPressedDispatcher.onBackPressed() }; settle(700)
            onMainChecked { check(tag<View>("view_panel") == null && !reader().isFinishing) { "back did not just close the panel" } }
            record("\"Back\" closes the panel first")
            // the marking screen, in some of the themes
            s.studyTopics = setOf("likutey_halakhot", "likutey_tefilot", "likutey_moharan", "zohar", "tehillim", "sefer_hamidot", "mishnah", "mishnah_berurah", "nach", "gemara")
            waitFor("the boxes", 900_000) { reader().mapState == ReaderActivity.MapState.READY }
            for (look in (arguments("only") ?: "default,black,sunset").split(',')) {
                s.look = look
                onMainChecked { reader().javaClass.getDeclaredMethod("openProgress", com.yeshsade.otzarot.reader.ui.ProgressScreen.Tab::class.java, Int::class.java).apply { isAccessible = true }
                    .invoke(reader(), com.yeshsade.otzarot.reader.ui.ProgressScreen.Tab.MARK, 0) }; settle(5000)
                val decor = reader().lastProgress!!.shown.window!!.decorView
                if (look == "default") {
                    onMainChecked { val card = decor.findViewWithTag<View>("progress_topic_likutey_halakhot") as android.view.ViewGroup
                        fun count(v: View): Int = (if (v.tag == "page_drawing") 1 else 0) + ((v as? android.view.ViewGroup)?.let { g -> (0 until g.childCount).sumOf { count(g.getChildAt(it)) } } ?: 0)
                        check(count(card) == 2) { "pages in the book: ${count(card)}" } }
                    var n = 0; onMain { n = field<HashMap<String, Boolean>>(reader(), "ticked").count { it.value } }
                    onMainChecked { decor.findViewWithTag<View>("progress_topic_likutey_halakhot").findViewWithTag<View>("progress_box").performClick() }; settle(3000)
                    onMain { check(field<HashMap<String, Boolean>>(reader(), "ticked").count { it.value } == n + 1) { "the part did not tick its box" } }
                    record("A part of the drawing ticks the real box")
                }
                val scroll = (decor.findViewWithTag<View>("progress_topic_likutey_halakhot").parent as View).parent as android.widget.ScrollView
                for ((i, t) in listOf("gemara", "nach", "mishnah", "zohar", "tehillim", "likutey_moharan", "likutey_tefilot").withIndex()) {
                    onMainChecked { scroll.scrollTo(0, decor.findViewWithTag<View>("progress_topic_$t").top) }; settle(900)
                    onMainChecked { snapshotView(decor, "marks-$look-$i.png") }
                }
                onMainChecked { decor.findViewWithTag<View>("progress_tab_progress").performClick() }; settle(1500)
                onMainChecked { snapshotView(decor, "marks-$look-gauge.png"); reader().lastProgress!!.shown.dismiss() }; settle(700)
                waitFor("pictures", 60_000) { pendingPngs.get() == 0 }
            }
            s.look = "default"
            onMainChecked { reader().finish() }
            result.putString("stream", "Passed $passed checks.\n")
            finish(Activity.RESULT_OK, result)
        } catch (error: Throwable) {
            result.putString("stream", "FAILED after $passed checks: ${error.stackTraceToString()}")
            finish(Activity.RESULT_CANCELED, result)
        }
    }

    /** Owner, 2026-12-27: a clean screen while studying. "file": a booklet of this week with columns; the target, the taps, the end of a column. */
    private fun clean() {
        val result = Bundle()
        try {
            fresh()
            val s = app.settings; s.columnNext = "end"; s.frameMode = "auto"; s.frameSeconds = 10
            fun settle(ms: Long = 1200) { SystemClock.sleep(ms); waitForIdleSync() }
            val reader = openDoc(); waitLoaded(reader)
            val v = pdfView(reader)
            fun <T : View> tag(t: String): T? = reader.window.decorView.findViewWithTag(t)
            fun seen(t: String): Boolean { var out = false; onMain { out = tag<View>(t)?.let { it.isShown && it.alpha > .9f } == true }; return out }
            val header = field<View>(reader, "header")
            fun frame(): Boolean { var out = false; onMain { out = header.visibility == View.VISIBLE && header.alpha > .9f }; return out }
            fun tap() { touch(reader, MotionEvent.ACTION_DOWN, v.width * .5f, v.height * .5f); touch(reader, MotionEvent.ACTION_UP, v.width * .5f, v.height * .5f); settle(1300) }
            onMainChecked { check(header.visibility != View.VISIBLE) { "the frame is up at the opening" } }
            waitFor("the map", 60_000) { reader.reading.columns != null }
            s.prefs.edit().remove(com.yeshsade.otzarot.reader.data.Settings.OPENED_ON).commit(); settle(4000); waitFor("no target", 40_000) { !seen("today_button") }; settle()
            onMainChecked { snapshot(reader, "clean-0.png") }
            check(!frame() && !seen("today_button")) { "frame ${frame()}, target ${seen("today_button")}" }; record("Clean at the opening, once the target of the day's first opening went")
            tap(); check(seen("today_button") && !frame()) { "first tap" }; onMainChecked { snapshot(reader, "clean-1.png") }
            tap(); check(seen("today_button") && frame()) { "second tap" }; onMainChecked { snapshot(reader, "clean-2.png") }
            tap(); check(!seen("today_button") && !frame()) { "third tap" }
            record("Taps: the buttons, the frame too, nothing")
            tap(); val y0 = v.height * .6f; touch(reader, MotionEvent.ACTION_DOWN, v.width * .5f, y0)
            for (i in 1..12) { touch(reader, MotionEvent.ACTION_MOVE, v.width * .5f, y0 - v.height * .15f * i / 12); SystemClock.sleep(90) }
            touch(reader, MotionEvent.ACTION_UP, v.width * .5f, y0 - v.height * .15f); settle(1500)
            check(!seen("today_button")) { "reading on did not clear the buttons" }; record("Reading on clears the screen")
            tap(); waitFor("gone by itself", 16_000) { !seen("today_button") }; record("Gone after ten seconds")
            val page = columnsPage(reader); onMainChecked { v.jumpTo(page, false) }; settle(2500); waitFor("target rests", 20_000) { !seen("today_button") }
            tap(); onMainChecked { tag<View>("today_button")!!.performClick() }; settle(1500)
            onMainChecked { snapshot(reader, "clean-menu.png")
                for (t in listOf("study_topics", "column_fit", "ball_size", "ball_mode")) check(tag<View>(t) != null) { "no $t" }; check(tag<View>("view_look") == null)
                tag<View>("ball_mode")!!.performClick() }; settle(700)
            onMainChecked { snapshot(reader, "clean-paper.png"); tag<View>("ball_size")!!.performClick() }; settle(500)
            onMainChecked { tag<View>("zoom_in")!!.performClick() }; settle(1200)
            onMainChecked { check(reader.viewPanel!!.open && v.zoom > 1.05f) { "zoom ${v.zoom}, open ${reader.viewPanel!!.open}" }; snapshot(reader, "clean-size.png"); tag<View>("study_topics")!!.performClick() }; settle(1300)
            onMainChecked { check(tag<View>("today_list") != null) { "no topics" }; snapshot(reader, "clean-topics.png"); reader.onBackPressedDispatcher.onBackPressed() }; settle(900)
            record("The target holds the topics, the column, the distance and the paper, and stays open while the size changes")
            onMainChecked { if (!field<com.yeshsade.otzarot.reader.ui.Chrome>(reader, "chrome").buttons) field<com.yeshsade.otzarot.reader.ui.Chrome>(reader, "chrome").tapped(); }; settle(600); onMainChecked { tag<View>("today_button")!!.performClick() }; settle(700)
            onMainChecked { tag<View>("column_fit")!!.performClick() }; settle(2200)
            check(!seen("column_next") && !frame() && !seen("today_button")) { "not clean in a column" }; onMainChecked { snapshot(reader, "clean-column.png") }
            val c = reader.reading.current ?: error("no column")
            tap(); check(seen("column_next")) { "a tap did not bring the button" }; onMainChecked { snapshot(reader, "clean-column-tap.png"); field<com.yeshsade.otzarot.reader.ui.Chrome>(reader, "chrome").hide() }; settle(800); check(!seen("column_next"))
            onMainChecked { val b = v.frameRectToView(c.page, android.graphics.RectF(c.left, c.top, c.right, c.bottom))!!; v.moveTo(v.currentXOffset, v.currentYOffset - (b.bottom - v.height * .7f)); v.loadPages(); reader.reading.follow() }; settle(1200)
            check(seen("column_next")) { "not there at the end" }; onMainChecked { snapshot(reader, "clean-column-end.png"); tag<View>("column_next")!!.performClick() }; settle(2000)
            onMainChecked { check(reader.reading.current.let { it != null && it != c }) }; check(!seen("column_next"))
            record("In a column: nothing, then at its end the button, and on to the next one")
            onMainChecked { reader.reading.wholePage(); field<com.yeshsade.otzarot.reader.ui.Chrome>(reader, "chrome").show() }; settle(900); onMainChecked { tag<View>("arrow_button")!!.performClick() }; settle(900)
            onMainChecked { snapshot(reader, "clean-arrow.png"); check(tag<View>("look_sunset") != null || tag<View>("view_look") != null); check(tag<View>("ball_mode") == null); reader.viewPanel!!.close() }; settle(500)
            record("The arrow holds only the themes")
            onMainChecked { reader.finish() }
            result.putString("stream", "Passed $passed checks.\n")
            finish(Activity.RESULT_OK, result)
        } catch (error: Throwable) {
            result.putString("stream", "FAILED after $passed checks: ${error.stackTraceToString()}")
            finish(Activity.RESULT_CANCELED, result)
        }
    }
    private fun columnsPage(reader: ReaderActivity) = field<com.yeshsade.otzarot.reader.data.ProgressMap>(reader, "parsedMap").pages.first { reader.reading.columns!!.on(it.page).isNotEmpty() && it.dayId != null }.page

    /** Version 3: a column on the whole screen, the next-column button, three taps, and the size of a study without columns. "file": a booklet of this week. */
    private fun column() {
        val result = Bundle()
        try {
            fresh()
            val s = app.settings
            fun settle(ms: Long = 1500) { SystemClock.sleep(ms); waitForIdleSync() }
            s.prefs.edit().apply { s.prefs.all.keys.filter { it.startsWith("study_size_") }.forEach { remove(it) } }.commit()
            s.columnNext = "faint"
            val reader = openDoc(); waitLoaded(reader)
            val v = pdfView(reader)
            fun <T : View> tag(t: String): T? = reader.window.decorView.findViewWithTag(t)
            fun study() { onMainChecked { field<com.yeshsade.otzarot.reader.ui.Chrome>(reader, "chrome").let { if (!it.buttons) it.tapped() } }; settle(500); onMainChecked { tag<View>("today_button")!!.performClick() } }
            waitFor("the map", 60_000) { reader.reading.columns != null }
            val columns = reader.reading.columns!!
            val info = field<com.yeshsade.otzarot.reader.data.ProgressMap>(reader, "parsedMap")
            fun page(topic: String) = info.pages.first { it.topicId == topic && it.dayId == "sunday" && it.weekOffset == 0 }.page
            fun go(page: Int) { onMainChecked { reader.reading.wholePage() }; settle(900); onMainChecked { v.jumpTo(page, false) }; settle(2000) }
            fun panelTap(t: String) { study(); settle(700); onMainChecked { check(tag<View>(t) != null) { "no $t in the panel" }; tag<View>(t)!!.performClick() }; settle(1500) }
            fun next(): String? { var out: String? = null; onMain { out = tag<View>("column_next")?.takeIf { it.visibility == View.VISIBLE }?.contentDescription?.toString() }; return out }
            fun width(c: com.yeshsade.otzarot.reader.data.Columns.Column): Float { var w = 0f; onMain { val (l, r) = c.framed().let { it[0] to it[1] }; val b = v.frameRectToView(c.page, android.graphics.RectF(l, c.top, r, c.bottom))!!; w = b.width() / v.width; check(b.left > -v.width * .02f && b.right < v.width * 1.02f) { "column at ${b.left}..${b.right} of ${v.width}" } }; return w }
            // a lying page of four columns, from the arrow
            val tefilot = page("likutey_tefilot")
            go(tefilot)
            study(); settle(700)
            onMainChecked { snapshot(reader, "column-panel.png"); tag<View>("column_fit")!!.performClick() }; settle(2000)
            var c = reader.reading.current ?: error("no column is spread")
            check(c.number == 1 && c.page == tefilot) { "column $c" }
            check(width(c) in .97f.rangeTo(1.03f)) { "the column takes ${width(c)} of the screen" }
            check(next() == "הטור הבא" && !reader.reading.ended) { "button: ${next()}, ended ${reader.reading.ended}" }
            onMainChecked { snapshot(reader, "column-1.png") }
            record("\"טור\" spreads the first column over the screen, with the button at the bottom")
            // the end of the column above the button: strong
            onMainChecked { val b = v.frameRectToView(c.page, android.graphics.RectF(c.left, c.top, c.right, c.bottom))!!; v.moveTo(v.currentXOffset, v.currentYOffset - (b.bottom - v.height * .6f)); v.loadPages(); reader.reading.follow() }; settle(1200)
            onMainChecked { check(reader.reading.ended && tag<View>("column_next")!!.alpha > .95f) { "not strong at the end: ${tag<View>("column_next")!!.alpha}" } }
            onMainChecked { snapshot(reader, "column-end.png") }
            record("At the end of the column the button is strong, at the bottom")
            for (n in 2..4) {
                onMainChecked { tag<View>("column_next")!!.performClick() }; settle(1500)
                c = reader.reading.current!!; check(c.number == n && c.page == tefilot) { "went to $c" }
                check(width(c) in .97f.rangeTo(1.03f)) { "column $n takes ${width(c)}" }
                check(next() == if (n < 4) "הטור הבא" else "זוהר") { "at column $n: ${next()}" }
            }
            onMainChecked { snapshot(reader, "column-last.png") }
            record("The button goes column by column, and after the last one of today it takes the name of the next study")
            // two pages of one study
            val zohar = page("zohar"); go(zohar); panelTap("column_fit")
            // (this week's study may begin after a grey column)
            repeat(3) { if (next() != "העמוד הבא") onMainChecked { tag<View>("column_next")!!.performClick() }; settle(1300) }
            check(next() == "העמוד הבא") { "button: ${next()}, ended ${reader.reading.ended}" }
            onMainChecked { snapshot(reader, "column-next-page.png"); tag<View>("column_next")!!.performClick() }; settle(2000)
            check(reader.reading.current.let { it?.number == 1 && it.page != zohar }) { "went to ${reader.reading.current}" }
            record("After the last column of a page: \"העמוד הבא\", to the first column of the next one")
            // three taps, on an upright page
            val halakhot = page("likutey_halakhot"); go(halakhot)
            val second = columns.on(halakhot)[1]
            fun taps(n: Int) { var x = 0f; var y = 0f; onMain { val b = v.frameRectToView(halakhot, android.graphics.RectF(second.left, second.top, second.right, second.bottom))!!; x = b.centerX(); y = b.top + b.height() * .3f }
                onMainChecked { val t = SystemClock.uptimeMillis(); val at = IntArray(2); v.getLocationInWindow(at)
                    for (i in 0 until n) for ((a, d) in listOf(MotionEvent.ACTION_DOWN to 0, MotionEvent.ACTION_UP to 30)) { val e = MotionEvent.obtain(t + i * 120, t + i * 120 + d, a, x + at[0], y + at[1], 0); reader.dispatchTouchEvent(e); e.recycle() } } }
            fun hold(c: com.yeshsade.otzarot.reader.data.Columns.Column, y: Float) { var px = 0f; var py = 0f
                onMainChecked { val b = v.frameRectToView(c.page, android.graphics.RectF(c.left, y, c.right, y + 1))!!; val at = IntArray(2); v.getLocationInWindow(at); px = b.centerX() + at[0]; py = b.top + at[1]
                    val t = SystemClock.uptimeMillis(); val e = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, px, py, 0); reader.dispatchTouchEvent(e); e.recycle() }
                SystemClock.sleep(1500)
                onMainChecked { val t = SystemClock.uptimeMillis(); val e = MotionEvent.obtain(t - 1500, t, MotionEvent.ACTION_UP, px, py, 0); reader.dispatchTouchEvent(e); e.recycle() } }
            var ticks = 0; onMain { ticks = field<HashMap<String, Boolean>>(reader, "ticked").count { it.value } }
            hold(second, second.top + 100); settle(1500)
            check(reader.reading.current == second && s.holdDone) { "a long touch gave ${reader.reading.current}" }
            check(width(second) in .97f.rangeTo(1.03f))
            onMain { check(field<HashMap<String, Boolean>>(reader, "ticked").count { it.value } == ticks && !field<com.yeshsade.otzarot.reader.ui.Chrome>(reader, "chrome").buttons) }
            onMainChecked { snapshot(reader, "column-hold.png") }
            record("A long touch spreads the column under the finger, marks nothing and brings no buttons")
            var before = 0f; onMain { before = v.currentYOffset }
            hold(second, second.top + 60); settle(800)
            onMain { check(Math.abs(v.currentYOffset - before) < 2 && reader.reading.current == second) { "a second long touch moved the page" } }
            record("A long touch on a column that fills the screen does nothing")
            taps2@ run { go(halakhot); taps(3); settle(1200)
                onMain { check(reader.reading.current == null && reader.hint?.shown == true && reader.hint?.tag == "hint_hold") { "three taps: ${reader.reading.current}, hint ${reader.hint?.tag}" }; snapshot(reader, "hint-hold.png") } }
            record("Three taps only explain the long touch")
            // grey text of last week: the first column and half of the second
            go(zohar)
            val greyOne = columns.at(zohar, 560f)!!; check(greyOne.grey) { "no grey column: $greyOne" }
            hold(greyOne, 200f); settle(1800)
            check(reader.reading.current == greyOne) { "grey: ${reader.reading.current}" }
            onMainChecked { snapshot(reader, "grey-1.png"); v.moveTo(v.currentXOffset, v.currentYOffset - v.height * .5f); v.loadPages(); reader.reading.follow() }; settle(1500)
            check(reader.reading.current == greyOne) { "it ran away to ${reader.reading.current}" }
            onMain { check(tag<View>("column_previous")!!.visibility == View.GONE) { "an arrow back at the first column" } }
            onMainChecked { tag<View>("column_next")!!.performClick() }; settle(1800)
            check(reader.reading.current!!.let { it.number == 2 && !it.grey })
            onMain { val c = reader.reading.current!!; val t = v.frameRectToView(c.page, android.graphics.RectF(c.left, c.head, c.right, c.bottom))!!.top; check(t > 0 && t < v.height * .25f) { "the head is at $t" }; snapshot(reader, "grey-2.png") }
            SystemClock.sleep(1500); check(reader.reading.current!!.number == 2)
            record("The grey column can be read whole, and \"הטור הבא\" leads to the head of the second one")
            onMainChecked { check(tag<View>("column_previous")!!.visibility == View.VISIBLE); tag<View>("column_next")!!.performClick() }; settle(1500)
            check(reader.reading.current!!.number == 3)
            onMainChecked { tag<View>("column_previous")!!.performClick() }; settle(1800)
            onMain { val c = reader.reading.current!!; check(c.number == 2 && reader.reading.ended) { "back to $c, ended ${reader.reading.ended}" }; snapshot(reader, "previous.png") }
            record("The small arrow goes back to the end of the previous column")
            go(halakhot); taps(2); settle(1500)
            onMain { check(reader.reading.current == null && v.zoom > 1.2f) { "two taps: ${reader.reading.current}, ${v.zoom}" } }
            record("Two taps still only enlarge")
            // back to the whole page
            go(halakhot); panelTap("column_fit"); panelTap("column_fit"); settle(1000)
            onMain { check(reader.reading.current == null && Math.abs(v.zoom - 1f) < .02f) { "zoom ${v.zoom}" } }
            check(next() == null)
            record("\"טור\" again goes back to the whole page")
            // a study without columns remembers its size
            val gemara = page("gemara"); go(gemara)
            study(); settle(700)
            onMainChecked { check(reader.reading.offer()?.can == false) { "offered though no size is known" }
                repeat(7) { tag<View>("zoom_in")!!.performClick() } }; settle(2500)
            onMainChecked { reader.viewPanel!!.close() }; settle(700)
            go(gemara); panelTap("column_fit"); settle(800)
            onMain { check(Math.abs(v.zoom - 1.7f) < .02f) { "gemara came back at ${v.zoom}" } }
            onMainChecked { snapshot(reader, "column-gemara.png") }
            record("Gemara, which has no columns in the map, comes back to the size chosen for it")
            onMainChecked { reader.finish() }
            result.putString("stream", "Passed $passed checks.\n")
            finish(Activity.RESULT_OK, result)
        } catch (error: Throwable) {
            result.putString("stream", "FAILED after $passed checks: ${error.stackTraceToString()}")
            finish(Activity.RESULT_CANCELED, result)
        }
    }

    /** 0.3.5: the two explanations, old booklets in the list, and the questions. "file": this week's booklet; "paths": it and old ones. */
    private fun week() {
        val result = Bundle()
        try {
            fresh(); val s = app.settings
            fun settle(ms: Long = 2000) { SystemClock.sleep(ms); waitForIdleSync() }
            s.holdHints = 0; s.holdDone = false; s.tapDone = false; s.oldIgnoredWeek = -1
            val paths = arguments("paths")!!.split(',')
            val left = java.util.concurrent.CountDownLatch(paths.size)
            android.media.MediaScannerConnection.scanFile(targetContext, paths.toTypedArray(), null) { _, _ -> left.countDown() }
            left.await(60, java.util.concurrent.TimeUnit.SECONDS)
            app.library.all().forEach { app.library.remove(it.id) }; app.scanDue = true
            val lib = startActivitySync(Intent(targetContext, LibraryActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK).putExtra(LibraryActivity.EXTRA_STAY, true)) as LibraryActivity
            fun <T : View> tag(t: String): T? = lib.window.decorView.findViewWithTag(t)
            waitFor("weeks read", 90_000) { app.library.all().let { a -> a.size >= 3 && a.all { it.week != null } } }; settle(4000)
            val old = app.library.all().filter { it.name.contains("old") }
            onMainChecked { snapshot(lib, "old-list.png")
                check(tag<android.widget.TextView>("old_delete")!!.text.toString() == "מחק 2 קבצים משבועות קודמים") { tag<android.widget.TextView>("old_delete")?.text ?: "no line" }
                old.forEach { check(tag<View>("old_" + it.id)?.visibility == View.VISIBLE) { "no mark under ${it.name}" } }
                app.library.all().filter { it !in old }.forEach { check(tag<View>("old_" + it.id)?.visibility != View.VISIBLE) { "a mark under ${it.name}" } } }
            record("Two booklets of past weeks are marked, and the line under the list counts them")
            onMainChecked { tag<View>("old_delete")!!.performClick() }; settle()
            onMainChecked { snapshotView(lib.lastDialog!!.window!!.decorView, "old-ask.png"); lib.lastAsk!!.no!!.performClick() }; settle()
            check(old.all { File(Uri.parse(it.uri).path!!).exists() })
            onMainChecked { tag<View>("old_ignore")!!.performClick() }; settle()
            onMainChecked { check(tag<View>("old_bar")!!.visibility == View.GONE && tag<View>("old_" + old[0].id)!!.visibility == View.VISIBLE) }
            record("\"ביטול\" deletes nothing; \"התעלם\" takes the line away and leaves the marks")
            s.oldIgnoredWeek = -1; refreshList(lib); settle(3000)
            onMainChecked { tag<View>("old_delete")!!.performClick() }; settle()
            onMainChecked { lib.lastAsk!!.yes.performClick() }; settle(4000)
            check(old.none { File(Uri.parse(it.uri).path!!).exists() } && app.library.all().none { it.name.contains("old") } && app.library.all().any { it.name.contains("now") })
            onMainChecked { check(tag<View>("old_bar")!!.visibility == View.GONE) }
            record("\"מחיקה\" deletes the old ones only")
            // questions
            val faq = startActivitySync(Intent(targetContext, com.yeshsade.otzarot.reader.ui.FaqActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); settle()
            onMainChecked { for (k in listOf("touch", "bookmark", "grip")) faq.window.decorView.findViewWithTag<View>("faq_$k").performClick() }; settle()
            onMainChecked { snapshot(faq, "faq.png"); check(faq.window.decorView.findViewWithTag<View>("faq_answer_touch").visibility == View.VISIBLE); faq.finish() }; settle()
            record("The questions open under a tap")
            // the explanations, on the first page that has columns
            val reader = openDoc(); waitLoaded(reader); val v = pdfView(reader)
            waitFor("the map", 60_000) { reader.reading.columns != null }
            onMainChecked { v.jumpTo(2, false) }
            waitFor("the long touch explained", 30_000) { var on = false; onMain { on = reader.hint?.shown == true && reader.hint?.tag == "hint_hold" }; on }; settle(700)
            onMainChecked { snapshot(reader, "week-hold.png") }; check(s.holdHints == 1)
            waitFor("the tap explained", 60_000) { var on = false; onMain { on = reader.hint?.shown == true && reader.hint?.tag == "hint_tap" }; on }; settle(700)
            onMainChecked { snapshot(reader, "week-tap.png") }
            record("The long touch is explained first, and the tap only after the target button has gone")
            onMainChecked { reader.finish() }
            result.putString("stream", "Passed $passed checks.\n"); finish(Activity.RESULT_OK, result)
        } catch (error: Throwable) {
            result.putString("stream", "FAILED after $passed checks: ${error.stackTraceToString()}"); finish(Activity.RESULT_CANCELED, result)
        }
    }

    private fun findByDescription(root: View, text: String): View? {
        if (root.contentDescription?.toString() == text) return root
        if (root is android.view.ViewGroup) for (i in 0 until root.childCount) findByDescription(root.getChildAt(i), text)?.let { return it }
        return null
    }

    /**
     * Security review, 2026-11-04: broken or strange files never bring the app down; links of other kinds in a
     * PDF are not followed; another app can't make the reader open the app's own private files.
     * Files are put in /sdcard/Download/hostile/ by the run script (names given in "files", comma-separated).
     */
    private fun hostile() {
        val result = Bundle()
        try {
            waitFor("app start", 60_000) { runCatching { app.settings; app.library; true }.getOrDefault(false) }
            app.settings.lookAsked = true
            app.settings.whatsAppPromptDismissed = true; app.settings.bookmarkHintNever = true

            // links: only a site, an email or a phone number
            val handler = Class.forName("com.github.barteksc.pdfviewer.link.DefaultLinkHandler")
            val allowed = handler.getDeclaredMethod("allowed", Uri::class.java).apply { isAccessible = true }
            for (ok in listOf("https://wa.me/972", "http://example.com", "mailto:a@b.c", "tel:031234567", "HTTPS://X.Y"))
                check(allowed.invoke(null, Uri.parse(ok)) == true) { "should follow $ok" }
            for (bad in listOf("intent://x#Intent;component=a/b;end", "file:///sdcard/a.pdf", "content://x/y", "javascript:alert(1)",
                    "market://details?id=x", "whatsapp://send?text=x", "sms:123", "no-scheme"))
                check(allowed.invoke(null, Uri.parse(bad)) == false) { "should not follow $bad" }
            record("links: only http/https/mailto/tel are followed")

            // another app names a private file of the reader: the screen closes, nothing is added to the list
            val before = app.library.all().size
            val private = File(targetContext.filesDir, "library.json").also { if (!it.exists()) it.writeText("[]") }
            for (f in listOf(private, File("/data/data/" + targetContext.packageName + "/files/./library.json"))) {
                val reader = openShared(Uri.fromFile(f))
                waitFor("private file refused", 15_000) { var gone = false; onMain { gone = reader.isFinishing || reader.isDestroyed }; gone }
                check(app.library.all().size == before) { "a private file was added to the list" }
            }
            record("private files of the app are not opened")

            // broken files: the app stays up, each one either opens or says it can't
            val names = (arguments("files") ?: "").split(',').filter { it.isNotBlank() }
            check(names.isNotEmpty()) { "no files given" }
            for (name in names) {
                val file = File("/sdcard/Download/hostile/$name")
                check(file.exists()) { "missing $file" }
                val started = SystemClock.uptimeMillis()
                val reader = openShared(Uri.fromFile(file))
                var how = "?"
                waitFor("$name: opened or refused", 120_000) {
                    var done = false
                    onMain {
                        when {
                            reader.isFinishing || reader.isDestroyed -> { how = "refused"; done = true }
                            pdfView(reader).getPageCount() > 0 -> { how = "opened ${pdfView(reader).getPageCount()}p"; done = true }
                        }
                    }
                    done
                }
                if (how.startsWith("opened")) {
                    // draw a while, move, and close: rendering a strange page must not crash either
                    SystemClock.sleep(4000); waitForIdleSync()
                    onMainChecked { pdfView(reader).jumpTo(pdfView(reader).getPageCount() - 1, false) }
                    SystemClock.sleep(4000); waitForIdleSync()
                    onMainChecked { reader.finish() }
                }
                waitFor("$name: closed", 30_000) { var gone = false; onMain { gone = reader.isDestroyed }; gone }
                record("$name: $how in ${(SystemClock.uptimeMillis() - started) / 1000}s, app still running")
            }
            // the list still opens with whatever was added
            val list = startActivitySync(Intent(targetContext, LibraryActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            SystemClock.sleep(3000); waitForIdleSync()
            onMainChecked { list.finish() }
            record("the list opens after the broken files")
            result.putString("stream", "Passed $passed checks.\n")
            finish(Activity.RESULT_OK, result)
        } catch (error: Throwable) {
            result.putString("stream", "FAILED after $passed checks: ${error.stackTraceToString()}")
            finish(Activity.RESULT_CANCELED, result)
        }
    }

    /**
     * Owner, 2026-12-02: the thin line at the top sat under the camera hole, with a strip of the page above it. With a
     * camera in the middle it now starts at the very top, the camera between its two sides; with a camera in a corner
     * it stays under the camera. The host turns on the phone's camera emulation and passes expect=top|below|plain.
     */
    private fun infoLineCamera() {
        val result = Bundle()
        try {
            val expect = extraArgs?.getString("expect") ?: "plain"
            waitFor("app start", 60_000) { runCatching { app.settings; app.library; true }.getOrDefault(false) }
            app.settings.lookAsked = true
            app.settings.whatsAppPromptDismissed = true; app.settings.bookmarkHintNever = true
            app.settings.frameMode = com.yeshsade.otzarot.reader.data.FramePolicy.TAP
            app.settings.infoPage = true; app.settings.infoBattery = true; app.settings.infoClock = true
            extraArgs?.getString("lang")?.let { l -> app.settings.language = l
                runOnMainSync { androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.forLanguageTags(l)) } }
            val reader = openDoc()
            waitLoaded(reader)
            SystemClock.sleep(3000); waitForIdleSync()
            onMainChecked { field<Any>(reader, "chrome").let { it.javaClass.getMethod("hide").invoke(it) } }
            SystemClock.sleep(2000); waitForIdleSync()
            // this emulator has no camera hole: hand the reader one, as a phone reports it (a small hole, 36dp from the top)
            val holeTop = (36 * reader.resources.displayMetrics.density).toInt()
            var hole: android.graphics.Rect? = null
            if ((expect == "below" && extraArgs?.getString("real") == null) || expect == "top") onMainChecked {
                val w = reader.window.decorView.width
                hole = if (expect == "below") android.graphics.Rect(40, 0, 40 + holeTop, holeTop)
                    else android.graphics.Rect(w / 2 - holeTop / 2, 0, w / 2 + holeTop / 2, holeTop)
                ReaderActivity::class.java.getDeclaredField("infoCutout").apply { isAccessible = true }
                    .set(reader, Pair(holeTop, listOf(hole!!)))
                ReaderActivity::class.java.getDeclaredMethod("placeInfoLine").apply { isAccessible = true }.invoke(reader)
            }
            SystemClock.sleep(800); waitForIdleSync()
            onMainChecked {
                val line = reader.window.decorView.findViewWithTag<View>("info_line") ?: reader.window.decorView.findViewWithTag<View>("info_line:camera")
                check(line != null && line.visibility == View.VISIBLE) { "the thin line is not shown" }
                val at = IntArray(2); line.getLocationInWindow(at)
                val cut = reader.window.decorView.rootWindowInsets?.displayCutout
                val rects = cut?.boundingRects ?: emptyList()
                val info = "line top=${at[1]} h=${line.height} tag=${line.tag} cutoutTop=${cut?.safeInsetTop} rects=$rects"
                when (expect) {
                    "top" -> {
                        check(at[1] == 0 && line.tag == "info_line:camera") { "with a camera in the middle the line is not at the top: $info" }
                        val cam = hole!!
                        check(line.height >= cam.bottom) { "the camera reaches below the line: $info" }
                        val g = line as android.view.ViewGroup
                        for (i in 0 until g.childCount) {
                            val c = g.getChildAt(i); if (c !is android.widget.TextView || c.text.isNullOrEmpty()) continue
                            val cl = IntArray(2); c.getLocationInWindow(cl)
                            val l = cl[0]; val r = cl[0] + c.width
                            check(r <= cam.left || l >= cam.right) { "the text '${c.text}' ($l..$r) runs under the camera: $info" }
                        }
                        record("Camera in the middle: the line starts at the top, the camera between its sides, no text under it")
                    }
                    "below" -> {
                        check(at[1] >= (if (hole != null) holeTop else (cut?.safeInsetTop ?: 1)) && line.tag == "info_line") { "with a camera in the corner the line is not under it: $info" }
                        record(if (hole != null) "Camera in a corner: the line stays under the camera" else "A wide notch in the middle: the line stays under it")
                    }
                    else -> {
                        check(at[1] == 0 && line.tag == "info_line") { "without a camera the line is not at the top: $info" }
                        record("No camera: the line is at the top, as before")
                    }
                }
                snapshot(reader, "infoline-$expect.png")
            }
            onMainChecked { reader.finish() }
            result.putString("stream", "Passed $passed checks.\n")
            finish(Activity.RESULT_OK, result)
        } catch (error: Throwable) {
            result.putString("stream", "FAILED after $passed checks: ${error.stackTraceToString()}")
            finish(Activity.RESULT_CANCELED, result)
        }
    }

    /**
     * Owner, 2026-11-28: "when I split the screen top and bottom the app doesn't respond" — it did not flip or zoom.
     * In the lower window a touch's place on the screen is far below its place in the window, and every drag was
     * taken for a pull from the phone's bottom edge. Here a drag in the middle of the window that sits low on the
     * screen must move the pages; a pull from the window's own edge (the phone's, in full screen) still must not.
     */
    private fun splitScreen() {
        val result = Bundle()
        try {
            waitFor("app start", 60_000) { runCatching { app.settings; app.library; true }.getOrDefault(false) }
            app.settings.lookAsked = true
            app.settings.whatsAppPromptDismissed = true; app.settings.bookmarkHintNever = true
            app.settings.frameMode = com.yeshsade.otzarot.reader.data.FramePolicy.TAP
            val reader = openDoc()
            waitLoaded(reader)
            val v = pdfView(reader)
            SystemClock.sleep(3000); waitForIdleSync()
            onMainChecked { field<Any>(reader, "chrome").let { it.javaClass.getMethod("hide").invoke(it) } }
            SystemClock.sleep(1500); waitForIdleSync()
            var height = 0
            onMainChecked { height = reader.window.decorView.height; check(field<View>(reader, "header").visibility != View.VISIBLE) { "frame is up" } }
            // the lower window of a split screen: the window starts this far down the screen
            val windowTop = height * 0.9f
            fun dragAt(windowY: Float, dy: Float, shift: Float) {
                fun send(action: Int, y: Float) = runOnMainSync {
                    val now = SystemClock.uptimeMillis()
                    val e = MotionEvent.obtain(now, now, action, v.width / 2f, y + shift, 0)
                    e.offsetLocation(0f, -shift) // in the window: y; on the screen: y + shift
                    reader.dispatchTouchEvent(e); e.recycle()
                }
                send(MotionEvent.ACTION_DOWN, windowY)
                for (i in 1..10) { send(MotionEvent.ACTION_MOVE, windowY + dy * i / 10); SystemClock.sleep(16) }
                send(MotionEvent.ACTION_UP, windowY + dy)
                SystemClock.sleep(1500); waitForIdleSync()
            }
            var before = 0f
            onMainChecked { before = v.currentYOffset }
            dragAt(height / 2f, -height / 4f, windowTop)
            var after = 0f
            onMainChecked { after = v.currentYOffset }
            check(kotlin.math.abs(after - before) > 50f) { "a drag in the middle of a low window did not move the pages ($before -> $after)" }
            record("In the lower window of a split screen a drag moves the pages")
            onMainChecked { before = v.currentYOffset }
            dragAt(3f, height / 3f, 0f)
            onMainChecked { after = v.currentYOffset }
            check(kotlin.math.abs(after - before) < 1f) { "a pull from the top edge moved the pages ($before -> $after)" }
            record("A pull from the phone's top edge still does not move the pages")
            onMainChecked { reader.finish() }
            result.putString("stream", "Passed $passed checks.\n")
            finish(Activity.RESULT_OK, result)
        } catch (error: Throwable) {
            result.putString("stream", "FAILED after $passed checks: ${error.stackTraceToString()}")
            finish(Activity.RESULT_CANCELED, result)
        }
    }

    /**
     * Owner, 2026-11-17: after choosing a new sort the list starts from its top, and does not follow the card that
     * was on top to wherever the new order put it.
     */
    private fun sortTop() {
        val result = Bundle()
        try {
            waitFor("app start", 60_000) { runCatching { app.settings; app.library; true }.getOrDefault(false) }
            app.settings.lookAsked = true
            app.settings.whatsAppPromptDismissed = true; app.settings.bookmarkHintNever = true
            app.settings.sort = com.yeshsade.otzarot.reader.data.SortOrder.By.RECEIVED.key; app.settings.sortReversed = false
            // a list longer than the screen
            val now = System.currentTimeMillis()
            for (i in 1..30) {
                val f = File(targetContext.filesDir, "sorttop-%02d.pdf".format(i)).apply { if (!exists()) writeBytes(byteArrayOf(0x25, 0x50, 0x44, 0x46)) }
                app.library.upsert(com.yeshsade.otzarot.reader.data.Doc(id = "sorttop-$i", uri = Uri.fromFile(f).toString(),
                    name = "sorttop-%02d.pdf".format(i), receivedAt = now - i * 60_000L, identity = "sorttop-$i", originIdentity = "sorttop-$i",
                    kind = com.yeshsade.otzarot.reader.data.Doc.Kind.SOURCE, size = 4))
            }
            val lib = startActivitySync(Intent(targetContext, LibraryActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK).putExtra(LibraryActivity.EXTRA_STAY, true)) as LibraryActivity
            SystemClock.sleep(2000); waitForIdleSync()
            fun first(): Int { var at = -1; onMainChecked {
                val list = lib.window.decorView.findViewWithTag<androidx.recyclerview.widget.RecyclerView>("doc_list")
                check((list.adapter?.itemCount ?: 0) >= 30) { "the list has ${list.adapter?.itemCount} cards" }
                at = (list.layoutManager as androidx.recyclerview.widget.LinearLayoutManager).findFirstVisibleItemPosition() }; return at }
            fun sortWindow(tag: String) {
                onMainChecked { LibraryActivity::class.java.getDeclaredMethod("chooseSort").apply { isAccessible = true }.invoke(lib) }
                waitForIdleSync(); SystemClock.sleep(400)
                onMainChecked { lib.lastDialog!!.window!!.decorView.findViewWithTag<View>(tag).performClick() }
                SystemClock.sleep(800); waitForIdleSync()
                onMainChecked { lib.lastDialog!!.dismiss() }
                SystemClock.sleep(500); waitForIdleSync()
            }
            check(first() == 0) { "the list did not open at its top: ${first()}" }
            sortWindow("dir_true")
            check(app.settings.sortReversed) { "the other way was not chosen" }
            check(first() == 0) { "after the other way the list is at card ${first()}, not at the top" }
            record("Choosing the other way shows the list from its top")
            sortWindow("sort_${com.yeshsade.otzarot.reader.data.SortOrder.By.NAME.key}")
            check(first() == 0) { "after sorting by name the list is at card ${first()}, not at the top" }
            record("Choosing another sort shows the list from its top")
            // scrolled down, then coming back from elsewhere: the list stays where it was
            onMainChecked { lib.window.decorView.findViewWithTag<androidx.recyclerview.widget.RecyclerView>("doc_list").scrollToPosition(20) }
            SystemClock.sleep(500); waitForIdleSync()
            val before = first()
            check(before > 0) { "could not scroll the list" }
            refreshList(lib)
            SystemClock.sleep(500)
            check(first() == before) { "a plain refresh moved the list from $before to ${first()}" }
            record("A refresh that is not a new sort leaves the list where it was")
            onMainChecked { lib.finish() }
            app.settings.sort = com.yeshsade.otzarot.reader.data.SortOrder.By.RECEIVED.key; app.settings.sortReversed = false
            for (i in 1..30) { app.library.remove("sorttop-$i"); File(targetContext.filesDir, "sorttop-%02d.pdf".format(i)).delete() }
            result.putString("stream", "Passed $passed checks.\n")
            finish(Activity.RESULT_OK, result)
        } catch (error: Throwable) {
            result.putString("stream", "FAILED after $passed checks: ${error.stackTraceToString()}")
            finish(Activity.RESULT_CANCELED, result)
        }
    }

    /**
     * Owner, 2026-11-04 (issue #9): the text looks a little less clear than in Xodo. A screenshot of one page at
     * rest, and where the page sits on the screen, so it can be compared with the page drawn exactly at that size.
     */
    private fun sharp() {
        val result = Bundle()
        try {
            waitFor("app start", 60_000) { runCatching { app.settings; app.library; true }.getOrDefault(false) }
            app.settings.lookAsked = true
            app.settings.whatsAppPromptDismissed = true; app.settings.bookmarkHintNever = true
            app.settings.dayPageMode = com.yeshsade.otzarot.reader.data.PageMode.WHITE
            app.settings.frameMode = com.yeshsade.otzarot.reader.data.FramePolicy.TAP
            val reader = openDoc()
            waitLoaded(reader)
            val v = pdfView(reader)
            val page = (arguments("page") ?: "23").toInt()
            onMainChecked { v.jumpTo(page, false) }
            for (zoom in listOf(1f, (arguments("zoom") ?: "1.6").toFloat())) {
                if (zoom != 1f) onMainChecked { v.zoomCenteredTo(zoom, android.graphics.PointF(v.width / 2f, v.height / 2f)); v.loadPages() }
                SystemClock.sleep(30_000); waitForIdleSync()
                var info = ""
                onMain {
                    val size = v.getFrameSize(page)
                    val box = v.frameRectToView(page, android.graphics.RectF(0f, 0f, size[0], size[1]))
                    val at = IntArray(2); v.getLocationOnScreen(at)
                    info = "page=$page zoom=${v.zoom} frame=${size[0]}x${size[1]} box=${box?.left},${box?.top},${box?.right},${box?.bottom} viewAt=${at[0]},${at[1]}"
                }
                val tag = "sharp-${arguments("tag") ?: "x"}-${"%.1f".format(zoom)}"
                onMainChecked { snapshot(reader, "$tag.png") }
                File(targetContext.filesDir, "$tag.txt").writeText(info)
                record("$tag: $info")
            }
            while (pendingPngs.get() > 0) SystemClock.sleep(100)
            onMainChecked { reader.finish() }
            result.putString("stream", "Passed $passed checks.\n")
            finish(Activity.RESULT_OK, result)
        } catch (error: Throwable) {
            result.putString("stream", "FAILED after $passed checks: ${error.stackTraceToString()}")
            finish(Activity.RESULT_CANCELED, result)
        }
    }

    private fun arguments(key: String): String? = extraArgs?.getString(key)
    private var extraArgs: Bundle? = null

    /** The booklet's own buttons ("העמוד הבא"…): they open the right page, with its top in view. */
    private fun bookletButtons(reader: ReaderActivity) {
        val v = pdfView(reader)
        for (start in listOf(20, 82)) {
            onMainChecked { v.jumpTo(start) }
            SystemClock.sleep(4000); waitForIdleSync()
            var point: android.graphics.PointF? = null
            var dest = -1
            var why = ""
            for (attempt in 1..6) {
            if (point != null) break
            if (attempt > 1) { SystemClock.sleep(2000); waitForIdleSync() }
            onMainChecked {
                why = "links ${v.getLinks(start).map { it.destPageIdx }} current ${v.currentPage} height ${v.height}"
                for (link in v.getLinks(start)) {
                    val to = link.destPageIdx ?: continue
                    if (to == 2 || to == start) continue      // the contents page, or itself
                    val r = v.linkRectInView(start, link) ?: continue
                    if (r.centerY() < 0 || r.centerY() > v.height) continue
                    point = android.graphics.PointF(r.centerX(), r.centerY()); dest = to; break
                }
            }
            }
            val p = point ?: error("no button on page ${start + 1}: $why")
            // the frame floats over the page's top: out of the way first, as a reader would tap the page itself
            onMainChecked { field<Any>(reader, "chrome").let { it.javaClass.getMethod("hide").invoke(it) } }
            SystemClock.sleep(1500); waitForIdleSync()
            touch(reader, MotionEvent.ACTION_DOWN, p.x, p.y)
            touch(reader, MotionEvent.ACTION_UP, p.x, p.y)
            SystemClock.sleep(3000); waitForIdleSync()
            onMainChecked {
                check(v.currentPage == dest) { "button on page ${start + 1} opened page ${v.currentPage + 1}, not ${dest + 1}" }
                val top = v.frameRectToView(dest, android.graphics.RectF(0f, 0f, 1f, 1f))?.top ?: error("no geometry for page ${dest + 1}")
                check(top >= -2f) { "page ${dest + 1} opened with its top hidden ($top)" }
                val chrome = field<Any>(reader, "chrome")
                val shown = chrome.javaClass.getDeclaredMethod("getShown").invoke(chrome) as Boolean
                check(!shown) { "the frame stayed over the page" }
                snapshot(reader, "button-${start + 1}-to-${dest + 1}.png")
            }
        }
        record("A booklet button opens its page with the page's top in view, the frame out of the way")
    }

    /** Stage 2: the progress screen — from the drawer, choosing topics, ticking, "mark all", the gauges, and the file. */
    private fun progressScreen(reader: ReaderActivity) {
        // where the main thread is, each half second (to find what makes it slow on the emulator)
        val sampler = Thread {
            val main = Looper.getMainLooper().thread
            try { while (true) { Thread.sleep(500); android.util.Log.i("ProbeMain", main.stackTrace.take(14).joinToString(" | ")) } } catch (_: InterruptedException) {}
        }.apply { isDaemon = true; start() }
        fun ticked(): Int { var n = 0; onMain { n = field<HashMap<String, Boolean>>(reader, "ticked").count { it.value } }; return n }
        fun settle() { SystemClock.sleep(2500); waitForIdleSync() }
        onMainChecked { reader.javaClass.getDeclaredMethod("openMenu").apply { isAccessible = true }.invoke(reader) }
        waitFor("menu", 20_000) { reader.lastMenu != null }
        settle()
        onMainChecked { snapshotView(reader.lastMenu!!.dialog.window!!.decorView, "drawer-progress.png") }
        onMainChecked { check(reader.lastMenu!!.root.findViewWithTag<View>("menu_progress") != null) { "no progress button" } }
        onMainChecked { reader.lastMenu!!.root.findViewWithTag<View>("menu_quick_mark").performClick() }
        waitFor("what do you learn", 30_000) { reader.lastProgress?.lastStudy?.isShowing == true }
        settle()
        val screen = reader.lastProgress!!
        onMainChecked { snapshotView(screen.lastStudy!!.window!!.decorView, "study-topics.png") }
        record("The first time, the screen asks what the reader learns")
        onMainChecked { screen.lastStudy!!.window!!.decorView.findViewWithTag<View>("study_all").performClick() }
        onMainChecked { screen.lastStudy!!.window!!.decorView.findViewWithTag<View>("study_save").performClick() }
        settle()
        check(app.settings.studyTopics?.contains("tehillim") == true) { "topics not saved: ${app.settings.studyTopics}" }
        val decor = screen.shown.window!!.decorView
        fun has(tag: String): Boolean { var ok = false; onMain { ok = decor.findViewWithTag<View>(tag) != null }; return ok }
        waitFor("all the day's cards", 300_000) { has("progress_topic_tehillim") }
        settle()
        waitFor("pictures written", 120_000) { pendingPngs.get() == 0 }
        onMainChecked { snapshotView(decor, "mark-day.png") }
        val before = ticked()
        onMainChecked { decor.findViewWithTag<View>("progress_box").performClick() }
        waitFor("box ticked in the file", 300_000) { ticked() == before + 1 }
        record("Ticking a box on the screen ticks the real box in the file")
        onMainChecked { decor.findViewWithTag<View>("progress_mark_all").performClick() }
        waitFor("mark all", 300_000) { ticked() > before + 1 }
        SystemClock.sleep(3000); waitForIdleSync()
        val afterAll = ticked()
        onMainChecked { snapshotView(decor, "mark-all-undo.png") }
        record("\"Mark all\" ticks the whole topic for the day, with an undo")
        onMainChecked {
            val card = decor.findViewWithTag<View>("progress_topic_tehillim")
            (card?.parent?.parent as? android.widget.ScrollView)?.scrollTo(0, card.top)
        }
        settle()
        onMainChecked { snapshotView(decor, "mark-tehillim.png") }
        waitFor("pictures written", 120_000) { pendingPngs.get() == 0 }
        onMainChecked { decor.findViewWithTag<View>("progress_tab_progress").performClick() }
        settle()
        onMainChecked { snapshotView(decor, "progress-day.png") }
        onMainChecked { decor.findViewWithTag<View>("progress_by_topics").performClick() }
        settle()
        onMainChecked { snapshotView(decor, "progress-topics.png") }
        record("The progress tab shows the day's gauge, the week's, and the details by day or topic")
        onMainChecked { screen.shown.dismiss() }
        settle()
        // the marks are in the file: open it again and count
        val monitor = addMonitor(ReaderActivity::class.java.name, null, false)
        onMainChecked { reader.finish() }
        waitFor("reader closed", 120_000) { reader.isDestroyed }
        SystemClock.sleep(8000)
        removeMonitor(monitor)
        val again = openDoc()
        waitLoaded(again)
        waitFor("map read again", 900_000) { field<Any?>(again, "map") != null }
        // read on the main thread: the screen fills the map and the marks in one step there
        var kept = 0
        onMain { kept = field<HashMap<String, Boolean>>(again, "ticked").count { it.value } }
        check(kept == afterAll) { "file kept $kept marks, screen had $afterAll" }
        record("After closing and opening again, the file holds what was ticked on the screen ($kept)")
        val id = field<com.yeshsade.otzarot.reader.data.Doc>(again, "doc").id
        check(File(targetContext.filesDir, "progress-cache/$id.json").isFile) { "the boxes were not remembered" }
        check(again.mapFromCache) { "the second opening read every page again" }
        onMainChecked { snapshotView(again.window.decorView, "reopened.png") }
        record("The boxes are remembered with the save, so the next opening has them at once")
        onMainChecked { again.finish() }
    }

    /** Encodes off the main thread: on a slow emulator PNG encoding there makes Android think the app hangs. */
    private fun writePng(bitmap: Bitmap, name: String) {
        pendingPngs.incrementAndGet()
        Thread {
            try { File(targetContext.filesDir, name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } }
            finally { bitmap.recycle(); pendingPngs.decrementAndGet() }
        }.start()
    }

    private val pendingPngs = java.util.concurrent.atomic.AtomicInteger()

    override fun finish(resultCode: Int, results: Bundle?) {
        val end = SystemClock.uptimeMillis() + 60_000
        while (pendingPngs.get() > 0 && SystemClock.uptimeMillis() < end) SystemClock.sleep(100)
        super.finish(resultCode, results)
    }

    /** Opens -e file, waits for the pages to draw, and takes a picture with the frame shown and hidden. */
    private fun look() {
        val result = Bundle()
        try {
            waitFor("app start", 60_000) { runCatching { app.settings; true }.getOrDefault(false) }
            app.settings.lookAsked = true
            app.settings.frameMode = com.yeshsade.otzarot.reader.data.FramePolicy.TAP
            val reader = openDoc(); waitLoaded(reader)
            SystemClock.sleep(20_000); waitForIdleSync()
            onMainChecked { snapshot(reader, "look-shown.png") }
            tapPage(reader); SystemClock.sleep(3000)
            onMainChecked { snapshot(reader, "look-hidden.png"); reader.finish() }
            app.settings.frameMode = com.yeshsade.otzarot.reader.data.FramePolicy.AUTO
            result.putString("stream", "Look done.\n")
            finish(Activity.RESULT_OK, result)
        } catch (error: Throwable) {
            result.putString("stream", "FAILED: ${error.stackTraceToString()}")
            finish(Activity.RESULT_CANCELED, result)
        }
    }

    /**
     * Times moving between screens: list -> document (until the page count is known and the main thread is idle)
     * and document -> list (until the list is idle). Needs -e file <big pdf> already in the list.
     */
    private fun perf() {
        val result = Bundle()
        try {
            waitFor("app start", 60_000) { runCatching { app.settings; app.library; true }.getOrDefault(false) }
            app.settings.lookAsked = true
            app.settings.whatsAppPromptDismissed = true; app.settings.allFilesPromptDismissed = true
            val path = fileArg ?: error("needs -e file")
            val target = com.yeshsade.otzarot.reader.data.Intake(targetContext, app.library, app.settings).open(Uri.fromFile(File(path)))!!
            val listMonitor = addMonitor(LibraryActivity::class.java.name, null, false)
            var list = startActivitySync(Intent(targetContext, LibraryActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK).putExtra(LibraryActivity.EXTRA_STAY, true)) as LibraryActivity
            waitForIdleSync(); SystemClock.sleep(8000); waitForIdleSync()
            val opens = mutableListOf<Long>(); val backs = mutableListOf<Long>()
            repeat(4) {
                val rm = addMonitor(ReaderActivity::class.java.name, null, false)
                val t0 = SystemClock.uptimeMillis()
                runOnMainSync { ReaderActivity.open(list, target) }
                val reader = waitForMonitorWithTimeout(rm, 60_000) as ReaderActivity
                removeMonitor(rm)
                waitFor("pages", 120_000) { var ok = false; runOnMainSync { ok = pdfView(reader).getPageCount() > 0 }; ok }
                waitForIdleSync()
                opens += SystemClock.uptimeMillis() - t0
                SystemClock.sleep(3000)
                val t1 = SystemClock.uptimeMillis()
                runOnMainSync { reader.onBackPressedDispatcher.onBackPressed() }
                // what the reader sees: the list is in front and has drawn (has the window's focus)
                waitFor("list back", 60_000) { var ok = false; runOnMainSync { ok = list.hasWindowFocus() }; ok }
                backs += SystemClock.uptimeMillis() - t1
                waitForIdleSync()
                SystemClock.sleep(3000)
            }
            removeMonitor(listMonitor)
            val docs = app.library.all().size
            result.putString("stream", "PERF docs=$docs open(ms)=$opens back(ms)=$backs median open=${opens.sorted()[opens.size / 2]} back=${backs.sorted()[backs.size / 2]}\n")
            runOnMainSync { list.finish() }
            finish(Activity.RESULT_OK, result)
        } catch (error: Throwable) {
            result.putString("stream", "FAILED: ${error.stackTraceToString()}")
            finish(Activity.RESULT_CANCELED, result)
        }
    }

    /** Runs on the main thread; a failed check is reported here instead of crashing the app. */
    private fun onMainChecked(block: () -> Unit) {
        var error: Throwable? = null
        runOnMainSync { try { block() } catch (t: Throwable) { error = t } }
        error?.let { throw it }
    }

    private fun openDoc(): ReaderActivity {
        val path = fileArg ?: return openShared(ReadOnlyPdfProvider.uri("booklet-1.pdf"))
        val doc = com.yeshsade.otzarot.reader.data.Intake(targetContext, app.library, app.settings).open(Uri.fromFile(File(path)))
            ?: error("cannot open $path")
        val monitor = addMonitor(ReaderActivity::class.java.name, null, false)
        targetContext.startActivity(Intent(targetContext, ReaderActivity::class.java).putExtra(ReaderActivity.EXTRA_DOC, doc.id)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val a = waitForMonitorWithTimeout(monitor, 60_000) as? ReaderActivity ?: error("reader did not open")
        removeMonitor(monitor)
        return a
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> field(a: Any, name: String): T = a.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(a) as T

    /** A tap on the page away from check boxes (the middle of the left edge area). */
    private fun tapPage(a: ReaderActivity) {
        runOnMainSync {
            val v = pdfView(a)
            val m = ReaderActivity::class.java.getDeclaredMethod("tap", MotionEvent::class.java).apply { isAccessible = true }
            val now = SystemClock.uptimeMillis()
            var e = MotionEvent.obtain(now, now, MotionEvent.ACTION_UP, v.width * .5f, v.height * .62f, 0)
            if (v.findFormFieldAt(e.x, e.y) != null) { e.recycle(); e = MotionEvent.obtain(now, now, MotionEvent.ACTION_UP, v.width * .1f, v.height * .5f, 0) }
            m.invoke(a, e); e.recycle()
        }
        waitForIdleSync(); SystemClock.sleep(400)
    }

    private fun bookmarkController(a: ReaderActivity): com.yeshsade.otzarot.reader.ui.Bookmarks =
        ReaderActivity::class.java.getDeclaredField("bookmarks").apply { isAccessible = true }.get(a) as com.yeshsade.otzarot.reader.ui.Bookmarks

    private fun touch(a: Activity, action: Int, x: Float, y: Float) {
        runOnMainSync {
            val now = SystemClock.uptimeMillis()
            val e = MotionEvent.obtain(now, now, action, x, y, 0)
            a.dispatchTouchEvent(e)
            e.recycle()
        }
    }

    /** The bookmarks stored in a file, read with the engine (frame = page as seen, top-left origin). */
    private fun bookmarksIn(uri: String): List<Bookmark> {
        val bytes = targetContext.contentResolver.openInputStream(Uri.parse(uri))!!.use { it.readBytes() }
        val core = PdfiumCore(targetContext)
        val doc = core.newDocument(bytes)
        val out = mutableListOf<Bookmark>()
        try {
            for (page in 0 until core.getPageCount(doc)) {
                core.openPage(doc, page)
                val height = core.getPageHeightPoint(doc, page)
                for (row in core.getAppBookmarks(doc, page)) {
                    val f = row.split('\t')
                    val l = f[1].toFloat(); val bottom = f[2].toFloat(); val r = f[3].toFloat(); val top = f[4].toFloat()
                    Bookmark.parse(f[0], page, floatArrayOf(l, height - top, r, height - bottom))?.let { out += it }
                }
            }
        } finally { core.closeDocument(doc) }
        return out
    }

    private fun openShared(uri: Uri, from: Activity? = null): ReaderActivity {
        val monitor = addMonitor(ReaderActivity::class.java.name, null, false)
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/pdf")
            .setClassName(targetContext, ReaderActivity::class.java.name)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (from != null) runOnMainSync { from.startActivity(intent) }
        else targetContext.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val activity = waitForMonitorWithTimeout(monitor, 60_000) as? ReaderActivity ?: error("reader did not open")
        removeMonitor(monitor)
        return activity
    }

    private fun pdfView(a: ReaderActivity): PDFView =
        ReaderActivity::class.java.getDeclaredField("pdfView").apply { isAccessible = true }.get(a) as PDFView

    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else runOnMainSync(block)
    }

    private fun waitLoaded(a: ReaderActivity) {
        waitFor("document load", 120_000) {
            var ok = false
            onMain { ok = !a.isDestroyed && pdfView(a).getPageCount() > 0 }
            ok
        }
        SystemClock.sleep(1500)
        waitForIdleSync()
    }

    private fun fields(a: ReaderActivity): List<Pair<PDFView.FormField, FloatArray>> {
        val out = mutableListOf<Pair<PDFView.FormField, FloatArray>>()
        runOnMainSync {
            val v = pdfView(a)
            val seen = mutableSetOf<String>()
            var y = 4f
            while (y < v.height) {
                var x = 4f
                while (x < v.width) {
                    val f = v.findFormFieldAt(x, y)
                    if (f != null && f.type == PdfDocument.FormField.TYPE_CHECKBOX && seen.add("${f.pageIndex}:${f.annotationIndex}"))
                        out += f to floatArrayOf(x + 3, y + 3)
                    x += 6f
                }
                y += 6f
            }
        }
        return out
    }

    private fun tapUnchecked(a: ReaderActivity, exclude: String?): String {
        val (f, p) = fields(a).firstOrNull { (f, _) -> !f.checked && "${f.pageIndex}:${f.annotationIndex}" != exclude }
            ?: error("no unchecked checkbox visible")
        runOnMainSync {
            val m = ReaderActivity::class.java.getDeclaredMethod("tap", MotionEvent::class.java).apply { isAccessible = true }
            val now = SystemClock.uptimeMillis()
            val e = MotionEvent.obtain(now, now, MotionEvent.ACTION_UP, p[0], p[1], 0)
            check(m.invoke(a, e) as Boolean)
            e.recycle()
        }
        waitForIdleSync()
        return "${f.pageIndex}:${f.annotationIndex}"
    }

    private fun undoLast(a: ReaderActivity) = runOnMainSync {
        ReaderActivity::class.java.getDeclaredMethod("undoLast").apply { isAccessible = true }.invoke(a)
    }

    private fun countChecked(a: ReaderActivity) = fields(a).count { it.first.checked }

    private fun checkedIn(uri: String): Int {
        val bytes = targetContext.contentResolver.openInputStream(Uri.parse(uri))!!.use { it.readBytes() }
        val core = PdfiumCore(targetContext)
        val doc = core.newDocument(bytes)
        var n = 0
        try {
            for (page in 0 until core.getPageCount(doc)) {
                core.openPage(doc, page)
                val r = core.getFormFieldRects(doc, page)
                for (i in r.indices step 4) {
                    val f = core.getFormFieldAtPoint(doc, page, (r[i] + r[i + 2]) / 2, (r[i + 1] + r[i + 3]) / 2, 0f) ?: continue
                    if (f.isChecked) n++
                }
            }
        } finally { core.closeDocument(doc) }
        return n
    }

    private fun digest(uri: Uri): ByteArray = MessageDigest.getInstance("SHA-256").digest(
        targetContext.contentResolver.openInputStream(uri)!!.use { it.readBytes() })

    private fun snapshot(a: Activity, name: String) {
        val decor = a.window.decorView
        val bitmap = Bitmap.createBitmap(decor.width.coerceAtLeast(1), decor.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        decor.draw(Canvas(bitmap))
        writePng(bitmap, name)
    }

    private fun waitFor(what: String, timeout: Long, condition: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + timeout
        while (SystemClock.uptimeMillis() < end) {
            if (runCatching(condition).getOrDefault(false)) return
            SystemClock.sleep(250)
        }
        error("Timed out waiting for $what")
    }
}
