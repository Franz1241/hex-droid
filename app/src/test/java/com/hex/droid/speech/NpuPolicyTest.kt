package com.hex.droid.speech

import com.hex.droid.speech.WhisperModel.High
import com.hex.droid.speech.WhisperModel.Maximum
import com.hex.droid.speech.WhisperModel.Standard
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import org.junit.Assert.*
import org.junit.Test

class NpuPolicyTest {
    private val fresh = NpuRecord("build")
    private val models = WhisperModel.entries.associateWith { fresh }

    @Test fun thermalAndBatteryLimitsAreInclusiveOnlyOnTheCoolSide() {
        assertNull(npuEnvironment(1, 400, true))
        for (level in listOf(null, -1, 2, 3, 6))
            assertEquals(NpuRefusal.Thermal, npuEnvironment(level, 350, true))
        for (battery in listOf(401, 450, null))
            assertEquals(NpuRefusal.Battery, npuEnvironment(0, battery, true))
        assertEquals(NpuRefusal.Memory, npuEnvironment(0, 350, false))
    }

    @Test fun aRestartSurvivesReopeningAndDisablesOnlyThatModel() {
        val reset = fresh.starting(7).reopened(crashed = false, boot = 8)
        val records = models + (Maximum to reset)
        assertEquals(NpuRefusal.Restart, records.refusal(Maximum, validate = true))
        assertNull(records.refusal(Standard))
        assertNull(records.refusal(High))
        assertEquals(reset, reset.reopened(crashed = true, boot = 9))
        assertEquals(NpuRefusal.Restart, (models + (Standard to reset)).refusal(Standard))
    }

    @Test fun migrationAttributesAnOldMarkerOnlyToTheSavedSelection() {
        for (selected in WhisperModel.entries) {
            val old = WhisperModel.entries.associateWith { it.npuKey(false, selected) }
            assertEquals(listOf(selected), old.filterValues { it.isEmpty() }.keys.toList())
            for (model in WhisperModel.entries) assertEquals(model.id + ".", model.npuKey(true, selected))
        }
    }

    @Test fun aBuildChangeClearsSoftFailuresButKeepsTheBootEvidence() {
        val old = fresh.copy(supported = false, failures = 3, crashes = 2, worked = true, refusal = NpuRefusal.Failed)
        assertEquals(old, old.forBuild("build"))
        assertEquals(NpuRecord("new"), old.forBuild("new"))
        val interrupted = old.starting(7).forBuild("new")
        assertEquals(NpuRecord("new").starting(7), interrupted)
        val reset = interrupted.reopened(false, 8)
        assertEquals(1, reset.forBuild("newer").resets)
        assertTrue(reset.forBuild("newer").givenUp)
    }

    @Test fun anotherRunningModelExplainsTheProcessorFallback() {
        var reason: NpuRefusal? = null
        val order = (models + (Maximum to fresh.starting())).backends(Standard, true, false) { reason = it }
        assertEquals(listOf(Backend.Processor), order)
        assertEquals(NpuRefusal.Busy, reason)
    }

    @Test fun noSecondModelWhileAnyModelIsInFlight() {
        for (model in WhisperModel.entries) {
            val running = models + (model to fresh.starting(7))
            for (other in WhisperModel.entries) assertEquals(NpuRefusal.Busy, running.refusal(other, validate = true))
            assertEquals(listOf(Backend.Processor), running.backends(model, true, false))
        }
    }

    @Test fun validationCannotBypassMemoryOrModelFailures() {
        assertNull(models.refusal(Maximum))
        assertNull(models.refusal(Maximum, validate = true))
        val total = 8L shl 30
        val budget = 2304L shl 20
        assertTrue(Maximum.fitsNpu(total, budget, 0, false, false))
        assertTrue(Maximum.fitsNpu(total, budget, 0, false, false, validate = true))
        assertFalse(Maximum.fitsNpu(total, budget - 1, 0, false, false, validate = true))
        assertFalse(Maximum.fitsNpu(total, budget, 0, true, true, validate = true))
        assertEquals(NpuRefusal.Failed, (models + (Maximum to fresh.computedWrong(Maximum))).refusal(Maximum, true))
    }

    @Test fun eachTemporaryRefusalHasAnExplanationUntilTheNextSuccessfulTry() {
        val messages = listOf(NpuRefusal.Thermal, NpuRefusal.Battery, NpuRefusal.Memory,
            NpuRefusal.Busy, NpuRefusal.Failed).map { why ->
            val record = fresh.copy(refusal = why)
            assertNull(Npu.explanation(Maximum, record.starting().decoded()))
            requireNotNull(Npu.explanation(Maximum, record))
        }
        assertEquals(5, messages.distinct().size)
    }

    @Test fun validationDoesNotEscapeTheFixtureThread() {
        try {
            Npu.acting = Npu.Acting.ValidateMaximum
            assertEquals(Maximum, Npu.validating)
            val other = java.util.concurrent.FutureTask { Npu.validating }
            thread { other.run() }.join()
            assertNull(other.get())
            Npu.acting = Npu.Acting.ValidateHigh
            assertEquals(High, Npu.validating)
        } finally { Npu.acting = null }
        assertNull(Npu.validating)
    }

    @Test fun sessionHasExactlyOneOpeningAndOneDecodeAtATime() {
        val s = NpuSession()
        assertFalse(s.beginDecode())
        assertTrue(s.beginLoad { true })
        assertFalse(s.beginLoad { error("claimed twice") })
        assertFalse(s.beginDecode())
        s.finish(true)
        repeat(3) {
            assertTrue(s.beginDecode())
            assertFalse(s.beginDecode())
            assertFalse(s.beginLoad { error("reopened") })
            s.finish(true)
        }
        s.retire()
        assertFalse(s.beginDecode())
        assertFalse(s.beginLoad { true })
    }

    @Test fun competingCallsCannotClaimTheWorkerTwice() {
        val s = NpuSession()
        val start = CountDownLatch(1)
        val claims = AtomicInteger()
        val clients = List(12) { thread { start.await(); s.beginLoad { claims.incrementAndGet(); true } } }
        start.countDown()
        clients.forEach { it.join() }
        assertEquals(1, claims.get())
    }

    @Test fun anOldProcessStillOwningTheLeasePreventsAllWork() {
        val s = NpuSession()
        assertFalse(s.beginLoad { false })
        assertFalse(s.beginLoad { true })
        assertFalse(s.beginDecode())
    }

    @Test fun failedLoadFailedDecodeAndParentDeathAllRetirePermanently() {
        for (fail in listOf("open", "decode", "death")) {
            val s = NpuSession()
            assertTrue(s.beginLoad { true })
            if (fail != "open") { s.finish(true); assertTrue(s.beginDecode()) }
            if (fail == "death") s.retire()
            s.finish(fail == "death") // even a late success cannot revive it
            assertFalse(s.beginDecode())
            assertFalse(s.beginLoad { true })
        }
    }

    @Test fun workerDeathCountsOnceAndDoesNotPoisonAnotherModel() {
        val died = fresh.starting(7).completed(Standard, true, false, null, -1, true, false)
        assertFalse(died.running)
        assertEquals(1, died.crashes)
        assertEquals(1, died.failures)
        assertEquals(died, died.reopened(true, 8))
        val twice = died.starting(7).completed(Standard, false, false, null, -1, true, false)
        val records = models + (Standard to twice)
        assertEquals(NpuRefusal.Failed, records.refusal(Standard))
        assertNull(records.refusal(High))
    }

    @Test fun cancellationAndWorkerPreflightAreNotCrashesOrBadSelfChecks() {
        val running = fresh.starting()
        assertEquals(fresh, running.completed(Standard, true, false, null, -1, false, true))
        assertEquals(fresh.copy(refusal = NpuRefusal.Battery),
            running.completed(Standard, false, false, NpuRefusal.Battery, -1, false, false))
        assertEquals(fresh.computedWrong(Standard), running.completed(Standard, false, false, null, 799, false, false))
        assertTrue(running.completed(Standard, true, true, null, -1, false, false).worked)
    }

    @Test fun anIdleWorkerReleasesItsPowerVoteSoonerThanARecording() {
        assertEquals(15_000L, modelIdleMs(true, false))
        assertTrue(modelIdleMs(true, true) > 60_000L)
        assertEquals(120_000L, modelIdleMs(false, false))
    }

    @Test fun onlyAnExactBoundedPcmBufferCanBeMapped() {
        assertTrue(validNpuAudio(1, 2))
        assertTrue(validNpuAudio(960000, 1920000))
        assertFalse(validNpuAudio(0, 0))
        assertFalse(validNpuAudio(960001, 1920002))
        assertFalse(validNpuAudio(Int.MAX_VALUE, -2))
        assertFalse(validNpuAudio(16000, 31999))
    }
}
