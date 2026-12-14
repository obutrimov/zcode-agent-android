package ru.obutrimov.zcodeagent.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatHeaderTest {

    private val alpha = ChatRef("k-a", "Альфа")
    private val beta = ChatRef("k-b", "Бета")

    @Test
    fun inChatPreviousIsEnabledOnlyWithHistory() {
        val alone = headerOf(chatOpen = true, current = alpha, history = ChatHistory().pushed(alpha), favorites = Favorites())

        assertEquals(alpha, alone.current)
        assertNull(alone.previous)

        val pair = headerOf(true, beta, ChatHistory().pushed(alpha).pushed(beta), Favorites())

        assertEquals(beta, pair.current)
        assertEquals(alpha, pair.previous)
    }

    @Test
    fun onListNoChatAndNoPrevious() {
        val header = headerOf(false, beta, ChatHistory().pushed(alpha).pushed(beta), Favorites().with(beta))

        assertFalse(header.chatOpen)
        assertNull(header.current)
        assertNull(header.previous)
        assertFalse(header.currentFavorite)
    }

    @Test
    fun draftPageHasNoCurrentChat() {
        // Черновик — страница чата без чата: звезда и предыдущий чат выключены, хотя история не пуста.
        val header = headerOf(true, null, ChatHistory().pushed(alpha), Favorites().with(alpha))

        assertTrue(header.chatOpen)
        assertNull(header.current)
        assertNull(header.previous)
        assertFalse(header.currentFavorite)
    }

    @Test
    fun starFilledOnlyForFavoriteCurrentChat() {
        val history = ChatHistory().pushed(alpha)

        assertFalse(headerOf(true, alpha, history, Favorites().with(beta)).currentFavorite)
        assertTrue(headerOf(true, alpha, history, Favorites().with(alpha)).currentFavorite)
    }

    @Test
    fun headerListsFavorites() {
        val favorites = Favorites().with(alpha).with(beta)

        assertEquals(favorites.chats, headerOf(false, null, ChatHistory(), favorites).favorites)
    }
}
