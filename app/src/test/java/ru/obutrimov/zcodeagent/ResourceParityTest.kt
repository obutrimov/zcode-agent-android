package ru.obutrimov.zcodeagent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Document
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Парность ресурсов: каждый переводимый string/plurals русской базы имеет английский перевод,
 * лишних английских имён нет. Файлы читаются из дерева — ресурсы приложения в JVM-тесте недоступны.
 */
class ResourceParityTest {

    @Test
    fun stringAndPluralNamesMatch() {
        val base = resourceNames("values/strings.xml", "values/strings_notify.xml")
        val english = resourceNames("values-en/strings.xml", "values-en/strings_notify.xml")
        val missing = base - english
        val extra = english - base

        assertTrue(
            "нет английского перевода (${missing.size}): ${missing.sorted()}",
            missing.isEmpty(),
        )
        assertTrue(
            "лишние английские имена (${extra.size}): ${extra.sorted()}",
            extra.isEmpty(),
        )
    }

    @Test
    fun appNameIsTranslatableFalseAndNotTranslated() {
        val app = stringElement(resFile("values/strings.xml"), "app_name")

        assertTrue("app_name должен быть в values", app != null)
        assertEquals("app_name не переводится", "false", app!!.getAttribute("translatable"))
        assertTrue(
            "app_name не копируется в values-en",
            !resFile("values-en/strings.xml").readText().contains("name=\"app_name\""),
        )
    }

    @Test
    fun englishPluralsUseOneAndOther() {
        val plurals = listOf("values-en/strings.xml", "values-en/strings_notify.xml")
            .flatMap { pluralElements(resFile(it)) }

        assertTrue("в values-en должны быть plurals", plurals.isNotEmpty())
        for (plural in plurals) {
            val quantities = (0 until plural.childNodes.length)
                .mapNotNull { plural.childNodes.item(it) as? Element }
                .filter { it.tagName == "item" }
                .map { it.getAttribute("quantity") }
                .toSet()

            assertEquals(
                "формы ${plural.getAttribute("name")}",
                setOf("one", "other"),
                quantities,
            )
        }
    }

    /** Имена переводимых string и plurals; translatable="false" не требует перевода. */
    private fun resourceNames(vararg paths: String): Set<String> {
        val names = sortedSetOf<String>()
        for (path in paths) {
            val document = document(resFile(path))
            for (tag in listOf("string", "plurals")) {
                val nodes = document.getElementsByTagName(tag)
                for (index in 0 until nodes.length) {
                    val element = nodes.item(index) as Element
                    if (element.getAttribute("translatable") == "false") continue
                    names += element.getAttribute("name")
                }
            }
        }
        return names
    }

    private fun stringElement(file: File, name: String): Element? {
        val nodes = document(file).getElementsByTagName("string")
        return (0 until nodes.length)
            .map { nodes.item(it) as Element }
            .firstOrNull { it.getAttribute("name") == name }
    }

    private fun pluralElements(file: File): List<Element> {
        val nodes = document(file).getElementsByTagName("plurals")
        return (0 until nodes.length).map { nodes.item(it) as Element }
    }

    private fun document(file: File): Document {
        assertTrue("нет файла ${file.path}", file.isFile)
        return DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
    }

    private fun resFile(relative: String): File = File(resDir(), relative)

    /** Каталог ресурсов ищется от рабочего каталога теста вверх: модуль или корень репозитория. */
    private fun resDir(): File {
        var dir = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (true) {
            for (candidate in listOf(File(dir, "src/main/res"), File(dir, "app/src/main/res"))) {
                if (File(candidate, "values/strings.xml").isFile) return candidate
            }
            dir = dir.parentFile ?: error("res не найден от ${System.getProperty("user.dir")}")
        }
    }
}