// Lean Otzarot reader. License: GPLv3.
package com.yeshsade.otzarot.reader.data

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.ActivityInfo

/** All user preferences. Values mirror the approved settings catalog (version 4). */
class Settings(context: Context) {
    val prefs: SharedPreferences = context.getSharedPreferences("reader", Context.MODE_PRIVATE)

    var scroll: String
        get() = prefs.getString(SCROLL, "vertical")!!
        set(v) = prefs.edit().putString(SCROLL, v).apply()
    val scrollHorizontal get() = scroll == "horizontal"
    /** "עמודים מרובים" (owner, 2026-10-18): "single" = one whole page per swipe, "continuous" = a free feed (as before). */
    var pages: String
        get() = prefs.getString(PAGES, "continuous")!!
        set(v) = prefs.edit().putString(PAGES, v).apply()
    val singlePage get() = pages == "single"
    /** The page-turn animation in one page mode: none, slide, cover, fade, depth, book (owner, 2026-10-18). */
    /**
     * The topics the reader learns ("מה אתה לומד?", owner 2026-10-15): remembered from booklet to booklet; a
     * topic not in it is off. Null until the reader chose for the first time (then the screen asks first).
     */
    var studyTopics: Set<String>?
        get() = if (prefs.contains(STUDY)) prefs.getStringSet(STUDY, emptySet())!!.toSet() else null
        set(v) { if (v == null) prefs.edit().remove(STUDY).apply() else prefs.edit().putStringSet(STUDY, v).apply() }
    var pageTurn: String
        get() = prefs.getString(TURN, "slide")!!
        set(v) = prefs.edit().putString(TURN, v).apply()
    var resume: String
        get() = prefs.getString(RESUME, "last")!!
        set(v) = prefs.edit().putString(RESUME, v).apply()
    var awake: AwakeMode
        get() = runCatching { AwakeMode.valueOf(prefs.getString(AWAKE, AwakeMode.MORE.name)!!) }.getOrDefault(AwakeMode.MORE)
        set(v) = prefs.edit().putString(AWAKE, v.name).apply()
    var lockedOrientation: Int
        get() = prefs.getInt(ROTATION, UNLOCKED)
        set(v) = prefs.edit().putInt(ROTATION, v).apply()
    /** When not locked: follow the phone (false) or turn all four ways, upside-down too ("כולל הפוך", 2026-12-15). */
    var rotationFull: Boolean
        get() = prefs.getBoolean(ROTATION_FULL, false)
        set(v) = prefs.edit().putBoolean(ROTATION_FULL, v).apply()
    /** What the screens ask the system for. FULL_USER still respects the phone's own rotation lock. */
    val requestedOrientation: Int
        get() = when {
            lockedOrientation != UNLOCKED -> lockedOrientation
            rotationFull -> ActivityInfo.SCREEN_ORIENTATION_FULL_USER
            else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    var night: Boolean
        get() = prefs.getString(THEME, "day") == "night"
        set(v) = prefs.edit().putString(THEME, if (v) "night" else "day").apply()
    /** The colours of the app's own screens ("ערכת נושא", 2026-12-24): a [com.yeshsade.otzarot.reader.ui.Look]'s id, or "default". */
    var look: String
        get() = prefs.getString(LOOK, "default")!!
        set(v) = prefs.edit().putString(LOOK, v).apply()
    /** The page by day. Before there were six, there was "רקע צהבהב" on or off: that choice is kept. */
    var dayPageMode: PageMode
        get() = PageMode.of(prefs.getString(PAGE_MODE, null))?.takeIf { it != PageMode.NIGHT }
            ?: if (warmPaper) PageMode.CREAM else PageMode.WHITE
        set(v) { if (v != PageMode.NIGHT) prefs.edit().putString(PAGE_MODE, v.key).apply() }
    /** The size last chosen for a study without known columns; [wide]: the phone lying down. */
    fun studySize(topic: String, wide: Boolean): StudySize? = StudySize.read(prefs.getString("$STUDY_SIZE$topic|$wide", null))
    fun keepStudySize(topic: String, wide: Boolean, size: StudySize) = prefs.edit().putString("$STUDY_SIZE$topic|$wide", size.write()).apply()
    /** "הטור הבא" before the end of the column: end — not shown (default) · faint — hardly seen (owner, 2026-12-27). */
    var columnNext: String
        get() = if (prefs.getString(COLUMN_NEXT, "end") == "faint") "faint" else "end"
        set(v) = prefs.edit().putString(COLUMN_NEXT, v).apply()
    /** The page as it is shown now; choosing "לילה" is the same night as the moon's, and any other one ends it. */
    var readingMode: PageMode
        get() = if (night) PageMode.NIGHT else dayPageMode
        set(v) { night = v == PageMode.NIGHT; dayPageMode = v }
    var language: String?
        get() = prefs.getString(LANGUAGE, null)
        set(v) = prefs.edit().putString(LANGUAGE, v).apply()
    /** What opens with the app: "last" (default, owner's decision) or "library". No settings row yet: wording not approved. */
    var startScreen: String
        get() = prefs.getString(START, "last")!!
        set(v) = prefs.edit().putString(START, v).apply()
    var whatsAppTree: String?
        get() = prefs.getString(WA_TREE, null)
        set(v) = prefs.edit().putString(WA_TREE, v).apply()
    /** Folders picked later through Android's folder picker, besides WhatsApp's (store version, 2026-12-16). */
    var extraTrees: Set<String>
        get() = prefs.getStringSet(EXTRA_TREES, emptySet())!!.toSet()
        set(v) = prefs.edit().putStringSet(EXTRA_TREES, v).apply()

    // ---------- folder scanning (owner, 2026-11-22: "שתיהן"; built 2026-12-16) ----------
    /** false: scan everything except the folders switched off; true: scan only the folders switched on. */
    var scanOnlyChosen: Boolean
        get() = prefs.getBoolean(SCAN_ONLY, false)
        set(v) = prefs.edit().putBoolean(SCAN_ONLY, v).apply()

    /** The folders the reader switched on or off by hand, by key (a path, or a folder permission's address). */
    var folderChoices: Map<String, Boolean>
        get() = runCatching {
            val o = org.json.JSONObject(prefs.getString(FOLDER_CHOICES, "{}")!!)
            o.keys().asSequence().associateWith { o.getBoolean(it) }
        }.getOrDefault(emptyMap())
        set(v) = prefs.edit().putString(FOLDER_CHOICES, org.json.JSONObject(v).toString()).apply()

    /** A folder never switched by hand follows the mode: scanned in "everything except", not in "only". */
    fun folderOn(key: String): Boolean = folderChoices[key] ?: !scanOnlyChosen

    fun setFolder(key: String, on: Boolean) { folderChoices = folderChoices + (key to on) }

    /** List order; default "received" = newest received first (owner's requirement). */
    var sort: String
        get() = prefs.getString(SORT, "received")!!
        set(v) = prefs.edit().putString(SORT, v).apply()
    /** The other way of the chosen order (e.g. oldest first, ת–א). */
    var sortReversed: Boolean
        get() = prefs.getBoolean(SORT_REVERSED, false)
        set(v) = prefs.edit().putBoolean(SORT_REVERSED, v).apply()
    val sortOrder get() = SortOrder.restore(sort, sortReversed)
    // ---------- the two explanations on the page (owner, 2026-12-31) ----------
    /** The long touch: at each opening of a booklet until the reader did it once, three times at the most. */
    var holdHints: Int
        get() = prefs.getInt(HOLD_HINTS, 0)
        set(v) = prefs.edit().putInt(HOLD_HINTS, v).apply()
    var holdDone: Boolean
        get() = prefs.getBoolean(HOLD_DONE, false)
        set(v) = prefs.edit().putBoolean(HOLD_DONE, v).apply()
    /** The tap that brings the buttons: once, and never to someone who tapped by himself. */
    var tapDone: Boolean
        get() = prefs.getBoolean(TAP_DONE, false)
        set(v) = prefs.edit().putBoolean(TAP_DONE, v).apply()
    /** "התעלם" under the list: the line about old booklets stays away until this week (its Sunday, as an epoch day) is over. */
    var oldIgnoredWeek: Long
        get() = prefs.getLong(OLD_IGNORED, -1)
        set(v) = prefs.edit().putLong(OLD_IGNORED, v).apply()

    /** "בחר מראה" was shown once, at the first opening (owner, 2026-12-25). */
    var lookAsked: Boolean
        get() = prefs.getBoolean(LOOK_ASKED, false)
        set(v) = prefs.edit().putBoolean(LOOK_ASKED, v).apply()
    /** The list as files or as folders (owner, 2026-12-22); the choice is kept. */
    var libraryFolders: Boolean
        get() = prefs.getBoolean(LIBRARY_FOLDERS, false)
        set(v) = prefs.edit().putBoolean(LIBRARY_FOLDERS, v).apply()
    /** Which folders are scanned, as one value: when it changes, the list is scanned again. */
    val scanScope get() = "$scanOnlyChosen|${prefs.getString(FOLDER_CHOICES, "{}")}"

    /** The last day each booklet was opened on; true the first time on [today]. Only the last booklets are kept. */
    fun firstOpeningToday(docId: String, today: String): Boolean {
        val seen = runCatching { org.json.JSONObject(prefs.getString(OPENED_ON, "{}")!!) }.getOrDefault(org.json.JSONObject())
        if (seen.optString(docId) == today) return false
        val kept = org.json.JSONObject()
        seen.keys().asSequence().filter { seen.optString(it) == today }.forEach { kept.put(it, today) }
        prefs.edit().putString(OPENED_ON, kept.put(docId, today).toString()).apply()
        return true
    }
    /** The bookmark hint card: never again, once the reader ticked "don't show again". */
    var bookmarkHintNever: Boolean
        get() = prefs.getBoolean(BM_HINT_NEVER, false)
        set(v) = prefs.edit().putBoolean(BM_HINT_NEVER, v).apply()
    /** Bookmark choices: the last one made becomes the next default (owner's decision). */
    var bookmarkColor: Int
        get() = prefs.getInt(BM_COLOR, Bookmark.DEFAULT_COLOR)
        set(v) = prefs.edit().putInt(BM_COLOR, v).apply()
    var bookmarkThickness: Float
        get() = prefs.getFloat(BM_THICKNESS, Bookmark.DEFAULT_THICKNESS).let { if (it == Bookmark.OLD_DEFAULT_THICKNESS) Bookmark.DEFAULT_THICKNESS else it }
        set(v) = prefs.edit().putFloat(BM_THICKNESS, v).apply()
    var bookmarkHorizontal: Boolean
        get() = prefs.getBoolean(BM_HORIZONTAL, false)
        set(v) = prefs.edit().putBoolean(BM_HORIZONTAL, v).apply()
    /** Hiding the top bar, the toolbar and the phone's bars while reading (owner's decisions 2026-10-14). */
    var frameMode: String
        get() = prefs.getString(FRAME, FramePolicy.AUTO)!!.takeIf { it in FramePolicy.MODES } ?: FramePolicy.AUTO
        set(v) = prefs.edit().putString(FRAME, v).apply()
    var frameSeconds: Int
        get() = FramePolicy.clampSeconds(prefs.getInt(FRAME_SECONDS, FramePolicy.DEFAULT_SECONDS))
        set(v) = prefs.edit().putInt(FRAME_SECONDS, FramePolicy.clampSeconds(v)).apply()
    /** What the thin line shows while the frame is hidden. Default: battery and clock. */
    var infoPage: Boolean
        get() = prefs.getBoolean(INFO_PAGE, false)
        set(v) = prefs.edit().putBoolean(INFO_PAGE, v).apply()
    var infoBattery: Boolean
        get() = prefs.getBoolean(INFO_BATTERY, true)
        set(v) = prefs.edit().putBoolean(INFO_BATTERY, v).apply()
    var infoClock: Boolean
        get() = prefs.getBoolean(INFO_CLOCK, true)
        set(v) = prefs.edit().putBoolean(INFO_CLOCK, v).apply()
    /** Page scrubber: side of the screen ("right" by default) and how long to hold before it moves. */
    var scrubberSide: String
        get() = if (prefs.getString(SCRUB_SIDE, "right") == "left") "left" else "right"
        set(v) = prefs.edit().putString(SCRUB_SIDE, v).apply()
    var scrubberHoldMillis: Int
        get() = ScrubberPolicy.clampHold(prefs.getInt(SCRUB_HOLD, ScrubberPolicy.DEFAULT_HOLD_MS))
        set(v) = prefs.edit().putInt(SCRUB_HOLD, ScrubberPolicy.clampHold(v)).apply()
    /** The page handle stays on screen even while the frame is hidden (default: no, it comes and goes with the frame). */
    /** The day's name in the middle of the screen when a new day comes (owner, 2026-10-21/25); off: not shown. */
    var dayNameCentered: Boolean
        get() = prefs.getBoolean(DAY_NAME_CENTERED, true)
        set(v) = prefs.edit().putBoolean(DAY_NAME_CENTERED, v).apply()

    /**
     * Where the day's name shows (owner, 2026-10-27, "ה-כ-ל"): center · corner · top · bubble_top · bubble_bottom · off.
     * Someone who had turned the old row off keeps it off.
     */
    var dayNamePlace: String
        get() = prefs.getString(DAY_NAME_PLACE, null) ?: if (dayNameCentered) "center" else "off"
        set(v) = prefs.edit().putString(DAY_NAME_PLACE, v).apply()

    /** When: touch (at every touch) · tap (a tap on the page, and a new day) · day (only a new day). */
    var dayNameWhen: String
        get() = prefs.getString(DAY_NAME_WHEN, "touch") ?: "touch"
        set(v) = prefs.edit().putString(DAY_NAME_WHEN, v).apply()

    /** A hint of warm paper over the pages by day (owner, 2026-11-03), on unless turned off. */
    var warmPaper: Boolean
        get() = prefs.getBoolean(WARM_PAPER, true)
        set(v) = prefs.edit().putBoolean(WARM_PAPER, v).apply()

    var scrubberAlways: Boolean
        get() = prefs.getBoolean(SCRUB_ALWAYS, false)
        set(v) = prefs.edit().putBoolean(SCRUB_ALWAYS, v).apply()
    var allFilesPromptDismissed: Boolean
        get() = prefs.getBoolean(ALL_FILES_DISMISSED, false)
        set(v) = prefs.edit().putBoolean(ALL_FILES_DISMISSED, v).apply()
    var whatsAppPromptDismissed: Boolean
        get() = prefs.getBoolean(WA_DISMISSED, false)
        set(v) = prefs.edit().putBoolean(WA_DISMISSED, v).apply()

    companion object {
        const val UNLOCKED = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        const val SCROLL = "scroll"
        const val PAGES = "pages"
        const val TURN = "page_turn"
        const val STUDY = "study_topics"
        const val RESUME = "resume"
        const val AWAKE = "awake"
        const val ROTATION = "rotation"
        const val ROTATION_FULL = "rotation_full"
        const val EXTRA_TREES = "extra_trees"
        const val SCAN_ONLY = "scan_only_chosen"
        const val FOLDER_CHOICES = "folder_choices"
        const val THEME = "theme"
        const val LANGUAGE = "language"
        const val START = "start"
        const val WA_TREE = "whatsapp_tree"
        const val WA_DISMISSED = "whatsapp_prompt_dismissed"
        const val SORT = "sort"
        const val ALL_FILES_DISMISSED = "all_files_prompt_dismissed"
        const val BM_COLOR = "bookmark_color"
        const val BM_THICKNESS = "bookmark_thickness"
        const val FRAME = "frame"
        const val FRAME_SECONDS = "frame_seconds"
        const val INFO_PAGE = "info_page"
        const val INFO_BATTERY = "info_battery"
        const val INFO_CLOCK = "info_clock"
        const val SCRUB_SIDE = "scrubber_side"
        const val SCRUB_HOLD = "scrubber_hold_ms"
        const val SCRUB_ALWAYS = "scrubber_always"
        const val DAY_NAME_CENTERED = "day_name_centered"
        const val DAY_NAME_PLACE = "day_name_place"
        const val DAY_NAME_WHEN = "day_name_when"
        const val WARM_PAPER = "warm_paper"
        const val LOOK = "look"
        const val STUDY_SIZE = "study_size_"
        const val PAGE_MODE = "page_mode"
        const val COLUMN_NEXT = "column_next"
        const val BM_HORIZONTAL = "bookmark_horizontal"
        const val SORT_REVERSED = "sort_reversed"
        const val LIBRARY_FOLDERS = "library_folders"
        const val LOOK_ASKED = "look_asked"
        const val HOLD_HINTS = "hold_hints"
        const val HOLD_DONE = "hold_done"
        const val TAP_DONE = "tap_done"
        const val OLD_IGNORED = "old_ignored_week"
        const val OPENED_ON = "opened_on"
        const val BM_HINT_NEVER = "bookmark_hint_never"
    }
}

enum class AwakeMode { MORE, ALWAYS, SYSTEM }

/** Extra hold time is followed by the phone's normal timeout; never changes system settings. */
object AwakePolicy {
    const val EXTRA_MILLIS = 10 * 60 * 1000L

    fun keepScreenOn(mode: AwakeMode, foreground: Boolean, reading: Boolean, idleMillis: Long): Boolean {
        if (!foreground) return false
        return when (mode) {
            AwakeMode.ALWAYS -> true
            AwakeMode.SYSTEM -> false
            AwakeMode.MORE -> reading && idleMillis < EXTRA_MILLIS
        }
    }
}

/** When the frame hides by itself. Pure logic; unit-tested. */
object FramePolicy {
    const val AUTO = "auto"
    const val TAP = "tap"
    const val ALWAYS = "always"
    val MODES = setOf(AUTO, TAP, ALWAYS)
    const val DEFAULT_SECONDS = 10
    const val MIN_SECONDS = 3
    const val MAX_SECONDS = 60

    fun clampSeconds(seconds: Int) = seconds.coerceIn(MIN_SECONDS, MAX_SECONDS)

    /** Milliseconds until the shown frame hides by itself; null = it never hides by itself. */
    fun hideAfterMillis(mode: String, seconds: Int): Long? =
        if (mode == AUTO) clampSeconds(seconds) * 1000L else null

    /** Whether the frame can be hidden at all. */
    fun canHide(mode: String) = mode != ALWAYS
}

/** The page scrubber. Pure logic; unit-tested. */
object ScrubberPolicy {
    const val DEFAULT_HOLD_MS = 500
    const val MAX_HOLD_MS = 2000
    const val STEP_MS = 250

    fun clampHold(ms: Int) = (((ms.coerceIn(0, MAX_HOLD_MS) + STEP_MS / 2) / STEP_MS) * STEP_MS).coerceAtMost(MAX_HOLD_MS)

    /** Page (0-based) for a position along the track, 0..1. */
    fun pageAt(fraction: Float, pages: Int): Int =
        if (pages <= 0) 0 else (fraction.coerceIn(0f, 1f) * pages).toInt().coerceAtMost(pages - 1)
}
