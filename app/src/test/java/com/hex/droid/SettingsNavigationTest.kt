package com.hex.droid

import com.hex.droid.keyboard.KeyboardLetters
import com.hex.droid.speech.DictationLanguage
import com.hex.droid.speech.Spoken
import com.hex.droid.speech.Style
import com.hex.droid.speech.cleanupAvailable
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class SettingsNavigationTest {
    @Test fun diskActionsRunOffTheCallerInTapOrder() {
        val caller = Thread.currentThread()
        val seen = mutableListOf<String>()
        val done = CountDownLatch(1)
        enqueueSettingsAction { seen += if (Thread.currentThread() == caller) "blocked" else "download" }
        enqueueSettingsAction { seen += "cancel"; done.countDown() }
        assertTrue(done.await(5, TimeUnit.SECONDS))
        assertEquals(listOf("download", "cancel"), seen)
    }

    @Test fun documentLoaderKeepsHeadingsAndReflowsHardWrappedText() {
        val text = "Privacy\nOn this\nphone.\nMore.\n\nhttps://example.com\nA link."
        assertEquals(listOf(SettingsParagraph("Privacy", "On this phone.\nMore."),
            SettingsParagraph("https://example.com", "A link.")), settingsParagraphs(text))
        assertTrue(settingsParagraphs("").isEmpty())
    }

    @Test fun everyDestinationStartsAtTheTopAndRestoresOnlyItsParent() {
        for (page in Page.entries - Page.Home) {
            val parent = SettingsPosition(page.parent)
            val child = parent.open(page, scroll = 192)
            assertEquals(page, child.page)
            assertEquals(0, child.offset)
            val back = child.open(page.parent, scroll = 580)
            assertEquals(parent.copy(offset = 192), back)
            assertEquals(0, back.open(page, scroll = 61).offset)
        }
    }

    @Test fun nestedPickersKeepIndependentPositionsAndShortcutsCanGoBack() {
        val credits = SettingsPosition(Page.Privacy).open(Page.Licences, 103)
        val file = credits.open(Page.Licence, 1200)
        val returned = file.open(Page.Licences, 5000)
        assertEquals(1200, returned.offset)
        assertEquals(103, returned.open(Page.Privacy, 1400).offset)
        assertEquals(SettingsPosition(Page.Home), SettingsPosition(Page.Typing).open(Page.Home, 30))
        assertEquals(SettingsPosition(Page.Privacy), SettingsPosition(Page.Diagnostics).open(Page.Privacy, 30))
    }

    @Test fun homeShowsOnlyTheSevenCategories() {
        assertEquals(listOf(Page.Languages, Page.Typing, Page.Keys, Page.Sound, Page.Clipboard, Page.Dictation, Page.Privacy),
            Page.destinations)
        assertEquals(Page.destinations, Page.entries.filter { it != Page.Home && it.parent == Page.Home })
    }

    @Test fun eachDetailReturnsToItsCategory() {
        val children = mapOf(
            Page.Languages to listOf(Page.Layout, Page.Language, Page.LanguagesInUse),
            Page.Keys to listOf(Page.LetterHolds, Page.Height, Page.HoldDelays, Page.Holds, Page.KeyColors),
            Page.Dictation to listOf(Page.Transcription, Page.Models, Page.Styles, Page.Fixes, Page.HardwareShortcuts,
                Page.Replacements, Page.WordsFile),
            Page.Sound to listOf(Page.Sounds),
            Page.Typing to listOf(Page.Learned),
            Page.Clipboard to listOf(Page.ClipLifetimes),
            Page.Privacy to listOf(Page.Policy, Page.Diagnostics, Page.Licences),
            Page.Licences to listOf(Page.Licence)
        )
        children.forEach { (parent, pages) -> pages.forEach { assertEquals(it.name, parent, it.parent) } }
        assertEquals((Page.entries - Page.Home - Page.destinations.toSet()).toSet(), children.values.flatten().toSet())
    }

    @Test fun cleanupRequiresAnEligibleLanguageAndAStyleThatUsesIt() {
        val italian = listOf(DictationLanguage.Italian)
        val both = italian + DictationLanguage.French
        assertFalse(cleanupAvailable(Style.Polished, italian))
        assertTrue(cleanupAvailable(Style.Polished, listOf(DictationLanguage.Portuguese)))
        assertTrue(cleanupAvailable(Style.Polished, both))
        assertFalse(cleanupAvailable(Style.Verbatim, both))
    }

    @Test fun automaticLeadsAndTheFourExtraChoicesAppearExactlyOnce() {
        assertEquals(LayoutChoice(null), LayoutChoice.common.first())
        assertEquals(listOf(LayoutChoice(Spoken.Arabic), LayoutChoice(Spoken.Korean),
            LayoutChoice(Spoken.Hungarian, KeyboardLetters.HUNGARIAN_QWERTY),
            LayoutChoice(Spoken.German, KeyboardLetters.COMPACT_GERMAN)), LayoutChoice.more)
        val choices = LayoutChoice.common + LayoutChoice.more
        assertEquals(choices.size, choices.distinct().size)
        assertEquals((Spoken.entries - Spoken.Automatic).toSet(), choices.mapNotNull { it.language }.toSet())
    }
}
