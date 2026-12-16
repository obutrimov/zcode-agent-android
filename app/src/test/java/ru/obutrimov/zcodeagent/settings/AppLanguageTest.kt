package ru.obutrimov.zcodeagent.settings

import org.junit.Assert.assertEquals
import org.junit.Test

/** Язык приложения: разбор имени из хранилища и выбор тега по языку системы (раздел 5.2 спецификации). */
class AppLanguageTest {

    @Test
    fun explicitChoiceWinsOverSystem() {
        assertEquals("en", appLocaleTag(AppLanguage.EN, listOf("ru-RU")))
        assertEquals("ru", appLocaleTag(AppLanguage.RU, listOf("en-US")))
        assertEquals("en", appLocaleTag(AppLanguage.EN, emptyList()))
        assertEquals("ru", appLocaleTag(AppLanguage.RU, listOf("de-DE")))
    }

    @Test
    fun systemUsesFirstSupportedLanguage() {
        assertEquals("ru", appLocaleTag(AppLanguage.SYSTEM, listOf("ru-RU")))
        assertEquals("en", appLocaleTag(AppLanguage.SYSTEM, listOf("en-US")))
        assertEquals("ru", appLocaleTag(AppLanguage.SYSTEM, listOf("de-DE", "ru-RU")))
        assertEquals("en", appLocaleTag(AppLanguage.SYSTEM, listOf("de-DE", "en-GB")))
    }

    @Test
    fun systemLanguageTagIgnoresRegionAndCase() {
        assertEquals("ru", appLocaleTag(AppLanguage.SYSTEM, listOf("RU-ru")))
        assertEquals("en", appLocaleTag(AppLanguage.SYSTEM, listOf("EN-gb")))
        assertEquals("ru", appLocaleTag(AppLanguage.SYSTEM, listOf("ru")))
    }

    @Test
    fun unsupportedOrEmptySystemGivesEnglish() {
        assertEquals("en", appLocaleTag(AppLanguage.SYSTEM, listOf("de-DE")))
        assertEquals("en", appLocaleTag(AppLanguage.SYSTEM, emptyList()))
    }

    @Test
    fun storedNamesAreParsed() {
        assertEquals(
            listOf("system", "ru", "en"),
            AppLanguage.entries.map { it.storageName },
        )
        assertEquals(
            listOf("ru", "en"),
            AppLanguage.entries.filter { it != AppLanguage.SYSTEM }.map { it.tag },
        )

        val parsed = AppLanguage.entries.map { AppLanguage.of(it.storageName) }

        assertEquals(AppLanguage.entries.toList(), parsed)
    }

    @Test
    fun unknownAndEmptyNamesGiveSystem() {
        assertEquals(AppLanguage.SYSTEM, AppLanguage.of("klingon"))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.of(""))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.of(null))
    }
}