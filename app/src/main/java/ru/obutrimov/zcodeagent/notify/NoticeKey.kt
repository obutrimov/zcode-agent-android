package ru.obutrimov.zcodeagent.notify

import ru.obutrimov.zcodeagent.chat.ChatRef
import ru.obutrimov.zcodeagent.web.OpenTaskRequest

private const val MAX_TITLE_LENGTH = 256

// Пробелы — как в normTitle шима (JS \s; набор сверен исполнением в node): кроме ASCII неразрывные пробелы,
// разделители юникода, математический пробел (U+205F) и BOM; \s в Java без флагов знает только ASCII.
private val SPACES = Regex("[\\s\\u00A0\\u1680\\u2000-\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000\\uFEFF]+")

/**
 * Связь уведомления о событии с чатом — тег уведомления в системе: его читают activeNotifications после гибели
 * процесса, когда памяти процесса уже нет. По идентификатору сессии вернее, по названию — когда шим его не прислал
 * (индекс не живой, одноимённые чаты); без того и другого связи нет — общее «Требует внимания».
 */
sealed interface NoticeKey {
    data class Session(val id: String) : NoticeKey
    data class Title(val title: String) : NoticeKey

    /** Тег показанного уведомления: часть его идентичности в системе наряду с номером. */
    fun tag(): String = when (this) {
        is Session -> "sid:$id"
        is Title -> "title:$title"
    }

    companion object {
        fun of(sessionId: String?, taskTitle: String?): NoticeKey? = when {
            sessionId != null -> Session(sessionId)
            !taskTitle.isNullOrBlank() -> Title(sameTitle(taskTitle))
            else -> null
        }

        /** Тег показанного уведомления обратно в ключ; без тега, с чужим префиксом и с пустой частью — null. */
        fun fromTag(tag: String?): NoticeKey? = when {
            tag == null -> null
            tag.startsWith("sid:") -> tag.substring(4).takeIf { it.isNotEmpty() }?.let(::Session)
            tag.startsWith("title:") -> tag.substring(6).takeIf { it.isNotEmpty() }?.let(::Title)
            else -> null
        }
    }
}

/**
 * Название к сравнимому виду: пробелы сведены к одному — строка списка даёт текст с едиными пробелами, текст
 * уведомления — название сессии как есть; длина — до [MAX_TITLE_LENGTH], как в cutTask шима, без половины
 * суррогатной пары.
 */
internal fun sameTitle(title: String): String {
    val unified = title.replace(SPACES, " ").trim()
    if (unified.length <= MAX_TITLE_LENGTH) return unified
    val cut = unified.substring(0, MAX_TITLE_LENGTH)
    return if (cut.last().isHighSurrogate()) cut.dropLast(1) else cut
}

/**
 * Исполнен ли запрос из уведомления: страница показывает чат, которого он просит, — по названию. Запрос без
 * названия (открывается единственный ожидающий чат) не исполняет ни один показанный чат: восстановленный на
 * миг чат от того, который откроет шим, приложение отличить не может — снятие ждёт ухода из приложения.
 */
fun OpenTaskRequest.fulfilledBy(current: ChatRef?): Boolean =
    current != null && taskTitle != null && sameTitle(taskTitle) == sameTitle(current.title)

/** Ключ соответствует чату [ref] только своим полем: по идентификатору — идентификатору, по названию — названию. */
fun NoticeKey.matches(ref: ChatRef): Boolean = when (this) {
    is NoticeKey.Session -> id == ref.id
    is NoticeKey.Title -> title == sameTitle(ref.title)
}

/**
 * Чат, чьи уведомления снимаются: только при приложении на переднем плане (восстановление без окна чат не
 * показывало), без запроса на открытие чата из уведомления ([openingFromNotice]: чат на экране — не тот, на который
 * нажали) и когда чат известен.
 */
fun clearTarget(appActive: Boolean, openingFromNotice: Boolean, current: ChatRef?): ChatRef? =
    if (appActive && !openingFromNotice && current != null) current else null
