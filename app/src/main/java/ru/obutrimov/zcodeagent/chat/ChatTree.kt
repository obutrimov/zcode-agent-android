package ru.obutrimov.zcodeagent.chat

/**
 * Чат строки дерева — общий вид активного чата и записи избранного: ключ строки [key] (у активного его нет),
 * идентификатор сессии [id], название [title], имя проекта [project] (пустое — чат вне проектов, null — проект
 * неизвестен), состояние [kind] с признаком фоновой работы [background] и закрепление [pinned], когда они известны.
 */
data class ChatTreeItem(
    val id: String?,
    val key: String?,
    val title: String,
    val project: String?,
    val kind: StatusKind? = null,
    val background: Boolean = false,
    /** Задача закреплена на странице: строка дерева помечается значком pin и без ранга из `ChatOrder`. */
    val pinned: Boolean = false,
) {
    /** Ссылка для открытия чата: ключ строки, название, идентификатор сессии и проект. */
    fun toRef(): ChatRef = ChatRef(key, title, id, project)
}

/** Активный чат в общем виде дерева: признак закрепления приходит сообщением `status`. */
fun ActiveChat.toChatTreeItem(): ChatTreeItem =
    ChatTreeItem(
        id = id,
        key = null,
        title = title,
        project = project,
        kind = kind,
        background = background,
        pinned = pinned,
    )

/**
 * Запись избранного в общем виде дерева; состояние, когда оно известно, даёт список активных чатов,
 * [pinned] — сообщение `order`, когда чат входит в список слежения.
 */
fun ChatRef.toChatTreeItem(
    kind: StatusKind? = null,
    background: Boolean = false,
    pinned: Boolean = false,
): ChatTreeItem =
    ChatTreeItem(
        id = id,
        key = key,
        title = title,
        project = project,
        kind = kind,
        background = background,
        pinned = pinned,
    )

/**
 * Строка дерева чатов: заголовок проекта [Project] (пустое имя — «Задачи»), общий раздел закреплённых
 * [Pinned] (вид B) и чат [Item]. Проект без имени заголовка не имеет: его чаты стоят последними.
 */
sealed interface ChatTreeRow {
    /** Заголовок проекта; [name] пуст — чат вне проектов, подпись «Задачи» подставляет интерфейс. */
    data class Project(val name: String) : ChatTreeRow

    /** Общий раздел закреплённых чатов — первый в виде B. */
    data object Pinned : ChatTreeRow

    /** Чат; [pinned] — закреплённый, в конце строки рисуется значок pin. */
    data class Item(val chat: ChatTreeItem, val pinned: Boolean) : ChatTreeRow
}

/**
 * Строки дерева чатов в порядке страницы: ранги [orders] приходят сообщением `order` шима. Проект — заголовок,
 * чаты под ним по рангу; порядок проектов — по наименьшему рангу группы. Проект без имени ([ChatTreeItem.project]
 * равен null) — группой без заголовка последней; пустое имя — заголовок «Задачи».
 *
 * Вид A ([pinnedGlobal] выключен): закреплённые чаты стоят первыми внутри своего проекта — их ранг из общего
 * раздела страницы меньше остальных. Вид B ([pinnedGlobal] включён): первая группа [ChatTreeRow.Pinned] со всеми
 * закреплёнными чатами по рангу, затем проекты только с незакреплёнными чатами.
 *
 * Записи без ранга (избранное, которого нет в дереве) стоят после известных в прежнем порядке — устойчиво.
 */
fun chatTree(
    chats: List<ChatTreeItem>,
    orders: Map<String, ChatOrderEntry>,
    pinnedGlobal: Boolean,
): List<ChatTreeRow> {
    if (chats.isEmpty()) return emptyList()
    val ranked = chats.mapIndexed { index, chat ->
        RankedChat(chat, chat.rankId()?.let { orders[it] }, index)
    }
    val rows = mutableListOf<ChatTreeRow>()
    if (pinnedGlobal) {
        val pinned = ranked.filter { it.pinned }.sortedWith(rankOrder)
        if (pinned.isNotEmpty()) {
            rows += ChatTreeRow.Pinned
            pinned.forEach { rows += ChatTreeRow.Item(it.chat, pinned = true) }
        }
        rows += projectRows(ranked.filter { !it.pinned })
    } else {
        rows += projectRows(ranked)
    }
    return rows
}

/** Чат с его записью порядка и исходным местом — для устойчивой сортировки без ранга. */
private data class RankedChat(val chat: ChatTreeItem, val entry: ChatOrderEntry?, val index: Int) {
    /** Закрепление приходит сообщением `status` у активного чата и сообщением `order` у избранного. */
    val pinned: Boolean get() = chat.pinned || entry?.pinned == true
}

/** Проект с чатами и местом первого появления — группы без ранга сохраняют прежний порядок. */
private data class ChatGroup(val name: String, val chats: List<RankedChat>, val index: Int)

/** Сначала известные ранги по возрастанию, затем записи без ранга — устойчиво. */
private val rankOrder = Comparator<RankedChat> { a, b ->
    val aRank = a.entry?.rank
    val bRank = b.entry?.rank
    when {
        aRank != null && bRank != null ->
            if (aRank != bRank) aRank.compareTo(bRank) else a.index.compareTo(b.index)
        aRank != null -> -1
        bRank != null -> 1
        else -> a.index.compareTo(b.index)
    }
}

/** Идентификатор для поиска ранга: сессия записи, иначе хвост ключа строки. */
private fun ChatTreeItem.rankId(): String? = ChatRef(key, title, id, project).sessionId()

/**
 * Группы проектов: заголовок и чаты по рангу; порядок групп — по наименьшему рангу, группы без ранга — после
 * известных в прежнем порядке. Проект без имени (null) — без заголовка, последней.
 */
private fun projectRows(items: List<RankedChat>): List<ChatTreeRow> {
    if (items.isEmpty()) return emptyList()
    val groups = items.groupBy { it.chat.project }
    val unnamed = groups[null].orEmpty()
    val ordered = groups.entries
        .filter { it.key != null }
        .mapIndexed { index, entry -> ChatGroup(entry.key.orEmpty(), entry.value, index) }
        .sortedWith(
            compareBy<ChatGroup> { group ->
                group.chats.mapNotNull { it.entry?.rank }.minOrNull() ?: Int.MAX_VALUE
            }.thenBy { it.index },
        )
    val rows = mutableListOf<ChatTreeRow>()
    for (group in ordered) {
        rows += ChatTreeRow.Project(group.name)
        group.chats.sortedWith(rankOrder).forEach { rows += ChatTreeRow.Item(it.chat, it.pinned) }
    }
    // Проект без имени — группой без заголовка последней, даже когда его ранг меньше.
    unnamed.sortedWith(rankOrder).forEach { rows += ChatTreeRow.Item(it.chat, it.pinned) }
    return rows
}