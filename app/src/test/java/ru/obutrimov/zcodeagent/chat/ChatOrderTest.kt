package ru.obutrimov.zcodeagent.chat

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatOrderTest {

    @After
    fun resetHolder() {
        ChatOrder.reset()
    }

    @Test
    fun appliesRanksAndPins() {
        val items = listOf(
            ChatOrderEntry("sess-a", 0),
            ChatOrderEntry("sess-b", 3, pinned = true),
        )

        ChatOrder.onOrder(items, setOf("sess-a", "sess-b"))

        assertEquals(
            mapOf(
                "sess-a" to ChatOrderEntry("sess-a", 0),
                "sess-b" to ChatOrderEntry("sess-b", 3, pinned = true),
            ),
            ChatOrder.state.value,
        )
    }

    @Test
    fun nextOrderReplacesPrevious() {
        ChatOrder.onOrder(listOf(ChatOrderEntry("sess-a", 0)), setOf("sess-a"))
        ChatOrder.onOrder(listOf(ChatOrderEntry("sess-b", 1)), setOf("sess-b"))

        assertEquals(mapOf("sess-b" to ChatOrderEntry("sess-b", 1)), ChatOrder.state.value)
    }

    @Test
    fun unknownIdsAreNotStored() {
        // Сообщение могло прийти после смены списка слежения: рангов чужих чатов в держателе нет.
        ChatOrder.onOrder(
            listOf(ChatOrderEntry("sess-a", 0), ChatOrderEntry("sess-z", 1)),
            knownIds = setOf("sess-a"),
        )

        assertEquals(setOf("sess-a"), ChatOrder.state.value.keys)
        assertTrue("ранг неизвестного чата не запомнен", "sess-z" !in ChatOrder.state.value)
    }

    @Test
    fun resetClearsOrder() {
        ChatOrder.onOrder(listOf(ChatOrderEntry("sess-a", 0)), setOf("sess-a"))

        ChatOrder.reset()

        assertEquals(emptyMap<String, ChatOrderEntry>(), ChatOrder.state.value)
    }
}