package com.hex.droid

import android.content.Intent
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.*
import org.junit.Test
import org.w3c.dom.Element

class SettingsShortcutTest {
    @Test fun launcherAndSystemSettingsShareOneRootAndSheetsStayOutOfRecents() {
        val parser = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        val ime = parser.parse(File("src/main/res/xml/input_method.xml")).documentElement
        assertEquals("com.hex.droid.MainActivity", ime.getAttribute("android:settingsActivity"))
        val activities = listOf("main", "diagnostics").flatMap { source ->
            val nodes = parser.parse(File("src/$source/AndroidManifest.xml")).getElementsByTagName("activity")
            (0 until nodes.length).map { nodes.item(it) as Element }
        }.associateBy { it.getAttribute("android:name") }
        val main = activities.getValue(".MainActivity")
        assertEquals("singleTask", main.getAttribute("android:launchMode"))
        assertEquals("never", main.getAttribute("android:documentLaunchMode"))
        assertNotEquals("true", main.getAttribute("android:excludeFromRecents"))
        for (name in listOf(".QuickDictationActivity", ".SpeechRequestActivity", ".words.WordsActivity",
            ".diagnostics.TypingSpeedActivity")) {
            val sheet = activities.getValue(name)
            assertTrue(sheet.hasAttribute("android:taskAffinity"))
            assertEquals("", sheet.getAttribute("android:taskAffinity"))
            assertEquals("true", sheet.getAttribute("android:excludeFromRecents"))
        }
        assertEquals("singleTask", activities.getValue(".QuickDictationActivity").getAttribute("android:launchMode"))
        assertFalse(activities.getValue(".SpeechRequestActivity").hasAttribute("android:launchMode"))
    }

    @Test fun bothImeEntriesReuseOneTaskAndIgnoreHistory() {
        for ((extra, page) in mapOf("keyboard" to Page.Typing, "diagnostics" to Page.Diagnostics)) {
            val shortcut = checkNotNull(SettingsShortcut.resolve(extra, 0, true))
            assertEquals(page, shortcut.page)
            assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP, shortcut.flags)
            assertNull(SettingsShortcut.resolve(extra, Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY, true))
        }
        assertNull(SettingsShortcut.resolve(null, 0, true))
        assertNull(SettingsShortcut.resolve("unknown", 0, true))
        assertNull(SettingsShortcut.resolve("diagnostics", 0, false))
    }

    @Test fun onlyTheShortcutRootReturnsToTheCaller() {
        val shortcut = SettingsPosition(Page.Keys, shortcut = true)
        val child = shortcut.open(Page.KeyColors, 0)
        assertFalse(child.shortcut)
        assertTrue(child.open(Page.Keys, 0).shortcut)
        assertFalse(shortcut.open(Page.Home, 0).shortcut)
    }
}
