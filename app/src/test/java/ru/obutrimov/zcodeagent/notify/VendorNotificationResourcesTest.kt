package ru.obutrimov.zcodeagent.notify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import ru.obutrimov.zcodeagent.R

/**
 * Таблицы уведомлений страницы вендора лежат в ресурсах и попадают в приложение целиком: файл — не тексты
 * интерфейса, а значения для сверки с заголовками страницы, побайтно равные её переводам в десяти локалях.
 */
class VendorNotificationResourcesTest {

    @Before
    fun installVendorTables() {
        VendorNotificationResources.install()
    }

    @Test
    fun tablesComeFromTheGivenArrays() {
        val sentinel = "Служебный заголовок теста"
        NotificationTitles.install { id ->
            if (id == R.array.vendor_titles_task_done) arrayOf(sentinel) else emptyArray()
        }
        assertEquals(NotificationKind.TASK_DONE, classifyNotification(sentinel))
        // Прежние таблицы заменены: заголовка из прежней таблицы и префиксов больше нет.
        assertEquals(NotificationKind.ATTENTION, classifyNotification("Task completed"))
        assertTrue(NotificationTitles.BODY_PREFIXES.isEmpty())
    }

    @Test
    fun installReadsEveryArrayOnce() {
        val requested = mutableListOf<Int>()
        NotificationTitles.install { id ->
            requested += id
            emptyArray()
        }
        assertEquals(
            "идентификаторы массивов в порядке чтения",
            VendorNotificationResources.ARRAYS.map { it.first },
            requested,
        )
    }

    @Test
    fun arraysHoldEveryVendorTitle() {
        assertEquals("завершённые задачи", 20, VendorNotificationResources.items("vendor_titles_task_done").size)
        assertEquals("упавшие задачи", 20, VendorNotificationResources.items("vendor_titles_task_failed").size)
        assertEquals("вопросы", 30, VendorNotificationResources.items("vendor_titles_needs_input").size)
        assertEquals("префиксы", 10, VendorNotificationResources.items("vendor_body_prefixes").size)
        assertEquals("заголовков в таблице", 70, NotificationTitles.TITLE_KINDS.size)
    }

    @Test
    fun everyArrayTitleClassifiesToItsKind() {
        for ((name, kind) in mapOf(
            "vendor_titles_task_done" to NotificationKind.TASK_DONE,
            "vendor_titles_task_failed" to NotificationKind.TASK_FAILED,
            "vendor_titles_needs_input" to NotificationKind.NEEDS_INPUT,
        )) {
            for (title in VendorNotificationResources.items(name)) {
                assertEquals("заголовок «$title»", kind, classifyNotification(title))
            }
        }
    }

    @Test
    fun noTitleServesTwoKinds() {
        val titles = VendorNotificationResources.ARRAYS
            .map { it.second }
            .filter { it != "vendor_body_prefixes" }
            .flatMap(VendorNotificationResources::items)
        assertEquals("заголовки без повторов", titles.size, titles.distinct().size)
    }

    @Test
    fun bodyPrefixesAreVerbatim() {
        assertEquals(
            listOf(
                "任务：",
                "Task: ",
                "タスク: ",
                "Задача: ",
                "작업: ",
                "Tarea: ",
                "Tarefa: ",
                "Tugas: ",
                "टास्क: ",
                "Görev: ",
            ),
            NotificationTitles.BODY_PREFIXES,
        )
        for (prefix in NotificationTitles.BODY_PREFIXES) {
            assertEquals("префикс «$prefix»", "Отчёт", taskTitleOf(NotificationKind.TASK_DONE, prefix + "Отчёт"))
        }
    }

    @Test
    fun arraysAreNotTranslatable() {
        for ((_, name) in VendorNotificationResources.ARRAYS) {
            assertEquals("массив $name", "false", VendorNotificationResources.array(name).getAttribute("translatable"))
        }
    }
}