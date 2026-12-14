package ru.obutrimov.zcodeagent.chat

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatStateTest {

    private val alpha = ChatRef("k-a", "Альфа")

    @After
    fun resetState() {
        ChatState.reset()
    }

    @Test
    fun resetClearsPageAndHistory() {
        ChatState.onChat(true, alpha)
        ChatState.onChat(false, null)

        ChatState.reset()
        ChatState.onChat(true, ChatRef("k-b", "Бета"))

        assertNull("история прежней сессии пережила отключение", ChatState.header.value.previous)
    }

    @Test
    fun listPageKeepsHistory() {
        ChatState.onChat(true, alpha)
        ChatState.onChat(false, null)

        ChatState.onChat(true, ChatRef("k-b", "Бета"))

        assertEquals(alpha, ChatState.header.value.previous)
    }

    @Test
    fun activeChatsFollowThePage() {
        val running = listOf(ActiveChat("sess-a", "Альфа", StatusKind.RUNNING))
        ChatState.onStatuses(running)
        assertEquals(running, ChatState.active.value)
        // Следующий список заменяет прежний целиком: чат, окончивший работу, не остаётся.
        ChatState.onStatuses(emptyList())
        assertEquals(emptyList<ActiveChat>(), ChatState.active.value)
    }

    @Test
    fun resetClearsActiveChats() {
        ChatState.onStatuses(listOf(ActiveChat("sess-a", "Альфа", StatusKind.RUNNING)))
        ChatState.reset()
        assertEquals(emptyList<ActiveChat>(), ChatState.active.value)
    }

    @Test
    fun titleReportRenamesCurrentAndHistoryWithProject() {
        ChatState.onChat(true, alpha)
        ChatState.onChat(false, null)
        ChatState.onChat(true, ChatRef("k-b", "Бета"))

        // Отчёт с именем проекта меняет запись истории; список слежения получает новое название и имя проекта.
        assertTrue(ChatState.applyTitle(ChatRef("k-a", "Альфа", "sess-a", "Проект"), "Альфа новая"))

        val renamed = ChatRef("k-a", "Альфа новая", "sess-a", "Проект")
        assertEquals(renamed, ChatState.header.value.previous)
        assertEquals(listOf(ChatRef("k-b", "Бета"), renamed), ChatState.watched.value)
    }

    @Test
    fun titleReportRenamesCurrentChatWithProject() {
        ChatState.onChat(true, alpha)

        assertTrue(ChatState.applyTitle(ChatRef("k-a", "Альфа", "sess-a", "Проект"), "Альфа новая"))
        assertEquals(ChatRef("k-a", "Альфа новая", "sess-a", "Проект"), ChatState.header.value.current)
        assertEquals(listOf(ChatRef("k-a", "Альфа новая", "sess-a", "Проект")), ChatState.watched.value)
    }

    @Test
    fun titleReportWithoutProjectKeepsStoredOne() {
        ChatState.onChat(true, ChatRef("k-a", "Альфа", "sess-a", "Проект"))

        // Дерево проекта не знает: отчёт без имени меняет название и оставляет сохранённое имя проекта.
        assertTrue(ChatState.applyTitle(ChatRef("k-a", "Альфа", "sess-a"), "Альфа новая"))
        assertEquals(ChatRef("k-a", "Альфа новая", "sess-a", "Проект"), ChatState.header.value.current)
    }

    @Test
    fun titleReportOfUnknownChatChangesNothing() {
        ChatState.onChat(true, alpha)

        assertFalse(ChatState.applyTitle(ChatRef("k-z", "Дзета", "sess-z", "Проект"), "Иное"))
        assertEquals(alpha, ChatState.header.value.current)
        assertEquals(listOf(alpha), ChatState.watched.value)
    }

    @Test
    fun chatWithoutProjectKeepsTheOneKnownToRecords() {
        ChatState.onChat(true, ChatRef("k-a", "Альфа", "sess-a", "Проект"))
        ChatState.onChat(false, null)

        // Сообщение чата называет тот же чат без проекта (дерево задачи не знает): известное имя остаётся у
        // текущего чата и у записи истории.
        ChatState.onChat(true, ChatRef("k-a", "Альфа"))
        assertEquals(ChatRef("k-a", "Альфа", null, "Проект"), ChatState.header.value.current)
        ChatState.onChat(true, ChatRef("k-c", "Гамма", "sess-c"))
        assertEquals(ChatRef("k-a", "Альфа", null, "Проект"), ChatState.header.value.previous)
    }
}
