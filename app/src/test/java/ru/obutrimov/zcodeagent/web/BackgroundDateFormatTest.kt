package ru.obutrimov.zcodeagent.web

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Дата последнего завершения процесса форматируется языком приложения, а не локалью процесса. */
class BackgroundDateFormatTest {

    @Test
    fun dateUsesAppLanguageLocale() {
        val source = source("src/main/java/ru/obutrimov/zcodeagent/web/BackgroundSection.kt")

        assertTrue(
            "локаль даты — язык приложения",
            source.contains("Locale.forLanguageTag(tag)"),
        )
        assertTrue(
            "тег считается appLocaleTag",
            source.contains("appLocaleTag("),
        )
        assertTrue(
            "настройка языка берётся из AppSettings",
            source.contains("settings.appLanguage"),
        )
        assertTrue(
            "формат — короткий дата и время",
            source.contains("DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT,"),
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