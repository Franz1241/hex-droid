package com.hex.droid.diagnostics

import android.app.Activity
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.text.Selection
import android.view.FrameMetrics
import android.view.View
import android.view.Window
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.FileDescriptor
import java.io.PrintWriter
import java.util.Locale
import java.util.concurrent.Executors
import com.hex.droid.BuildConfig
import com.hex.droid.R
import com.hex.droid.keyboard.EmojiWords
import com.hex.droid.keyboard.InputConnectionTarget
import com.hex.droid.keyboard.KeyboardEngine
import com.hex.droid.keyboard.KeyboardPage
import com.hex.droid.keyboard.KeyboardSurface
import com.hex.droid.keyboard.StripView
import com.hex.droid.speech.SpeechPhase
import com.hex.droid.speech.Spoken
import com.hex.droid.typing.AUTOMATIC_LANGUAGES
import com.hex.droid.typing.KeyGrid
import com.hex.droid.typing.KeyPoint
import com.hex.droid.typing.KeyRect
import com.hex.droid.typing.SpatialDecoder
import com.hex.droid.typing.Suggestion
import com.hex.droid.typing.TypingModel
import com.hex.droid.typing.TypingPreferences
import com.hex.droid.typing.automatic

/** Debug and Droid only. No focused text field, system IME, editor IPC, feedback or personal data.
 * Use the same timing hooks as real taps. The first run starts with a fresh process after install. */
internal class TypingSpeedActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val report = StringBuilder()
    private val warm = mutableListOf<TypingTimings.Sample>()
    private val starts = mutableListOf<TypingTimings.Sample>()
    private val continuations = mutableListOf<TypingTimings.Sample>()
    private lateinit var results: TextView
    private lateinit var column: LinearLayout
    private lateinit var runs: List<Run>
    private val emoji by lazy { EmojiWords(assets, worker) }
    private val preferences by lazy { TypingPreferences(getSharedPreferences("typing-speed", MODE_PRIVATE)) }
    private var frames = 0
    private var missed = 0
    private var collecting = false
    private val metrics = Window.OnFrameMetricsAvailableListener { _, frame, _ ->
        if (collecting) {
            frames++
            if (frame.getMetric(FrameMetrics.TOTAL_DURATION) > frame.getMetric(FrameMetrics.DEADLINE)) missed++
        }
    }

    private data class Run(val layout: Spoken, val label: String, val text: String)

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (!BuildConfig.DIAGNOSTICS) { finish(); return }
        title = getString(R.string.diagnostics_typing_run)
        results = TextView(this).apply {
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setPadding(24, 24, 24, 24)
            setTextIsSelectable(true)
        }
        column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            addView(ScrollView(context).apply { addView(results) }, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        setContentView(column)
        window.addOnFrameMetricsAvailableListener(metrics, main)
        val rows = assets.open("typing-speed.tsv").bufferedReader().useLines { lines ->
            lines.filterNot { it.startsWith('#') }.groupBy({ it.substringBefore('\t') }, { it.substringAfterLast('\t') })
        }
        val en = rows.getValue("en")
        val es = rows.getValue("es")
        // Include spelling probes so there are actual replacements on space, even on the five-language model.
        val english = en.joinToString(" ", postfix = " teh keyboar ")
        val spanish = es.joinToString(" ", postfix = " tambien mañana ")
        val mixed = "teh meeting es mañana y tambien vamos a la fiesta with the whole team ${en[1]} ${es[1]} "
        runs = listOf(Run(Spoken.Automatic, "auto/mixed", mixed), Run(Spoken.Automatic, "auto/en", english),
            Run(Spoken.Automatic, "auto/es", spanish), Run(Spoken.English, "en", english), Run(Spoken.Spanish, "es", spanish))
        main.postDelayed({ runSet(0) }, 450)
    }

    private fun runSet(index: Int) {
        if (index == runs.size) {
            collecting = false
            report.appendLine("Word starts").appendLine(summary(starts))
            report.appendLine("Other letters").appendLine(summary(continuations))
            report.appendLine("Warm total").appendLine(summary(warm)).appendLine("Missed deadlines $missed / $frames")
            results.text = report.toString()
            return
        }
        val run = runs[index]
        results.text = getString(R.string.diagnostics_running, index + 1, runs.size)
        val language = if (run.layout == Spoken.Automatic) automatic(AUTOMATIC_LANGUAGES) else run.layout.layoutCode
        val grid = grid(run.layout == Spoken.English)
        val times = TypingTimings()
        val editor = BaseInputConnection(results, true)
        val engine = KeyboardEngine(InputConnectionTarget(null, times) { editor }, preferences, { run.layout }, { language },
            { SpatialDecoder(TypingModel.sharedAsset(assets, it)) }, background = worker, emoji = emoji, diagnostics = times)
        engine.prepareTyping()
        val strip = StripView(this, engine, preferences)
        strip.status(SpeechPhase.Idle, strip.hint, menuVisible = false)
        strip.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        column.addView(strip, LinearLayout.LayoutParams(-1, strip.stripHeight))
        engine.surface = object : KeyboardSurface {
            override fun showPage(page: KeyboardPage) {}
            override fun shown(slots: List<Suggestion?>) = strip.suggestions(slots)
            override fun undoDictation(shown: Boolean) = strip.undo(shown)
            override fun toolsChanged() = strip.update()
        }
        val start = System.nanoTime()
        engine.startInput(EditorInfo().apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            initialSelStart = 0; initialSelEnd = 0
        })
        engine.configureTyping()
        val setup = System.nanoTime() - start

        fun tap(i: Int) {
            if (i == run.text.length) {
                collecting = false
                val samples = times.samples()
                val first = samples.first()
                report.appendLine(String.format(Locale.ROOT, "%s setup %.2f ms, first engine %.2f, strip %.2f",
                    run.label, setup / 1e6, first.engine / 1e6, first.strip / 1e6))
                report.appendLine(summary(samples.drop(1)))
                warm.addAll(samples.drop(1))
                for (j in 1 until samples.size) if (run.text[j] != ' ') {
                    if (run.text[j - 1] == ' ') starts.add(samples[j]) else continuations.add(samples[j])
                }
                engine.leave()
                column.removeView(strip)
                runSet(index + 1)
                return
            }
            collecting = true
            val c = run.text[i]
            val caret = Selection.getSelectionEnd(editor.editable)
            // Synthetic down and lift together. The live IME also measures time with a finger held down.
            times.keyDown()
            if (c == ' ') engine.space(KeyPoint(200.0, 236.0), grid)
            else {
                val p = grid.centres.getValue(c)
                engine.letter(c.toString(), p.x, p.y, grid)
            }
            val end = Selection.getSelectionEnd(editor.editable)
            engine.updateSelection(caret, caret, end, end)
            // Rapid bursts, pausing on alternate word endings to measure delayed fixes too.
            val pause = run.text.getOrNull(i + 1) == ' ' && i % 2 == 0
            main.postDelayed({ tap(i + 1) }, if (pause) 150 else 40)
        }
        main.postDelayed({ tap(0) }, 100)
    }

    private fun grid(english: Boolean): KeyGrid {
        val centres = linkedMapOf<Char, KeyPoint>()
        listOf("qwertyuiop", if (english) "asdfghjkl" else "asdfghjklñ", "zxcvbnm").forEachIndexed { row, letters ->
            letters.forEachIndexed { i, c -> centres[c] = KeyPoint(201 + (i - (letters.length - 1) / 2.0) * 39.5, 66.5 + row * 56) }
        }
        return KeyGrid(centres, 39.5, 56.0, KeyRect(64.76, 212.0, 303.1, 257.0))
    }

    // adb shell dumpsys activity ...TypingSpeedActivity. Do not put timings or words in logcat.
    override fun dump(prefix: String, fd: FileDescriptor?, writer: PrintWriter, args: Array<out String>?) {
        writer.println(report)
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        window.removeOnFrameMetricsAvailableListener(metrics)
        worker.shutdownNow()
        super.onDestroy()
    }
}
