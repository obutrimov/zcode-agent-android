package ru.obutrimov.zcodeagent.web

import ru.obutrimov.zcodeagent.notify.EventNotifier

/**
 * Запрос на открытие чата из уведомления. [taskTitle] равен null, когда названия нет:
 * открывается единственный ожидающий чат.
 */
data class OpenTaskRequest(val taskTitle: String?)

private const val MAX_TASK_TITLE_LENGTH = 256

/**
 * Разбирает интент уведомления: чужое действие даёт null. Пустое название читается
 * как запрос к ожидающему чату, длиннее [MAX_TASK_TITLE_LENGTH] символов — обрезается.
 */
fun openTaskRequest(action: String?, rawTitle: String?): OpenTaskRequest? {
    if (action != EventNotifier.ACTION_OPEN_EVENT) return null
    val title = rawTitle?.trim()?.take(MAX_TASK_TITLE_LENGTH)
    return OpenTaskRequest(title?.takeIf { it.isNotEmpty() })
}
