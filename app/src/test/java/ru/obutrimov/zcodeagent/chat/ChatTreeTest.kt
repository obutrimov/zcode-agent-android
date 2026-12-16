package ru.obutrimov.zcodeagent.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatTreeTest {

    private fun chat(
        id: String,
        title: String,
        project: String?,
        kind: StatusKind = StatusKind.RUNNING,
    ) = ChatTreeItem(id = id, key = null, title = title, project = project, kind = kind)

    private fun orders(vararg entries: Pair<String, Int>): Map<String, ChatOrderEntry> =
        entries.associate { (id, rank) -> id to ChatOrderEntry(id, rank) }

    private fun pinned(id: String, rank: Int) = id to ChatOrderEntry(id, rank, pinned = true)

    @Test
    fun groupsByProjectInPageOrder() {
        val chats = listOf(
            chat("sess-a", "Альфа", "Сайт"),
            chat("sess-b", "Бета", "Проект"),
            chat("sess-c", "Гамма", "Сайт"),
        )
        val orders = orders("sess-a" to 5, "sess-b" to 1, "sess-c" to 2)

        assertEquals(
            listOf(
                ChatTreeRow.Project("Проект"),
                ChatTreeRow.Item(chats[1], pinned = false),
                ChatTreeRow.Project("Сайт"),
                ChatTreeRow.Item(chats[2], pinned = false),
                ChatTreeRow.Item(chats[0], pinned = false),
            ),
            chatTree(chats, orders, pinnedGlobal = false),
        )
    }

    @Test
    fun emptyProjectNameIsTasksHeader() {
        val outside = chat("sess-a", "Заметка", "")

        val rows = chatTree(listOf(outside), orders("sess-a" to 0), pinnedGlobal = false)

        assertEquals(
            listOf(ChatTreeRow.Project(""), ChatTreeRow.Item(outside, pinned = false)),
            rows,
        )
    }

    @Test
    fun unnamedProjectIsLastWithoutHeader() {
        val unnamed = chat("sess-a", "Без проекта", null)
        val named = chat("sess-b", "Проектный", "Проект")
        val outside = chat("sess-c", "Вне проектов", "")
        val chats = listOf(unnamed, named, outside)
        val ranks = orders("sess-a" to 0, "sess-b" to 1, "sess-c" to 2)

        val rows = chatTree(chats, ranks, pinnedGlobal = false)

        assertEquals(
            listOf(
                ChatTreeRow.Project("Проект"),
                ChatTreeRow.Item(named, pinned = false),
                ChatTreeRow.Project(""),
                ChatTreeRow.Item(outside, pinned = false),
                ChatTreeRow.Item(unnamed, pinned = false),
            ),
            rows,
        )
        // Заголовка у безымянного проекта нет: после «Задач» идёт сразу его чат.
        assertTrue(
            "у безымянного проекта появился заголовок",
            rows[rows.indexOf(ChatTreeRow.Item(outside, pinned = false)) + 1] ==
                ChatTreeRow.Item(unnamed, pinned = false),
        )
    }

    @Test
    fun viewAKeepsPinnedFirstInsideOwnProject() {
        val pinnedChat = chat("sess-p", "Закреплённая", "Проект")
        val plain = chat("sess-a", "Обычная", "Проект")
        val chats = listOf(plain, pinnedChat)
        val ranks = mapOf(pinned("sess-p", 0), "sess-a" to ChatOrderEntry("sess-a", 1))

        assertEquals(
            listOf(
                ChatTreeRow.Project("Проект"),
                ChatTreeRow.Item(pinnedChat, pinned = true),
                ChatTreeRow.Item(plain, pinned = false),
            ),
            chatTree(chats, ranks, pinnedGlobal = false),
        )
    }

    @Test
    fun viewBCollectsPinnedFirstWithoutProjectRows() {
        val pinnedA = chat("sess-pa", "Закреп A", "Проект A")
        val pinnedB = chat("sess-pb", "Закреп B", "Проект B")
        val plainA = chat("sess-a", "Обычная A", "Проект A")
        val plainB = chat("sess-b", "Обычная B", "Проект B")
        val chats = listOf(plainB, pinnedA, plainA, pinnedB)
        val ranks = mapOf(
            pinned("sess-pa", 0),
            pinned("sess-pb", 1),
            "sess-a" to ChatOrderEntry("sess-a", 2),
            "sess-b" to ChatOrderEntry("sess-b", 3),
        )

        val rows = chatTree(chats, ranks, pinnedGlobal = true)

        assertEquals(
            listOf(
                ChatTreeRow.Pinned,
                ChatTreeRow.Item(pinnedA, pinned = true),
                ChatTreeRow.Item(pinnedB, pinned = true),
                ChatTreeRow.Project("Проект A"),
                ChatTreeRow.Item(plainA, pinned = false),
                ChatTreeRow.Project("Проект B"),
                ChatTreeRow.Item(plainB, pinned = false),
            ),
            rows,
        )
        // R-045: в общем разделе строка не несёт имени проекта — его не читает ни дерево, ни строка.
        assertEquals(
            listOf("Закреп A", "Закреп B"),
            rows.filterIsInstance<ChatTreeRow.Item>().take(2).map { it.chat.title },
        )
    }

    @Test
    fun entriesWithoutRankStayAfterRankedStable() {
        val first = chat("sess-u1", "Без ранга 1", "Проект")
        val ranked = chat("sess-r", "С рангом", "Проект")
        val second = chat("sess-u2", "Без ранга 2", "Проект")
        val chats = listOf(first, ranked, second)
        val ranks = orders("sess-r" to 1)

        assertEquals(
            listOf(
                ChatTreeRow.Project("Проект"),
                ChatTreeRow.Item(ranked, pinned = false),
                ChatTreeRow.Item(first, pinned = false),
                ChatTreeRow.Item(second, pinned = false),
            ),
            chatTree(chats, ranks, pinnedGlobal = false),
        )
    }

    @Test
    fun projectsOrderedByMinRankAndUnrankedGroupsLast() {
        val unranked = chat("sess-u", "Без ранга", "Позже")
        val late = chat("sess-l", "Поздний", "Поздний")
        val early = chat("sess-e", "Ранний", "Ранний")
        val chats = listOf(unranked, late, early)
        val ranks = orders("sess-l" to 5, "sess-e" to 2)

        assertEquals(
            listOf(
                ChatTreeRow.Project("Ранний"),
                ChatTreeRow.Item(early, pinned = false),
                ChatTreeRow.Project("Поздний"),
                ChatTreeRow.Item(late, pinned = false),
                ChatTreeRow.Project("Позже"),
                ChatTreeRow.Item(unranked, pinned = false),
            ),
            chatTree(chats, ranks, pinnedGlobal = false),
        )
    }

    @Test
    fun rankIsFoundBySessionIdFromRowKey() {
        val favorite = ChatRef("/ws:sess-a", "Альфа", project = "Проект").toChatTreeItem()
        val other = chat("sess-b", "Бета", "Другой")

        val rows = chatTree(
            listOf(other, favorite),
            orders("sess-a" to 0, "sess-b" to 1),
            pinnedGlobal = false,
        )

        assertEquals(
            listOf(
                ChatTreeRow.Project("Проект"),
                ChatTreeRow.Item(favorite, pinned = false),
                ChatTreeRow.Project("Другой"),
                ChatTreeRow.Item(other, pinned = false),
            ),
            rows,
        )
    }

    @Test
    fun pinnedChatFromListIsMarkedWithoutOrder() {
        val pinned = ChatTreeItem(
            id = "sess-p",
            key = null,
            title = "Закреплённая",
            project = "Проект",
            kind = StatusKind.RUNNING,
            pinned = true,
        )
        val plain = ChatTreeItem(
            id = "sess-a",
            key = null,
            title = "Обычная",
            project = "Проект",
            kind = StatusKind.RUNNING,
        )

        val rows = chatTree(listOf(pinned, plain), orders = emptyMap(), pinnedGlobal = false)

        assertEquals(
            listOf(
                ChatTreeRow.Project("Проект"),
                ChatTreeRow.Item(pinned, pinned = true),
                ChatTreeRow.Item(plain, pinned = false),
            ),
            rows,
        )
    }

    @Test
    fun activeAndFavoriteBuildSameTree() {
        val active = ActiveChat("sess-a", "Альфа", StatusKind.RUNNING, project = "Проект")
        val favorite = ChatRef(null, "Альфа", "sess-a", "Проект")
        val ranks = orders("sess-a" to 0)

        assertEquals(
            chatTree(listOf(active.toChatTreeItem()), ranks, pinnedGlobal = false),
            chatTree(listOf(favorite.toChatTreeItem(kind = StatusKind.RUNNING)), ranks, pinnedGlobal = false),
        )
    }
}