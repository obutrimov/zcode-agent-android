package ru.obutrimov.zcodeagent.notify

import org.junit.Assert.assertEquals
import org.w3c.dom.Document
import org.w3c.dom.Element
import ru.obutrimov.zcodeagent.R
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** Таблицы уведомлений страницы вендора, прочитанные из файла ресурсов. */
class VendorTables(
    val taskDone: List<String>,
    val taskFailed: List<String>,
    val needsInput: List<String>,
    val bodyPrefixes: List<String>,
)

/**
 * Читает таблицы уведомлений страницы вендора из `res/values/vendor_notification.xml` в дереве источников:
 * в JVM-тесте ресурсов приложения нет. Файл читается как платформа: текст элемента в кавычках берётся без кавычек.
 */
object VendorNotificationResources {

    private const val FILE = "src/main/res/values/vendor_notification.xml"

    /** Идентификатор массива и его имя в файле — в порядке чтения приложением. */
    val ARRAYS = listOf(
        R.array.vendor_titles_task_done to "vendor_titles_task_done",
        R.array.vendor_titles_task_failed to "vendor_titles_task_failed",
        R.array.vendor_titles_needs_input to "vendor_titles_needs_input",
        R.array.vendor_body_prefixes to "vendor_body_prefixes",
    )

    /** Файл ищется от рабочего каталога теста вверх по дереву: модуль или корень репозитория. */
    private fun file(): File =
        generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
            .take(5)
            .map { File(it, FILE) }
            .firstOrNull { it.isFile }
            ?: throw AssertionError("нет файла $FILE в дереве источников")

    /** Разобранный файл ресурсов. */
    fun document(): Document =
        DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file())

    /** Элемент `string-array` по имени массива. */
    fun array(name: String): Element {
        val nodes = document().getElementsByTagName("string-array")
        val found = (0 until nodes.length).map { nodes.item(it) as Element }
            .filter { it.getAttribute("name") == name }
        assertEquals("массивов с именем $name в файле", 1, found.size)
        return found.single()
    }

    /** Строки массива — как их отдаёт платформа. */
    fun items(name: String): List<String> {
        val nodes = array(name).getElementsByTagName("item")
        return (0 until nodes.length).map { index ->
            val text = (nodes.item(index) as Element).textContent.trim()
            if (text.length >= 2 && text.startsWith("\"") && text.endsWith("\"")) {
                text.substring(1, text.length - 1)
            } else {
                text
            }
        }
    }

    /** Таблицы из файла. */
    fun tables(): VendorTables = VendorTables(
        taskDone = items("vendor_titles_task_done"),
        taskFailed = items("vendor_titles_task_failed"),
        needsInput = items("vendor_titles_needs_input"),
        bodyPrefixes = items("vendor_body_prefixes"),
    )

    /** Читает массивы файла по идентификаторам ресурсов — так приложение читает ресурсы. */
    fun arrays(): (Int) -> Array<String> {
        val byId = ARRAYS.associate { (id, name) -> id to items(name).toTypedArray() }
        return { id -> byId[id] ?: error("неизвестный массив $id") }
    }

    /** Ставит таблицы файла в [NotificationTitles]. */
    fun install() {
        val tables = tables()
        NotificationTitles.install(tables.taskDone, tables.taskFailed, tables.needsInput, tables.bodyPrefixes)
    }
}