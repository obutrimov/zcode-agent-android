package ru.obutrimov.zcodeagent.notify

import ru.obutrimov.zcodeagent.R

/**
 * Таблицы уведомлений страницы вендора. Заголовки и префиксы текста «Задача: {title}» лежат в ресурсах
 * (`res/values/vendor_notification.xml`: переводы веб-клиента ZCode 4.2.0, пять локалей общие с 4.0.0; там же
 * предупреждение о переводе)
 * и читаются один раз за процесс; по ним работает запасной путь, пока шим не загрузил таблицу переводов
 * страницы. Соответствие id сообщения типу события — здесь: это ключи переводов, от локали они не зависят.
 */
object NotificationTitles {

    /** Тип события по id сообщения — ключу переводов, который шим узнал по заголовку. */
    val ID_KINDS: Map<String, NotificationKind> = mapOf(
        "notification.completed" to NotificationKind.TASK_DONE,
        "offPeak.notify.completed.title" to NotificationKind.TASK_DONE,
        "notification.error" to NotificationKind.TASK_FAILED,
        "offPeak.notify.failed.title" to NotificationKind.TASK_FAILED,
        "notification.inputRequired" to NotificationKind.NEEDS_INPUT,
        "notification.permissionRequired" to NotificationKind.NEEDS_INPUT,
        "notification.planApprovalRequired" to NotificationKind.NEEDS_INPUT,
        "plugin.discovery.confirmTitle" to NotificationKind.ATTENTION,
    )

    private var titleKinds: Map<String, NotificationKind> = emptyMap()
    private var prefixes: List<String> = emptyList()

    /** Заголовок уведомления страницы и тип события; пуст, пока таблицы не прочитаны. */
    val TITLE_KINDS: Map<String, NotificationKind>
        get() = titleKinds

    /** Префиксы текста «Задача: {title}»; пусты, пока таблицы не прочитаны. */
    val BODY_PREFIXES: List<String>
        get() = prefixes

    /** Таблицы из ресурсов приложения: [array] отдаёт строковый массив по идентификатору. */
    fun install(array: (Int) -> Array<String>) {
        install(
            taskDone = array(R.array.vendor_titles_task_done).toList(),
            taskFailed = array(R.array.vendor_titles_task_failed).toList(),
            needsInput = array(R.array.vendor_titles_needs_input).toList(),
            bodyPrefixes = array(R.array.vendor_body_prefixes).toList(),
        )
    }

    /** Таблицы по спискам заголовков и префиксов; новый вызов заменяет прежние таблицы. */
    fun install(
        taskDone: List<String>,
        taskFailed: List<String>,
        needsInput: List<String>,
        bodyPrefixes: List<String>,
    ) {
        titleKinds = taskDone.associateWith { NotificationKind.TASK_DONE } +
            taskFailed.associateWith { NotificationKind.TASK_FAILED } +
            needsInput.associateWith { NotificationKind.NEEDS_INPUT }
        prefixes = bodyPrefixes
    }
}
