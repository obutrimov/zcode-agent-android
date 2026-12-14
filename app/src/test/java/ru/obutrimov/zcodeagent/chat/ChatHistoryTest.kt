package ru.obutrimov.zcodeagent.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChatHistoryTest {

    private val alpha = ChatRef("k-a", "Альфа")
    private val beta = ChatRef("k-b", "Бета")

    @Test
    fun previousIsChatOpenedBeforeCurrent() {
        val history = ChatHistory().pushed(alpha).pushed(beta)

        assertEquals(listOf(beta, alpha), history.chats)
        assertEquals(alpha, history.previous)
    }

    @Test
    fun sameChatTwiceInRowIsNotDuplicated() {
        val history = ChatHistory().pushed(alpha).pushed(alpha)

        assertEquals(listOf(alpha), history.chats)
        assertNull(history.previous)
    }

    @Test
    fun backAndForthKeepsBothChats() {
        // Из А в Б и обратно: предыдущий снова А, затем снова Б.
        val history = ChatHistory().pushed(alpha).pushed(beta).pushed(alpha).pushed(beta)

        assertEquals(listOf(beta, alpha, beta, alpha), history.chats)
        assertEquals(alpha, history.previous)
    }

    @Test
    fun renamedChatRefreshesTitle() {
        val history = ChatHistory().pushed(alpha).pushed(alpha.copy(title = "Альфа 2"))

        assertEquals(listOf(ChatRef("k-a", "Альфа 2")), history.chats)
    }

    @Test
    fun sameTitleDifferentKeysAreDifferentChats() {
        val first = ChatRef("k-a", "Отчёт")
        val second = ChatRef("k-b", "Отчёт")

        assertEquals(first, ChatHistory().pushed(first).pushed(second).previous)
    }

    @Test
    fun chatsWithoutKeyCompareByTitle() {
        // Ключ той же строки приходит позже: запись обновляется им.
        val history = ChatHistory().pushed(ChatRef(null, "Альфа")).pushed(ChatRef("k-a", "Альфа"))

        assertEquals(listOf(ChatRef("k-a", "Альфа")), history.chats)
    }

    @Test
    fun historyKeepsTenLatestChats() {
        val refs = (1..12).map { ChatRef("k-$it", "Чат $it") }

        val history = refs.fold(ChatHistory()) { acc, ref -> acc.pushed(ref) }

        assertEquals(refs.takeLast(10).reversed(), history.chats)
        assertEquals(refs[10], history.previous)
    }

    @Test
    fun emptyRefIsNotPushed() {
        assertEquals(emptyList<ChatRef>(), ChatHistory().pushed(ChatRef(null, "")).chats)
        assertEquals(emptyList<ChatRef>(), ChatHistory().pushed(ChatRef(null, "  ")).chats)
    }
}
