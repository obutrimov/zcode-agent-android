package ru.obutrimov.zcodeagent.notify

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Таблицы уведомлений страницы вендора читаются из ресурсов приложения на устройстве: юнит-тест читает файл
 * из дерева источников, а платформа ещё и снимает кавычки у элементов.
 */
@RunWith(AndroidJUnit4::class)
class NotificationTitlesResourcesTest {

    @Test
    fun resourcesGiveVendorTables() {
        val resources = InstrumentationRegistry.getInstrumentation().targetContext.resources
        NotificationTitles.install { id -> resources.getStringArray(id) }

        assertEquals("заголовков в таблице", 70, NotificationTitles.TITLE_KINDS.size)
        // Кавычки в файле сняты, пробел в конце префикса остался.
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
        assertEquals(NotificationKind.TASK_DONE, classifyNotification("Task completed"))
        assertEquals(NotificationKind.TASK_FAILED, classifyNotification("Ошибка задачи на время простоя"))
        assertEquals(NotificationKind.NEEDS_INPUT, classifyNotification("확인이 필요합니다"))
        // Локали, добавленные в 4.2.0.
        assertEquals(NotificationKind.TASK_DONE, classifyNotification("Tarea completada"))
        assertEquals(NotificationKind.TASK_FAILED, classifyNotification("Error en la tarea en tiempo inactivo"))
        assertEquals(NotificationKind.NEEDS_INPUT, classifyNotification("Plano aguardando aprovação"))
        assertEquals("Отчёт", taskTitleOf(NotificationKind.TASK_DONE, "Task: Отчёт"))
        assertEquals("Отчёт", taskTitleOf(NotificationKind.TASK_DONE, "टास्क: " + "Отчёт"))
    }
}