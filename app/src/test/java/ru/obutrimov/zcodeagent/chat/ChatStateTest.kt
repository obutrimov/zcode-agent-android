package ru.obutrimov.zcodeagent.chat

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ChatStateTest {

    private val alpha = ChatRef("k-a", "Альфа")

    @Before
    fun clearReferences() {
        // Держатель красной фазы не очищается в reset: каждый тест начинает с пустого списка.
        ChatState.onRefs(emptyList())
    }

    @After
    fun resetState() {
        ChatState.reset()
    }

    @After
    fun clearReferencesAfter() {
        // Красная фаза не очищает держатель в reset: не оставляем кандидатов следующим тестам.
        ChatState.onRefs(emptyList())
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
    fun activeChatsKeepPageOrderAndPin() {
        // Порядок задаёт шим: приложение не сортирует список по важности состояния.
        val items = listOf(
            ActiveChat("sess-a", "Альфа", StatusKind.RUNNING, pinned = true),
            ActiveChat("sess-b", "Бета", StatusKind.ERROR),
        )

        ChatState.onStatuses(items)

        assertEquals(items, ChatState.active.value)
        assertTrue("признак закрепления потерян", ChatState.active.value.first().pinned)
    }

    @Test
    fun activeTreeKeepsPinFromStatus() {
        val pinned = ActiveChat("sess-a", "Альфа", StatusKind.RUNNING, project = "Проект", pinned = true)
        ChatState.onStatuses(listOf(pinned))

        val rows = chatTree(
            ChatState.active.value.map { it.toChatTreeItem() },
            orders = emptyMap(),
            pinnedGlobal = false,
        )

        val item = rows.filterIsInstance<ChatTreeRow.Item>().singleOrNull()
        assertEquals("Альфа", item?.chat?.title)
        assertTrue("закрепление из status не дошло до строки дерева", item?.pinned == true)
    }

    @Test
    fun resetClearsActiveChats() {
        ChatState.onStatuses(listOf(ActiveChat("sess-a", "Альфа", StatusKind.RUNNING)))
        ChatState.reset()
        assertEquals(emptyList<ActiveChat>(), ChatState.active.value)
    }

    @Test
    fun referencesFollowShim() {
        val refs = listOf(
            ChatRef(null, "Альфа", "sess-a", "Проект"),
            ChatRef(null, "Бета", "sess-b"),
        )

        ChatState.onRefs(refs)
        assertEquals(refs, ChatState.references.value)

        // Следующий список заменяет прежний целиком.
        ChatState.onRefs(emptyList())
        assertEquals(emptyList<ChatRef>(), ChatState.references.value)
    }

    @Test
    fun clearRefsEmptiesCandidates() {
        ChatState.onRefs(listOf(ChatRef(null, "Альфа", "sess-a", "Проект")))
        assertEquals(
            "кандидаты не записаны",
            listOf(ChatRef(null, "Альфа", "sess-a", "Проект")),
            ChatState.references.value,
        )

        ChatState.clearRefs()

        assertEquals("кандидаты пережили закрытие диалога", emptyList<ChatRef>(), ChatState.references.value)
    }

    @Test
    fun resetClearsReferences() {
        ChatState.onRefs(listOf(ChatRef(null, "Альфа", "sess-a", "Проект")))
        assertEquals(
            "кандидаты не записаны",
            listOf(ChatRef(null, "Альфа", "sess-a", "Проект")),
            ChatState.references.value,
        )

        ChatState.reset()

        assertEquals("кандидаты пережили конец сессии", emptyList<ChatRef>(), ChatState.references.value)
    }

    @Test
    fun projectsFollowThePage() {
        val projects = listOf(PageProject("local::proj-main", "Проект"), PageProject("", "Задачи"))
        ChatState.onProjects(projects)
        assertEquals(projects, ChatState.projects.value)
        // Следующий список заменяет прежний целиком: проект, пропавший из дерева, не остаётся.
        ChatState.onProjects(listOf(PageProject("local::site", "Сайт")))
        assertEquals(listOf(PageProject("local::site", "Сайт")), ChatState.projects.value)
    }

    @Test
    fun resetClearsProjects() {
        ChatState.onProjects(listOf(PageProject("local::proj-main", "Проект")))
        ChatState.reset()
        assertEquals(emptyList<PageProject>(), ChatState.projects.value)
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
