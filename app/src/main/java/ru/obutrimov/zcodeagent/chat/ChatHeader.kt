package ru.obutrimov.zcodeagent.chat

/** Состояние кнопок заголовка: открыт ли чат, текущий и предыдущий чаты, избранное. */
data class ChatHeader(
    val chatOpen: Boolean = false,
    val current: ChatRef? = null,
    val previous: ChatRef? = null,
    val favorites: List<ChatRef> = emptyList(),
    val currentFavorite: Boolean = false,
)

/**
 * Кнопки заголовка по странице, текущему чату, истории и избранному: на списке и у черновика нет ни текущего,
 * ни предыдущего чата, звезда не горит.
 */
fun headerOf(chatOpen: Boolean, current: ChatRef?, history: ChatHistory, favorites: Favorites): ChatHeader {
    val shown = current.takeIf { chatOpen }
    return ChatHeader(
        chatOpen = chatOpen,
        current = shown,
        previous = history.previous.takeIf { shown != null },
        favorites = favorites.chats,
        currentFavorite = shown != null && favorites.contains(shown),
    )
}
