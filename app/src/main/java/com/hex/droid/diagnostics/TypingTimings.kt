package com.hex.droid.diagnostics

import java.util.Locale

/** Main-thread ring. Store durations and counts only, never text, key identities or editor information.
 * One draw can cover several edits. Only the last of them actually reaches the display. */
internal class TypingTimings(capacity: Int = 256, private val clock: () -> Long = System::nanoTime) {
    companion object { val live by lazy { TypingTimings() } }

    internal class Sample {
        var hold = -1L
        var engine = -1L
        var strip = -1L
        var chip = -1L
        var fix = -1L
        var calls = 0
        var reads = 0
    }

    private val ring = Array(capacity) { Sample() }
    private var count = 0
    private var next = 0
    private var down = -1L
    private var lift = -1L
    private var start = 0L
    private var active: Sample? = null
    private var pending: Sample? = null
    private var hasFix = false

    fun keyDown(at: Long = clock()) { down = at; lift = -1 }
    fun lifted() { lift = clock() }
    fun begin() {
        start = if (lift >= 0) lift else clock()
        val sample = ring[next]
        next = (next + 1) % ring.size
        if (count < ring.size) count++
        sample.hold = if (down >= 0) start - down else -1
        down = -1; lift = -1
        sample.engine = -1; sample.strip = -1; sample.chip = -1; sample.fix = -1
        sample.calls = 0; sample.reads = 0
        active = sample
        pending = null
    }
    fun connection(read: Boolean) {
        val sample = active ?: return
        sample.calls++
        if (read) sample.reads++
    }
    fun corrected() { active?.fix = clock() - start }
    fun end() {
        active?.engine = clock() - start
        active = null
    }
    fun submitted(fix: Boolean): Boolean {
        pending = active
        hasFix = fix
        return pending != null
    }
    fun drawn() {
        val sample = pending ?: return
        val elapsed = clock() - start
        sample.strip = elapsed
        if (hasFix) sample.chip = elapsed
        pending = null
    }
    fun resetField() { down = -1; lift = -1; pending = null }
    fun samples() = List(count) { ring[(next - count + it + ring.size) % ring.size] }

    fun report() = summary(samples())
}

internal fun summary(samples: List<TypingTimings.Sample>) = buildString {
    append("Keys ").append(samples.size).append(" · median / p95 / max (ms)")
    fun row(label: String, scale: Double = 1e6, metric: (TypingTimings.Sample) -> Long) {
        val values = samples.map(metric).filter { it >= 0 }.sorted()
        if (values.isEmpty()) return
        fun at(percent: Int) = values[(values.size * percent - 1) / 100] / scale
        append("\n$label (${values.size}) ")
        if (scale == 1.0) append("${at(50).toInt()} / ${at(95).toInt()} / ${at(100).toInt()}")
        else append(String.format(Locale.ROOT, "%.2f / %.2f / %.2f", at(50), at(95), at(100)))
    }
    row("Down → engine") { if (it.hold >= 0 && it.engine >= 0) it.hold + it.engine else -1 }
    row("Down → strip") { if (it.hold >= 0 && it.strip >= 0) it.hold + it.strip else -1 }
    row("Lift → engine") { it.engine }
    row("Lift → strip") { it.strip }
    row("Lift → fix shown") { it.chip }
    row("Space → fix committed") { it.fix }
    row("Editor calls", 1.0) { it.calls.toLong() }
    row("Editor reads", 1.0) { it.reads.toLong() }
    row("Reads per correction", 1.0) { if (it.fix >= 0) it.reads.toLong() else -1 }
}
