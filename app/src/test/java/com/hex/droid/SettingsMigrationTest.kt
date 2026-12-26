package com.hex.droid

import android.content.SharedPreferences
import java.lang.reflect.Proxy
import com.hex.droid.keyboard.HoldSpace
import com.hex.droid.keyboard.KeyClickTheme
import com.hex.droid.keyboard.KeyboardLetters
import com.hex.droid.speech.Spoken
import com.hex.droid.typing.TypingPreferences
import org.junit.Assert.*
import org.junit.Test

class SettingsMigrationTest {
    // Exercise the real preference reader and editor. Changes become visible only at apply().
    private val saved = mutableMapOf<String, Any>()
    private val writes = mutableListOf<Set<String>>()

    private fun settings(): TypingPreferences {
        val pending = mutableMapOf<String, Any?>()
        val editor = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SharedPreferences.Editor::class.java)) { proxy, method, args ->
            when (method.name) {
                "putBoolean", "putString", "putStringSet", "putLong", "putInt" -> { pending[args[0] as String] = args[1]; proxy }
                "remove" -> { pending[args[0] as String] = null; proxy }
                "apply" -> {
                    writes += pending.keys.toSet()
                    pending.forEach { (key, value) -> if (value == null) saved.remove(key) else saved[key] = value }
                    pending.clear()
                    null
                }
                else -> error(method.name)
            }
        }
        return TypingPreferences(Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SharedPreferences::class.java)) { _, method, args ->
            when (method.name) {
                "edit" -> editor
                "contains" -> saved.containsKey(args[0])
                "getBoolean", "getString", "getStringSet", "getLong", "getInt" -> saved[args[0]] ?: args[1]
                else -> error(method.name)
            }
        } as SharedPreferences)
    }

    private fun defaults() = with(settings()) {
        mapOf("numberRow" to numberRow, "emojiSuggestions" to emojiSuggestions, "emojiSearch" to emojiSearch,
            "keyboardTools" to keyboardTools, "offerCopied" to offerCopied, "clipboardHistory" to clipboardHistory,
            "slideTicks" to slideTicks)
    }

    @Test fun choosingAKeySoundPersistsOnlyTheThemeAcrossUpgrades() {
        saved.putAll(mapOf("silentKeys" to true, "keyClickVolume" to true))
        assertEquals(KeyClickTheme.Marble, settings().keyClickTheme)
        assertTrue(writes.isEmpty())
        for (theme in KeyClickTheme.entries) {
            settings().keyClickTheme = theme
            assertEquals(setOf("keyClickTheme"), writes.last())
            assertEquals(theme, settings().keyClickTheme)
            assertEquals(50, settings().keyClickPercent)
            assertFalse(settings().soundOnKeypress)
        }
    }

    @Test fun bothFormerMarblesReadAsTheSinglePressWithoutChangingSavedVolumeOrMute() {
        for (key in listOf("marble", "marble-short")) {
            saved.putAll(mapOf("keyClickTheme" to key, "keyClickPercent" to 35, "soundOnKeypress" to false))
            assertEquals(KeyClickTheme.Marble, settings().keyClickTheme)
            assertEquals(35, settings().keyClickPercent)
            assertFalse(settings().soundOnKeypress)
        }
        assertTrue(writes.isEmpty())
        settings().keyClickTheme = KeyClickTheme.Marble
        assertEquals("marble", saved["keyClickTheme"])
    }

    @Test fun anExplicitChoiceOfThePreviousDefaultSurvivesAnUpgrade() {
        saved["keyClickTheme"] = "creamy"
        assertEquals(KeyClickTheme.Creamy, settings().keyClickTheme)
        assertTrue(writes.isEmpty())
    }

    @Test fun newAndUntouchedInstallsGetDefaultsWithoutWritingThemBack() {
        assertTrue(defaults().values.all { it })
        saved["layout"] = "es"
        assertTrue(defaults().values.all { it })
        assertFalse(settings().smartQuotes)
        assertFalse(settings().learnWords)
        assertEquals(emptyList<Set<String>>(), writes)
    }

    @Test fun anExplicitChoiceWinsIndependentlyForEachSetting() {
        for (key in defaults().keys) {
            for (value in listOf(false, true)) {
                saved[key] = value
                assertEquals(value, defaults().getValue(key))
                assertTrue(defaults().filterKeys { it != key }.values.all { it })
            }
            saved.clear()
        }
        assertTrue(writes.isEmpty())
    }

    @Test fun screenshotsAreOptInAndHistoryOffCancelsThatOptIn() {
        val typing = settings()
        assertEquals(0L, typing.screenshotsSince)
        typing.screenshotsSince = 1234L
        assertEquals(1234L, settings().screenshotsSince)
        typing.clipboardHistory = false
        assertEquals(0L, settings().screenshotsSince)
        typing.clipboardHistory = true
        assertEquals(0L, settings().screenshotsSince)
    }

    @Test fun arabicAndKoreanRemainPinnedAfterRemovingTheGates() {
        for ((key, layout) in listOf("arabicLayout" to Spoken.Arabic, "koreanLayout" to Spoken.Korean)) {
            saved["layout"] = layout.layoutCode
            saved[key] = true
            assertEquals(layout, settings().pinnedLayout)
            assertEquals(mapOf("layout" to layout.layoutCode), saved)
            assertEquals(LayoutChoice(layout), LayoutChoice.selected(settings()))
        }
        assertEquals(2, writes.size)
    }

    @Test fun explicitlyDisabledLayoutsDoNotSuddenlyReplaceAutomatic() {
        for ((key, code) in listOf("arabicLayout" to "ar", "koreanLayout" to "ko")) {
            saved["layout"] = code
            saved[key] = false
            assertNull(settings().pinnedLayout)
            assertTrue(saved.isEmpty())
        }
    }

    @Test fun bothVariantsSurviveMigrationIncludingWhenAutomaticFollowsDictation() {
        saved.putAll(mapOf("layout" to "de", "compactGerman" to true, "hungarianQwerty" to true,
            "arabicLayout" to false, "koreanLayout" to false, "emojiSearch" to false))
        val german = LayoutChoice(Spoken.German, KeyboardLetters.COMPACT_GERMAN)
        assertEquals(german, LayoutChoice.selected(settings()))
        assertEquals(setOf("layout", "layoutVariants", "emojiSearch"), saved.keys)
        assertFalse(settings().emojiSearch)
        assertEquals(1, writes.size)
        settings().chooseLayout(null)
        assertNull(settings().pinnedLayout)
        assertEquals(setOf(KeyboardLetters.COMPACT_GERMAN, KeyboardLetters.HUNGARIAN_QWERTY), settings().layoutVariants)
        settings().chooseLayout(Spoken.German)
        assertEquals(LayoutChoice(Spoken.German), LayoutChoice.selected(settings()))
        assertEquals(setOf(KeyboardLetters.HUNGARIAN_QWERTY), settings().layoutVariants)
    }

    @Test fun legacySwitchesAloneDoNotPinALanguage() {
        saved.putAll(mapOf("arabicLayout" to true, "compactGerman" to true, "koreanLayout" to true))
        assertNull(settings().pinnedLayout)
        assertEquals(setOf(KeyboardLetters.COMPACT_GERMAN), settings().layoutVariants)
        assertEquals(1, writes.size)
    }

    @Test fun everyLayoutCanBePickedAndReopened() {
        for (choice in LayoutChoice.more + LayoutChoice.common) {
            settings().chooseLayout(choice.language, choice.variant)
            assertEquals(choice, LayoutChoice.selected(settings()))
        }
    }

    @Test fun holdSpaceChoiceAlwaysWinsOverTheOldSwitch() {
        saved["spaceHoldCursor"] = true
        assertEquals(HoldSpace.Cursor, settings().holdSpace)
        settings().holdSpace = HoldSpace.Languages
        assertEquals(HoldSpace.Languages, settings().holdSpace)
    }
}
