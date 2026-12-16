package ru.obutrimov.zcodeagent.notify

import ru.obutrimov.zcodeagent.chat.ActiveChat

/** Пределы развёрнутого уведомления сессии: заголовки проектов и строки чатов. */
const val MAX_SESSION_PROJECTS = 4
const val MAX_SESSION_CHATS = 10

/** Строка развёрнутого уведомления сессии: заголовок проекта или чат. */
sealed interface SessionRow {
    /** Заголовок проекта; пустого имени здесь нет — подпись «Задачи» подставляет сборщик. */
    data class Project(val name: String) : SessionRow

    /** Чат; [chat] сохраняет состояние и признак закрепления. */
    data class Chat(val chat: ActiveChat) : SessionRow
}

/**
 * Строки развёрнутого уведомления: [totals] — строка чисел, [rows] — заголовки проектов и чаты в порядке
 * `ChatState.active`, [more] — сколько чатов не поместилось («и ещё N»).
 */
data class SessionRows(
    val totals: String?,
    val rows: List<SessionRow>,
    val more: Int,
) {
    /** Чаты строк в порядке показа. */
    val chats: List<ActiveChat> get() = rows.mapNotNull { (it as? SessionRow.Chat)?.chat }

    /** Заголовки проектов в порядке показа; группа без имени заголовка не имеет. */
    val projects: List<SessionRow.Project> get() = rows.filterIsInstance<SessionRow.Project>()

    /** Сколько чатов показано строками. */
    val shown: Int get() = chats.size
}

/**
 * Собирает строки развёрнутого уведомления: [totals] — строка чисел, [chats] — список активных чатов в порядке
 * страницы, [counted] — активные плюс требующие внимания, [outsideLabel] — подпись чатов вне проектов.
 * [maxProjects] заголовков проектов и [maxChats] строк чатов — пределы разметки; не поместившиеся даёт [SessionRows.more].
 *
 * Порядок — порядок [chats]: проекты группируются по первому появлению, чаты внутри проекта сохраняют его. Проект
 * без имени (`project == null`) заголовка не имеет и стоит последним, чаты вне проектов (пустое имя) — под
 * [outsideLabel].
 */
fun sessionRows(
    totals: String?,
    chats: List<ActiveChat>,
    counted: Int,
    outsideLabel: () -> String,
    maxChats: Int = MAX_SESSION_CHATS,
    maxProjects: Int = MAX_SESSION_PROJECTS,
): SessionRows? {
    if (totals == null) return null
    val groups = LinkedHashMap<String?, MutableList<ActiveChat>>()
    for (chat in chats) groups.getOrPut(chat.project) { mutableListOf() } += chat
    // Проект без имени — без заголовка и последним, как в дереве списков.
    val unnamed = groups.remove(null).orEmpty()
    val rows = mutableListOf<SessionRow>()
    var projectsShown = 0
    var chatsShown = 0
    val chatLimit = maxChats.coerceAtLeast(0)
    val projectLimit = maxProjects.coerceAtLeast(0)

    fun addGroup(project: String?, items: List<ActiveChat>) {
        if (chatsShown >= chatLimit) return
        if (project != null && projectsShown >= projectLimit) return
        val kept = items.take(chatLimit - chatsShown)
        if (project != null) {
            rows += SessionRow.Project(if (project.isEmpty()) outsideLabel() else project)
            projectsShown++
        }
        kept.forEach { rows += SessionRow.Chat(it) }
        chatsShown += kept.size
    }

    for ((project, items) in groups) addGroup(project, items)
    addGroup(null, unnamed)
    return SessionRows(totals, rows, more = (counted - chatsShown).coerceAtLeast(0))
}

/**
 * Тот же сборщик с числами уведомления [numbers].
 */
fun sessionRows(
    totals: String?,
    chats: List<ActiveChat>,
    numbers: SessionNumbers,
    outsideLabel: () -> String,
    maxChats: Int = MAX_SESSION_CHATS,
    maxProjects: Int = MAX_SESSION_PROJECTS,
): SessionRows? = sessionRows(
    totals,
    chats,
    numbers.active + numbers.attention,
    outsideLabel,
    maxChats,
    maxProjects,
)

