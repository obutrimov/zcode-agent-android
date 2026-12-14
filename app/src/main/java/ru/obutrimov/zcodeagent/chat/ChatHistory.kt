package ru.obutrimov.zcodeagent.chat

/** История открытых чатов процесса: недавние сверху, не более [MAX_SIZE]; подряд один и тот же чат не повторяется. */
class ChatHistory(private val entries: List<ChatRef> = emptyList()) {

    val chats: List<ChatRef>
        get() = entries

    /** Чат перед текущим; null — в истории только текущий или она пуста. */
    val previous: ChatRef?
        get() = entries.getOrNull(1)?.takeIf { !it.sameAs(entries.first()) }

    fun pushed(ref: ChatRef): ChatHistory {
        if (ref.key == null && ref.title.isBlank()) return this
        val current = entries.firstOrNull()
        // Тот же чат подряд не дублируется, но его название и ключ обновляются.
        if (current != null && current.sameAs(ref)) return ChatHistory(listOf(ref) + entries.drop(1))
        return ChatHistory((listOf(ref) + entries).take(MAX_SIZE))
    }

    companion object {
        const val MAX_SIZE = 10
    }
}
