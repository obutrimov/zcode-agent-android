package ru.obutrimov.zcodeagent.notify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.obutrimov.zcodeagent.chat.ActiveChat
import ru.obutrimov.zcodeagent.chat.StatusKind

class SessionRowsTest {

    private var nextId = 0

    private fun chat(
        title: String,
        project: String?,
        kind: StatusKind = StatusKind.RUNNING,
        background: Boolean = false,
        pinned: Boolean = false,
    ): ActiveChat = ActiveChat(
        id = "sess_${nextId++}",
        title = title,
        kind = kind,
        background = background,
        project = project,
        pinned = pinned,
    )

    private fun build(
        totals: String? = "числа",
        chats: List<ActiveChat>,
        counted: Int = chats.size,
        maxChats: Int = MAX_SESSION_CHATS,
        maxProjects: Int = MAX_SESSION_PROJECTS,
    ): SessionRows? = sessionRows(
        totals = totals,
        chats = chats,
        counted = counted,
        outsideLabel = { "Задачи" },
        maxChats = maxChats,
        maxProjects = maxProjects,
    )

    private fun project(name: String) = SessionRow.Project(name)

    private fun row(chat: ActiveChat) = SessionRow.Chat(chat)

    @Test
    fun rowsFollowActiveOrderAndGroupProjects() {
        val error = chat("Миграция настроек", "zcode-agent-android", StatusKind.ERROR)
        val running = chat("Индексы таблицы заказов", "store-api")
        val snoozed = chat("Прокрутка названий", "zcode-agent-android", StatusKind.SNOOZED)
        val background = chat("Фоновая проверка тестов", "store-api", background = true)
        val outside = chat("Черновик разбора логов", "", StatusKind.INPUT)
        val chats = listOf(error, running, snoozed, background, outside)

        val rows = build(chats = chats)?.rows

        assertEquals(
            listOf(
                project("zcode-agent-android"),
                row(error),
                row(snoozed),
                project("store-api"),
                row(running),
                row(background),
                project("Задачи"),
                row(outside),
            ),
            rows,
        )
    }

    @Test
    fun projectsKeepFirstOccurrenceOrder() {
        val b1 = chat("B1", "beta")
        val a1 = chat("A1", "alpha")
        val b2 = chat("B2", "beta")
        val chats = listOf(b1, a1, b2)

        val rows = build(chats = chats)?.rows

        assertEquals(
            listOf(
                project("beta"),
                row(b1),
                row(b2),
                project("alpha"),
                row(a1),
            ),
            rows,
        )
    }

    @Test
    fun unnamedProjectGoesLastWithoutHeader() {
        val unnamed = chat("Без имени проекта", null)
        val named = chat("Проектный", "Проект")
        val chats = listOf(unnamed, named)

        val rows = build(chats = chats)?.rows

        assertEquals(
            listOf(
                project("Проект"),
                row(named),
                row(unnamed),
            ),
            rows,
        )
        assertTrue(
            "у безымянного проекта не должно быть заголовка",
            rows?.filterIsInstance<SessionRow.Project>()?.map { it.name } == listOf("Проект"),
        )
    }

    @Test
    fun emptyProjectUsesTasksLabel() {
        val outside = chat("Вне проектов", "")

        val rows = build(chats = listOf(outside))?.rows

        assertEquals(listOf(project("Задачи"), row(outside)), rows)
    }

    @Test
    fun chatRowKeepsStateAndPin() {
        val pinned = chat("Закреплённая", "Проект", StatusKind.PERMISSION, pinned = true)

        val rows = build(chats = listOf(pinned))?.rows

        assertEquals(listOf(project("Проект"), row(pinned)), rows)
        val shown = rows?.filterIsInstance<SessionRow.Chat>()?.singleOrNull()?.chat
        assertEquals(true, shown?.pinned)
        assertEquals(StatusKind.PERMISSION, shown?.kind)
    }

    @Test
    fun chatLimitIsTen() {
        val chats = (1..12).map { chat("Чат $it", "Проект") }

        val model = build(chats = chats)

        assertEquals(1, model?.projects?.size)
        assertEquals(10, model?.chats?.size)
        assertEquals(2, model?.more)
        assertEquals(chats.take(10), model?.chats)
    }

    @Test
    fun projectLimitIsFour() {
        val chats = (1..5).map { chat("Чат $it", "Проект $it") }

        val model = build(chats = chats)

        assertEquals(listOf("Проект 1", "Проект 2", "Проект 3", "Проект 4"), model?.projects?.map { it.name })
        assertEquals(4, model?.chats?.size)
        assertEquals(1, model?.more)
    }

    @Test
    fun chatLimitIsSharedByProjects() {
        val chats = (1..5).flatMap { project ->
            (1..4).map { chat("Чат $project-$it", "Проект $project") }
        }

        val model = build(chats = chats)

        assertEquals(10, model?.chats?.size)
        assertEquals(10, model?.more)
        // Третий проект помещается частично: заголовок его есть, дальше строк нет.
        assertEquals(
            listOf("Проект 1", "Проект 2", "Проект 3"),
            model?.projects?.map { it.name },
        )
    }

    @Test
    fun moreCountsNotShownChats() {
        val chats = (1..3).map { chat("Чат $it", "Проект") }

        val model = build(chats = chats, counted = 8)

        assertEquals(3, model?.shown)
        assertEquals(5, model?.more)
    }

    @Test
    fun moreNeverGoesBelowZero() {
        val chats = (1..3).map { chat("Чат $it", "Проект") }

        val model = build(chats = chats, counted = 1)

        assertEquals(3, model?.shown)
        assertEquals(0, model?.more)
    }

    @Test
    fun countedChatsWithoutRowsGiveMore() {
        val model = build(chats = emptyList(), counted = 3)

        assertEquals(emptyList<SessionRow>(), model?.rows)
        assertEquals(3, model?.more)
    }

    @Test
    fun numbersWithoutChatsGiveEmptyRows() {
        val model = build(chats = emptyList(), counted = 0)

        assertEquals("числа", model?.totals)
        assertEquals(emptyList<SessionRow>(), model?.rows)
        assertEquals(0, model?.more)
    }

    @Test
    fun noNumbersMeansNoModel() {
        assertNull(build(totals = null, chats = listOf(chat("Чат", "Проект"))))
    }

    @Test
    fun numbersOverloadUsesTheSameModel() {
        val chats = (1..3).map { chat("Чат $it", "Проект") }

        val model = sessionRows(
            totals = "числа",
            chats = chats,
            numbers = SessionNumbers(active = 2, attention = 4),
            outsideLabel = { "Задачи" },
        )

        assertEquals(3, model?.more)
    }
}