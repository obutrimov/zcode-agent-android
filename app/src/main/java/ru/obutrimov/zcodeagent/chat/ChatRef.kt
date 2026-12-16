package ru.obutrimov.zcodeagent.chat

/** Предел имени проекта чата в кодовых точках — тот же, что в шиме (сверяется тестом текста шима). */
internal const val MAX_PROJECT_LENGTH = 128

/**
 * Чат, известный приложению: ключ строки списка, если шим его знает, название и идентификатор сессии.
 * Ключ — значение атрибута data-task-item-key строки (двух видов: незакодированный и кодированный); названия могут
 * повторяться. Идентификатор сессии не меняется при переименовании: по нему чат узнаётся вернее всего.
 * [project] — имя проекта чата: пустое — чат вне проектов (подпись берётся из ресурса приложения), null — неизвестно.
 */
data class ChatRef(val key: String?, val title: String, val id: String? = null, val project: String? = null) {

    /** Одинаковы ли два чата: по идентификатору, если он есть у обоих, затем по ключу, иначе по названию. */
    fun sameAs(other: ChatRef?): Boolean = when {
        other == null -> false
        id != null && other.id != null -> id == other.id
        key != null && other.key != null -> key == other.key
        else -> title == other.title
    }
}

/**
 * Идентификатор сессии чата: поле [ChatRef.id], иначе хвост ключа строки после последнего `:` или кода NUL
 * (в кодированном ключе — `%00`). Пустой результат — идентификатора нет.
 */
internal fun ChatRef.sessionId(): String? {
    id?.takeIf { it.isNotEmpty() }?.let { return it }
    val tail = key
        ?.substringAfterLast(':')
        ?.substringAfterLast("%00")
        ?.substringAfterLast(0.toChar())
        ?.takeIf { it.isNotEmpty() }
    return tail
}
