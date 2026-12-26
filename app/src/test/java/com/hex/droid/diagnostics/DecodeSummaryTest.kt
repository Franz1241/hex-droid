package com.hex.droid.diagnostics

import com.hex.droid.speech.Backend
import com.hex.droid.speech.DictationPlace
import com.hex.droid.speech.DictationTimes
import com.hex.droid.speech.ModelAtTick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DecodeSummaryTest {
    private fun times(load: ModelAtTick, backend: Backend? = Backend.Npu, cpu: Long = 1350, id: String? = "small") =
        DictationTimes(DictationPlace.Keyboard, 10000, 9200, load, 0, true, 1, 2, 670, 675,
            cpu, null, whisperId = id, backend = backend)

    @Test fun showsTheActualBackendAndProcessSeconds() {
        assertEquals(DecodeSummary("small", Backend.Npu, true, 1.35), times(ModelAtTick.Loaded).decodeSummary())
        for (load in listOf(ModelAtTick.LoadedWhileSpeaking, ModelAtTick.Loading, ModelAtTick.LoadedAfter)) {
            assertEquals(DecodeSummary("large-v3", Backend.Processor, false, 24.75),
                times(load, Backend.Processor, 24750, "large-v3").decodeSummary())
        }
    }

    @Test fun incompleteMeasurementsDoNotImplyAColdCpuDecode() {
        assertNull(times(ModelAtTick.Unknown).decodeSummary())
        assertNull(times(ModelAtTick.Loaded, backend = null).decodeSummary())
        assertNull(times(ModelAtTick.Loaded, cpu = -1).decodeSummary())
        assertNull(times(ModelAtTick.Loaded, id = null).decodeSummary())
    }
}
