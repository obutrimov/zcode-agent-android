package ru.obutrimov.zcodeagent.chat

/**
 * Состояние чата — код сообщения status шима, в порядке важности: ошибка, ожидание подтверждения, ожидание
 * ответа, отложенный вопрос, работа, непросмотренное завершение.
 */
enum class StatusKind(val code: String) {
    ERROR("error"),
    PERMISSION("permission"),
    INPUT("input"),
    SNOOZED("snoozed"),
    RUNNING("running"),
    UNREAD("unread");

    companion object {
        fun of(code: String): StatusKind? = entries.firstOrNull { it.code == code }
    }
}

/**
 * Чат, открытый на странице: в работе, требующий внимания или с непросмотренным завершением — элемент списка,
 * который шим читает из дерева задач страницы (все проекты и «Задачи» вне проектов).
 */
data class ActiveChat(
    val id: String,
    val title: String,
    val kind: StatusKind,
    /** Ход окончен, чат активен только фоновой работой — «в фоне»; верен только с [StatusKind.RUNNING]. */
    val background: Boolean = false,
    /** Имя проекта чата: пустое — чат вне проектов, null — дереву страницы проект не известен. */
    val project: String? = null,
    /** Задача закреплена на странице: в списке её помечает значок pin. */
    val pinned: Boolean = false,
) {

    /** Ссылка для открытия: без ключа строки — шим найдёт чат по идентификатору сессии. */
    fun toRef(): ChatRef = ChatRef(null, title, id, project)
}

/**
 * Запись чата [ref] в списке активных [items]: по идентификатору, затем по ключу строки (его хвост после `:`
 * или кода NUL — идентификатор сессии, как у обоих видов ключа), без них — по единственному совпадению
 * названия с обрезкой до 80 кодовых точек, что в списке шима.
 * Запись с ключом или идентификатором по названию не ищется: одноимённые чаты различаются только ими.
 * null — записи нет.
 */
fun activeChatFor(ref: ChatRef?, items: List<ActiveChat>): ActiveChat? {
    if (ref == null) return null
    val id = ref.sessionId()
    val hit =
        if (id != null) {
            items.firstOrNull { it.id == id }
        } else {
            // Без идентификатора — запись без ключа строки: единственное совпадение названия.
            items.filter { it.title == cutStatusTitle(ref.title) }.singleOrNull()
        }
    return hit
}

/** Состояние чата [ref] по списку активных [items] — состояние его записи; null — состояния нет. */
fun statusFor(ref: ChatRef?, items: List<ActiveChat>): StatusKind? = activeChatFor(ref, items)?.kind

/** Первые [limit] кодовых точек — так режет шим (Array.from): суррогатная пара на границе не разрывается. */
internal fun String.cutToPoints(limit: Int): String {
    var end = 0
    var points = 0
    while (end < length && points < limit) {
        end += if (this[end].isHighSurrogate() && end + 1 < length && this[end + 1].isLowSurrogate()) 2 else 1
        points++
    }
    return substring(0, end)
}

/** Название записи тем же обрезкой, что в списке шима: до 80 кодовых точек. */
internal fun cutStatusTitle(title: String): String = title.cutToPoints(STATUS_TITLE_POINTS)

/** Предел названия в списке активных чатов — тот же, что `MAX_STATUS_TITLE` шима; тест текста шима их сверяет. */
internal const val STATUS_TITLE_POINTS = 80

/**
 * Состояние клетки в начале строки списка: текущему чату — телефон, а при известном состоянии и его миниатюра
 * ([Active.status]); прочему чату — его состояние; null — пусто.
 */
sealed interface RowStatus {
    /** Текущий чат: телефон; [status] — состояние его записи в списке активных, null — состояния нет. */
    data class Active(val status: Status?) : RowStatus

    data class Status(val kind: StatusKind, val background: Boolean = false) : RowStatus
}

/**
 * Состояние клетки строки: текущему чату — телефон вместе с состоянием его записи в списке активных [items],
 * прочему чату — состояние записи; чату без записи — пустая клетка.
 */
fun rowStatusOf(ref: ChatRef?, current: ChatRef?, items: List<ActiveChat>): RowStatus? {
    // Состояние текущего чата — из его записи в списке активных: вид и признак фоновой работы.
    val status = activeChatFor(ref, items)?.let { RowStatus.Status(it.kind, it.background) }
    return if (ref != null && ref.sameAs(current)) RowStatus.Active(status) else status
}
