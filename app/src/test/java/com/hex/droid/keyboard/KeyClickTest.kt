package com.hex.droid.keyboard

import android.content.SharedPreferences
import android.media.AudioManager
import java.io.File
import java.lang.reflect.Proxy
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlin.random.Random
import kotlin.math.abs
import kotlin.math.log10
import com.hex.droid.typing.TypingPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Keypress sound policy, volume curve and read-through migration of the two former Labs. */
class KeyClickTest {
    private fun db(percent: Int) = 20 * log10(KeyClick.scalar(percent))

    @Test fun fullIsTheUnscaledClick() = assertEquals(1f, KeyClick.scalar(100), 1e-6f)

    @Test fun everyTenPercentBelowFullIsThreeDecibelsQuieter() {
        assertEquals(-3f, db(90), 1e-3f)
        assertEquals(-15f, db(50), 1e-3f)
        assertEquals(-28.5f, db(5), 1e-3f)
    }

    @Test fun theSliderStaysBetweenFiveAndAHundred() {
        assertEquals(5, KeyClick.clamp(0))
        assertEquals(100, KeyClick.clamp(140))
        assertEquals(KeyClick.scalar(5), KeyClick.scalar(-20), 0f)
    }

    @Test fun onlyAnEnabledKeyboardWithANormalRingerClicks() {
        assertTrue(KeyClick.audible(true, AudioManager.RINGER_MODE_NORMAL))
        assertFalse(KeyClick.audible(false, AudioManager.RINGER_MODE_NORMAL))
        for (enabled in listOf(true, false)) {
            assertFalse(KeyClick.audible(enabled, AudioManager.RINGER_MODE_VIBRATE))
            assertFalse(KeyClick.audible(enabled, AudioManager.RINGER_MODE_SILENT))
            assertFalse(KeyClick.audible(enabled, -1))
        }
    }

    private fun settings(vararg values: Pair<String, Any>): TypingPreferences {
        val saved = values.toMap()
        return TypingPreferences(Proxy.newProxyInstance(javaClass.classLoader,
            arrayOf(SharedPreferences::class.java)) { _, method, args ->
            when (method.name) {
                "contains" -> saved.containsKey(args[0])
                "getBoolean", "getInt", "getString" -> saved[args[0]] ?: args[1]
                else -> error(method.name)
            }
        } as SharedPreferences)
    }

    @Test fun newInstallsClickAndOfferRecentCopiesByDefault() {
        val prefs = settings()
        assertTrue(prefs.soundOnKeypress)
        assertEquals(KeyClickTheme.Marble, prefs.keyClickTheme)
        assertEquals(80, prefs.keyClickPercent)
        assertEquals(-6f, db(prefs.keyClickPercent), 1e-3f)
        assertTrue(prefs.clipboardHistory && prefs.keyboardTools && prefs.offerCopied)
        assertFalse(settings("offerCopied" to false).offerCopied)
        assertFalse(settings("keyboardTools" to false).keyboardTools)
    }

    @Test fun silentKeysWinsOverTheOldVolumeLabAndKeepsTheSlider() {
        val prefs = settings("silentKeys" to true, "keyClickVolume" to true, "keyClickPercent" to 35)
        assertFalse(prefs.soundOnKeypress)
        assertEquals(KeyClickTheme.Marble, prefs.keyClickTheme)
        assertEquals(35, prefs.keyClickPercent)
        assertTrue(settings("keyClickVolume" to false).soundOnKeypress)
        assertEquals(50, settings("keyClickVolume" to true).keyClickPercent)
        assertEquals(65, settings("keyClickVolume" to false, "keyClickPercent" to 65).keyClickPercent)
    }

    @Test fun newSoundChoiceTakesPrecedenceInBothDirections() {
        assertTrue(settings("soundOnKeypress" to true, "silentKeys" to true).soundOnKeypress)
        assertFalse(settings("soundOnKeypress" to false, "silentKeys" to false).soundOnKeypress)
    }

    @Test fun anUnknownThemeFallsBackToMarble() {
        assertEquals(KeyClickTheme.Marble, settings("keyClickTheme" to "future").keyClickTheme)
    }

    @Test fun modifiersShareTheLowerSpaceSoundOnlyInSoftTap() {
        for (theme in KeyClickTheme.entries) {
            val target = if (theme == KeyClickTheme.SoftTap) KeySound.Space else KeySound.Standard
            assertEquals(target, KeySound.Modifier.voice(theme))
            for (voice in KeySound.voices) assertEquals(voice, voice.voice(theme))
        }
    }

    @Test fun eachTakePlaysOncePerCycleWithoutRepeatingAcrossCycles() {
        for (count in 2..KeySound.TAKES) {
            val ids = (1..count).map { 13 * it }
            val cycle = KeyClickCycle(ids.toIntArray(), Random(17))
            var last = 0
            repeat(1000) {
                val seen = mutableSetOf<Int>()
                repeat(count) {
                    val expected = cycle.peek()
                    val id = cycle.next()
                    assertEquals(expected, id)
                    assertTrue(id != last)
                    seen += id
                    last = id
                }
                assertEquals(ids.toSet(), seen)
            }
        }
    }

    @Test fun aFailedDecodeCannotBlockTheRemainingSound() {
        assertEquals(0, KeyClickCycle(IntArray(4)).next())
        val cycle = KeyClickCycle(intArrayOf(0, 0, 27, 0))
        repeat(10) { assertEquals(27, cycle.next()) }
    }

    @Test fun systemUsesTheFourPublicKeyboardEffectsAndNoPackagedFiles() {
        assertEquals(AudioManager.FX_KEYPRESS_STANDARD, KeySound.Standard.systemEffect)
        assertEquals(AudioManager.FX_KEYPRESS_STANDARD, KeySound.Modifier.systemEffect)
        assertEquals(AudioManager.FX_KEYPRESS_DELETE, KeySound.Delete.systemEffect)
        assertEquals(AudioManager.FX_KEYPRESS_SPACEBAR, KeySound.Space.systemEffect)
        assertEquals(AudioManager.FX_KEYPRESS_RETURN, KeySound.Return.systemEffect)
        assertEquals(KeyClickTheme.System, settings("keyClickTheme" to "system").keyClickTheme)
        assertEquals(bundled.map { it.folder }.toSet(),
            File("src/main/assets/key-clicks").listFiles()!!.filter { it.isDirectory }.map { it.name }.toSet())
    }

    private val bundled = KeyClickTheme.entries.filter { it != KeyClickTheme.System }

    private val marbles = listOf(KeyClickTheme.MarbleDry, KeyClickTheme.Marble, KeyClickTheme.MarbleRing)

    private fun sample(theme: KeyClickTheme, voice: KeySound, take: Int) =
        File("src/main/assets", voice.asset(theme, take)).readBytes()

    @Test fun classicTakeZeroKeepsTheOriginalPcmAfterItsInitialZeroFrame() {
        val hashes = mapOf(
            KeySound.Standard to "c5c1c4df56ffe68dda2289a3fa3bf1f0f9504db45f32c6422f70cc90ede26f6c",
            KeySound.Delete to "31643201e81af30151c11812afa749992972775cf1cd1937708bffc34654cda8",
            KeySound.Space to "b290ae454aa134dab14d90e550a54ad2fc515e66828b32e83bfc87ef93d938d4",
            KeySound.Return to "9a880b7c4d567b8826790062f148dc2e8c92970ff13ccd956bc97b5971c4a143")
        for ((voice, hash) in hashes) {
            val wav = sample(KeyClickTheme.Classic, voice, 0)
            val digest = MessageDigest.getInstance("SHA-256").digest(wav.copyOfRange(44, wav.size))
            assertEquals(hash, digest.joinToString("") { "%02x".format(it) })
        }
    }

    @Test fun generatedBanksMatchThePinnedWavsInVoiceAndTakeOrder() {
        val hashes = mapOf(
            KeyClickTheme.Marble to "717c95bb8f671b5cb774c390787e3c2290f13f18343aed4406defb135dcb90db",
            KeyClickTheme.MarbleRing to "a00cad64d35e88438336c9ecb2fb2f0100069485f61d4c73a59c700ec42b92a0",
            KeyClickTheme.MarbleDry to "213fb0577d165c9ea643ec1d576ba07365c60e3690d70ec50781b6fc82a2b422",
            KeyClickTheme.Creamy to "abbed3d68940a4b83402edbd6c1623c8ce8921158e16457feaa7de8f9e80f3fd",
            KeyClickTheme.SoftTap to "49f30b1ee70f8acc3cbfef19fa3073c27684de1e7021955f9c30bafdb8fd9d6a",
            KeyClickTheme.Clicky to "aa3756c572455348ced95eacb04aa3e3f1797d71441160dd9679c5317ed77e55",
            KeyClickTheme.Classic to "f003845cd437727df4d70fda5d28dafc95691832a6dd4a2831450f81ca0f9976")
        assertEquals(bundled.toSet(), hashes.keys)
        for ((theme, hash) in hashes) {
            val digest = MessageDigest.getInstance("SHA-256")
            for (voice in KeySound.voices) for (take in 0 until KeySound.TAKES) {
                digest.update(sample(theme, voice, take))
            }
            assertEquals(theme.folder, hash, digest.digest().joinToString("") { "%02x".format(it) })
        }
    }

    private fun pcm(theme: KeyClickTheme, voice: KeySound, take: Int): IntArray {
        val wav = ByteBuffer.wrap(sample(theme, voice, take)).order(ByteOrder.LITTLE_ENDIAN)
        return IntArray(wav.getInt(40) / 2) { wav.getShort(44 + 2 * it).toInt() }
    }

    @Test fun marbleVariantsKeepTheAttackAndLevelButRingForDifferentLengths() {
        for (voice in KeySound.voices) for (take in 0 until KeySound.TAKES) {
            val dry = pcm(KeyClickTheme.MarbleDry, voice, take)
            for (theme in marbles) {
                val x = pcm(theme, voice, take)
                val power = DoubleArray(x.size) { x[it] * x[it].toDouble() }
                val total = power.sum()
                val late = power.drop(8 * 48).sum() / total
                assertEquals(-23.53, 10 * log10(total / (32768.0 * 32768 * 40 * 48)), .02)
                assertEquals(0, x.last())
                if (theme != KeyClickTheme.MarbleDry) assertEquals(0, x.sum())
                when (theme) {
                    KeyClickTheme.MarbleDry -> {
                        assertTrue(x.size in 11 * 48..12 * 48)
                        assertTrue(late < .003)
                    }
                    KeyClickTheme.Marble -> {
                        assertTrue(x.size in 39 * 48..40 * 48)
                        assertTrue(late in 0.02..0.04)
                        assertTrue(power.drop(20 * 48).sum() < .003 * total)
                    }
                    KeyClickTheme.MarbleRing -> {
                        assertTrue(x.size in 65 * 48..66 * 48)
                        assertTrue(late in 0.06..0.08)
                        assertTrue(power.drop(20 * 48).sum() < .015 * total)
                    }
                    else -> error(theme)
                }

                // The first 5 ms are the dry take, up to a constant level trim
                // on Delete and Ring. Allow one quantisation step on each side.
                val peak = (0 until 5 * 48).maxBy { abs(dry[it]) }
                val gain = x[peak].toDouble() / dry[peak]
                assertTrue(gain in .94..1.0)
                for (i in 0 until 5 * 48) {
                    if (theme == KeyClickTheme.Marble && voice != KeySound.Delete) assertEquals(dry[i], x[i])
                    else assertEquals(dry[i] * gain, x[i].toDouble(), 2.0)
                }
                if (voice == KeySound.Standard) {
                    val center = (24..x.size - 24).maxBy { i -> (i - 24 until i + 24).sumOf { power[it] } }
                    assertEquals(4.46, center / 48.0, .2)
                    assertTrue(power.take(5 * 48).sum() < .95 * total)
                    if (theme != KeyClickTheme.MarbleRing) assertTrue(power.take(6 * 48).sum() > .95 * total)
                }
            }
        }
    }

    @Test fun marbleMixLeavesRoomForFourAttacksOrOverlappingTailsAtFullVolume() {
        // Bound every combination of voice, take and phase with the loudest
        // observed sample in each region, including a 4 ms scheduling margin.
        var peak = 0.0
        var tail = 0.0
        for (theme in marbles) for (voice in KeySound.voices) for (take in 0 until KeySound.TAKES) {
            val x = pcm(theme, voice, take)
            for (i in x.indices) {
                val amplitude = abs(x[i]) / 32768.0
                peak = maxOf(peak, amplitude)
                if (i >= 12 * 48) tail = maxOf(tail, amplitude)
            }
        }
        assertTrue(peak < .71 && tail < .071)
        for (a in 0L..16) for (b in 0L..16) for (c in 0L..16) {
            val mix = MarbleMix()
            val times = longArrayOf(0, a, a + b, a + b + c)
            val gains = times.map { mix.gain(1f, it) }
            assertEquals(1f, gains.first(), 0f)
            assertTrue(gains.all { it > 0f })
            val bound = times.indices.sumOf { i ->
                gains[i] * (if (times.last() - times[i] < 16) peak else tail)
            }
            assertTrue(bound < 1.0)
            assertEquals(1f, mix.gain(1f, times.last() + 16), 0f)
        }
    }

    @Test fun marbleMixPreservesTheSliderAtTypingAndPreviewSpeeds() {
        val mix = MarbleMix()
        for (percent in 5..100 step 5) {
            val volume = KeyClick.scalar(percent)
            val now = percent * 1000L
            for (i in 0L..9) assertEquals(volume, mix.gain(volume, now + i * 100), 0f)
            assertEquals(volume, mix.gain(volume, now + 900 + KeyClick.PREVIEW_INTERVAL_MS), 0f)
        }
    }

    @Test fun unknownOutputRatesKeepThePackagedPcm() {
        for (property in listOf(null, "", "0", "-1", "bad", "192000", "48000")) {
            assertEquals(48000, KeyClickPcm.outputRate(property))
        }
        val wav = sample(KeyClickTheme.Marble, KeySound.Standard, 0)
        assertTrue(wav === KeyClickPcm.atRate(wav, 48000))
    }

    @Test fun nativeRateConversionPreservesOnsetDurationPitchAndLevel() {
        for (rate in listOf(32000, 44100, 96000)) {
            assertEquals(rate, KeyClickPcm.outputRate(rate.toString()))
            for (theme in marbles) for (voice in KeySound.voices) for (take in 0 until KeySound.TAKES) {
                val source = sample(theme, voice, take)
                val data = KeyClickPcm.atRate(source, rate)
                val wav = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
                assertEquals(data.size - 8, wav.getInt(4))
                assertEquals(rate, wav.getInt(24))
                assertEquals(rate * 2, wav.getInt(28))
                assertEquals(data.size - 44, wav.getInt(40))
                assertEquals((source.size - 44) / 96000.0, (data.size - 44) / (rate * 2.0), .51 / rate)
                assertEquals(source[44], data[44])
                assertEquals(source[45], data[45])
                val energy = (44 until data.size step 2).sumOf {
                    val x = wav.getShort(it) / 32768.0
                    x * x
                }
                assertEquals(-23.53, 10 * log10(energy / (.040 * rate)), .1)
                // At a common time on both grids the interpolated value is an original sample.
                val interval = if (rate == 44100) 300 else 1000
                val original = ByteBuffer.wrap(source).order(ByteOrder.LITTLE_ENDIAN)
                for (i in 1 until 11 * interval / 1000) {
                    assertEquals(original.getShort(44 + 2 * i * (48000 / interval)),
                        wav.getShort(44 + 2 * i * (rate / interval)))
                }
            }
        }
    }

    @Test fun everyBankHasDistinctShortMonoPcmTakesWithHeadroomAndMatchedEnergy() {
        val seen = mutableSetOf<List<Byte>>()
        for (theme in bundled) for (voice in KeySound.voices) for (take in 0 until KeySound.TAKES) {
            val bytes = sample(theme, voice, take)
            assertTrue(seen.add(MessageDigest.getInstance("SHA-256").digest(bytes).toList()))
            val wav = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals("RIFF", String(bytes, 0, 4, Charsets.US_ASCII))
            assertEquals(1, wav.getShort(20).toInt())
            assertEquals(1, wav.getShort(22).toInt())
            assertEquals(48000, wav.getInt(24))
            assertEquals(16, wav.getShort(34).toInt())
            assertEquals(bytes.size - 44, wav.getInt(40))
            assertTrue(wav.getShort(44).toInt() != 0)
            // Classic preserves the original sample endings, including their last few LSBs.
            if (theme != KeyClickTheme.Classic) assertEquals(0, wav.getShort(bytes.size - 2).toInt())
            assertTrue(wav.getInt(40) in 1..(70 * 48 * 2))
            assertTrue(wav.getInt(40) < KeyClick.PREVIEW_INTERVAL_MS * 48 * 2)
            val trim = voice.trim(theme)
            var energy = 0.0
            for (offset in 44 until bytes.size step 2) {
                val amplitude = wav.getShort(offset) / 32768.0
                assertTrue(abs(amplitude) <= .9)
                energy += amplitude * amplitude * trim * trim
            }
            val db = 10 * log10(energy / (40 * 48))
            assertTrue("${voice.asset(theme, take)} $db dBFS", db in -25.0..-20.5)
        }
    }
}
