// Lean Otzarot reader. License: GPLv3.
package com.yeshsade.otzarot.reader.ui

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.text.format.DateUtils
import android.view.Gravity
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.shockwave.pdfium.PdfiumCore
import com.yeshsade.otzarot.reader.R
import com.yeshsade.otzarot.reader.ReaderApp
import com.yeshsade.otzarot.reader.app
import com.yeshsade.otzarot.reader.data.AllFiles
import com.yeshsade.otzarot.reader.data.Doc
import com.yeshsade.otzarot.reader.data.FolderGroups
import com.yeshsade.otzarot.reader.data.RecentlyRead
import com.yeshsade.otzarot.reader.data.Intake
import com.yeshsade.otzarot.reader.data.WhatsAppFolder
import java.io.File

/**
 * List of documents with small covers, newest received first; above it the three files read last, and by a switch
 * the same files as folders (owner, 2026-12-22).
 */
class LibraryActivity : AppCompatActivity() {
    private lateinit var ui: Ui
    private lateinit var list: androidx.recyclerview.widget.RecyclerView
    private lateinit var empty: TextView
    private val adapter = RowAdapter()
    private lateinit var refresher: SwipeRefreshLayout
    private lateinit var sortLabel: TextView
    @Volatile private var scanning = false
    private val main = Handler(Looper.getMainLooper())

    private val pickPdf = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(::openPicked) }
    private val pickFolder = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val tree = result.data?.data
        if (tree != null && WhatsAppFolder.accept(this, app.settings, tree)) scanAndRefresh()
        else if (tree != null) Messages.notice(this, getString(R.string.wa_failed), long = true)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = Ui(this)
        builtLook = app.settings.look
        openFolder = savedInstanceState?.getString(STATE_FOLDER)
        buildScreen()
        // Owner's decision: by default the app opens the document read last; the list stays underneath.
        if (savedInstanceState == null && !intent.getBooleanExtra(EXTRA_STAY, false) && app.settings.startScreen == "last") {
            app.library.lastRead()?.let { ReaderActivity.open(this, it) }
        }
        // the first time, "בחר מראה" comes first and the request for all files right after it (owner, 2026-12-25)
        if (savedInstanceState == null && app.settings.lookAsked || FirstLook.askNext) { FirstLook.askNext = false; maybeAskForAllFiles() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(STATE_FOLDER, openFolder)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        // the theme was changed on another screen
        if (app.settings.look != builtLook) { recreate(); return }
        resumed = true
        refresh()
        // on opening the app or coming back to it, not on the way back from a booklet (owner, 2026-12-22)
        if (app.scanDue || app.scannedScope != app.settings.scanScope) scanAndRefresh()
        showNewFiles()
    }

    override fun onPause() { resumed = false; super.onPause() }
    private var resumed = false
    private var builtLook = ""

    override fun onUserInteraction() {
        super.onUserInteraction()
        (application as ReaderApp).windowPolicy.touched(this)
    }

    private fun buildScreen() {
        val root = ui.column().apply { background = ui.canvasBack() }
        // on the left ☰, search and the arrow of the view's options (owner, 2026-10-18, 2026-12-24) — quiet, "but delicate"
        val (header, left, _) = ui.menuBar(this) { openMenu() }
        left.addView(ui.quietButton(R.drawable.ic_search, getString(R.string.search_open)) { startSearch() }.apply { tag = "search_button" })
        lateinit var arrow: View
        arrow = ui.arrowButton { viewPanel = ViewPanel.forApp(this, ui, arrow) }
        left.addView(arrow)
        if (ViewPanel.wasOpen(this)) arrow.post { if (!isDestroyed) arrow.performClick() }
        // "בחר מראה": once, the first time the app is opened (owner, 2026-12-25)
        if (!app.settings.lookAsked) root.post { if (!isDestroyed && !app.settings.lookAsked) FirstLook.show(this) { maybeAskForAllFiles() } }
        searchBar = buildSearchBar(header)
        root.addView(android.widget.FrameLayout(this).apply {
            addView(header, android.widget.FrameLayout.LayoutParams(-1, -2))
            addView(searchBar, android.widget.FrameLayout.LayoutParams(-1, -1))
        })
        topBar = header

        recents = ui.column().apply { tag = "recents"; visibility = View.GONE }
        // a low window (a phone lying down, a split screen) has no room to spare: there it scrolls with the list
        recentsFixed = resources.configuration.screenHeightDp >= 560
        if (recentsFixed) root.addView(recents, LinearLayout.LayoutParams(-1, -2).apply { setMargins(ui.dp(14), ui.dp(12), ui.dp(14), 0) })

        sortLabel = ui.label("", 13f, ui.onCanvasAccent, true).apply {
            setPadding(ui.dp(20), ui.dp(8), ui.dp(8), ui.dp(6))
            minimumHeight = ui.dp(48)
            isClickable = true
            setOnClickListener { chooseSort() }
        }
        root.addView(ui.row().apply {
            addView(sortLabel, LinearLayout.LayoutParams(0, -2, 1f))
            addView(viewSwitch(), LinearLayout.LayoutParams(-2, -2).apply { marginEnd = ui.dp(14) })
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(6) })
        // Only the cards on screen are built (a long list of every PDF on the device stays quick to show).
        list = androidx.recyclerview.widget.RecyclerView(this).apply {
            layoutManager = androidx.recyclerview.widget.LinearLayoutManager(this@LibraryActivity)
            adapter = this@LibraryActivity.adapter
            // room at the end, so the last file is not left under the round buttons
            setPadding(ui.dp(14), ui.dp(6), ui.dp(14), ui.dp(148))
            clipToPadding = false
            addOnScrollListener(object : androidx.recyclerview.widget.RecyclerView.OnScrollListener() {
                private var run = 0
                override fun onScrolled(rv: androidx.recyclerview.widget.RecyclerView, dx: Int, dy: Int) {
                    run = if (run != 0 && (run > 0) != (dy > 0)) dy else run + dy
                    if (!rv.canScrollVertically(-1)) showRound(true)
                    else if (run > ui.dp(12)) showRound(false)
                    else if (run < -ui.dp(12)) showRound(true)
                }
            })
            itemAnimator = null
            tag = "doc_list"
        }
        empty = ui.label(getString(R.string.library_empty), 15f, ui.onCanvasMuted).apply {
            gravity = Gravity.CENTER; setPadding(ui.dp(24), ui.dp(48), ui.dp(24), ui.dp(48)); visibility = View.GONE
        }
        scanPill = ui.label("", 15f, android.graphics.Color.WHITE).apply {
            gravity = Gravity.CENTER
            background = ui.rounded(0xF0252438.toInt(), 24f)
            setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(12))
            elevation = ui.dp(6).toFloat()
            visibility = View.GONE
            tag = "scan_pill"
        }
        val stack = android.widget.FrameLayout(this).apply {
            addView(list, android.widget.FrameLayout.LayoutParams(-1, -1))
            addView(empty, android.widget.FrameLayout.LayoutParams(-1, -2))
            round = roundButtons()
            addView(round, android.widget.FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.LEFT).apply { setMargins(ui.dp(20), 0, 0, ui.dp(20)) })
            addView(scanPill, android.widget.FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = ui.dp(20) })
        }
        refresher = SwipeRefreshLayout(this).apply {
            setColorSchemeColors(ui.colors.accent)
            setProgressBackgroundColorSchemeColor(ui.colors.card)
            setOnRefreshListener { scanAndRefresh(userAsked = true) }
            setOnChildScrollUpCallback { _, _ -> list.canScrollVertically(-1) }
            addView(stack)
        }
        root.addView(refresher, LinearLayout.LayoutParams(-1, 0, 1f))
        oldBar = ui.row().apply { visibility = View.GONE; tag = "old_bar" }
        root.addView(oldBar, LinearLayout.LayoutParams(-1, -2))

        ui.install(this, root, header)
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (viewPanel?.open == true) { viewPanel?.close(); return }
                if (searching) { endSearch(); return }
                isEnabled = false
                onBackPressedDispatcher.onBackPressed()
                isEnabled = true
            }
        })
    }

    // ---------- the two round buttons (owner, 2026-12-22, in place of the big "פתיחת PDF" button) ----------

    private lateinit var round: LinearLayout
    private var roundShown = true

    /** Open a certain file, and under it look for new files. They go while paging down and come back on the way up. */
    private fun roundButtons() = ui.column().apply {
        tag = "round_buttons"
        // the shadows are drawn past the buttons' own edges
        clipChildren = false; clipToPadding = false
        fun button(icon: Int, label: Int, back: Int, ink: Int, border: Int?, name: String, action: () -> Unit) = ImageButton(this@LibraryActivity).apply {
            setImageResource(icon)
            imageTintList = ColorStateList.valueOf(ink)
            contentDescription = getString(label)
            background = android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x33888888), ui.rounded(back, 26f, border = border), null)
            setPadding(ui.dp(14), ui.dp(14), ui.dp(14), ui.dp(14))
            elevation = ui.dp(5).toFloat()
            tag = name
            setOnClickListener { action() }
        }
        addView(button(R.drawable.ic_open_file, R.string.library_open_pdf, ui.colors.card, ui.colors.accent, ui.colors.border, "open_file") {
            pickPdf.launch(arrayOf("application/pdf"))
        }, LinearLayout.LayoutParams(ui.dp(52), ui.dp(52)).apply { bottomMargin = ui.dp(12) })
        addView(button(R.drawable.ic_scan, R.string.library_scan, ui.colors.button, ui.colors.buttonInk, null, "scan") {
            scanAndRefresh(userAsked = true)
        }, LinearLayout.LayoutParams(ui.dp(52), ui.dp(52)))
    }

    private fun showRound(show: Boolean) {
        if (show == roundShown) return
        roundShown = show
        round.animate().cancel()
        if (show) round.visibility = View.VISIBLE
        round.animate().alpha(if (show) 1f else 0f).translationY(if (show) 0f else ui.dp(40).toFloat()).setDuration(200)
            .withEndAction { if (!roundShown) round.visibility = View.INVISIBLE }.start()
    }

    // ---------- files / folders ----------

    private lateinit var viewButtons: List<Pair<Boolean, TextView>>

    /** "קבצים / תיקיות", beside the sort line; the choice is kept. */
    private fun viewSwitch(): View {
        val box = ui.row().apply {
            background = ui.look?.let { ui.plain(it.groove, 13f) } ?: ui.rounded(ui.colors.selection, 13f, border = ui.colors.border)
            setPadding(ui.dp(3), ui.dp(3), ui.dp(3), ui.dp(3))
        }
        viewButtons = listOf(false to R.string.view_files, true to R.string.view_folders).map { (folders, text) ->
            folders to ui.label(getString(text), 13f, ui.colors.accent, true).apply {
                gravity = Gravity.CENTER
                minimumHeight = ui.dp(36)
                setPadding(ui.dp(13), 0, ui.dp(13), 0)
                isClickable = true; isFocusable = true
                tag = if (folders) "view_folders" else "view_files"
                setOnClickListener {
                    if (app.settings.libraryFolders == folders) return@setOnClickListener
                    app.settings.libraryFolders = folders
                    openFolder = null
                    refresh(toTop = true)
                }
            }.also { box.addView(it) }
        }
        return box
    }

    private fun paintSwitch() = viewButtons.forEach { (folders, view) ->
        val on = app.settings.libraryFolders == folders
        view.background = if (on) ui.rounded(ui.colors.button, 10f) else null
        view.setTextColor(if (on) ui.colors.buttonInk else ui.look?.grooveInk ?: ui.colors.accent)
        view.isSelected = on
    }

    // ---------- "נקרא לאחרונה" ----------

    private lateinit var recents: LinearLayout
    private var recentsFixed = true
    private var recentShown: List<Doc>? = null

    /** The three files read last, the last one first; nothing at all for someone who has not read yet. */
    private fun fillRecents(docs: List<Doc>) {
        recents.visibility = if (docs.isEmpty()) View.GONE else View.VISIBLE
        if (docs == recentShown) return
        recentShown = docs
        recents.removeAllViews()
        if (docs.isEmpty()) return
        recents.addView(ui.label(getString(R.string.library_recent), 13f, ui.onCanvasAccent, true).apply { setPadding(ui.dp(6), 0, ui.dp(6), ui.dp(8)) })
        recents.clipChildren = false; recents.clipToPadding = false
        val tiles = ui.row().apply { clipChildren = false; gravity = Gravity.TOP; isBaselineAligned = false }
        for (i in 0 until RecentlyRead.COUNT) {
            val doc = docs.getOrNull(i)
            val lp = LinearLayout.LayoutParams(0, -1, 1f).apply { if (i > 0) marginStart = ui.dp(8) }
            if (doc == null) { tiles.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f).apply { marginStart = ui.dp(8) }); continue }
            tiles.addView(ui.column().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                background = ui.rounded(ui.colors.card, 16f, border = ui.colors.border)
                ui.lift(this)
                setPadding(ui.dp(8), ui.dp(10), ui.dp(8), ui.dp(8))
                isClickable = true; isFocusable = true
                tag = "recent_" + doc.id
                contentDescription = doc.name + ", " + getString(R.string.bm_page, doc.page + 1)
                setOnClickListener { ReaderActivity.open(this@LibraryActivity, app.library.get(doc.id) ?: doc) }
                val cover = ImageView(this@LibraryActivity).apply { scaleType = ImageView.ScaleType.CENTER_CROP; ui.frame(this, 5f) }
                addView(cover, LinearLayout.LayoutParams(ui.dp(42), ui.dp(58)))
                loadCover(doc, cover)
                // two lines: the two editions of a booklet differ only at the end of the name
                addView(ui.label(doc.name, 13f, ui.colors.ink, true).apply {
                    gravity = Gravity.CENTER; maxLines = 2; ellipsize = TextUtils.TruncateAt.END
                    textDirection = View.TEXT_DIRECTION_LOCALE
                    setPadding(0, ui.dp(6), 0, 0)
                }, LinearLayout.LayoutParams(-1, 0, 1f))
                addView(ui.label(getString(R.string.bm_page, doc.page + 1), 13f, ui.colors.accent).apply { gravity = Gravity.CENTER; setPadding(0, ui.dp(3), 0, 0) },
                    LinearLayout.LayoutParams(-1, -2))
            }, lp)
        }
        recents.addView(tiles, LinearLayout.LayoutParams(-1, ui.dp(146)))
    }

    /** The panel of the arrow, last opened (for tests). */
    var viewPanel: ViewPanel? = null
        private set

    /** The open menu (for tests). */
    var lastMenu: Drawer.Shown? = null
        private set

    private fun openMenu() {
        lastMenu = Drawer.show(this, ui, null, null,
            top = listOf(AppMenu.rotationLock(this), AppMenu.folders(this)),
            more = emptyList(), pinned = listOf(AppMenu.faq(this), AppMenu.settings(this)))
    }

    /** The day the list was last drawn: after midnight "today"/"yesterday" labels must be redrawn. */
    private var shownDay: java.time.LocalDate? = null

    // ---------- search by name (owner: "search a file by name"; the magnifier in the top bar) ----------

    private lateinit var topBar: LinearLayout
    private lateinit var searchBar: LinearLayout
    private lateinit var searchField: android.widget.EditText
    /** What the reader typed; empty = the whole list. */
    private var query = ""

    /** The search field takes the top bar's place while searching; ✕ (or back) ends the search. */
    private fun buildSearchBar(header: LinearLayout): LinearLayout {
        val bar = ui.row().apply {
            visibility = View.GONE
            gravity = Gravity.CENTER_VERTICAL
            background = ui.rounded(ui.colors.header, 22f, bottomOnly = true)
            tag = "search_bar"
        }
        searchField = android.widget.EditText(this).apply {
            hint = getString(R.string.search_hint)
            setTextColor(ui.headerInk)
            setHintTextColor(if (ui.look == null) Ui.c("#B8B0DD") else (ui.headerInk and 0xFFFFFF) or 0xB8000000.toInt())
            textSize = 17f
            typeface = ui.font
            isSingleLine = true
            background = ui.rounded((ui.headerInk and 0xFFFFFF) or 0x24000000, 14f)
            setPadding(ui.dp(14), ui.dp(9), ui.dp(14), ui.dp(9))
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            textDirection = View.TEXT_DIRECTION_LOCALE
            tag = "search_field"
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun onTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun afterTextChanged(t: android.text.Editable?) { query = t?.toString()?.trim() ?: ""; refresh() }
            })
        }
        bar.addView(searchField, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = ui.dp(12) })
        bar.addView(ui.quietButton(R.drawable.otzr_ic_close, getString(R.string.search_close)) { endSearch() }.apply { tag = "search_close" })
        // the bar sits exactly where the top bar is, below the phone's status bar
        header.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            bar.setPadding(ui.dp(4), header.paddingTop, ui.dp(8), header.paddingBottom)
        }
        return bar
    }

    private fun startSearch() {
        searchBar.visibility = View.VISIBLE
        topBar.visibility = View.INVISIBLE
        searchField.requestFocus()
        (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
            .showSoftInput(searchField, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
    }

    private fun endSearch() {
        searchField.setText("")
        (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
            .hideSoftInputFromWindow(searchField.windowToken, 0)
        searchBar.visibility = View.GONE
        topBar.visibility = View.VISIBLE
    }

    /** True while the search field is open (back closes it first). */
    val searching get() = ::searchBar.isInitialized && searchBar.visibility == View.VISIBLE

    private fun refresh() = refresh(toTop = false)

    /** [toTop]: after a new sort the list starts again from its first document (owner, 2026-11-17). */
    private fun refresh(toTop: Boolean, then: (() -> Unit)? = null) {
        val settings = app.settings
        val order = settings.sortOrder
        val all = order.apply(app.library.all(), java.text.Collator.getInstance())
        val docs = if (query.isEmpty()) all else all.filter { com.yeshsade.otzarot.reader.data.NameSearch.matches(it.name, query) }
        sortLabel.text = getString(R.string.library_sort_prefix) + " " + SortTexts.short(this, order) + "  ▾"
        empty.visibility = if (docs.isEmpty()) View.VISIBLE else View.GONE
        empty.text = getString(if (query.isNotEmpty() && all.isNotEmpty()) R.string.search_none else R.string.library_empty)
        val today = java.time.LocalDate.now()
        val newDay = shownDay != null && shownDay != today
        shownDay = today
        paintSwitch()
        // while searching only what was found shows
        val read = if (query.isEmpty()) RecentlyRead.of(all) else emptyList()
        fillRecents(read)
        thisWeek = com.yeshsade.otzarot.reader.data.OldBooklets.now()
        fillOldBar(if (query.isEmpty()) all.filter(::old) else emptyList())
        val rows = mutableListOf<Row>()
        if (!recentsFixed && read.isNotEmpty()) rows += Row.Recents
        if (settings.libraryFolders && query.isEmpty()) rows += folderRows(docs) else docs.mapTo(rows) { Row.File(it, old = old(it)) }
        // Only cards whose document changed are redrawn (coming back from reading usually changes one).
        // at the top the list stays at its top: a file that just came is seen, not left above the screen
        val atTop = !list.canScrollVertically(-1)
        adapter.submitList(rows) {
            if (newDay) adapter.notifyDataSetChanged()
            // Otherwise the list keeps following the card that was on top, wherever the new order put it.
            if (toTop) { list.scrollToPosition(0); showRound(true) }
            else if (atTop) list.scrollToPosition(0)
            then?.invoke()
        }
    }

    /** The key of the folder that is open, if any; opening another closes it. */
    private var openFolder: String? = null

    private fun folderRows(docs: List<Doc>): List<Row> {
        val place = places()
        val groups = FolderGroups.of(docs, place)
        val twice = groups.groupBy { it.place.name }.filter { it.value.size > 1 }.keys
        val rows = mutableListOf<Row>()
        groups.forEachIndexed { i, group ->
            val at = group.place
            val open = at.key == openFolder
            val next = groups.getOrNull(i + 1)
            val line = at.whatsApp && next != null
            rows += Row.Folder(at, group.docs.size, open, showParent = at.name in twice, divider = !open && !line && next != null && next.place.key != openFolder)
            if (open) group.docs.forEachIndexed { n, doc -> rows += Row.File(doc, inFolder = true, last = n == group.docs.lastIndex, old = old(doc)) }
            // WhatsApp's folder stands apart from the others
            if (line) rows += Row.Line
        }
        // a file whose place is not known is simply a file, after the folders (owner, 2026-12-24)
        docs.filter { place(it) == null }.mapTo(rows) { Row.File(it, old = old(it)) }
        return rows
    }

    /** Where each document is, for the folders view. */
    private fun places(): (Doc) -> FolderGroups.Place? {
        val root = android.os.Environment.getExternalStorageDirectory().absolutePath
        val whatsApp = com.yeshsade.otzarot.reader.data.DeviceScan.whatsAppFolders().map { it.absolutePath }
        val trees = WhatsAppFolder.grantedTrees(this, app.settings)
        val names = mapOf("$root/Download" to getString(R.string.folder_download), "$root/Documents" to getString(R.string.folder_documents))
        return place@{ doc ->
            val uri = Uri.parse(doc.uri)
            if (doc.kind != Doc.Kind.COPY && uri.scheme == "file") {
                val place = FolderGroups.byPath(uri.path ?: "", root, whatsApp)
                return@place names[place.key]?.let { place.copy(name = it) } ?: place
            }
            val tree = trees.firstOrNull { doc.kind != Doc.Kind.COPY && WhatsAppFolder.inTree(doc.uri, it) }
                // opened from another app: its folder is called by that app's name
                ?: return@place sourceApp(doc)?.let { app ->
                    if (com.yeshsade.otzarot.reader.data.SourceApp.isWhatsApp(app.id)) FolderGroups.Place(FolderGroups.WHATSAPP, "WhatsApp", whatsApp = true)
                    else FolderGroups.Place("app:" + app.id, app.name)
                }
            if (WhatsAppFolder.isWhatsApp(tree)) FolderGroups.Place(FolderGroups.WHATSAPP, "WhatsApp", whatsApp = true)
            else FolderGroups.Place(tree.toString(), WhatsAppFolder.name(tree))
        }
    }

    /** Kept with the file since version 0.2.26; for files opened before it, told by the address they came from. */
    private fun sourceApp(doc: Doc): com.yeshsade.otzarot.reader.data.SourceApp? {
        val id = doc.app; val name = doc.appName
        if (id != null && name != null) return com.yeshsade.otzarot.reader.data.SourceApp(id, name)
        return oldApps.getOrPut(doc.id) { listOf(com.yeshsade.otzarot.reader.data.SourceApp.of(this, Uri.parse(doc.sourceUri ?: doc.uri), null)) }[0]
    }
    private val oldApps = HashMap<String, List<com.yeshsade.otzarot.reader.data.SourceApp?>>()

    /** Opens or closes a folder in its place; the folder tapped stays where the finger is. */
    private fun toggleFolder(key: String, view: View) {
        val top = view.top - list.paddingTop
        openFolder = if (openFolder == key) null else key
        refresh(toTop = false) {
            val at = adapter.currentList.indexOfFirst { it is Row.Folder && it.place.key == key }
            if (at >= 0) (list.layoutManager as androidx.recyclerview.widget.LinearLayoutManager).scrollToPositionWithOffset(at, top)
        }
    }

    private sealed class Row {
        /** The files read last, when they scroll with the list. */
        object Recents : Row()
        object Line : Row()
        data class File(val doc: Doc, val inFolder: Boolean = false, val last: Boolean = false, val old: Boolean = false) : Row()
        data class Folder(val place: FolderGroups.Place, val files: Int, val open: Boolean, val showParent: Boolean, val divider: Boolean) : Row()

        val id: String get() = when (this) {
            Recents -> "recents"; Line -> "line"; is File -> "doc_" + doc.id; is Folder -> "folder_" + place.key
        }
    }

    private inner class RowAdapter : androidx.recyclerview.widget.ListAdapter<Row, androidx.recyclerview.widget.RecyclerView.ViewHolder>(
        object : androidx.recyclerview.widget.DiffUtil.ItemCallback<Row>() {
            override fun areItemsTheSame(a: Row, b: Row) = a.id == b.id
            override fun areContentsTheSame(a: Row, b: Row) = a == b
        }) {
        override fun getItemViewType(position: Int) = when (getItem(position)) {
            is Row.File -> 0; is Row.Folder -> 1; Row.Line -> 2; Row.Recents -> 3
        }

        override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int): androidx.recyclerview.widget.RecyclerView.ViewHolder = when (viewType) {
            0 -> DocHolder(card())
            1 -> FolderHolder(folderRow())
            2 -> object : androidx.recyclerview.widget.RecyclerView.ViewHolder(View(this@LibraryActivity).apply {
                setBackgroundColor(ui.onCanvasAccent); alpha = .45f; tag = "folders_line"
                layoutParams = androidx.recyclerview.widget.RecyclerView.LayoutParams(-1, ui.dp(2)).apply { setMargins(0, ui.dp(8), 0, ui.dp(8)) }
            }) {}
            else -> object : androidx.recyclerview.widget.RecyclerView.ViewHolder(android.widget.FrameLayout(this@LibraryActivity).apply {
                layoutParams = androidx.recyclerview.widget.RecyclerView.LayoutParams(-1, -2)
                setPadding(0, 0, 0, ui.dp(12))
            }) {}
        }

        override fun onBindViewHolder(holder: androidx.recyclerview.widget.RecyclerView.ViewHolder, position: Int) {
            when (val row = getItem(position)) {
                is Row.File -> (holder as DocHolder).bind(row)
                is Row.Folder -> (holder as FolderHolder).bind(row)
                Row.Line -> {}
                Row.Recents -> {
                    (recents.parent as? android.view.ViewGroup)?.removeView(recents)
                    (holder.itemView as android.widget.FrameLayout).addView(recents, android.widget.FrameLayout.LayoutParams(-1, -2))
                }
            }
        }
    }

    /** A folder: a yellow folder on a plain line, never on a white card — so it is told from a file at a glance. */
    private fun folderRow(): LinearLayout = ui.column().apply {
        layoutParams = androidx.recyclerview.widget.RecyclerView.LayoutParams(-1, -2)
        addView(ui.row().apply {
            minimumHeight = ui.dp(64)
            setPadding(ui.dp(8), ui.dp(6), ui.dp(12), ui.dp(6))
            addView(ImageView(this@LibraryActivity), LinearLayout.LayoutParams(ui.dp(50), ui.dp(42)).apply { marginEnd = ui.dp(14) })
            addView(ui.column().apply {
                addView(ui.label("", 17f, ui.onCanvas, true).apply { typeface = ui.heading; maxLines = 1; ellipsize = TextUtils.TruncateAt.END; textDirection = View.TEXT_DIRECTION_LOCALE })
                addView(ui.label("", 13f, ui.onCanvasMuted).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; textDirection = View.TEXT_DIRECTION_LOCALE })
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(ImageView(this@LibraryActivity).apply {
                setImageResource(R.drawable.ic_arrow_down)
                imageTintList = ColorStateList.valueOf(ui.onCanvasAccent)
            }, LinearLayout.LayoutParams(ui.dp(24), ui.dp(24)))
        })
        addView(View(this@LibraryActivity).apply { setBackgroundColor(if (ui.look == null) ui.colors.border else (ui.onCanvas and 0xFFFFFF) or 0x2E000000) }, LinearLayout.LayoutParams(-1, ui.dp(1)).apply { setMargins(ui.dp(8), 0, ui.dp(8), 0) })
    }

    /** The tray a folder that is open shares with its files. */
    private val tray get() = if (ui.night || ui.look != null) ui.colors.selection else Ui.c("#DCD4F2")

    private inner class FolderHolder(private val box: LinearLayout) : androidx.recyclerview.widget.RecyclerView.ViewHolder(box) {
        fun bind(row: Row.Folder) {
            val line = box.getChildAt(0) as LinearLayout
            (line.getChildAt(0) as ImageView).setImageResource(if (row.open) R.drawable.ic_folder_opened else R.drawable.ic_folder_closed)
            val texts = line.getChildAt(1) as LinearLayout
            val count = if (row.files == 1) getString(R.string.folder_files_one) else getString(R.string.folder_files, row.files)
            val name = if (row.place.whatsApp) getString(R.string.folder_whatsapp) else row.place.name
            (texts.getChildAt(0) as TextView).text = if (row.place.whatsApp) whatsAppColoured(name, onDark = ui.look?.let { !row.open && Looks.inkOver(it.onCanvas) != android.graphics.Color.WHITE || it.dark } ?: ui.night) else name
            (texts.getChildAt(1) as TextView).text = row.place.parent?.takeIf { row.showParent }?.let { count + " · " + isolated(it) } ?: count
            line.getChildAt(2).rotation = if (row.open) 180f else 0f
            box.getChildAt(1).visibility = if (row.divider) View.VISIBLE else View.GONE
            box.background = if (row.open) ui.rounded(tray, 20f, topOnly = true) else ui.look?.plate?.let { ui.plain(it, 20f) }
            // on its own tray a folder's words are written as on a card
            val look = ui.look
            if (look != null) {
                (texts.getChildAt(0) as TextView).setTextColor(if (row.open) ui.colors.ink else ui.onCanvas)
                (texts.getChildAt(1) as TextView).setTextColor(if (row.open) ui.colors.muted else ui.onCanvasMuted)
                (line.getChildAt(2) as ImageView).imageTintList = ColorStateList.valueOf(if (row.open) ui.colors.accent else ui.onCanvasAccent)
                if (look.plate != null) box.getChildAt(1).visibility = View.GONE
                (box.layoutParams as android.view.ViewGroup.MarginLayoutParams).bottomMargin = if (look.plate != null && !row.open) ui.dp(8) else 0
            }
            box.tag = "folder_row_" + row.place.key
            box.contentDescription = "$name, $count"
            box.isClickable = true; box.isFocusable = true
            box.setOnClickListener { toggleFolder(row.place.key, box) }
        }
    }

    /** "WhatsApp" in its own green, as in the window of the scanned folders (owner, 2026-12-16). */
    private fun whatsAppColoured(words: String, onDark: Boolean): CharSequence {
        val at = words.indexOf("WhatsApp")
        if (at < 0) return words
        return android.text.SpannableString(words).apply {
            setSpan(android.text.style.ForegroundColorSpan(Ui.c(if (onDark) "#25D366" else "#0B6F64")), at, at + 8, 0)
        }
    }

    private inner class DocHolder(view: View) : androidx.recyclerview.widget.RecyclerView.ViewHolder(view) {
        private val card = (view as LinearLayout).getChildAt(0) as LinearLayout
        private val cover = card.getChildAt(0) as ImageView
        private val texts = card.getChildAt(1) as LinearLayout
        private val more = card.getChildAt(2) as ImageButton

        fun bind(row: Row.File) {
            val doc = row.doc
            val box = itemView as LinearLayout
            if (row.inFolder) {
                box.setPadding(ui.dp(8), 0, ui.dp(8), ui.dp(if (row.last) 8 else 6))
                box.background = ui.rounded(tray, if (row.last) 20f else 0f, bottomOnly = true)
            } else {
                box.setPadding(0, 0, 0, ui.dp(10))
                box.background = null
            }
            card.tag = "doc_" + doc.id
            card.setOnClickListener { ReaderActivity.open(this@LibraryActivity, doc) }
            more.setOnClickListener { showMenu(doc) }
            (texts.getChildAt(0) as TextView).text = doc.name
            (texts.getChildAt(1) as TextView).text =
                if (doc.pages > 0) getString(R.string.library_pages, receivedLabel(doc.receivedAt), doc.pages) else receivedLabel(doc.receivedAt)
            (texts.getChildAt(2) as TextView).text =
                if (doc.lastOpened > 0) getString(R.string.library_continue, doc.page + 1) else getString(R.string.library_unread)
            texts.getChildAt(3).apply {
                visibility = if (row.old) View.VISIBLE else View.GONE
                tag = "old_" + doc.id
                setOnClickListener { confirmDelete(doc) }
            }
            loadCover(doc, cover)
        }
    }

    /** One empty card; [DocHolder.bind] fills it. */
    private fun card(): View {
        val card = ui.row().apply {
            background = ui.rounded(ui.colors.card, 20f, border = ui.colors.border)
            setPadding(ui.dp(14), ui.dp(14), ui.dp(6), ui.dp(14))
            minimumHeight = ui.dp(104)
            isClickable = true
            ui.lift(this)
        }
        val cover = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            ui.frame(this, 6f)
            contentDescription = null
        }
        card.addView(cover, LinearLayout.LayoutParams(ui.dp(52), ui.dp(72)).apply { marginEnd = ui.dp(14) })

        val text = ui.column()
        text.addView(ui.label("", 17f, ui.colors.ink, true).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END })
        text.addView(ui.label("", 13f, ui.colors.muted).apply { setPadding(0, ui.dp(4), 0, 0) })
        text.addView(ui.label("", 13f, ui.colors.accent).apply { setPadding(0, ui.dp(2), 0, 0) })
        // under a booklet whose week is over: a mark that offers to delete it (owner, 2026-12-29)
        text.addView(ui.row().apply {
            visibility = View.GONE
            minimumHeight = ui.dp(44)
            isClickable = true; isFocusable = true
            contentDescription = getString(R.string.library_delete)
            val red = if (ui.night) 0xFFFF8A80.toInt() else Messages.DANGER
            addView(ImageView(this@LibraryActivity).apply { setImageResource(R.drawable.ic_trash); imageTintList = ColorStateList.valueOf(red) },
                LinearLayout.LayoutParams(ui.dp(20), ui.dp(20)).apply { marginEnd = ui.dp(6) })
            addView(ui.label(getString(R.string.action_delete), 14f, red, true))
        }, LinearLayout.LayoutParams(-2, -2))
        card.addView(text, LinearLayout.LayoutParams(0, -2, 1f))

        card.addView(ImageButton(this).apply {
            setImageResource(R.drawable.ic_more)
            imageTintList = ColorStateList.valueOf(ui.colors.muted)
            background = null
            contentDescription = getString(R.string.library_more)
        }, LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)))

        return LinearLayout(this).apply {
            clipChildren = false; clipToPadding = false
            setPadding(0, 0, 0, ui.dp(10))
            layoutParams = androidx.recyclerview.widget.RecyclerView.LayoutParams(-1, -2)
            addView(card, LinearLayout.LayoutParams(-1, -2))
        }
    }

    /**
     * "מיון לפי" (owner, 2026-10-16): what to sort by, then which way; the list follows each tap at once,
     * and the window closes with "סגירה".
     */
    private fun chooseSort() {
        val dialog = android.app.Dialog(this)
        val sheet = Messages.sheet(ui)
        fun fill() {
            sheet.removeAllViews()
            val settings = app.settings
            val order = settings.sortOrder
            val kinds = Messages.group(ui)
            kinds.addView(Messages.header(ui, getString(R.string.sort_title), null, null))
            com.yeshsade.otzarot.reader.data.SortOrder.By.entries.forEach { by ->
                kinds.addView(Messages.divider(ui))
                kinds.addView(choiceRow(SortTexts.name(this, by), by == order.by, "sort_${by.key}") {
                    settings.sort = by.key; settings.sortReversed = false; refresh(toTop = true); fill()
                })
            }
            sheet.addView(kinds)
            val ways = Messages.group(ui)
            ways.addView(Messages.header(ui, null, null, getString(R.string.sort_direction)))
            listOf(false, true).forEach { reversed ->
                ways.addView(Messages.divider(ui))
                ways.addView(choiceRow(SortTexts.direction(this, order.by, reversed), order.reversed == reversed, "dir_$reversed") {
                    settings.sortReversed = reversed; refresh(toTop = true); fill()
                })
            }
            sheet.addView(ways, Messages.gap(ui))
            sheet.addView(Messages.cancel(ui, getString(R.string.action_close)) { dialog.dismiss() }.apply { tag = "sort_close" }, Messages.gap(ui))
        }
        fill()
        Messages.show(dialog, sheet, ui, cancelable = true)
        lastDialog = dialog
    }

    /** A row in the sort window: the chosen one in colour, with a check mark. */
    private fun choiceRow(label: String, chosen: Boolean, tag: String, onTap: () -> Unit) = ui.row().apply {
        minimumHeight = ui.dp(52)
        setPadding(ui.dp(20), 0, ui.dp(20), 0)
        isClickable = true
        this.tag = tag
        contentDescription = label
        addView(ui.label(label, 16f, if (chosen) ui.colors.accent else ui.colors.ink, bold = chosen), LinearLayout.LayoutParams(0, -2, 1f))
        addView(ui.label(if (chosen) "✓" else "", 18f, ui.colors.accent, bold = true))
        setOnClickListener { onTap() }
    }

    private fun receivedLabel(time: Long): String = when {
        DateUtils.isToday(time) -> getString(R.string.library_today)
        DateUtils.isToday(time + DateUtils.DAY_IN_MILLIS) -> getString(R.string.library_yesterday)
        else -> DateUtils.formatDateTime(this, time, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH)
    }

    /** The ⋮ next to a document: remove from the list, or delete from the device (owner, 2026-10-16). */
    private fun showMenu(doc: Doc): android.app.Dialog = Messages.menu(this, ui, doc.name, listOf(
        Messages.Item(getString(R.string.library_remove), tag = "menu_remove") { confirmRemove(doc) },
        Messages.Item(getString(R.string.library_delete), danger = true, tag = "menu_delete") { confirmDelete(doc) },
    ), cancel = getString(R.string.action_cancel)).also { lastDialog = it }

    /** The last menu or question shown (for tests and screenshots). */
    var lastDialog: android.app.Dialog? = null
        private set
    var lastAsk: Messages.Ask? = null
        private set

    /** Removes from the list only, and keeps scans from bringing it back. The file itself is not deleted. */
    private fun confirmRemove(doc: Doc) {
        lastAsk = Messages.ask(this, ui, getString(R.string.library_remove_confirm, isolated(doc.name)), getString(R.string.library_remove_note),
            yes = getString(R.string.action_remove), no = getString(R.string.action_cancel)) {
            app.io.execute { app.library.removeByReader(doc.id); forget(doc); main.post { refresh() } }
        }
        lastDialog = lastAsk!!.dialog
    }

    /** Deletes the file (or, for a read-only WhatsApp original, the app's copy) and the marks in it, after asking. */
    private fun confirmDelete(doc: Doc) {
        val copy = doc.kind == Doc.Kind.COPY
        lastAsk = Messages.ask(this, ui,
            getString(if (copy) R.string.library_delete_copy_confirm else R.string.library_delete_confirm, isolated(doc.name)),
            getString(if (copy) R.string.library_delete_copy_note else R.string.library_delete_note),
            yes = getString(R.string.action_delete), no = getString(R.string.action_cancel), danger = true) {
            app.saves.execute {
                // on the saves' thread: a save of this document still running finishes first
                val deleted = com.yeshsade.otzarot.reader.data.Files.deleteDocument(this, doc)
                if (deleted) { app.library.remove(doc.id); forget(doc) }
                main.post {
                    if (isDestroyed) return@post
                    if (!deleted) Messages.notice(this, getString(R.string.library_delete_failed), long = true)
                    refresh()
                }
            }
        }
        lastDialog = lastAsk!!.dialog
    }

    // ---------- booklets whose week is over (owner, 2026-12-29 / 2027-01-01) ----------

    private lateinit var oldBar: LinearLayout
    private var thisWeek = 0L
    private fun old(doc: Doc) = com.yeshsade.otzarot.reader.data.OldBooklets.isOld(doc.week, thisWeek)

    /** "מחק N קבצים משבועות קודמים · התעלם", on a strip of its own under the list, so it covers nothing. */
    private fun fillOldBar(docs: List<Doc>) {
        oldBar.visibility = if (docs.isEmpty() || app.settings.oldIgnoredWeek == thisWeek) View.GONE else View.VISIBLE
        if (oldBar.visibility == View.GONE) return
        oldBar.removeAllViews()
        oldBar.background = ui.rounded(ui.colors.card, 18f, border = ui.colors.border, topOnly = true)
        oldBar.setPadding(ui.dp(10), 0, ui.dp(10), 0)
        fun button(text: String, ink: Int, bold: Boolean, name: String, action: () -> Unit) = ui.label(text, 15f, ink, bold).apply {
            minimumHeight = ui.dp(52); setPadding(ui.dp(10), 0, ui.dp(10), 0)
            isClickable = true; isFocusable = true; tag = name
            setOnClickListener { action() }
        }
        val words = if (docs.size == 1) getString(R.string.old_delete_one) else getString(R.string.old_delete_many, docs.size)
        oldBar.addView(button(words, if (ui.night) 0xFFFF8A80.toInt() else Messages.DANGER, true, "old_delete") { confirmDeleteOld(docs) }, LinearLayout.LayoutParams(0, -2, 1f))
        oldBar.addView(button(getString(R.string.reader_ignore), ui.colors.muted, false, "old_ignore") { app.settings.oldIgnoredWeek = thisWeek; refresh() })
    }

    private fun confirmDeleteOld(docs: List<Doc>) {
        val dialog = android.app.Dialog(this)
        val sheet = Messages.sheet(ui)
        val group = Messages.group(ui)
        group.addView(Messages.header(ui, if (docs.size == 1) getString(R.string.old_confirm_one) else getString(R.string.old_confirm_many, docs.size), null, null))
        val names = ui.column().apply { setPadding(ui.dp(22), 0, ui.dp(22), 0) }
        docs.forEach { names.addView(ui.label(it.name, 15f, ui.colors.ink).apply { setPadding(0, ui.dp(4), 0, ui.dp(4)); textDirection = View.TEXT_DIRECTION_LOCALE }) }
        // a long list scrolls inside the window
        val rows = minOf(docs.size, 6)
        group.addView(android.widget.ScrollView(this).apply { isScrollbarFadingEnabled = false; addView(names) },
            LinearLayout.LayoutParams(-1, if (docs.size <= 4) -2 else ui.dp(34 * rows)))
        group.addView(Messages.header(ui, null, null, getString(R.string.old_confirm_note)))
        group.addView(Messages.divider(ui))
        val yes = Messages.action(ui, getString(R.string.action_delete), if (ui.night) 0xFFFF8A80.toInt() else Messages.DANGER) { dialog.dismiss(); deleteOld(docs) }.apply { tag = "old_yes" }
        group.addView(yes)
        sheet.addView(group)
        val no = Messages.cancel(ui, getString(R.string.action_cancel)) { dialog.dismiss() }
        sheet.addView(no, Messages.gap(ui))
        Messages.show(dialog, sheet, ui, cancelable = true)
        lastDialog = dialog
        lastAsk = Messages.Ask(dialog, yes, no)
    }

    private fun deleteOld(docs: List<Doc>) = app.saves.execute {
        var failed = false
        for (doc in docs) {
            if (com.yeshsade.otzarot.reader.data.Files.deleteDocument(this, doc)) { app.library.remove(doc.id); forget(doc) } else failed = true
        }
        main.post {
            if (isDestroyed) return@post
            if (failed) Messages.notice(this, getString(R.string.library_delete_failed), long = true)
            refresh()
        }
    }

    /** Files never looked at: is there a booklet's map in them, and of which week. Each file is read for it once. */
    private fun learnWeeks() {
        if (learning) return
        val unknown = app.library.all().filter { it.week == null }
        if (unknown.isEmpty()) return
        learning = true
        app.weeks.execute {
            for (some in unknown.chunked(20)) {
                val found = some.mapNotNull { d -> com.yeshsade.otzarot.reader.data.OldBooklets.weekOf(this, Uri.parse(d.uri))?.let { d.id to it } }.toMap()
                app.library.setWeeks(found)
                if (isDestroyed) break
                if (found.values.any { com.yeshsade.otzarot.reader.data.OldBooklets.isOld(it, thisWeek) }) main.post { if (!isDestroyed) refresh() }
            }
            main.post { learning = false }
        }
    }
    private var learning = false

    /** A file name inside a sentence: kept in one piece, so an English name does not scramble the Hebrew around it. */
    private fun isolated(name: String) = androidx.core.text.BidiFormatter.getInstance().unicodeWrap(name)

    /** The app's own copies for showing a document: its display copy and its cover. */
    private fun forget(doc: Doc) {
        app.covers.remove(doc.id)
        File(File(cacheDir, "covers"), doc.id + ".png").delete()
        File(File(cacheDir, "open"), doc.id + ".pdf").delete()
        File(File(cacheDir, "open"), doc.id + ".pdf.stamp").delete()
    }

    private fun loadCover(doc: Doc, view: ImageView) {
        view.tag = doc.id
        app.covers.get(doc.id)?.let { view.setImageBitmap(it); return }
        view.setImageDrawable(null)
        val file = File(File(cacheDir, "covers").apply { mkdirs() }, doc.id + ".png")
        // decoding and drawing covers never runs on the screen's thread, and never waits behind saves or scans
        app.quick.execute {
            if (file.exists()) {
                BitmapFactory.decodeFile(file.path)?.let { bitmap ->
                    app.covers.put(doc.id, bitmap)
                    main.post { if (view.tag == doc.id && !isDestroyed) view.setImageBitmap(bitmap) }
                    return@execute
                }
            }
            val bitmap = runCatching {
                contentResolver.openFileDescriptor(Uri.parse(doc.uri), "r")!!.use { fd ->
                    val core = PdfiumCore(this)
                    val pdf = core.newDocument(fd)
                    try {
                        core.openPage(pdf, 0)
                        val w = core.getPageWidthPoint(pdf, 0).coerceAtLeast(1)
                        val h = core.getPageHeightPoint(pdf, 0).coerceAtLeast(1)
                        val width = ui.dp(104)
                        val height = (width.toLong() * h / w).toInt().coerceIn(1, width * 3)
                        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
                            it.eraseColor(Color.WHITE)
                            core.renderPageBitmap(pdf, it, 0, 0, 0, width, height)
                        }
                    } finally {
                        core.closeDocument(pdf)
                    }
                }
            }.getOrNull() ?: return@execute
            runCatching { file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 90, it) } }
            app.covers.put(doc.id, bitmap)
            main.post { if (view.tag == doc.id && !isDestroyed) view.setImageBitmap(bitmap) }
        }
    }

    private fun openPicked(uri: Uri) {
        app.io.execute {
            val doc = runCatching { Intake(this, app.library, app.settings).open(uri) }.getOrNull()
            main.post {
                if (doc == null) Messages.notice(this, getString(R.string.open_failed))
                else { refresh(); ReaderActivity.open(this, doc) }
            }
        }
    }

    /**
     * Looks for new PDFs on the device (or in the WhatsApp folder). By itself it is quiet, and only a file that was
     * found is told; the round button, or pulling the list down, shows the search too (owner, 2026-12-22). The very
     * first scan shows as well: until it ends the list is empty.
     */
    private fun scanAndRefresh(userAsked: Boolean = false) {
        if (userAsked) { loud = true; refresher.isRefreshing = false }
        val first = app.library.all().isEmpty()
        if (first) loud = true
        if (loud) showPill(getString(R.string.scan_checking), null)
        if (scanning) return
        scanning = true
        app.scanDue = false
        app.scannedScope = app.settings.scanScope
        app.io.execute {
            val intake = Intake(this, app.library, app.settings)
            val changed = runCatching { intake.scanDevice() }.getOrDefault(false)
            main.post {
                scanning = false
                val told = loud
                loud = false
                if (isDestroyed) return@post
                if (changed || told) refresh()
                learnWeeks()
                if (!first) newFiles += intake.added
                if (newFiles > 0) showNewFiles()
                else if (told) showPill(getString(R.string.scan_done), PILL_DONE_MS)
            }
        }
    }

    /** The scan running now shows what it does (the reader asked for it). */
    private var loud = false
    /** Files found and not told yet: found while another screen (the booklet read last) was in front. */
    private var newFiles = 0

    private fun showNewFiles() {
        if (newFiles == 0 || !resumed) return
        showPill(if (newFiles == 1) getString(R.string.scan_new_one) else getString(R.string.scan_new_many, newFiles), PILL_NEW_MS)
        newFiles = 0
    }

    /** [millis] null: stays until the next one. */
    private fun showPill(text: String, millis: Long?) {
        main.removeCallbacks(hidePill)
        scanPill.text = text
        scanPill.visibility = View.VISIBLE
        if (millis != null) main.postDelayed(hidePill, millis)
    }

    private lateinit var scanPill: TextView
    private val hidePill = Runnable { if (::scanPill.isInitialized) scanPill.visibility = View.GONE }

    /** One-time explanation, then Android's own "access to all files" switch for this app. */
    private fun maybeAskForAllFiles() {
        val settings = app.settings
        if (!AllFiles.offered) { maybeAskForWhatsApp(); return }
        if (settings.allFilesPromptDismissed || AllFiles.granted(this)) return
        allFilesDialog()
    }

    /**
     * The store version (no access to all files): once, Android's folder picker opened at WhatsApp's documents
     * folder, so booklets from WhatsApp appear here by themselves (owner, 2026-12-16: "חייבים לבנות עכשיו").
     */
    private fun maybeAskForWhatsApp() {
        val settings = app.settings
        if (settings.whatsAppPromptDismissed || WhatsAppFolder.grantedTree(this, settings) != null) return
        Messages.ask(this, ui, getString(R.string.wa_title), getString(R.string.wa_body),
            yes = getString(R.string.wa_choose), no = getString(R.string.wa_later), cancelable = false,
            onNo = { settings.whatsAppPromptDismissed = true }) {
            settings.whatsAppPromptDismissed = true
            pickFolder.launch(WhatsAppFolder.pickerIntent())
        }
    }

    /** The explanation before Android's "access to all files" screen (wording approved 2026-10-14). */
    private fun allFilesDialog(): android.app.Dialog {
        val settings = app.settings
        return Messages.ask(this, ui, getString(R.string.all_files_title), getString(R.string.all_files_body),
            boldLine = getString(R.string.all_files_subtitle),
            yes = getString(R.string.all_files_allow), no = getString(R.string.wa_later), cancelable = false,
            onNo = { settings.allFilesPromptDismissed = true }) {
            settings.allFilesPromptDismissed = true
            AllFiles.request(this, REQUEST_FILES)
        }.dialog
    }

    @Deprecated("Deprecated in Java")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_FILES) scanAndRefresh(userAsked = true)
    }

    companion object {
        /** Set when coming back from a document, so the list is shown instead of reopening it. */
        const val EXTRA_STAY = "stay"
        private const val REQUEST_FILES = 7
        private const val PILL_DONE_MS = 1_500L
        private const val PILL_NEW_MS = 3_500L
        private const val STATE_FOLDER = "open_folder"
    }
}
