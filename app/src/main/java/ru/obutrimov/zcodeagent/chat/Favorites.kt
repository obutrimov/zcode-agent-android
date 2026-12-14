package ru.obutrimov.zcodeagent.chat

/** Избранные чаты: недавние сверху, не более [MAX_SIZE]. */
class Favorites(private val entries: List<ChatRef> = emptyList()) {

    val chats: List<ChatRef>
        get() = entries

    fun contains(ref: ChatRef): Boolean = entries.any { it.sameAs(ref) }

    /** Повторное добавление не дублирует запись. */
    fun with(ref: ChatRef): Favorites {
        if ((ref.key == null && ref.title.isBlank()) || contains(ref)) return this
        return Favorites((listOf(ref) + entries).take(MAX_SIZE))
    }

    fun without(ref: ChatRef): Favorites = Favorites(entries.filterNot { it.sameAs(ref) })

    /** Объединение двух списков: свои записи раньше, чужие добавляются в конец, повторы не дублируются. */
    fun mergedWith(other: Favorites): Favorites =
        Favorites(chats + other.chats.filter { ref -> chats.none { it.sameAs(ref) } }.take(MAX_SIZE))

    companion object {
        const val MAX_SIZE = 50
    }
}
