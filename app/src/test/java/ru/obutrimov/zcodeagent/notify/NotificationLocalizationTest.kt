package ru.obutrimov.zcodeagent.notify

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Структурные инварианты локализации уведомлений: Android в JVM не поднимается,
 * поэтому язык ресурсов, переименование каналов и обновление службы проверяются по исходникам.
 */
class NotificationLocalizationTest {

    @Test
    fun eventNotifierUsesLocalizedContext() {
        val source = source("src/main/java/ru/obutrimov/zcodeagent/notify/EventNotifier.kt")

        assertTrue("тексты события — на языке приложения", source.contains("localizedContext("))
        assertTrue("язык берётся из настроек процесса", source.contains("SessionSettings.current"))
    }

    @Test
    fun sessionNotificationUsesLocalizedContext() {
        val source = source("src/main/java/ru/obutrimov/zcodeagent/notify/SessionNotification.kt")

        assertTrue("тексты сессии — на языке приложения", source.contains("localizedContext("))
        assertTrue("язык берётся из настроек процесса", source.contains("SessionSettings.current"))
    }

    @Test
    fun eventChannelsRenameChannels() {
        val source = source("src/main/java/ru/obutrimov/zcodeagent/notify/EventChannels.kt")

        assertTrue("есть переименование каналов", source.contains("fun renameChannels("))
        assertTrue("имена каналов — на языке приложения", source.contains("localizedContext("))
    }

    @Test
    fun mainActivityRenamesChannelsNextToSound() {
        val source = source("src/main/java/ru/obutrimov/zcodeagent/MainActivity.kt")

        assertTrue(
            "смена языка пересоздаёт каналы событий",
            source.contains("EventChannels.renameChannels("),
        )
    }

    @Test
    fun sessionServiceRefreshesOnLanguageChange() {
        val source = source("src/main/java/ru/obutrimov/zcodeagent/service/SessionService.kt")

        assertTrue("служба следит за языком уведомления", source.contains("appLanguage"))
        assertTrue(
            "служба получает смену конфигурации",
            source.contains("override fun onConfigurationChanged("),
        )
        val configHook = source
            .substringAfter("override fun onConfigurationChanged", "")
            .substringBefore("override fun onStartCommand", "")
        assertTrue("хук конфигурации применяет язык", configHook.contains("applyLanguage()"))
        assertTrue(
            "сравнение идёт по эффективному тегу, а не только по настройке",
            source.contains("appLocaleTag(") && source.contains("postedLocaleTag"),
        )
        assertTrue(
            "имена каналов событий обновляются и без живой Activity",
            source.contains("EventChannels.renameChannels("),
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