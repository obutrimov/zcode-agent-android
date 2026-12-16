package ru.obutrimov.zcodeagent.notify

import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class NotificationKindByIdTest {

    @Before
    fun installVendorTables() {
        VendorNotificationResources.install()
    }

    /** Ключи таблицы переводов страницы, попадающие в заголовок уведомления, и тип события. */
    private val idKinds = mapOf(
        "notification.completed" to NotificationKind.TASK_DONE,
        "offPeak.notify.completed.title" to NotificationKind.TASK_DONE,
        "notification.error" to NotificationKind.TASK_FAILED,
        "offPeak.notify.failed.title" to NotificationKind.TASK_FAILED,
        "notification.inputRequired" to NotificationKind.NEEDS_INPUT,
        "notification.permissionRequired" to NotificationKind.NEEDS_INPUT,
        "notification.planApprovalRequired" to NotificationKind.NEEDS_INPUT,
        "plugin.discovery.confirmTitle" to NotificationKind.ATTENTION,
    )

    @Test
    fun everyVendorIdGivesItsKind() {
        assertEquals("таблица спецификации содержит 8 id", 8, idKinds.size)
        for ((id, kind) in idKinds) {
            // Строки нет в таблице страницы: заголовок побайтно равен ключу, по нему тип не узнать.
            // Запись в таблице обязательна: без неё любой id дал бы ATTENTION по умолчанию, и проверка стала бы пустой.
            assertEquals("id «$id»", kind, NotificationTitles.ID_KINDS[id])
            assertEquals("id «$id»", kind, classifyNotification(id, id))
        }
    }

    @Test
    fun newLocaleTitlesClassifyByTitleAndId() {
        // Заголовки локалей, добавленных в 4.2.0, узнаются и по заголовку: таблица в ресурсах держит все десять.
        val newLocaleTitles = listOf(
            "Görev tamamlandı" to "notification.completed",
            "Se necesita tu respuesta" to "notification.inputRequired",
            "Sua confirmação é necessária" to "notification.permissionRequired",
            "Error en la tarea en tiempo inactivo" to "offPeak.notify.failed.title",
            "Plan onay bekliyor" to "notification.planApprovalRequired",
        )
        for ((title, id) in newLocaleTitles) {
            assertEquals("заголовок «$title»", idKinds.getValue(id), classifyNotification(title))
            assertEquals("id «$id»", idKinds.getValue(id), classifyNotification(id, title))
        }
    }

    @Test
    fun knownIdWinsThenTitleThenAttention() {
        // Известный id важнее заголовка, даже знакомого или пустого.
        assertEquals(NotificationKind.TASK_DONE, classifyNotification("notification.completed", "Task error occurred"))
        assertEquals(NotificationKind.TASK_FAILED, classifyNotification("notification.error", "Task completed"))
        assertEquals(NotificationKind.NEEDS_INPUT, classifyNotification("notification.inputRequired", "Task completed"))
        assertEquals(NotificationKind.TASK_DONE, classifyNotification("notification.completed", ""))
        // Незнакомого id нет в таблице: тип даёт заголовок, а незнакомый заголовок даёт ATTENTION.
        val byTitle = mapOf(
            "Task completed" to NotificationKind.TASK_DONE,
            "Task error occurred" to NotificationKind.TASK_FAILED,
            "Your response is needed" to NotificationKind.NEEDS_INPUT,
            "Görev tamamlandı" to NotificationKind.TASK_DONE,
            "Соединение восстановлено" to NotificationKind.ATTENTION,
            "" to NotificationKind.ATTENTION,
        )
        for (id in listOf<String?>(null, "notification.somethingNew")) {
            for ((title, kind) in byTitle) {
                assertEquals("id «$id», заголовок «$title»", kind, classifyNotification(id, title))
            }
        }
    }
}
