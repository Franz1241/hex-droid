package com.hex.droid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class SettingsBackupTest {
    private val stores = mapOf(
        "typing" to mapOf<String, Any>("autoCapitalize" to true, "height" to 3, "learned" to setOf("ñandú", "it's \"fine\""),
            "share" to 0.42f, "when" to 1_766_000_000_123L, "layout" to "auto:en,es\n\t\\ \u0001 😀"),
        "speech" to mapOf<String, Any>("npu" to false))

    @Test fun everyValueComesBackWithItsType() {
        val words = "hola\nscreenshot\n"
        val back = SettingsBackup.decode(SettingsBackup.encode(SettingsBackup.Contents(stores, words, "0.2.4")))
        assertEquals(stores, back.stores)
        assertEquals(words, back.words)
        assertEquals("0.2.4", back.app)
        assertEquals(Long::class.javaObjectType, back.stores.getValue("typing").getValue("when").javaClass)
        assertEquals(Float::class.javaObjectType, back.stores.getValue("typing").getValue("share").javaClass)
    }

    @Test fun noWordsStaysNoWords() {
        assertNull(SettingsBackup.decode(SettingsBackup.encode(SettingsBackup.Contents(stores, null))).words)
    }

    @Test fun onlyTheKnownStoresAreWrittenOrRead() {
        val text = SettingsBackup.encode(SettingsBackup.Contents(stores + ("cloud_keys" to mapOf<String, Any>("openai" to "secret")), null))
        assertFalse("cloud_keys" in text)
        assertFalse("secret" in text)
        val planted = """{"format":"hex-droid-settings","version":1,"stores":{"cloud_keys":{"k":["s","v"]},"npu":{"on":["b",true]}},"files":{}}"""
        assertEquals(emptyMap<String, Any>(), SettingsBackup.decode(planted).stores)
    }

    private fun refusal(text: String) = assertThrows(SettingsBackup.Refused::class.java) { SettingsBackup.decode(text) }.why

    @Test fun otherFilesAreRefusedWhole() {
        assertEquals(SettingsBackup.Refusal.NotJson, refusal("not json"))
        assertEquals(SettingsBackup.Refusal.NotJson, refusal("[1]"))
        assertEquals(SettingsBackup.Refusal.NotSettings, refusal("""{"format":"other","version":1,"stores":{},"files":{}}"""))
        assertEquals(SettingsBackup.Refusal.Newer, refusal("""{"format":"hex-droid-settings","version":2,"stores":{},"files":{}}"""))
        // One value of the wrong shape refuses the file: an int as text, an unknown type, a set holding a number.
        for (bad in listOf("""["i","3"]""", """["x",1]""", """["S",["a",1]]""", """["b",true,false]""", "true"))
            assertEquals(bad, SettingsBackup.Refusal.NotSettings,
                refusal("""{"format":"hex-droid-settings","version":1,"stores":{"typing":{"k":$bad}},"files":{}}"""))
    }
}
