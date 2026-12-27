package com.hex.droid.keyboard

import android.content.Context
import android.media.AudioManager
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import com.hex.droid.R
import com.hex.droid.description
import com.hex.droid.label
import com.hex.droid.speech.DictationLanguage
import com.hex.droid.speech.RecentDictations
import com.hex.droid.speech.Style
import com.hex.droid.useInter
import kotlin.math.roundToInt

/** Stays inside the IME window; opening a choice never changes the active editor. */
internal class SpeechMenu(context: Context, private val ime: HexKeyboard,
                          private val title: (String) -> Unit, private val close: () -> Unit) : ScrollView(context) {
    private enum class Page(val title: Int) {
        Home(R.string.keyboard_menu), Style(R.string.keyboard_menu_style), Language(R.string.keyboard_menu_language),
        NextDictation(R.string.keyboard_menu_next_dictation), Feedback(R.string.keyboard_menu_feedback),
        Accents(R.string.keyboard_menu_accents), Clipboard(R.string.keyboard_menu_clipboard),
        Recent(R.string.recent_dictations),
    }
    private companion object { const val COLUMNS = 4 }
    private val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private var page = Page.Home
    /** Clipboard › Clipboard history's page; [direct]: opened from the strip's key, so going back leaves the menu. */
    private val clipboard = ClipboardPage(context, body, paste = { close(); ime.pasteCopied(it) }, redraw = { show(Page.Clipboard) })
    private var direct = false
    private var recentJob: Job? = null
    private val prefs get() = ime.preferences
    init { addView(body); isFillViewport = true }
    private fun dp(n: Int) = (resources.displayMetrics.density * n).roundToInt()
    private fun s(id: Int) = context.getString(id)
    private fun onOff(on: Boolean) = s(if (on) R.string.keyboard_on else R.string.keyboard_off)
    private val chosen get() = s(R.string.keyboard_menu_chosen)
    fun home() = show(Page.Home)
    fun language() = show(Page.Language)
    fun accents(values: List<String>, pick: (String) -> Unit) {
        page = Page.Accents; title(s(page.title)); body.removeAllViews(); scrollTo(0, 0)
        body.setPadding(0, 0, 0, 0)
        values.forEach { v -> row(v, "") { pick(v) } }
    }
    /** Automatic with the language it dictates in now, in that language's own name ("Automatic · English"): it
     * follows the keyboard layout or the phone, never the speech, so the menu says which one it is. With automatic language
     * detection choosing among several, it names none ("Automatic"), and its entry in the list names
     * them all ([choices]: "Automatic · English, Español"). */
    private fun automatic(choices: Boolean = false): String {
        val among = prefs.automaticCandidates
        if (among.size <= 1) return s(R.string.keyboard_menu_automatic) + " · " + among.first().label
        return s(R.string.keyboard_menu_automatic) + if (choices) " · " + among.joinToString(s(R.string.language_list_separator)) { it.label } else ""
    }
    /** More characters came from a key, so going back leaves the menu. */
    fun back() { if (page == Page.Home || page == Page.Accents || page == Page.Clipboard && direct) close() else home() }
    fun clipboardPage(direct: Boolean) {
        this.direct = direct; clipboard.reset(); show(Page.Clipboard)
    }
    /** A copy came, or one expired, while the page shows: it is drawn again only when that changed what it shows. */
    fun clipboardChanged() { if (page == Page.Clipboard && clipboard.stale) show(Page.Clipboard) }
    /** The menu closed: the Clipboard page lets go of its pictures. */
    fun closed() {
        recentJob?.cancel()
        if (page == Page.Clipboard || page == Page.Recent) body.removeAllViews()
        clipboard.closed()
    }
    override fun onDetachedFromWindow() { closed(); super.onDetachedFromWindow() }

    private fun show(next: Page) {
        recentJob?.cancel()
        // The Clipboard page redraws in place after a hold, Pin or Clear: it keeps its scroll.
        val again = next == Page.Clipboard && page == Page.Clipboard
        page = next; title(s(next.title)); body.removeAllViews(); if (!again) scrollTo(0, 0)
        body.setPadding(0, 0, 0, 0)
        when (next) {
            // The whole menu at a glance: a grid of tiles, each an icon, its name and what it is set to. A switch's tile
            // is filled while it is on. Only what can be used here is listed; the settings page explains the rest.
            Page.Home -> {
                val tiles = ArrayList<Tile>()
                if (ime.feedback.clipboardHistory)
                    tiles += Tile(R.drawable.ic_clipboard, s(R.string.keyboard_menu_clipboard)) { clipboardPage(direct = false) }
                if (prefs.keepDictations && !ime.engine.secure)
                    tiles += Tile(R.drawable.ic_recent, s(R.string.recent_dictations)) { show(Page.Recent) }
                tiles += Tile(R.drawable.ic_style, s(R.string.keyboard_menu_style), s(prefs.style.label)) { show(Page.Style) }
                tiles += Tile(R.drawable.ic_language, s(R.string.keyboard_menu_language), prefs.language?.label ?: automatic()) { show(Page.Language) }
                if (prefs.translation && prefs.translatable)
                    tiles += Tile(R.drawable.ic_mic, s(R.string.keyboard_menu_next_dictation),
                        s(if (ime.nextEnglish != false) R.string.keyboard_paste_english else R.string.keyboard_paste_spoken)) {
                        show(Page.NextDictation)
                    }
                tiles += Tile(R.drawable.ic_feedback, s(R.string.keyboard_menu_feedback)) { show(Page.Feedback) }
                if (prefs.canClean)
                    tiles += Tile(R.drawable.ic_clean, s(R.string.keyboard_menu_clean), onOff(prefs.clean), on = prefs.clean) {
                        prefs.clean = !prefs.clean; home()
                    }
                if (prefs.translatable)
                    tiles += Tile(R.drawable.ic_translate, s(R.string.keyboard_menu_translate), onOff(prefs.translation), on = prefs.translation) {
                        prefs.translation = !prefs.translation; ime.nextEnglish = null; home()
                    }
                // Sound & vibration › Advanced › Volume in the Hex menu: Android's own volume panel, as a volume key shows it. The
                // volume stays as it is until the person moves a slider; the keyboard and its field stay open.
                if (ime.feedback.volumeInMenu) tiles += Tile(R.drawable.ic_volume, s(R.string.keyboard_menu_volume)) { close(); showVolumePanel() }
                // Dictation › Advanced › Voice bar from the Hex menu: the keys collapse into a dictation bar in this field.
                if (ime.feedback.voiceBarFromMenu && !ime.engine.secure)
                    tiles += Tile(R.drawable.ic_mic, s(R.string.voice_only)) { close(); ime.collapseKeys() }
                // The strip has no settings key of its own: this is the way there from the keys.
                tiles += Tile(R.drawable.ic_settings, s(R.string.keyboard_tool_settings)) { close(); ime.openKeyboardSettings() }
                // The system's own switcher sits in the navigation bar; this reaches the next keyboard without it.
                tiles += Tile(R.drawable.ic_keyboard, s(R.string.keyboard_next)) { close(); ime.nextIme() }
                grid(tiles)
            }
            Page.Feedback -> {
                val f = ime.feedback
                row(s(R.string.keyboard_menu_popups), onOff(f.popups)) { f.popups = !f.popups; show(next) }
                row(s(R.string.keyboard_menu_haptics), onOff(f.haptics)) { f.haptics = !f.haptics; show(next) }
            }
            Page.Style -> Style.entries.forEach { value -> row(s(value.label), if (prefs.style == value) chosen else "") {
                prefs.style = value; home()
            } }
            // Languages › Advanced › Recent languages first: the last languages picked here lead, after Automatic. Off, the
            // order is fixed and nothing is recorded.
            Page.Language -> {
                val recent = ime.feedback.recentLanguagesFirst
                val languages = if (recent) DictationLanguage.recentFirst(prefs.recentLanguages) else DictationLanguage.entries
                (listOf(null) + languages).forEach { value ->
                    row(value?.label ?: automatic(choices = true), if (prefs.language == value) chosen else "") {
                        prefs.language = value; ime.nextEnglish = null
                        if (recent && value != null) prefs.recentLanguages = DictationLanguage.recorded(prefs.recentLanguages, value)
                        close()
                    }
                }
            }
            Page.NextDictation -> listOf(true, false).forEach { english ->
                row(s(if (english) R.string.keyboard_paste_english else R.string.keyboard_paste_spoken),
                    if ((ime.nextEnglish ?: true) == english) chosen else "") {
                    ime.nextEnglish = english; close()
                }
            }
            Page.Accents -> Unit
            Page.Clipboard -> clipboard.fill(ime.engine.secure)
            Page.Recent -> showRecent()
        }
    }

    private fun showRecent() {
        RecentDictations.refresh(context)
        recentJob = CoroutineScope(Dispatchers.Main.immediate).launch {
            RecentDictations.items.collect { recent ->
                body.removeAllViews()
                if (ime.engine.secure || !prefs.keepDictations) return@collect
                val rows = recent.filter { it.current(System.currentTimeMillis()) }
                if (rows.isEmpty()) {
                    body.addView(recentLabel(s(R.string.recent_empty)))
                    return@collect
                }
                fun line(view: TextView, action: Int, click: () -> Unit) {
                    val line = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
                    line.addView(view, LinearLayout.LayoutParams(0, -2, 1f))
                    line.addView(recentLabel(s(action)).apply { setOnClickListener { click() } })
                    body.addView(line)
                }
                line(recentLabel(s(R.string.recent_insert)), R.string.home_clear) { RecentDictations.clear(context) }
                for (item in rows) {
                    val label = recentLabel(item.description(context) + "\n" + item.text).apply {
                        setOnClickListener { close(); ime.insertRecent(item) }
                    }
                    line(label, R.string.keyboard_clipboard_delete) { RecentDictations.delete(context, item.id) }
                }
            }
        }
    }

    private fun recentLabel(value: String) = TextView(context).apply {
        text = value
        maxLines = 4
        ellipsize = TextUtils.TruncateAt.END
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
        setTextColor(context.getColor(R.color.ink))
        useInter(450)
        gravity = Gravity.CENTER_VERTICAL
        minHeight = dp(48)
        setPadding(dp(16), dp(6), dp(16), dp(6))
    }

    /** Android chooses the stream (media while something plays, else its default), as a volume key would; ADJUST_SAME
     * changes nothing, so it needs no permission or Do Not Disturb access. */
    private fun showVolumePanel() {
        context.getSystemService(AudioManager::class.java)?.adjustSuggestedStreamVolume(
            AudioManager.ADJUST_SAME, AudioManager.USE_DEFAULT_STREAM_TYPE, AudioManager.FLAG_SHOW_UI)
    }

    private class Tile(val icon: Int, val label: String, val value: String = "", val on: Boolean = false, val click: () -> Unit)

    /** [tiles] four to a row, the last row's empty places left open so every tile is the same size. */
    private fun grid(tiles: List<Tile>) {
        val gap = dp(5)
        body.setPadding(dp(8) - gap / 2, dp(3), dp(8) - gap / 2, dp(8))
        for (line in tiles.chunked(COLUMNS)) {
            val row = LinearLayout(context)
            for (i in 0 until COLUMNS) {
                val params = LinearLayout.LayoutParams(0, dp(78), 1f).apply { setMargins(gap / 2, gap / 2, gap / 2, gap / 2) }
                row.addView(line.getOrNull(i)?.let(::tile) ?: android.view.View(context), params)
            }
            body.addView(row)
        }
    }

    private fun tile(tile: Tile) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; isFocusable = true
        setPadding(dp(4), dp(4), dp(4), dp(4))
        val ink = context.getColor(if (tile.on) R.color.page else R.color.ink)
        val fill = context.getColor(if (tile.on) R.color.ink else R.color.key)
        background = android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(context.getColor(R.color.pressed)),
            android.graphics.drawable.GradientDrawable().apply { setColor(fill); cornerRadius = dp(12).toFloat() }, null)
        contentDescription = if (tile.value.isEmpty()) tile.label else tile.label + ", " + tile.value
        addView(android.widget.ImageView(context).apply {
            setImageResource(tile.icon); imageTintList = android.content.res.ColorStateList.valueOf(ink)
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(dp(21), dp(21)))
        fun text(s: String, weight: Int, lines: Int, alpha: Float) = TextView(context).apply {
            text = s; useInter(weight); includeFontPadding = false; gravity = Gravity.CENTER
            maxLines = lines; ellipsize = TextUtils.TruncateAt.END; setLineSpacing(0f, 0.95f)
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11.5f); setTextColor(ink); this.alpha = alpha
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        // A name alone may take two lines; with a value under it, one each.
        addView(text(tile.label, 500, if (tile.value.isEmpty()) 2 else 1, 1f),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
        if (tile.value.isNotEmpty()) addView(text(tile.value, 450, 1, 0.72f), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(1) })
        setOnClickListener { tile.click() }
    }

    private fun row(label: String, value: String, click: () -> Unit) {
        val line = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), dp(4), dp(16), dp(4))
            minimumHeight = dp(44); isFocusable = true
            contentDescription = if (value.isEmpty()) label else label + ", " + value.trimEnd(' ', '›')
            setOnClickListener { click() }
        }
        fun text(s: String, weight: Int, color: Int) = TextView(context).apply {
            text = s; setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15f); useInter(weight); includeFontPadding = false
            setTextColor(context.getColor(color)); importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        line.addView(text(label, 500, R.color.ink), LinearLayout.LayoutParams(0, -2, 1f))
        line.addView(text(value, 450, R.color.quiet))
        body.addView(line)
    }
}
