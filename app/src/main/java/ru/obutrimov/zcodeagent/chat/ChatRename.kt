package ru.obutrimov.zcodeagent.chat

/** Предел списка слежения шима: избранное, недавние и текущий чаты приложения в него умещаются. */
const val MAX_WATCHED_CHATS = 64

/** Итог отчёта шима о названии: три держателя после замены; [renamed] — отчёт нашёл запись. */
data class RenamedChats(
    val favorites: Favorites,
    val history: ChatHistory,
    val current: ChatRef?,
    val renamed: Boolean,
)

/**
 * Названия известных чатов следуют индексу сессий: запись, оказавшаяся чатом отчёта, получает название и
 * идентификатор отчёта, её ключ и место сохраняются. Имя проекта запись берёт из отчёта, когда оно там есть
 * (пустое — чат вне проектов); отчёт без имени оставляет сохранённое. Чужой отчёт ничего не меняет: держатели
 * остаются те же.
 */
fun renameChat(
    report: ChatRef,
    title: String,
    favorites: Favorites,
    history: ChatHistory,
    currentChat: ChatRef?,
): RenamedChats {
    fun renamed(ref: ChatRef): ChatRef? = if (ref.isReported(report)) ChatRef(ref.key, title, report.id, report.project ?: ref.project) else null
    val nextFavorites = favorites.chats.map { renamed(it) ?: it }
    val nextHistory = history.chats.map { renamed(it) ?: it }
    val nextCurrent = currentChat?.let { renamed(it) ?: it }
    return RenamedChats(
        favorites = if (nextFavorites == favorites.chats) favorites else Favorites(nextFavorites),
        history = if (nextHistory == history.chats) history else ChatHistory(nextHistory),
        current = nextCurrent,
        renamed = nextFavorites != favorites.chats || nextHistory != history.chats || nextCurrent != currentChat,
    )
}

/**
 * Запись — тот же чат, что в отчёте: по идентификатору, затем по ключу, а без ключей у обоих — по названию.
 * Запись с ключом отчётом без ключа не узнаётся: её ключ не выдумывается.
 */
private fun ChatRef.isReported(report: ChatRef): Boolean = when {
    report.id != null && id != null -> report.id == id
    report.key != null && key != null -> report.key == key
    report.key == null && key == null -> title == report.title
    else -> false
}

/**
 * Список слежения — избранное, затем недавние, затем текущий чат: без повторов, не более [MAX_WATCHED_CHATS].
 */
fun watchedChats(favorites: Favorites, history: ChatHistory, current: ChatRef?): List<ChatRef> =
    (favorites.chats + history.chats + listOfNotNull(current)).fold(emptyList<ChatRef>()) { kept, ref ->
        if (kept.size >= MAX_WATCHED_CHATS || kept.any { it.sameAs(ref) }) kept else kept + ref
    }

/**
 * Запись сообщения чата без имени проекта берёт его у того же чата из известных записей — неизвестный проект не
 * затирает известный. Чат узнаётся как в отчёте о названии; проект в записи (в том числе пустой — чат вне
 * проектов) остаётся её собственным.
 */
internal fun ChatRef.withKnownProject(known: List<ChatRef>): ChatRef {
    if (project != null) return this
    val stored = known.firstOrNull { it.project != null && it.isReported(this) } ?: return this
    return ChatRef(key, title, id, stored.project)
}
