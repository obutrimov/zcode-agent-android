package ru.obutrimov.zcodeagent

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Документация шага S-020: спецификация фиксирует фактическую реализацию, handoff — закрытие пункта 7.27
 * и DoD 24, AGENTS.md — инвариант локализуемости.
 */
class DocumentationLocalizationTest {

    @Test
    fun specHasImplementationSection() {
        val spec = read("docs/specs/stage-7-app-language/spec.md")

        assertTrue("раздел 13", Regex("(?m)^## 13\\.").containsMatchIn(spec))
        assertTrue("дата реализации", spec.contains("2026-12-16"))
        assertTrue(
            "число переведённых строк",
            Regex("\\d+\\s+строк\\S*|строк\\S*\\s*[:=]?\\s*\\d+").containsMatchIn(spec),
        )
        assertTrue(
            "число тестов",
            Regex("\\d+\\s+тест\\S*|тест\\S*\\s*[:=]?\\s*\\d+").containsMatchIn(spec),
        )
        assertTrue(
            "отклонения",
            spec.contains("Отклонени") || spec.contains("отклонени"),
        )
    }

    @Test
    fun handoffParagraph727IsClosed() {
        val stage7 = section(read("handoff-zcode-webview-client.md"), "## 4.", "## 5.")
        val paragraph = stage7.lines().firstOrNull { it.contains("пункт 7.27") }

        assertTrue("абзац пункта 7.27", paragraph != null)
        assertTrue(
            "дата реализации в абзаце 7.27",
            paragraph!!.contains("Реализовано 2026-12-16"),
        )
        assertFalse(
            "устаревшее «каталогов перевода нет»",
            paragraph.contains("каталогов перевода нет"),
        )
    }

    @Test
    fun handoffDod24DescribesLanguageChoice() {
        val stage7 = section(read("handoff-zcode-webview-client.md"), "## 4.", "## 5.")
        val dod = stage7.lines().firstOrNull { it.trimStart().startsWith("24.") }

        assertTrue("DoD 24", dod != null)
        assertTrue("выбор «Как в системе»", dod!!.contains("Как в системе"))
        assertTrue("выбор English", dod.contains("English"))
        assertFalse("устаревшее «без настройки»", dod.contains("без настройки"))
    }

    @Test
    fun handoffSection9MarksLocalizationDone() {
        val section9 = read("handoff-zcode-webview-client.md").substringAfter("## 9.")
        val done = section9.lines().firstOrNull {
            it.contains("пункт 7.27") && it.contains("2026-12-16")
        }

        assertTrue("в разделе 9 закрытие пункта 7.27 с датой", done != null)
        assertTrue(
            "в записи — локализация",
            done!!.contains("локализация", ignoreCase = true),
        )
    }

    /** Текст между заголовками [from] и [to]; границы не входят. */
    private fun section(text: String, from: String, to: String): String {
        val start = text.indexOf(from)
        val end = text.indexOf(to, start + from.length)
        assertTrue("нет раздела $from", start >= 0)
        assertTrue("нет раздела $to", end > start)
        if (start < 0 || end <= start) return ""
        return text.substring(start + from.length, end)
    }

    private fun read(relative: String): String {
        var dir = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (true) {
            val candidate = File(dir, relative)
            if (candidate.isFile) return candidate.readText()
            dir = dir.parentFile ?: break
        }
        val fallback = File(relative)
        if (fallback.isFile) return fallback.readText()
        // Публичный снимок не содержит закрытые docs/ и handoff: в нём эти проверки пропускаются.
        assumeTrue("нет $relative от ${System.getProperty("user.dir")}", false)
        return ""
    }
}