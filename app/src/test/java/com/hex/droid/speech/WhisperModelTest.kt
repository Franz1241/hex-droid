package com.hex.droid.speech

import com.hex.droid.diagnostics.lastDictationLines
import com.hex.droid.speech.WhisperModel.High
import com.hex.droid.speech.WhisperModel.Maximum
import com.hex.droid.speech.WhisperModel.Standard
import org.junit.Assert.*
import org.junit.Test

class WhisperModelTest {
    private val mib = 1_048_576L

    @Test fun existingInstallsAndUnknownPreferencesStayOnSmall() {
        assertSame(Standard, WhisperModel.selected(null))
        assertSame(Standard, WhisperModel.selected("unknown"))
        assertSame(ModelStore.small, ModelStore.whisper(Standard))
        assertEquals("whisper-small-ae85e4a935d7a567bd102fe55afc16bb595bdb618e11b2fc7591bc08120411bb.bin", ModelStore.small.fileName)
        for (model in WhisperModel.entries) assertSame(model, WhisperModel.selected(model.id))
    }

    @Test fun pinsMatchTheDownloadedGgmlFiles() {
        val revision = "https://huggingface.co/ggerganov/whisper.cpp/resolve/5359861c739e955e79d9a303bcbc70fb988958b1/"
        assertEquals(revision + "ggml-small-q5_1.bin", Standard.url)
        assertEquals(revision + "ggml-large-v3-turbo-q5_0.bin", High.url)
        assertEquals(revision + "ggml-large-v3-q5_0.bin", Maximum.url)
        assertEquals(listOf(190085487L, 574041195L, 1081140203L), WhisperModel.entries.map { it.bytes })
        assertEquals("394221709cd5ad1f40c46e6031ca61bce88931e6e088c188294c6d5a55ffa7e2", High.sha256)
        assertEquals("d75795ecff3f83b5faa89d1900604ad8c780abd5739fae406de19f23ecd98ad1", Maximum.sha256)
    }

    @Test fun downloadsHaveIndependentFilesAndMeteredChoices() {
        val stores = WhisperModel.entries.map { ModelStore.whisper(it) }
        assertEquals(listOf(190, 574, 1081), stores.map { it.megabytes })
        assertEquals(3, stores.map { it.fileName }.distinct().size)
        for (store in stores) {
            assertFalse(store.startsNow(mobileDataChosen = false, unmetered = false))
            assertTrue(store.startsNow(mobileDataChosen = true, unmetered = false))
            assertTrue(store.startsNow(mobileDataChosen = false, unmetered = true))
        }
    }

    @Test fun onlySmallUsesItsMeasuredShortWindow() {
        val options = SpeechOptions(Style.Polished, DictationLanguage.Spanish, clean = false, translate = false)
        assertTrue(options.whisper.shortWindow)
        assertFalse(options.whisper.weightsOnly)
        for (model in listOf(High, Maximum)) {
            val captured = options.copy(whisper = model).offlineIf(true)
            assertSame(model, captured.whisper)
            assertFalse(captured.whisper.shortWindow)
            assertTrue(captured.whisper.weightsOnly)
            assertSame(Engine.Standard, engineFor(captured))
        }
    }

    @Test fun neverGoesAboveTheSelectionAndStopsAtFirstSuccess() {
        assertEquals(listOf(Standard), Standard.candidates(false))
        assertEquals(listOf(High, Standard), High.candidates(false))
        val tried = mutableListOf<WhisperModel?>()
        val text = Maximum.firstUsable(false) {
            tried += it
            if (it == High) "hola" else null
        }
        assertEquals("hola", text)
        assertEquals(listOf(Maximum, High), tried)
    }

    @Test fun failedAttemptAndMissingFilesStillReachBundledTiny() {
        val tried = mutableListOf<WhisperModel?>()
        val text = Maximum.firstUsable(false) {
            tried += it
            if (it == null) "hello" else null
        }
        assertEquals("hello", text)
        assertEquals(listOf(Maximum, High, Standard, null), tried)
    }

    @Test fun neverAsksTurboToTranslateEvenOnFallback() {
        assertEquals(listOf(Maximum, Standard), Maximum.candidates(true))
        assertEquals(listOf(Standard), High.candidates(true))
        assertEquals(listOf(Standard), Standard.candidates(true))
    }

    @Test fun cancellationDuringADecodeStopsTheFallbackChain() {
        val tried = mutableListOf<WhisperModel?>()
        val result = Maximum.firstUsable<String>(false, { tried.isNotEmpty() }) { tried += it; null }
        assertNull(result)
        assertEquals(listOf(Maximum), tried)
    }

    @Test fun successfulSilenceIsNotAFailedModel() {
        val tried = mutableListOf<WhisperModel?>()
        val result = Standard.firstUsable(false) { tried += it; "" }
        assertEquals("", result)
        assertEquals(listOf(Standard), tried)
    }

    @Test fun lastDictationNamesTheModelThatRanEvenAfterCloudFallback() {
        val spent = SpeechModel.Spent(1, 10, 20, 10, null, false, whisperId = High.id)
            .after(CloudTry(100, CloudFailure.Empty))
        val times = DictationTimes(DictationPlace.Keyboard, 1000, 900, ModelAtTick.Loaded, 0, true, 10,
            20, 30, 40, 10, null, cloud = spent.cloud, whisperId = spent.whisperId)
        assertTrue(lastDictationLines(times).contains("Whisper large-v3-turbo"))
    }

    @Test fun totalRamGatesBothTheOfferAndTheLoad() {
        assertTrue(Standard.offered(0))
        for ((model, limit) in listOf(High to 3072 * mib, Maximum to 6144 * mib)) {
            assertFalse(model.offered(limit - 1))
            assertTrue(model.offered(limit))
            assertFalse(model.fits(limit - 1, limit - 1, 0, low = false, loaded = false))
        }
    }

    @Test fun npuChecksMemoryBeforeMappingEachDownload() {
        val threshold = 400 * mib
        val total = 8192 * mib
        for (loaded in listOf(false, true)) {
            for ((model, budget) in listOf(Standard to 512 * mib, High to 1280 * mib, Maximum to 2304 * mib)) {
                val need = threshold + budget - if (loaded) model.bytes else 0L
                assertTrue(model.fitsNpu(total, need, threshold, low = false, loaded))
                assertFalse(model.fitsNpu(total, need - 1, threshold, low = false, loaded))
                assertFalse(model.fitsNpu(total, total, threshold, low = true, loaded))
            }
            assertFalse(Maximum.fitsNpu(4096 * mib, 3500 * mib, threshold, low = false, loaded))
            assertFalse(High.fitsNpu(2048 * mib, 1900 * mib, threshold, low = false, loaded))
        }
    }

    @Test fun memoryChecksKeepRoomForTheDecoderEvenWhenTheWeightsAreWarm() {
        val threshold = 400 * mib
        for ((model, budget) in listOf(High to 1280 * mib, Maximum to 2304 * mib)) {
            val total = 8192 * mib
            assertFalse(model.fits(total, total, threshold, low = true, loaded = true))
            for (loaded in listOf(false, true)) {
                val need = threshold + budget - if (loaded) model.bytes else 0L
                assertTrue(model.fits(total, need, threshold, low = false, loaded))
                assertFalse(model.fits(total, need - 1, threshold, low = false, loaded))
            }
        }
        assertTrue(Standard.fits(0, 0, threshold, low = true, loaded = false))
    }
}
