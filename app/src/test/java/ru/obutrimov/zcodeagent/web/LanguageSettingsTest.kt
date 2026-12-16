package ru.obutrimov.zcodeagent.web

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Структурные инварианты раздела «Язык»: Compose в JVM не исполняется, проверяются исходники и ресурсы. */
class LanguageSettingsTest {

    @Test
    fun languageSectionIsFirstAndUsesRadios() {
        val source = source("src/main/java/ru/obutrimov/zcodeagent/web/SettingsDialog.kt")
        val header = source.indexOf("R.string.settings_language_header")
        val dedup = source.indexOf("R.string.settings_dedup_window_label")

        assertTrue("раздел языка должен быть в настройках", header >= 0)
        assertTrue("окно дедупликации должно остаться", dedup >= 0)
        assertTrue("раздел языка — первый, перед дедупликацией", header < dedup)
        assertTrue("три переключателя AppLanguage", source.contains("AppLanguage.entries"))
        assertTrue("выбор пишется в appLanguage", source.contains("local.copy(appLanguage ="))
        assertTrue(
            "подсказки положений — SettingsRadio",
            source.contains("R.string.settings_language_system"),
        )
    }

    @Test
    fun languageStringsExistInBothLocales() {
        val russian = source("src/main/res/values/strings.xml")
        val english = source("src/main/res/values-en/strings.xml")
        val names = listOf(
            "settings_language_header",
            "settings_language_system",
            "settings_language_system_hint",
            "settings_language_ru",
            "settings_language_ru_hint",
            "settings_language_en",
            "settings_language_en_hint",
        )

        for (name in names) {
            assertTrue("нет $name в values", russian.contains("name=\"$name\""))
            assertTrue("нет $name в values-en", english.contains("name=\"$name\""))
        }
    }

    @Test
    fun languageSelfNamesAreSameInBothLocales() {
        val russian = source("src/main/res/values/strings.xml")
        val english = source("src/main/res/values-en/strings.xml")

        assertTrue(
            "самоназвание русского — в values",
            russian.contains("name=\"settings_language_ru\">Русский</string>"),
        )
        assertTrue(
            "самоназвание русского — в values-en",
            english.contains("name=\"settings_language_ru\">Русский</string>"),
        )
        assertTrue(
            "самоназвание английского — в values",
            russian.contains("name=\"settings_language_en\">English</string>"),
        )
        assertTrue(
            "самоназвание английского — в values-en",
            english.contains("name=\"settings_language_en\">English</string>"),
        )
    }

    /** Исходник ищется от рабочего каталога теста вверх: модуль или корень репозитория. */
    private fun source(relative: String): String {
        var dir = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (true) {
            for (candidate in listOf(File(dir, relative), File(dir, "app/$relative"))) {
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile ?: error("$relative не найден от ${System.getProperty("user.dir")}")
        }
    }
}