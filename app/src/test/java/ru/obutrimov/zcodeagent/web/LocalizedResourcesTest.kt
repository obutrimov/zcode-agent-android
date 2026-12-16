package ru.obutrimov.zcodeagent.web

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Структурные инварианты локализации: Compose в JVM не исполняется, поэтому подмена ресурсов
 * и обёртка Activity проверяются по исходникам.
 */
class LocalizedResourcesTest {

    @Test
    fun localizedResourcesBuildsConfigurationContext() {
        val source = source("src/main/java/ru/obutrimov/zcodeagent/web/LocalizedResources.kt")

        assertTrue(
            "язык берётся из текущей конфигурации",
            source.contains("LocalConfiguration.current"),
        )
        assertTrue(
            "ресурсы пересобираются при смене конфигурации и тега",
            source.contains("remember(configuration, tag)"),
        )
        assertTrue(
            "локаль задаётся явным списком",
            source.contains("LocaleList.forLanguageTags(tag)"),
        )
        assertTrue(
            "ресурсы создаются контекстом конфигурации",
            source.contains("createConfigurationContext"),
        )
    }

    @Test
    fun notificationContextHelperUsesAppLanguage() {
        val source = source("src/main/java/ru/obutrimov/zcodeagent/web/LocalizedResources.kt")

        assertTrue(
            "нужен некомпозабельный помощник для уведомлений",
            source.contains("fun localizedContext("),
        )
        assertTrue(
            "помощник считает тег языка приложения",
            source.contains("appLocaleTag("),
        )
    }

    @Test
    fun mainActivityProvidesLocalizedResources() {
        val source = source("src/main/java/ru/obutrimov/zcodeagent/MainActivity.kt")

        assertTrue(
            "интерфейс обёрнут в CompositionLocalProvider",
            source.contains("CompositionLocalProvider("),
        )
        assertTrue(
            "подменяется только LocalResources",
            source.contains("LocalResources provides"),
        )
        assertTrue(
            "язык берётся из настроек",
            source.contains("localizedResources(this, settings.appLanguage)"),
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