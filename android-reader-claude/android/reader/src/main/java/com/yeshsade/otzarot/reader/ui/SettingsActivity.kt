// Lean Otzarot reader — the approved settings screen (wording v4), ported from the earlier build. License: GPLv3.
package com.yeshsade.otzarot.reader.ui

import android.content.pm.ActivityInfo
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.Surface
import android.view.View
import android.widget.CheckBox
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.yeshsade.otzarot.reader.R
import com.yeshsade.otzarot.reader.ReaderApp
import com.yeshsade.otzarot.reader.app
import com.yeshsade.otzarot.reader.data.AwakeMode
import com.yeshsade.otzarot.reader.data.FramePolicy
import com.yeshsade.otzarot.reader.data.ScrubberPolicy
import com.yeshsade.otzarot.reader.data.Settings
import com.google.android.material.bottomsheet.BottomSheetDialog
import org.json.JSONObject

/** The approved, small settings screen. */
class SettingsActivity : AppCompatActivity() {
    private lateinit var settings: Settings
    private lateinit var font: Typeface
    private lateinit var mediumFont: Typeface
    private lateinit var headingFont: Typeface
    private lateinit var wording: Map<String, JSONObject>
    private var sheet: BottomSheetDialog? = null
    private var scrollPosition = 0
    private var turnApproved = false
    private lateinit var scroll: ScrollView
    /** The groups opened on this screen ("only the headings show; a tap opens the options below"). */
    private val open = linkedSetOf<String>()

    private data class Choice(val value: String, val label: Int)
    private enum class Kind { RADIO, FRAME, HANDLE, FOLDERS }
    private data class Setting(val key: String, val label: Int, val description: Int, val choices: List<Choice>,
                               val enabled: Boolean = true, val kind: Kind = Kind.RADIO)
    private val ui by lazy { Ui(this) }
    private val night get() = ui.night
    private val colors get() = ui.colors

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = app.settings
        val approved = JSONObject(assets.open("settings-copy.json").bufferedReader().use { it.readText() })
        require(approved.getInt("version") == 4 && approved.getString("status") == "approved")
        val entries = approved.getJSONArray("entries")
        // Wording approved on 2026-10-15 adds to v4 and overrides it where both have the same text id.
        val added = JSONObject(assets.open("settings-copy-2026-10-15.json").bufferedReader().use { it.readText() })
        require(added.getString("status") == "approved")
        val extra = added.getJSONArray("entries")
        // and the wording approved on 2026-10-16
        val third = JSONObject(assets.open("settings-copy-2026-10-16.json").bufferedReader().use { it.readText() })
        require(third.getString("status") == "approved")
        val more = third.getJSONArray("entries")
        // and on 2026-10-17 (the reading group's new name)
        val fourth = JSONObject(assets.open("settings-copy-2026-10-17.json").bufferedReader().use { it.readText() })
        require(fourth.getString("status") == "approved")
        val latest = fourth.getJSONArray("entries")
        // and on 2026-10-18 ("עמודים מרובים")
        val fifth = JSONObject(assets.open("settings-copy-2026-10-18.json").bufferedReader().use { it.readText() })
        require(fifth.getString("status") == "approved")
        val newest = fifth.getJSONArray("entries")
        // the page-turn animation: its row shows only once the owner approved its wording
        val sixth = JSONObject(assets.open("settings-copy-2026-10-18b.json").bufferedReader().use { it.readText() })
        turnApproved = sixth.getString("status") == "approved"
        val turnWording = if (turnApproved) sixth.getJSONArray("entries") else org.json.JSONArray()
        // and on 2026-10-21 ("שם היום באמצע המסך")
        val seventh = JSONObject(assets.open("settings-copy-2026-10-21.json").bufferedReader().use { it.readText() })
        require(seventh.getString("status") == "approved")
        val dayWording = seventh.getJSONArray("entries")
        // and on 2026-10-27 (where and when the day's name shows)
        val eighth = JSONObject(assets.open("settings-copy-2026-10-27.json").bufferedReader().use { it.readText() })
        require(eighth.getString("status") == "approved")
        val dayWording2 = eighth.getJSONArray("entries")
        // and on 2026-11-03 ("רקע צהבהב")
        val ninth = JSONObject(assets.open("settings-copy-2026-11-03.json").bufferedReader().use { it.readText() })
        require(ninth.getString("status") == "approved")
        val warmWording = ninth.getJSONArray("entries")
        // folder scanning (2026-12-16): words still going to the owner one by one, so no "approved" check here
        val folderWording = JSONObject(assets.open("settings-copy-2026-12-16.json").bufferedReader().use { it.readText() }).getJSONArray("entries")
        // and on 2026-12-15 ("כולל הפוך")
        val tenth = JSONObject(assets.open("settings-copy-2026-12-15.json").bufferedReader().use { it.readText() })
        require(tenth.getString("status") == "approved")
        val rotationWording = tenth.getJSONArray("entries")
        // "הטור הבא" (2026-12-27): words still going to the owner, so no "approved" check here
        val columnWording = JSONObject(assets.open("settings-copy-2026-12-27.json").bufferedReader().use { it.readText() }).getJSONArray("entries")
        wording = ((0 until entries.length()).map { entries.getJSONObject(it) } + (0 until extra.length()).map { extra.getJSONObject(it) } +
            (0 until more.length()).map { more.getJSONObject(it) } + (0 until latest.length()).map { latest.getJSONObject(it) } +
            (0 until newest.length()).map { newest.getJSONObject(it) } +
            (0 until turnWording.length()).map { turnWording.getJSONObject(it) } +
            (0 until dayWording.length()).map { dayWording.getJSONObject(it) } +
            (0 until dayWording2.length()).map { dayWording2.getJSONObject(it) } +
            (0 until warmWording.length()).map { warmWording.getJSONObject(it) } +
            (0 until rotationWording.length()).map { rotationWording.getJSONObject(it) } +
            (0 until columnWording.length()).map { columnWording.getJSONObject(it) } +
            (0 until folderWording.length()).map { folderWording.getJSONObject(it) })
            .associateBy { it.getString("id") }
        font = Fonts.regular(this)
        mediumFont = Fonts.medium(this)
        headingFont = Fonts.heading(this)
        scrollPosition = savedInstanceState?.getInt("settingsScroll", 0) ?: 0
        savedInstanceState?.getStringArrayList("settingsOpen")?.let { open.addAll(it) }
        render()
        if (foldersOnly) definitions().flatMap { it.second }.firstOrNull { it.key == "folders" }?.let { showChoices(it) }
    }

    /** Opened from the list's menu ("תיקיות לסריקת קבצים"): straight to that window, and back to the list after it. */
    private val foldersOnly get() = intent.getBooleanExtra(EXTRA_FOLDERS, false)

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("settingsScroll", scroll.scrollY)
        outState.putStringArrayList("settingsOpen", ArrayList(open))
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        sheet?.dismiss()
        sheet = null
        super.onDestroy()
    }

    /**
     * Groups and rows. Order and grouping set by the owner on 2026-10-17 (the settings board): "flipping"
     * is a sub-group inside the reading screen.
     */
    private data class Group(val id: String, val title: Int, val settings: List<Setting>, val subgroups: List<Group> = emptyList())

    private fun groups() = listOf(
        Group("reading", R.id.otzr_group_reading, listOf(
            Setting("resume", R.id.otzr_resume_label, R.id.otzr_resume_desc, listOf(Choice("last", R.id.otzr_resume_last), Choice("start", R.id.otzr_resume_start))),
            Setting("dayplace", R.id.otzr_dayplace_label, R.id.otzr_dayplace_desc, listOf(Choice("center", R.id.otzr_dayplace_center),
                Choice("corner", R.id.otzr_dayplace_corner), Choice("top", R.id.otzr_dayplace_top), Choice("bubble_top", R.id.otzr_dayplace_bubble_top),
                Choice("bubble_bottom", R.id.otzr_dayplace_bubble_bottom), Choice("off", R.id.otzr_dayplace_off))),
            Setting("daywhen", R.id.otzr_daywhen_label, R.id.otzr_daywhen_desc, listOf(Choice("touch", R.id.otzr_daywhen_touch),
                Choice("tap", R.id.otzr_daywhen_tap), Choice("day", R.id.otzr_daywhen_day)), enabled = settings.dayNamePlace != "off"),
            Setting("colnext", R.id.otzr_colnext_label, R.id.otzr_colnext_desc, listOf(Choice("end", R.id.otzr_colnext_end), Choice("faint", R.id.otzr_colnext_faint))),
            // Repeat marking requires the forthcoming inline pen/highlighter tools; do not offer a no-op control.
            Setting("marks", R.id.otzr_marks_label, R.id.otzr_marks_desc, listOf(Choice("once", R.id.otzr_marks_once), Choice("repeat", R.id.otzr_marks_repeat)), enabled = false),
        ), subgroups = listOf(Group("paging", R.id.otzr_group_paging, listOf(
            Setting("scroll", R.id.otzr_scroll_label, R.id.otzr_scroll_desc, listOf(Choice("vertical", R.id.otzr_scroll_vertical), Choice("horizontal", R.id.otzr_scroll_horizontal))),
            Setting("pages", R.id.otzr_pages_label, R.id.otzr_pages_desc, listOf(Choice("single", R.id.otzr_pages_single), Choice("continuous", R.id.otzr_pages_continuous))),
        ) + (if (!turnApproved) emptyList() else listOf(
            Setting("turn", R.id.otzr_turn_label, R.id.otzr_turn_desc, listOf(Choice("none", R.id.otzr_turn_none),
                Choice("slide", R.id.otzr_turn_slide), Choice("cover", R.id.otzr_turn_cover), Choice("fade", R.id.otzr_turn_fade),
                Choice("depth", R.id.otzr_turn_depth), Choice("book", R.id.otzr_turn_book)), enabled = settings.singlePage),
        )) + listOf(
            Setting("handle", R.id.otzr_handle_label, R.id.otzr_handle_desc, emptyList(), kind = Kind.HANDLE),
        )))),
        Group("display", R.id.otzr_group_display, displayRows()),
        Group("app", R.id.otzr_group_app, appRows()),
    )

    /** Every row, for finding one by its key. */
    private fun definitions(): List<Pair<Int, List<Setting>>> = groups().flatMap { g -> listOf(g.title to g.settings) + g.subgroups.map { it.title to it.settings } }

    private fun displayRows() = plainGroups()[0].second
    private fun appRows() = plainGroups()[1].second

    private fun plainGroups() = listOf(
        R.id.otzr_group_display to listOf(
            Setting("awake", R.id.otzr_awake_label, R.id.otzr_awake_desc, listOf(Choice("more", R.id.otzr_awake_more), Choice("always", R.id.otzr_awake_always), Choice("system", R.id.otzr_awake_system))),
            Setting("frame", R.id.otzr_frame_label, R.id.otzr_frame_desc, listOf(Choice(FramePolicy.AUTO, R.id.otzr_frame_auto), Choice(FramePolicy.TAP, R.id.otzr_frame_tap), Choice(FramePolicy.ALWAYS, R.id.otzr_frame_always)), kind = Kind.FRAME),
            Setting("rotation", R.id.otzr_rotation_label, R.id.otzr_rotation_desc, listOf(Choice("phone", R.id.otzr_rotation_phone), Choice("full", R.id.otzr_rotation_full), Choice("lock", R.id.otzr_rotation_lock))),
            Setting("theme", R.id.otzr_theme_label, R.id.otzr_theme_desc, listOf(Choice("day", R.id.otzr_theme_day), Choice("night", R.id.otzr_theme_dark))),
            // "רקע צהבהב" is now one of the six page modes behind the arrow of the reading screen (owner, 2026-12-24)
        ),
        R.id.otzr_group_app to listOf(
            Setting("language", R.id.otzr_language_label, R.id.otzr_language_desc, listOf(Choice("he", R.id.otzr_language_he), Choice("en", R.id.otzr_language_en))),
            // the last row of "ממשק" (sketch, 2026-11-22)
            Setting("folders", R.id.otzr_folders_label, R.id.otzr_folders_desc, emptyList(), kind = Kind.FOLDERS),
        ),
    )

    private fun current(key: String): String = when (key) {
        "scroll" -> settings.scroll
        "pages" -> settings.pages
        "turn" -> settings.pageTurn
        "resume" -> settings.resume
        "marks" -> "once"
        "awake" -> settings.awake.name.lowercase()
        "rotation" -> if (settings.lockedOrientation != Settings.UNLOCKED) "lock" else if (settings.rotationFull) "full" else "phone"
        "theme" -> if (settings.night) "night" else "day"
        "language" -> settings.language ?: if (resources.configuration.localesLanguage() in setOf("he", "iw")) "he" else "en"
        "frame" -> settings.frameMode
        "dayplace" -> settings.dayNamePlace
        "daywhen" -> settings.dayNameWhen
        "colnext" -> settings.columnNext
        else -> error("Unknown setting")
    }

    private fun choose(key: String, value: String) {
        when (key) {
            "scroll" -> settings.scroll = value
            "pages" -> settings.pages = value
            "turn" -> settings.pageTurn = value
            "resume" -> settings.resume = value
            "awake" -> settings.awake = AwakeMode.valueOf(value.uppercase())
            "rotation" -> {
                if (value != "lock") settings.rotationFull = value == "full"
                settings.lockedOrientation = if (value == "lock") ScreenOrientation.current(this) else Settings.UNLOCKED
            }
            "theme" -> {
                settings.night = value == "night"
                ReaderApp.applyTheme(settings)
            }
            "language" -> {
                settings.language = value
                AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(value))
            }
            "frame" -> settings.frameMode = value
                "dayplace" -> settings.dayNamePlace = value
            "daywhen" -> settings.dayNameWhen = value
            "colnext" -> settings.columnNext = value
        }
        scrollPosition = scroll.scrollY
        sheet?.dismiss()
        sheet = null
        render()
        // the frame's sheet holds more than the choice (its time bar, the thin line): keep it open
        if (key == "frame") definitions().flatMap { it.second }.firstOrNull { it.key == "frame" }?.let { showChoices(it) }
    }

    private var viewPanel: ViewPanel? = null

    /** The menu (☰): the same as on every screen, without settings (this is it). */
    var lastMenu: Drawer.Shown? = null
        private set

    private fun openMenu() {
        lastMenu = Drawer.show(this, ui, null, null,
            top = listOf(AppMenu.rotationLock(this),
                Drawer.Item(R.drawable.ic_list, getString(R.string.menu_files), "menu_files") {
                    startActivity(android.content.Intent(this, LibraryActivity::class.java).putExtra(LibraryActivity.EXTRA_STAY, true)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP))
                    finish()
                }),
            more = emptyList(), pinned = emptyList())
    }


    private fun render() {
        val root = column().apply { background = ui.canvasBack(); layoutDirection = if (language() == "he") View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        // ☰ and the arrow on the left, as on every screen; here the menu has no "settings" (owner, 2026-10-17/18)
        val (header, left, _) = ui.menuBar(this) { openMenu() }
        lateinit var arrow: View
        arrow = ui.arrowButton { viewPanel = ViewPanel.forApp(this, ui, arrow) }
        left.addView(arrow)
        if (ViewPanel.wasOpen(this)) arrow.post { if (!isDestroyed) arrow.performClick() }
        root.addView(header)
        scroll = ScrollView(this).apply { isFillViewport = true; clipToPadding = false }
        val list = column().apply { setPadding(dp(14), dp(10), dp(14), dp(22)) }
        groups().forEach { group -> list.addView(groupView(group, nested = false)) }
        list.addView(label(copy(R.id.otzr_settings_footer), 12f, ui.onCanvasMuted).apply { setPadding(dp(9), dp(18), dp(9), 0) })
        scroll.addView(list)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            header.setPadding(dp(12), bars.top + dp(8), dp(12), dp(10))
            root.setPadding(bars.left, 0, bars.right, bars.bottom)
            insets
        }
        setContentView(root)
        WindowCompat.getInsetsController(window, root).isAppearanceLightStatusBars = ui.headerInk != Color.WHITE
        WindowCompat.getInsetsController(window, root).isAppearanceLightNavigationBars = !(ui.look?.darkBottom ?: night)
        ViewCompat.requestApplyInsets(root)
        scroll.post { scroll.scrollTo(0, scrollPosition) }
    }

    /**
     * One heading. Closed, only its bar shows; a tap opens its options right under it, another tap closes
     * them (owner, 2026-10-18). A sub-group (flipping, inside the reading screen) opens the same way.
     */
    private fun groupView(group: Group, nested: Boolean): View {
        val box = column().apply {
            if (!nested) { background = rounded(colors.card, 18f); ui.lift(this) }
            tag = "groupbox_" + group.id
        }
        val isOpen = group.id in open
        val bar = row().apply {
            tag = "group_" + group.id
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(if (nested) 54 else 62)
            setPadding(dp(18), dp(8), dp(14), dp(8))
            isClickable = true; isFocusable = true
            contentDescription = copy(group.title)
            setOnClickListener {
                if (!open.add(group.id)) open.remove(group.id)
                scrollPosition = scroll.scrollY
                render()
            }
        }
        bar.addView(label(copy(group.title), if (nested) 16f else 18f, if (nested) colors.accent else colors.ink, true), LinearLayout.LayoutParams(0, -2, 1f))
        bar.addView(ImageView(this).apply {
            setImageResource(R.drawable.otzr_ic_chevron)
            imageTintList = ColorStateList.valueOf(colors.muted)
            // points to the side while closed, down while open
            rotation = if (!isOpen) 0f else if (language() == "he") -90f else 90f
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(dp(18), dp(18)))
        box.addView(bar)
        val content = column().apply { visibility = if (isOpen) View.VISIBLE else View.GONE }
        group.settings.forEach { setting ->
            content.addView(View(this).apply { setBackgroundColor(colors.border) }, LinearLayout.LayoutParams(-1, dp(1)).apply { marginStart = dp(18); marginEnd = dp(18) })
            content.addView(settingRow(setting))
        }
        group.subgroups.forEach { sub ->
            content.addView(View(this).apply { setBackgroundColor(colors.border) }, LinearLayout.LayoutParams(-1, dp(1)).apply { marginStart = dp(18); marginEnd = dp(18) })
            content.addView(groupView(sub, nested = true))
        }
        box.addView(content)
        if (nested) return box
        return box.also { it.layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) } }
    }

    private fun settingRow(setting: Setting): View = row().apply {
        tag = "setting_" + setting.key
        minimumHeight = dp(90)
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(16), dp(15), dp(16), dp(15))
        isEnabled = setting.enabled
        isFocusable = setting.enabled
        isClickable = setting.enabled
        alpha = if (setting.enabled) 1f else .55f
        // a row that can't be used yet says why, instead of its value ("works only with One page")
        val summary = if (!setting.enabled && setting.key == "turn") copy(setting.description) else summary(setting)
        val text = column()
        text.addView(label(copy(setting.label), 16f, colors.ink, true))
        // "מאתר קבצים במכשיר..." has no line under it (owner, 2026-12-16: "רק")
        if (summary.isNotBlank()) text.addView(label(summary, 13f, colors.accent).apply { setPadding(0, dp(5), 0, 0) })
        contentDescription = if (summary.isBlank()) copy(setting.label) else copy(setting.label) + ", " + summary
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        text.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        addView(text, LinearLayout.LayoutParams(0, -2, 1f))
        addView(ImageView(this@SettingsActivity).apply { setImageResource(R.drawable.otzr_ic_chevron); imageTintList = ColorStateList.valueOf(colors.muted); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }, LinearLayout.LayoutParams(dp(18), dp(18)))
        if (setting.enabled) setOnClickListener { showChoices(setting) }
    }

    /** The line(s) under a setting's name: what is chosen now. */
    private fun summary(setting: Setting): String = when (setting.kind) {
        Kind.RADIO, Kind.FRAME -> choiceText(setting.choices.first { it.value == current(setting.key) })
        Kind.FOLDERS -> {
            val choices = settings.folderChoices
            if (settings.scanOnlyChosen) copy(R.id.otzr_folders_only_n).format(choices.count { it.value })
            else if (choices.none { !it.value }) copy(R.id.otzr_folders_all) else copy(R.id.otzr_folders_all_but)
        }
        Kind.HANDLE -> listOf(
            copy(R.id.otzr_handle_place_value).format(copy(if (settings.scrubberSide == "left") R.id.otzr_scrub_left else R.id.otzr_scrub_right)),
            copy(R.id.otzr_hold_value).format(holdNumber(settings.scrubberHoldMillis)),
            copy(if (settings.scrubberAlways) R.id.otzr_handle_show_always else R.id.otzr_handle_show_frame),
        ).joinToString("\n")
    }

    private fun choiceText(choice: Choice): String =
        if (choice.label == R.id.otzr_frame_auto) copy(choice.label).format(secondsText(settings.frameSeconds)) else copy(choice.label)

    private fun secondsText(seconds: Int) =
        if (seconds >= 60) copy(R.id.otzr_minute_one) else copy(R.id.otzr_seconds_n).format(seconds)

    /** 0, 0.25, 0.5 … 2 — numbers only, as the owner asked. */
    private fun holdNumber(ms: Int): String = java.text.DecimalFormat("0.##", java.text.DecimalFormatSymbols(java.util.Locale.US)).format(ms / 1000.0)

    private fun checked(value: String) = when (value) {
        "page" -> settings.infoPage
        "battery" -> settings.infoBattery
        else -> settings.infoClock
    }

    private fun setChecked(value: String, on: Boolean) = when (value) {
        "page" -> settings.infoPage = on
        "battery" -> settings.infoBattery = on
        else -> settings.infoClock = on
    }

    /** A bar inside a sheet; [text] describes the value, [changed] saves it. */
    private fun sliderBlock(max: Int, progress: Int, text: (Int) -> String, changed: (Int) -> Unit): View {
        val block = column().apply { setPadding(dp(10), dp(4), dp(10), dp(10)) }
        val value = label(text(progress), 15f, colors.accent, true)
        block.addView(value)
        block.addView(android.widget.SeekBar(this).apply {
            this.max = max
            this.progress = progress
            tag = "slider"
            setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: android.widget.SeekBar, p: Int, fromUser: Boolean) { value.text = text(p); changed(p) }
                override fun onStartTrackingTouch(bar: android.widget.SeekBar) {}
                override fun onStopTrackingTouch(bar: android.widget.SeekBar) {}
            })
        }, LinearLayout.LayoutParams(-1, dp(48)))
        return block
    }

    private fun showChoices(setting: Setting) {
        // let go of it first: a window that another one takes the place of was not closed by the reader
        sheet.also { sheet = null }?.dismiss()
        val dialog = BottomSheetDialog(this)
        val box = column().apply { setPadding(dp(12), dp(20), dp(12), dp(18)); background = rounded(colors.card, 24f, topOnly = true) }
        val title = row().apply { gravity = Gravity.CENTER_VERTICAL }
        title.addView(label(copy(setting.label), 18f, colors.ink, true), LinearLayout.LayoutParams(0, -2, 1f))
        title.addView(icon(R.drawable.otzr_ic_close, copy(R.id.otzr_settings_close), colors.ink) { dialog.dismiss() })
        box.addView(title)
        // the page-turn line ("works only with One page") belongs only under the grey row, not in its open sheet
        val description = if (setting.key == "turn") "" else copy(setting.description)
        if (description.isNotBlank()) box.addView(label(description, 13f, colors.muted).apply { setPadding(dp(9), dp(5), dp(9), if (setting.kind == Kind.FRAME) dp(2) else dp(14)) })
        if (setting.kind == Kind.FRAME) box.addView(label(copy(R.id.otzr_frame_desc_tap), 13f, colors.ink, true).apply { setPadding(dp(9), 0, dp(9), dp(14)) })
        if (setting.kind == Kind.HANDLE) handleSheet(box)
        if (setting.kind == Kind.FOLDERS) foldersSheet(box)
        if (setting.kind == Kind.RADIO || setting.kind == Kind.FRAME) setting.choices.forEach { choice ->
            val selected = choice.value == current(setting.key)
            val option = row().apply { minimumHeight = dp(58); gravity = Gravity.CENTER_VERTICAL; setPadding(dp(10), dp(8), dp(10), dp(8)); background = rounded(if (selected) colors.selection else Color.TRANSPARENT, 12f) }
            val radio = RadioButton(this).apply { isChecked = selected; isClickable = false; isFocusable = false; buttonTintList = ColorStateList.valueOf(if (selected) colors.accent else colors.ink); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
            option.addView(radio, LinearLayout.LayoutParams(dp(36), dp(42)))
            option.addView(label(choiceText(choice), 15f, if (selected) colors.accent else colors.ink), LinearLayout.LayoutParams(0, -2, 1f))
            option.tag = "choice_" + choice.value
            option.isFocusable = true
            option.contentDescription = copy(choice.label)
            option.setOnClickListener { choose(setting.key, choice.value) }
            box.addView(option)
            // "hides by itself": its time bar sits right under it, and the time can be changed in place
            if (choice.value == FramePolicy.AUTO && selected) {
                box.addView(sliderBlock(FramePolicy.MAX_SECONDS - FramePolicy.MIN_SECONDS, settings.frameSeconds - FramePolicy.MIN_SECONDS,
                    { secondsText(it + FramePolicy.MIN_SECONDS) }) { settings.frameSeconds = it + FramePolicy.MIN_SECONDS })
            }
        }
        if (setting.kind == Kind.FRAME) {
            // the thin line shown while the frame is hidden: its own part at the bottom of the same sheet
            box.addView(divider())
            box.addView(label(copy(R.id.otzr_info_label), 15f, colors.ink, true).apply { setPadding(dp(10), dp(6), dp(10), dp(4)) })
            listOf("page" to R.id.otzr_info_page, "battery" to R.id.otzr_info_battery, "clock" to R.id.otzr_info_clock).forEach { (value, text) ->
                box.addView(checkRow(copy(text), checked(value), "choice_$value") { setChecked(value, it) })
            }
        }
        dialog.setContentView(box)
        dialog.setOnShowListener { dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)?.setBackgroundColor(Color.TRANSPARENT) }
        dialog.setOnDismissListener {
            val closed = sheet === dialog
            if (closed) sheet = null
            // bars and check boxes save as they change; show the new value in the list
            if (setting.kind != Kind.RADIO) { scrollPosition = scroll.scrollY; render() }
            // a folder switched on or off takes effect in the list at once (on its next scan)
            // opened from the list's menu for the folders alone: closing the window goes back to the list
            if (closed && foldersOnly && !isChangingConfigurations) finish()
        }
        sheet = dialog
        dialog.show()
    }

    private val pickFolder = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { result ->
        val tree = result.data?.data ?: return@registerForActivityResult
        if (com.yeshsade.otzarot.reader.data.WhatsAppFolder.accept(this, settings, tree)) {
            // a folder added by hand is meant to be scanned, whichever way is chosen
            settings.setFolder(com.yeshsade.otzarot.reader.data.FolderScan.key(tree), true)
            definitions().flatMap { it.second }.firstOrNull { it.key == "folders" }?.let { showChoices(it) }
        }
    }

    /**
     * "סריקת תיקיות" (owner, 2026-11-22: "שתיהן"): the two ways, then every folder with a switch. Without access
     * to all files (the store version) the folders are the ones given in Android's folder picker, and one more
     * can be added here.
     */
    private fun foldersSheet(box: LinearLayout) {
        fun modeRow(only: Boolean, title: Int, sub: Int, paint: () -> Unit): Pair<View, () -> Unit> {
            val option = row().apply { minimumHeight = dp(62); gravity = Gravity.CENTER_VERTICAL; setPadding(dp(10), dp(8), dp(10), dp(8)); tag = if (only) "choice_only" else "choice_all" }
            val radio = RadioButton(this).apply { isClickable = false; isFocusable = false; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
            option.addView(radio, LinearLayout.LayoutParams(dp(36), dp(42)))
            val texts = column()
            val name = label(copy(title), 15f, colors.ink)
            texts.addView(name)
            if (copy(sub).isNotBlank()) texts.addView(label(copy(sub), 13f, colors.muted).apply { setPadding(0, dp(2), 0, 0) })
            option.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
            option.isFocusable = true
            option.contentDescription = copy(title)
            option.setOnClickListener { settings.scanOnlyChosen = only; paint() }
            return option to {
                val on = settings.scanOnlyChosen == only
                radio.isChecked = on
                radio.jumpDrawablesToCurrentState()
                radio.buttonTintList = ColorStateList.valueOf(if (on) colors.accent else colors.ink)
                name.setTextColor(if (on) colors.accent else colors.ink)
                option.background = rounded(if (on) colors.selection else Color.TRANSPARENT, 12f)
            }
        }
        val list = column()
        val painters = mutableListOf<() -> Unit>()
        // a folder never switched by hand follows the way chosen, so its switch is painted again when the way changes
        val switches = mutableListOf<Pair<String, CheckBox>>()
        painters += {
            switches.forEach { (key, sw) ->
                sw.setOnCheckedChangeListener(null)
                sw.isChecked = settings.folderOn(key)
                sw.jumpDrawablesToCurrentState()
                sw.setOnCheckedChangeListener { _, on -> settings.setFolder(key, on) }
            }
        }
        val paintAll = { painters.forEach { it() } }
        listOf(false to (R.id.otzr_folders_mode_all to R.id.otzr_folders_mode_all_sub), true to (R.id.otzr_folders_mode_only to R.id.otzr_folders_mode_only_sub))
            .forEach { (only, texts) ->
                val (view, paint) = modeRow(only, texts.first, texts.second, paintAll)
                painters += paint
                box.addView(view)
            }
        box.addView(label(copy(R.id.otzr_folders_found), 14f, colors.muted, true).apply { setPadding(dp(10), dp(12), dp(10), dp(4)) })
        val waiting = label(copy(R.id.otzr_folders_looking), 14f, colors.muted).apply { setPadding(dp(10), dp(8), dp(10), dp(8)) }
        list.addView(waiting)
        box.addView(list)
        if (!com.yeshsade.otzarot.reader.data.AllFiles.granted(this)) {
            box.addView(label(copy(R.id.otzr_folders_add), 15f, colors.accent, true).apply {
                minimumHeight = dp(48); setPadding(dp(10), dp(6), dp(10), dp(6)); tag = "folders_add"; isClickable = true; isFocusable = true
                setOnClickListener { pickFolder.launch(com.yeshsade.otzarot.reader.data.WhatsAppFolder.pickerIntent()) }
            })
        }
        box.addView(label(copy(R.id.otzr_folders_note), 13f, colors.muted).apply { setPadding(dp(10), dp(8), dp(10), 0) })
        paintAll()
        // the folders are found off the main thread (with access to all files this walks the phone)
        app.io.execute {
            val folders = runCatching { com.yeshsade.otzarot.reader.data.FolderScan.folders(this, settings) }.getOrDefault(emptyList())
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                list.removeAllViews()
                val none = if (com.yeshsade.otzarot.reader.data.AllFiles.granted(this)) R.id.otzr_folders_none_found else R.id.otzr_folders_none
                if (folders.isEmpty()) list.addView(label(copy(none), 14f, colors.muted).apply { setPadding(dp(10), dp(8), dp(10), dp(8)) })
                // a folder shown here is no longer new: it keeps the tick it has now, whichever way is chosen later
                val seen = settings.folderChoices
                folders.filter { it.key !in seen }.takeIf { it.isNotEmpty() }?.let { fresh ->
                    settings.folderChoices = seen + fresh.associate { it.key to settings.folderOn(it.key) }
                }
                folders.forEach { folder ->
                    val line = row().apply { minimumHeight = dp(56); gravity = Gravity.CENTER_VERTICAL; setPadding(dp(10), dp(4), dp(10), dp(4)); tag = "folder_" + folder.name }
                    val texts = column()
                    texts.addView(label(if (folder.whatsApp) copy(R.id.otzr_folders_whatsapp) else folder.name, 15f, colors.ink).apply {
                        textDirection = View.TEXT_DIRECTION_LOCALE; textAlignment = View.TEXT_ALIGNMENT_VIEW_START
                        // "WhatsApp" in WhatsApp's colours, no logo (owner, 2026-12-16); its darker green by day, so it reads on white
                        if (folder.whatsApp) {
                            val words = text.toString(); val at = words.indexOf("WhatsApp")
                            if (at >= 0) text = android.text.SpannableString(words).apply {
                                setSpan(android.text.style.ForegroundColorSpan(c(if (night) "#25D366" else "#128C7E")), at, at + 8, 0)
                                setSpan(android.text.style.StyleSpan(Typeface.BOLD), at, at + 8, 0)
                            }
                        }
                    })
                    val count = if (folder.files == 1) copy(R.id.otzr_folders_files_one) else copy(R.id.otzr_folders_files_n).format(folder.files)
                    // the app's own direction for both lines, and an English path kept whole inside Hebrew (no jumbled order);
                    // WhatsApp's folder needs no path under its name
                    val where = folder.where?.takeIf { !folder.whatsApp }?.let { "\u2068$it\u2069" }
                    texts.addView(label(where?.let { "$count · $it" } ?: count, 13f, colors.muted).apply {
                        setPadding(0, dp(2), 0, 0); textDirection = View.TEXT_DIRECTION_LOCALE; textAlignment = View.TEXT_ALIGNMENT_VIEW_START
                    })
                    line.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
                    // a tick always means "look for files here" (owner, 2026-12-16: "וי" in place of a switch; the two
                    // ways above only decide whether a folder seen for the first time gets a tick by itself)
                    val switch = CheckBox(this).apply {
                        buttonTintList = ColorStateList.valueOf(colors.accent)
                        // painted before the listener, so showing the folder doesn't count as a choice
                        isChecked = settings.folderOn(folder.key)
                        contentDescription = folder.name
                        setOnCheckedChangeListener { _, on -> settings.setFolder(folder.key, on) }
                    }
                    switches += folder.key to switch
                    line.addView(switch)
                    list.addView(line)
                }
            }
        }
    }

    /** The page handle's sheet: position, when it shows, hold time — three parts with lines between them. */
    private fun handleSheet(box: LinearLayout) {
        fun radios(title: Int, options: List<Pair<String, Int>>, selected: () -> String, choose: (String) -> Unit) {
            box.addView(label(copy(title), 15f, colors.ink, true).apply { setPadding(dp(10), dp(6), dp(10), dp(2)) })
            val row = row().apply { setPadding(dp(4), 0, dp(4), 0) }
            val buttons = options.map { (value, text) ->
                val option = row().apply { gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(52); setPadding(dp(6), 0, dp(10), 0); tag = "choice_$value" }
                val radio = RadioButton(this).apply { isClickable = false; isFocusable = false; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
                option.addView(radio, LinearLayout.LayoutParams(dp(36), dp(42)))
                val name = label(copy(text), 15f, colors.ink)
                option.addView(name)
                option.contentDescription = copy(text)
                row.addView(option, LinearLayout.LayoutParams(0, -2, 1f))
                Triple(value, radio, name) to option
            }
            fun paint() = buttons.forEach { (t, _) ->
                val on = t.first == selected()
                t.second.isChecked = on
                t.second.buttonTintList = ColorStateList.valueOf(if (on) colors.accent else colors.ink)
                t.third.setTextColor(if (on) colors.accent else colors.ink)
            }
            buttons.forEach { (t, option) -> option.setOnClickListener { choose(t.first); paint() } }
            paint()
            box.addView(row)
        }
        radios(R.id.otzr_handle_place_title, listOf("right" to R.id.otzr_scrub_right, "left" to R.id.otzr_scrub_left),
            { settings.scrubberSide }) { settings.scrubberSide = it }
        box.addView(divider())
        radios(R.id.otzr_handle_show_title, listOf("frame" to R.id.otzr_handle_show_frame, "always" to R.id.otzr_handle_show_always),
            { if (settings.scrubberAlways) "always" else "frame" }) { settings.scrubberAlways = it == "always" }
        box.addView(divider())
        box.addView(label(copy(R.id.otzr_hold_title), 15f, colors.ink, true).apply { setPadding(dp(10), dp(6), dp(10), dp(2)) })
        box.addView(label(copy(R.id.otzr_hold_desc), 13f, colors.muted).apply { setPadding(dp(10), 0, dp(10), dp(6)) })
        box.addView(holdBar())
    }

    /** The hold-time bar with its numbers under it: 0 … 2, the chosen one bold, "seconds" once at the end. */
    private fun holdBar(): View {
        val steps = ScrubberPolicy.MAX_HOLD_MS / ScrubberPolicy.STEP_MS
        val labels = (0..steps).map { holdNumber(it * ScrubberPolicy.STEP_MS) }
        val bar = android.widget.SeekBar(this).apply { max = steps; progress = settings.scrubberHoldMillis / ScrubberPolicy.STEP_MS; tag = "slider" }
        val ticks = TickLabels(this, bar, labels, font, mediumFont, colors.muted, colors.accent)
        bar.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(b: android.widget.SeekBar, p: Int, fromUser: Boolean) {
                settings.scrubberHoldMillis = p * ScrubberPolicy.STEP_MS; ticks.invalidate()
            }
            override fun onStartTrackingTouch(b: android.widget.SeekBar) {}
            override fun onStopTrackingTouch(b: android.widget.SeekBar) {}
        })
        val track = column()
        track.addView(bar, LinearLayout.LayoutParams(-1, dp(44)))
        track.addView(ticks, LinearLayout.LayoutParams(-1, dp(24)))
        val row = row().apply { gravity = Gravity.BOTTOM; setPadding(dp(4), 0, dp(10), dp(10)) }
        row.addView(track, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(label(copy(R.id.otzr_seconds_word), 13f, colors.muted).apply { setPadding(dp(4), 0, 0, dp(3)) })
        return row
    }

    private fun divider() = View(this).apply { setBackgroundColor(colors.border) }.also {
        it.layoutParams = LinearLayout.LayoutParams(-1, dp(1)).apply { setMargins(dp(10), dp(10), dp(10), dp(10)) }
    }

    private fun checkRow(text: String, on: Boolean, tag: String, changed: (Boolean) -> Unit): View {
        val option = row().apply { minimumHeight = dp(52); gravity = Gravity.CENTER_VERTICAL; setPadding(dp(10), dp(4), dp(10), dp(4)); this.tag = tag }
        val box = android.widget.CheckBox(this).apply {
            isChecked = on; buttonTintList = ColorStateList.valueOf(colors.accent)
            isClickable = false; isFocusable = false; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        option.addView(box, LinearLayout.LayoutParams(dp(36), dp(42)))
        option.addView(label(text, 15f, colors.ink), LinearLayout.LayoutParams(0, -2, 1f))
        option.isFocusable = true
        option.contentDescription = text
        option.setOnClickListener { box.isChecked = !box.isChecked; changed(box.isChecked) }
        return option
    }

    private fun icon(drawable: Int, description: String, tint: Int, action: () -> Unit) = ImageButton(this).apply {
        setImageResource(drawable)
        imageTintList = ColorStateList.valueOf(tint)
        contentDescription = description
        background = rounded(if (tint == Color.WHITE) c("#18FFFFFF") else Color.TRANSPARENT, 14f)
        setPadding(dp(12), dp(12), dp(12), dp(12))
        layoutParams = LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginStart = dp(4) }
        setOnClickListener { action() }
    }

    private fun label(value: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = value; textSize = size; setTextColor(color); gravity = Gravity.START or Gravity.CENTER_VERTICAL
        typeface = if (bold) mediumFont else font
    }

    private fun row() = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun rounded(color: Int, radius: Float, border: Int? = null, topOnly: Boolean = false, bottomOnly: Boolean = false) = ui.rounded(color, radius, border, topOnly, bottomOnly)
    private fun dp(value: Int) = dp(value.toFloat())
    private fun dp(value: Float) = (value * resources.displayMetrics.density + .5f).toInt()
    private fun c(value: String) = Color.parseColor(value)
    private fun language() = settings.language ?: if (resources.configuration.localesLanguage() in setOf("he", "iw")) "he" else "en"
    private fun copy(id: Int) = wording.getValue(resources.getResourceEntryName(id).removePrefix("otzr_")).getString(language())
    companion object { const val EXTRA_FOLDERS = "folders" }

    @Suppress("DEPRECATION")
    private fun Configuration.localesLanguage() = if (Build.VERSION.SDK_INT >= 24) locales[0].language else locale.language
}

/** Numbers under a bar, each exactly under its stop, the chosen one bold. Follows the bar's direction (RTL too). */
@android.annotation.SuppressLint("ViewConstructor")
private class TickLabels(
    context: android.content.Context, private val bar: android.widget.SeekBar, private val labels: List<String>,
    private val regular: Typeface, private val bold: Typeface, private val color: Int, private val chosen: Int,
) : View(context) {
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = android.graphics.Paint.Align.CENTER
        textSize = 11.5f * resources.displayMetrics.scaledDensity
    }

    override fun onDraw(canvas: android.graphics.Canvas) {
        val start = bar.paddingLeft.toFloat(); val end = (width - bar.paddingRight).toFloat()
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        val last = labels.size - 1
        labels.forEachIndexed { i, text ->
            val f = i.toFloat() / last
            val x = if (rtl) end - f * (end - start) else start + f * (end - start)
            val on = i == bar.progress
            paint.typeface = if (on) bold else regular
            paint.color = if (on) chosen else color
            paint.isFakeBoldText = on
            canvas.drawText(text, x, height * .7f, paint)
        }
    }
}
