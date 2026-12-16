package ru.obutrimov.zcodeagent.web

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Обвязка выбора файлов: WebView, лаунчер и Activity в JVM-тестах не поднимаются
 * (раздел 6 спецификации), поэтому форму вызова держат проверки исходников —
 * как для остальной обвязки в проекте.
 */
class FileChooserWiringTest {

    @Test
    fun onShowFileChooserRejectsForeignView() {
        assertTrue(
            "чужой view не принимается",
            chromeSource.contains("if (view !is WebView) return false"),
        )
    }

    @Test
    fun onShowFileChooserAcceptsRequest() {
        assertTrue(
            "запрос уходит в Activity, а колбэк принят",
            chromeSource.contains(
                "onFileChooser(filePathCallback, fileChooserParams)\n        return true",
            ),
        )
    }

    @Test
    fun parallelChooserCancelsNewCallback() {
        assertTrue(
            "занятый выбор отменяет новый запрос",
            mainSource.contains("if (!FileChooser.tryOffer(callback))"),
        )
        assertTrue(
            "новый колбэк получает отмену и событие cancelled",
            mainSource.contains(
                "callback.onReceiveValue(null)\n" +
                    "            Diag.event(\"file_chooser\", mapOf(\"result\" to \"cancelled\", \"count\" to 0))",
            ),
        )
    }

    private val chromeSource: String by lazy {
        source("src/main/java/ru/obutrimov/zcodeagent/web/ZcodeWebChromeClient.kt")
    }

    private val mainSource: String by lazy {
        source("src/main/java/ru/obutrimov/zcodeagent/MainActivity.kt")
    }

    /** Исходник: каталог тестов — app/, но user.dir бывает и корнем репозитория. */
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