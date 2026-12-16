package ru.obutrimov.zcodeagent

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Аудит зашитых строк: в исходниках приложения не остаётся кириллических строковых литералов вне шима.
 * Шим (`contract/ZcodeShim.kt`) — текст страницы вендора, он не локализуется ресурсами приложения.
 * Комментарии при разборе отбрасываются.
 */
class HardcodedStringsTest {

    @Test
    fun noCyrillicStringLiteralsOutsidePageScript() {
        val root = mainJavaDir()
        val offenders = mutableListOf<String>()
        for (file in root.walkTopDown().filter { it.isFile && it.extension == "kt" }) {
            if (file.name == "ZcodeShim.kt") continue
            val code = stripComments(file.readText())
            for (match in STRING_LITERAL.findAll(code)) {
                if (match.groupValues[1].any { Character.UnicodeBlock.of(it) == Character.UnicodeBlock.CYRILLIC }) {
                    val line = code.substring(0, match.range.first).count { it == '\n' } + 1
                    offenders += "${file.relativeTo(root).path}:$line"
                }
            }
        }

        assertTrue(
            "кириллические строковые литералы вне шима должны быть в ресурсах: ${offenders.sorted()}",
            offenders.isEmpty(),
        )
    }

    /** Убирает комментарии, сохраняя переводы строк; строки и символы не трогает. */
    private fun stripComments(text: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < text.length) {
            when {
                text.startsWith("//", i) -> {
                    val end = text.indexOf('\n', i)
                    if (end < 0) break
                    out.append('\n')
                    i = end + 1
                }
                text.startsWith("/*", i) -> {
                    val end = text.indexOf("*/", i + 2)
                    if (end < 0) break
                    for (index in i until end + 2) {
                        if (text[index] == '\n') out.append('\n')
                    }
                    i = end + 2
                }
                text.startsWith("\"\"\"", i) -> {
                    val end = text.indexOf("\"\"\"", i + 3)
                    if (end < 0) {
                        out.append(text.substring(i))
                        break
                    }
                    out.append(text.substring(i, end + 3))
                    i = end + 3
                }
                text[i] == '"' -> {
                    val start = i
                    i++
                    while (i < text.length) {
                        when {
                            text[i] == '\\' -> i += 2
                            text[i] == '"' -> {
                                i++
                                break
                            }
                            else -> i++
                        }
                    }
                    out.append(text.substring(start, minOf(i, text.length)))
                }
                text[i] == '\'' -> {
                    val start = i
                    i++
                    while (i < text.length) {
                        when {
                            text[i] == '\\' -> i += 2
                            text[i] == '\'' -> {
                                i++
                                break
                            }
                            else -> i++
                        }
                    }
                    out.append(text.substring(start, minOf(i, text.length)))
                }
                else -> {
                    out.append(text[i])
                    i++
                }
            }
        }
        return out.toString()
    }

    /** Каталог исходников ищется от рабочего каталога теста вверх: модуль или корень репозитория. */
    private fun mainJavaDir(): File {
        var dir = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (true) {
            for (candidate in listOf(File(dir, "src/main/java"), File(dir, "app/src/main/java"))) {
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile ?: error("src/main/java не найден от ${System.getProperty("user.dir")}")
        }
    }

    private companion object {
        val STRING_LITERAL = Regex("\"((?:\\\\.|[^\"\\\\])*)\"")
    }
}