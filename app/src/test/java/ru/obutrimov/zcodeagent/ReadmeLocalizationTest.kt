package ru.obutrimov.zcodeagent

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * docs/publish/README.md — источник корневого README ветки public: полные английская и русская версии,
 * без дублей и устаревших планов. JVM-тест читает файл из дерева.
 */
class ReadmeLocalizationTest {

    private val text: String by lazy { readme().readText() }

    @Test
    fun hasFullEnglishAndRussianVersions() {
        assertTrue("английская версия: возможности", text.contains("## Features"))
        assertTrue("русская версия: возможности", text.contains("## Возможности"))
        assertTrue("английская версия: установка", text.contains("## Installation"))
        assertTrue("русская версия: установка", text.contains("## Установка"))
        assertTrue(
            "английская версия: ограничения",
            text.contains("## Known limitations") || text.contains("## Limitations"),
        )
        assertTrue("русская версия: ограничения", text.contains("## Известные ограничения"))

        val englishIntro = text.indexOf("Unofficial Android app")
        val russianIntro = text.indexOf("Неофициальное приложение для Android")
        assertTrue(
            "английское введение — до раздела возможностей",
            englishIntro in 0 until text.indexOf("## Features"),
        )
        assertTrue(
            "русское введение — до раздела возможностей",
            russianIntro in 0 until text.indexOf("## Возможности"),
        )
    }

    @Test
    fun languageSelectionIsDescribedInBothVersions() {
        val (english, russian) = versions()

        assertTrue("в английской версии описан выбор языка", english.contains("language", ignoreCase = true))
        assertTrue(
            "в английской версии есть системный язык",
            english.contains("system", ignoreCase = true),
        )
        assertTrue("в русской версии описан выбор языка", russian.contains("язык", ignoreCase = true))
        assertTrue("в русской версии есть «Как в системе»", russian.contains("Как в системе"))
    }

    @Test
    fun implementedFeaturesAreInBothVersions() {
        val (english, russian) = versions()
        val englishTerms = listOf(
            "referenc", // отсылки к чатам
            "auto-approv", // автоодобрение
            "tree", // дерево чатов
            "artifact", // артефакты
            "screenshot", // скрытие окна на снимках
            "attach", // прикрепление файлов
            "telemetry", // блокировка телеметрии
            "connection", // единое уведомление о соединении
            "language", // выбор языка
        )
        val russianTerms = listOf(
            "отсыл",
            "автоодобр",
            "дерев",
            "артефакт",
            "снимок",
            "прикреп",
            "телеметри",
            "соединени",
            "язык",
        )

        for (term in englishTerms) {
            assertTrue("в английской версии нет «$term»", english.contains(term, ignoreCase = true))
        }
        for (term in russianTerms) {
            assertTrue("в русской версии нет «$term»", russian.contains(term, ignoreCase = true))
        }
        assertTrue(
            "миниатюра состояния — в английской версии",
            english.contains("miniature", ignoreCase = true) || english.contains("thumbnail", ignoreCase = true),
        )
        assertTrue("миниатюра состояния — в русской версии", russian.contains("миниатюр", ignoreCase = true))
    }

    @Test
    fun plannedContainsOnlyUnfinishedWork() {
        val (english, russian) = versions()
        val englishPlanned = section(english, "Planned")
        val russianPlanned = section(russian, "Запланирован")

        assertTrue("скачивание файлов — в английском плане", englishPlanned.contains("download", ignoreCase = true))
        assertTrue("голосовые сообщения — в английском плане", englishPlanned.contains("voice", ignoreCase = true))
        assertTrue("публичный релиз 1.1.0 — в английском плане", englishPlanned.contains("1.1.0"))
        assertTrue("скачивание файлов — в русском плане", russianPlanned.contains("скачиван", ignoreCase = true))
        assertTrue("голосовые сообщения — в русском плане", russianPlanned.contains("голосовые", ignoreCase = true))
        assertTrue("публичный релиз 1.1.0 — в русском плане", russianPlanned.contains("1.1.0"))

        val englishDone = listOf(
            "telemetry", "auto-approv", "artifact", "miniature", "thumbnail",
            "screenshot", "referenc", "chat tree", "language", "attach",
        )
        val russianDone = listOf(
            "телеметри", "автоодобр", "артефакт", "миниатюр", "снимок",
            "отсыл", "дерев", "язык", "прикреп",
        )
        for (term in englishDone) {
            assertFalse("сделанное «$term» осталось в английском плане", englishPlanned.contains(term, ignoreCase = true))
        }
        for (term in russianDone) {
            assertFalse("сделанное «$term» осталось в русском плане", russianPlanned.contains(term, ignoreCase = true))
        }
    }

    @Test
    fun noDuplicateLines() {
        val duplicates = versionParts().flatMap { duplicateLines(it) }.toSet()

        assertTrue("дубли строк: $duplicates", duplicates.isEmpty())
    }

    /** Повторы внутри одной языковой версии; одинаковые команды в разных версиях дублями не считаются. */
    private fun duplicateLines(source: String): Set<String> =
        source.lines()
            .map { it.trim() }
            .filter {
                it.isNotEmpty() &&
                    !it.startsWith("#") &&
                    !it.startsWith("```") &&
                    it.any(Char::isLetter)
            }
            .groupingBy { it }
            .eachCount()
            .filterValues { it > 1 }
            .keys

    /** Две языковые версии; если их ещё нет — весь файл как одна часть, чтобы дубли были видны. */
    private fun versionParts(): List<String> {
        val english = text.indexOf("**English**")
        val russian = text.indexOf("**Русский**")
        if (english < 0 || russian < 0) return listOf(text)
        return if (english < russian) {
            listOf(text.substring(0, russian), text.substring(russian))
        } else {
            listOf(text.substring(0, english), text.substring(english))
        }
    }

    /** Две языковые версии — непрерывные половины файла от языковых меток; порядок может быть любым. */
    private fun versions(): Pair<String, String> {
        val english = text.indexOf("**English**")
        val russian = text.indexOf("**Русский**")
        assertTrue("нет английской версии", english >= 0)
        assertTrue("нет русской версии", russian >= 0)
        if (english < 0 || russian < 0) return "" to ""
        return if (english < russian) {
            text.substring(english, russian) to text.substring(russian)
        } else {
            text.substring(russian, english) to text.substring(english)
        }
    }

    /** Раздел `## <heading>` до следующего заголовка того же уровня. */
    private fun section(source: String, heading: String): String {
        val lines = source.lines()
        val start = lines.indexOfFirst { it.startsWith("## ") && it.contains(heading, ignoreCase = true) }
        assertTrue("нет раздела «$heading»", start >= 0)
        if (start < 0) return ""
        val end = (start + 1 until lines.size).firstOrNull { lines[it].startsWith("## ") } ?: lines.size
        return lines.subList(start, end).joinToString("\n")
    }

    private fun readme(): File {
        // В дереве разработки источник — docs/publish/README.md, в снимке public — корневой README.md.
        val relatives = listOf("docs/publish/README.md", "README.md")
        var dir = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (true) {
            for (relative in relatives) {
                val candidate = File(dir, relative)
                if (candidate.isFile) return candidate
            }
            dir = dir.parentFile ?: break
        }
        val fallback = File(relatives.first())
        assertTrue("нет README от ${System.getProperty("user.dir")}", fallback.isFile)
        return fallback
    }
}