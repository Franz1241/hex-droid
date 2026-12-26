package com.hex.droid.keyboard

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.text.format.DateUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import com.hex.droid.R
import com.hex.droid.useInter
import kotlin.math.roundToInt

/** The Clipboard page's grid, as Samsung Keyboard's: three tiles across a phone, more where the screen is wider. */
internal object ClipboardGrid {
    const val COLUMNS = 3
    /** A tile is never narrower than this many dp for the sake of one more column. */
    const val WIDTH = 120
    /** A tile's height in dp: two rows and a bit in the keys' place, so the grid shows that it goes on. */
    const val TILE = 88f
    fun columns(screenWidth: Int) = (screenWidth / WIDTH).coerceIn(COLUMNS, 8)
}

/** The Hex menu's Clipboard page (Settings › Keyboard › Clipboard history): a line saying what a tap and a hold do, with
 * Clear set apart at its end, then a grid of key-coloured tiles, one per kept copy, pinned first: a text's first lines,
 * or an image's thumbnail. A tap inserts the copy and closes the menu; a hold adds Pin, Delete and Cancel under its row.
 * Clear asks first and says that pinned copies stay. The tiles take the system's key colour, as the emoji panel does,
 * whatever the key colours. */
internal class ClipboardPage(private val context: Context, private val body: LinearLayout,
                             private val paste: (CopiedClip) -> Unit, private val redraw: () -> Unit) {
    /** The copy held for Pin and Delete (its [CopiedClip.key]), whether Clear is asking, and whether a pin was just
     * refused for being one too many. All reset when the page opens. */
    private var holding: String? = null
    private var clearing = false
    private var full = false
    fun reset() { holding = null; clearing = false; full = false }
    /** What the page shows, and whether the history has changed since. */
    private var shown: List<CopiedClip>? = null
    val stale get() = current() != shown
    /** The kept copies, or null while Hex, just started, is still reading them: then the page is blank for that moment
     * rather than saying there are none. */
    private fun current() = ClipboardHistory.items(context).takeIf { ClipboardHistory.ready(context) }
    /** The thumbnails on the page, kept while it is open so a hold or a pin doesn't make them blink. */
    private val pictures = HashMap<String, Bitmap>()
    private var open = false
    fun closed() { open = false; pictures.clear() }
    private val density = context.resources.displayMetrics.density
    private fun dp(n: Float) = (density * n).roundToInt()
    private fun s(id: Int) = context.getString(id)
    private fun color(id: Int) = context.getColor(id)

    fun fill(secure: Boolean) {
        val items = current()
        open = true; shown = items
        if (items == null) return
        pictures.keys.retainAll(ClipboardRules.files(items))
        if (items.isEmpty()) {
            body.addView(text(s(R.string.keyboard_clipboard_empty), 14f, 450, R.color.quiet).apply {
                gravity = Gravity.CENTER; setPadding(dp(16f), dp(28f), dp(16f), dp(28f))
            }, LinearLayout.LayoutParams(-1, -2))
            return
        }
        header(items.count { !it.pinned })
        val columns = ClipboardGrid.columns(context.resources.configuration.screenWidthDp)
        val gap = dp(KeyboardMetrics.GAP)
        val side = dp(KeyboardMetrics.SIDE)
        items.chunked(columns).forEach { row ->
            val line = LinearLayout(context).apply { setPadding(side, 0, side, 0) }
            // A short last row keeps its tiles' width: empty places fill it.
            for (i in 0 until columns) line.addView(row.getOrNull(i)?.let { tile(it, secure) } ?: View(context),
                LinearLayout.LayoutParams(0, dp(ClipboardGrid.TILE), 1f).apply { marginStart = gap / 2; marginEnd = gap / 2 })
            body.addView(line, LinearLayout.LayoutParams(-1, -2).apply { topMargin = gap })
            row.firstOrNull { it.key == holding }?.let { actions(it, line) }
        }
        body.addView(View(context), LinearLayout.LayoutParams(-1, gap))
    }

    /** The line above the tiles: how to use them, and Clear at its end; while Clear asks, its question instead. */
    private fun header(unpinned: Int) {
        val line = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(40f); setPadding(dp(16f), 0, dp(4f), 0)
        }
        if (clearing && unpinned > 0) {
            line.addView(text(context.resources.getQuantityString(R.plurals.keyboard_clipboard_clear_confirm, unpinned, unpinned),
                13f, 500, R.color.ink).apply { maxLines = 2 }, LinearLayout.LayoutParams(0, -2, 1f))
            line.addView(action(R.string.keyboard_clipboard_cancel) { reset(); redraw() })
            line.addView(action(R.string.keyboard_clipboard_clear) {
                ClipboardHistory.clearUnpinned(context); reset(); redraw()
            })
        } else {
            val hint = if (full) context.getString(R.string.keyboard_clipboard_pins_full, ClipboardRules.PINNED) else s(R.string.keyboard_clipboard_hint)
            line.addView(text(hint, 13f, if (full) 500 else 450, if (full) R.color.ink else R.color.quiet).apply { maxLines = 2 },
                LinearLayout.LayoutParams(0, -2, 1f))
            if (unpinned > 0) line.addView(action(R.string.keyboard_clipboard_clear) { reset(); clearing = true; redraw() })
        }
        body.addView(line, LinearLayout.LayoutParams(-1, -2))
    }

    /** One copy: a text's first lines from the tile's top left, or an image's thumbnail filling it, with a pin in the
     * corner of a pinned one. */
    private fun tile(item: CopiedClip, secure: Boolean): View {
        val held = item.key == holding
        val image = item.image
        val imageLabel = if (item.screenshot) R.string.clipboard_screenshot else R.string.keyboard_clipboard_image
        val name = if (image == null) item.text else s(imageLabel) + ", " +
            DateUtils.getRelativeTimeSpanString(item.copiedAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
        return FrameLayout(context).apply {
            background = keyShape(held); clipToOutline = true
            isFocusable = true; contentDescription = name + if (item.pinned) ", " + s(R.string.keyboard_clipboard_pinned) else ""
            if (!ClipboardRules.canPaste(item, secure)) {
                isEnabled = false
                addView(text(s(imageLabel), 13f, 450, R.color.quiet).apply { gravity = Gravity.CENTER },
                    FrameLayout.LayoutParams(-1, -1))
                return@apply
            }
            setOnClickListener { reset(); paste(item) }
            setOnLongClickListener { reset(); if (!held) holding = item.key; redraw(); true }
            // TalkBack's actions in place of the hold.
            ViewCompat.addAccessibilityAction(this, s(if (item.pinned) R.string.keyboard_clipboard_unpin else R.string.keyboard_clipboard_pin)) { _, _ ->
                reset(); pin(item); redraw(); true
            }
            ViewCompat.addAccessibilityAction(this, s(R.string.keyboard_clipboard_delete)) { _, _ ->
                reset(); ClipboardHistory.delete(context, item.key); redraw(); true
            }
            if (image != null) {
                addView(picture(image), FrameLayout.LayoutParams(-1, -1))
                // The picture covers the tile's own pressed and held colours: a veil over it, and a line around it.
                foreground = StateListDrawable().apply {
                    addState(intArrayOf(android.R.attr.state_pressed), GradientDrawable().apply { setColor(color(R.color.ink) and 0xFFFFFF or 0x33000000) })
                    addState(intArrayOf(), GradientDrawable().apply {
                        cornerRadius = KeyboardMetrics.CORNER * density
                        if (held) setStroke(dp(2f), color(R.color.ink))
                    })
                }
            } else addView(text(ClipboardRules.preview(item.text).take(PREVIEW), 13f, 450, R.color.ink).apply {
                maxLines = 4; ellipsize = TextUtils.TruncateAt.END; gravity = Gravity.TOP or Gravity.START
                setPadding(dp(10f), dp(9f), dp(10f), dp(9f)); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, FrameLayout.LayoutParams(-1, -1))
            if (item.pinned) addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_pin); imageTintList = ColorStateList.valueOf(color(R.color.ink)); setPadding(dp(3f), dp(3f), dp(3f), dp(3f))
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color(R.color.modifier)) }
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, FrameLayout.LayoutParams(dp(20f), dp(20f), Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, dp(5f), dp(5f)) })
        }
    }

    private fun picture(image: ClipImage) = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        val kept = pictures[image.file]
        if (kept != null) setImageBitmap(kept)
        else ClipboardHistory.thumbnail(context, image) { read ->
            if (read != null && open) { pictures[image.file] = read; setImageBitmap(read) }
        }
    }

    private fun pin(item: CopiedClip) { if (!ClipboardHistory.pin(context, item.key, !item.pinned)) full = true }

    /** What is done to the held [item], on a line of its own under its [row], which stays in view above it. */
    private fun actions(item: CopiedClip, row: View) {
        val line = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL; background = keyShape(true) }
        fun add(label: Int, act: () -> Unit) = line.addView(action(label) { reset(); act(); redraw() }, LinearLayout.LayoutParams(0, dp(44f), 1f))
        add(if (item.pinned) R.string.keyboard_clipboard_unpin else R.string.keyboard_clipboard_pin) { pin(item) }
        add(R.string.keyboard_clipboard_delete) { ClipboardHistory.delete(context, item.key) }
        add(R.string.keyboard_clipboard_cancel) { }
        body.addView(line, LinearLayout.LayoutParams(-1, -2).apply {
            val side = dp(KeyboardMetrics.SIDE) + dp(KeyboardMetrics.GAP) / 2
            marginStart = side; marginEnd = side; topMargin = dp(KeyboardMetrics.GAP)
        })
        // Held near the bottom, the page scrolls up so Pin, Delete and Cancel are in view, with their tile.
        line.post { line.requestRectangleOnScreen(Rect(0, row.top - line.top, line.width, line.height)) }
    }

    /** A key's own look: its colour and corner, darker while pressed; a held tile keeps the pressed colour. */
    private fun keyShape(held: Boolean): StateListDrawable {
        fun shape(c: Int) = GradientDrawable().apply { cornerRadius = KeyboardMetrics.CORNER * density; setColor(color(c)) }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), shape(R.color.pressed))
            addState(intArrayOf(), shape(if (held) R.color.modifier else R.color.key))
        }
    }

    private fun action(label: Int, act: () -> Unit) = text(s(label), 15f, 500, R.color.ink).apply {
        gravity = Gravity.CENTER; minWidth = dp(48f); minHeight = dp(44f); setPadding(dp(12f), 0, dp(12f), 0)
        isFocusable = true; setOnClickListener { act() }
    }

    private fun text(value: String, size: Float, weight: Int, color: Int) = TextView(context).apply {
        text = value; setTextSize(TypedValue.COMPLEX_UNIT_DIP, size); useInter(weight); includeFontPadding = false
        setTextColor(color(color))
    }

    private companion object {
        /** A tile shows four short lines: no more of a long text is laid out. */
        const val PREVIEW = 300
    }
}
