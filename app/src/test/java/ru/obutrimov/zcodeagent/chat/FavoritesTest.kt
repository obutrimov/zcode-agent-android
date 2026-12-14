package ru.obutrimov.zcodeagent.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FavoritesTest {

    private val alpha = ChatRef("k-a", "Альфа")
    private val beta = ChatRef("k-b", "Бета")

    @Test
    fun addedChatIsRecentFirst() {
        val favorites = Favorites().with(alpha).with(beta)

        assertEquals(listOf(beta, alpha), favorites.chats)
        assertTrue(favorites.contains(alpha))
        assertFalse(favorites.contains(ChatRef("k-c", "Гамма")))
    }

    @Test
    fun addingAgainDoesNotDuplicate() {
        assertEquals(listOf(alpha), Favorites().with(alpha).with(alpha).chats)
    }

    @Test
    fun removedByKeyIsGone() {
        val favorites = Favorites().with(alpha).with(beta).without(alpha)

        assertEquals(listOf(beta), favorites.chats)
        assertFalse(favorites.contains(alpha))
    }

    @Test
    fun removalFallsBackToTitle() {
        val favorites = Favorites().with(ChatRef(null, "Альфа")).without(ChatRef(null, "Альфа"))

        assertTrue(favorites.chats.isEmpty())
    }

    @Test
    fun sameTitleDifferentKeysAreIndependent() {
        val first = ChatRef("k-a", "Отчёт")
        val second = ChatRef("k-b", "Отчёт")

        assertEquals(listOf(first), Favorites().with(first).without(second).chats)
    }

    @Test
    fun favoritesKeepFiftyLatestChats() {
        val refs = (1..55).map { ChatRef("k-$it", "Чат $it") }

        val favorites = refs.fold(Favorites()) { acc, ref -> acc.with(ref) }

        assertEquals(refs.takeLast(50).reversed(), favorites.chats)
    }

    @Test
    fun emptyChatIsNotAdded() {
        assertTrue(Favorites().with(ChatRef(null, "")).chats.isEmpty())
        assertTrue(Favorites().with(ChatRef(null, "  ")).chats.isEmpty())
    }

    @Test
    fun mergedKeepsBothSidesWithoutDuplicates() {
        // Нажатие до окончания чтения хранилища не затирается: сохранённое добавляется к нему.
        val local = Favorites().with(beta)
        val stored = Favorites().with(alpha).with(beta)

        assertEquals(listOf(beta, alpha), local.mergedWith(stored).chats)
    }
}
