package com.example.healthcoach.ui

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.util.Locale

/** Round-2 UI helpers: settings search normalization and locale-aware date/time formatting. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class UiRound2Test {
    @Test
    fun searchNormalizesUmlautsAndCase() {
        assertEquals("schlussel", normalizeSettingText("Schlüssel"))
        assertEquals("strasse", normalizeSettingText("Straße"))
        assertEquals(listOf("wlan", "daten"), settingSearchWords("  WLAN   Daten "))
        assertTrue(settingSearchWords("   ").isEmpty())
    }

    @Test
    fun searchMatchesAllWordsAcrossTitleKeywordsAndGroup() {
        val backupKeywords = "backup restore csv export sicherung wiederherstellen passwort verschlusselung"
        assertTrue(settingEntryMatches("Passwort", "Backup", backupKeywords, "backup", "Data"))
        assertTrue(settingEntryMatches("backup passwort", "Backup", backupKeywords, "backup", "Data"))
        // A word that only exists in the group title still finds the card.
        assertTrue(settingEntryMatches("data backup", "Backup", backupKeywords, "backup", "Data"))
        // Umlaut-free query finds the umlaut keyword and vice versa.
        assertTrue(settingEntryMatches("Verschlüsselung", "Backup", backupKeywords, "backup", "Data"))
        // AND: one missing word means no match.
        assertFalse(settingEntryMatches("backup wlan", "Backup", backupKeywords, "backup", "Data"))
        assertTrue(settingEntryMatches("", "Backup", backupKeywords, "backup", "Data"))
    }

    @Test
    fun settingsExamplesFindTheirEntries() {
        val updateKeywords = "update aktualisieren version app neu update wlan wifi mobile daten daten sparen internet handy"
        assertTrue(settingEntryMatches("WLAN", "App update", updateKeywords, "update", "App"))
        assertTrue(settingEntryMatches("mobile Daten", "App update", updateKeywords, "update", "App"))
        val helpKeywords = "help about hilfe uber version language sprache onboarding deutsch english english german"
        assertTrue(settingEntryMatches("Deutsch", "Help & about", helpKeywords, "help", "About"))
        assertTrue(settingEntryMatches("English", "Help & about", helpKeywords, "help", "About"))
        val aiKeywords = "ai ki connection key model base url api schlussel modell verbindung"
        assertTrue(settingEntryMatches("Schlüssel", "AI connection", aiKeywords, "ai_settings", "AI"))
        assertTrue(settingEntryMatches("KI", "AI connection", aiKeywords, "ai_settings", "AI"))
    }

    @Test
    fun datesUseTheUserLocale() {
        val de = formatLocalDateMillis(0L, Locale.GERMANY)
        val us = formatLocalDateMillis(0L, Locale.US)
        assertTrue(de.contains("1970"))
        assertTrue(us.contains("1970"))
        assertNotEquals(de, us)
        val isoDe = formatIsoDate("2026-12-28", "yMMMd", Locale.GERMANY)
        val isoUs = formatIsoDate("2026-12-28", "yMMMd", Locale.US)
        assertTrue(isoDe.contains("2026") && isoDe.contains("28"))
        assertTrue(isoUs.contains("2026") && isoUs.contains("28"))
        assertNotEquals(isoDe, isoUs)
        // Unparseable input is returned unchanged instead of throwing.
        assertEquals("not-a-date", formatIsoDate("not-a-date"))
    }

    @Test
    fun localTimeAndLongDateAreLocalized() {
        assertTrue(formatLocalDateTime(0L, Locale.US).contains("1970"))
        assertTrue(formatLocalDateTime(0L, Locale.GERMANY).contains("1970"))
        val longDe = formatLocalDate(LocalDate.of(2026, 12, 28), "EEEEdMMMM", Locale.GERMANY)
        val longUs = formatLocalDate(LocalDate.of(2026, 12, 28), "EEEEdMMMM", Locale.US)
        assertTrue(longDe.contains("28"))
        assertTrue(longUs.contains("28"))
        assertNotEquals(longDe, longUs)
    }
}
