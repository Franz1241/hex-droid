package com.hex.droid.speech

import java.io.File
import com.hex.droid.diagnostics.lastDictationLines
import com.hex.droid.diagnostics.npuLine
import com.hex.droid.speech.WhisperModel.High
import com.hex.droid.speech.WhisperModel.Maximum
import com.hex.droid.speech.WhisperModel.Standard
import org.junit.Assert.*
import org.junit.Test

class NpuTest {
    private val fresh = NpuRecord("phone 1")
    private val both = listOf(Backend.Npu, Backend.Processor)
    private val processor = listOf(Backend.Processor)
    private fun backends(model: WhisperModel?, record: NpuRecord = fresh, on: Boolean = true, resting: Boolean = false) =
        WhisperModel.entries.associateWith { record }.backends(model, on, resting)

    @Test fun debugFixtureCannotOverrideAnotherThreadsBackend() {
        try {
            Npu.acting = Npu.Acting.ProcessorOnly
            val other = java.util.concurrent.FutureTask { Npu.acting }
            Thread(other).start()
            assertNull(other.get())
            assertEquals(Npu.Acting.ProcessorOnly, Npu.acting)
        } finally { Npu.acting = null }
    }

    @Test fun theNpuComesFirstForSupportedModelsAndTheProcessorAlwaysFollows() {
        for (model in WhisperModel.entries) assertEquals(both, backends(model))
        assertEquals(both, backends(High, fresh.copy(supported = true)))
    }

    @Test fun aPhoneRestartBlocksMaximumEvenIfItWorkedBefore() {
        val working = fresh.copy(supported = true).decoded()
        val reset = working.starting(7).reopened(crashed = false, boot = 8)
        assertTrue(working.usable(Maximum))
        assertFalse(reset.usable(Maximum))
        assertEquals(processor, backends(Maximum, reset))
        assertEquals(com.hex.droid.R.string.npu_restart, Npu.explanation(Maximum, reset))
        assertTrue(npuLine(true, reset, "phone restarted").endsWith("phone restarted"))
    }

    @Test fun storedMaximumWithAutomaticEnabledTriesTheWorkerFirst() {
        val selected = WhisperModel.selected("large-v3")
        val working = fresh.copy(supported = true).decoded()
        for (translate in listOf(false, true)) {
            val first = selected.firstUsable(translate) { model -> backends(model, working, on = true).first() }
            assertEquals(Backend.Npu, first)
        }
        assertEquals(both, backends(WhisperModel.selected("large-v3-turbo"), working))
    }

    @Test fun theProcessorAloneWhenTheNpuIsOffUnsupportedRestingOrNotNeeded() {
        assertEquals(processor, backends(High, on = false))
        assertEquals(processor, backends(High, fresh.copy(supported = false)))
        assertEquals(processor, backends(High, resting = true))
        assertEquals("bundled tiny is quick anyway", processor, backends(null))
    }

    @Test fun aWrongSelfCheckTakesOnlyThatModelOffTheNpu() {
        val record = fresh.starting().computedWrong(High)
        assertFalse(record.running)
        assertEquals(processor, backends(High, record))
        assertEquals(both, backends(Standard, record))
        assertEquals(setOf(High.id), record.wrong)
    }

    @Test fun threeFailuresInARowGiveTheNpuUpAndADictationWrittenStartsTheCountAgain() {
        var record = fresh
        repeat(NpuRecord.FAILURES - 1) { record = record.starting().failed() }
        assertEquals(both, backends(High, record))
        assertEquals(processor, backends(High, record.starting().failed()))
        record = record.starting().loaded() // loading alone proves nothing about decoding
        assertEquals(processor, backends(High, record.starting().failed()))
        record = record.starting().decoded()
        assertTrue(record.worked)
        assertEquals(both, backends(High, record.starting().failed()))
    }

    @Test fun twoCrashesGiveItUpEvenWithDictationsWrittenBetween() {
        var record = fresh.starting().reopened(crashed = true)
        assertEquals(both, backends(High, record))
        record = record.starting().decoded().starting().reopened(crashed = true)
        assertEquals(NpuRecord.CRASHES, record.crashes)
        assertEquals(processor, backends(High, record))
    }

    @Test fun aProcessAndroidEndedMidRunIsNoCrash() {
        assertEquals(fresh, fresh.starting().reopened(crashed = false))
        assertEquals("nothing was running", fresh, fresh.reopened(crashed = true))
    }

    @Test fun aPhoneRestartMidRunGivesTheNpuUpAtOnce() {
        val record = fresh.starting(boot = 7).reopened(crashed = false, boot = 8)
        assertEquals(1, record.resets)
        assertEquals(0, record.crashes)
        assertTrue(record.givenUp)
        assertEquals(processor, backends(High, record))
    }

    @Test fun theSameBootIsAnAppRestartNotAPhoneRestart() {
        assertEquals(0, fresh.starting(boot = 7).reopened(crashed = false, boot = 7).resets)
        assertEquals(both, backends(High, fresh.starting(boot = 7).reopened(crashed = true, boot = 7)))
        assertEquals("no boot count to compare", 0, fresh.starting().reopened(crashed = false, boot = 8).resets)
        assertEquals("the run had ended", 0, fresh.starting(boot = 7).decoded().reopened(crashed = false, boot = 8).resets)
    }

    @Test fun aFailedNpuDecodeTriesTheSameModelOnTheProcessorBeforeASmallerOne() {
        val tried = mutableListOf<Pair<WhisperModel?, Backend>>()
        val text = Maximum.firstUsable(translate = false) { model ->
            backends(model).firstNotNullOfOrNull { on ->
                tried += model to on
                if (model == High && on == Backend.Processor) "text" else null
            }
        }
        assertEquals("text", text)
        assertEquals(listOf(Maximum to Backend.Npu, Maximum to Backend.Processor,
            High to Backend.Npu, High to Backend.Processor), tried)
    }

    @Test fun theDspLibraryIsTheOneTheBuildFetches() {
        val build = File("build.gradle.kts").readText()
        val source = File("src/main/java/com/hex/droid/speech/Npu.kt").readText()
        val pinned = Regex("LIBRARY_SHA256 = \"([0-9a-f]{64})\"").find(source)!!.groupValues[1]
        assertTrue(build.contains("val librarySha256 = \"$pinned\""))
    }

    @Test fun everyModelHasItsSelfCheckRow() {
        val rows = File("src/main/cpp/npu/self-check.inc").readLines().count { it.startsWith("    {") }
        assertEquals(WhisperModel.entries.size, rows)
    }

    @Test fun diagnosticsSaysWhereTheLastDictationRanAndHowTheNpuDoes() {
        val spent = SpeechModel.Spent(1, 10, 20, 10, null, false, whisperId = High.id, backend = Backend.Npu)
            .after(CloudTry(100, CloudFailure.Empty))
        val times = DictationTimes(DictationPlace.Keyboard, 1000, 900, ModelAtTick.Loaded, 0, true, 10,
            20, 30, 40, 10, null, cloud = spent.cloud, whisperId = spent.whisperId, backend = spent.backend)
        assertTrue(lastDictationLines(times).contains("Whisper large-v3-turbo, encoder on the NPU, decoder on the processor"))
        assertEquals("NPU: none Hex can use", npuLine(true, null))
        assertEquals("NPU: not tried yet", npuLine(true, fresh))
        assertEquals("NPU: Hex can use it, has written dictations, computed wrong for large-v3, 0 failures in a row, 0 crashes, 0 phone restarts; turned off",
            npuLine(false, fresh.copy(supported = true).decoded().computedWrong(Maximum)))
    }
}
