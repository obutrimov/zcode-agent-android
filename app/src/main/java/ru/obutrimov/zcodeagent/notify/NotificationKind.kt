package ru.obutrimov.zcodeagent.notify

/** Тип события — чата или потери соединения — и соответствующий ему канал уведомлений. */
enum class NotificationKind(val channelId: String) {
    TASK_DONE("task_done"),
    TASK_FAILED("task_failed"),
    NEEDS_INPUT("needs_input"),
    ATTENTION("attention"),
    LINK_LOST("link_lost"),
}

/** Тип события по заголовку уведомления страницы; незнакомый или пустой заголовок даёт ATTENTION. */
fun classifyNotification(title: String): NotificationKind =
    NotificationTitles.TITLE_KINDS[title] ?: NotificationKind.ATTENTION

/** Тип события по id сообщения страницы; без id или с незнакомым id — по заголовку, дальше ATTENTION. */
fun classifyNotification(id: String?, title: String): NotificationKind =
    NotificationTitles.ID_KINDS[id] ?: classifyNotification(title)

/**
 * Название задачи из шима — для завершённых, упавших и ожидающих ответа чатов: по нему нажатие открывает тот же чат
 * со страницы списка.
 * Без названия от шима — из текста «Задача: {title}», но только для завершённых и упавших: тело вопроса префикс не несёт.
 */
fun taskTitleOf(kind: NotificationKind, body: String, taskTitle: String? = null): String? {
    if (kind == NotificationKind.ATTENTION) return null
    if (taskTitle != null) return taskTitle
    if (kind == NotificationKind.NEEDS_INPUT) return null
    val prefix = NotificationTitles.BODY_PREFIXES.firstOrNull { body.startsWith(it) } ?: return null
    return body.removePrefix(prefix).trim().ifEmpty { null }
}

/** Текст уведомления незнакомого типа: заголовок и, если есть, текст страницы. */
fun attentionBody(title: String, body: String): String =
    if (body.isEmpty()) title else "$title\n$body"
