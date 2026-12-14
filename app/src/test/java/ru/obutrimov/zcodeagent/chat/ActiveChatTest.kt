package ru.obutrimov.zcodeagent.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ActiveChatTest {

    private val running = ActiveChat("sess-a", "Альфа", StatusKind.RUNNING)
    private val error = ActiveChat("sess-b", "Бета", StatusKind.ERROR)
    private val unread = ActiveChat("sess-c", "Альфа", StatusKind.UNREAD)
    private val items = listOf(running, error, unread)

    @Test
    fun statusIsFoundBySessionId() {
        assertEquals(StatusKind.RUNNING, statusFor(ChatRef(null, "Старое название", "sess-a"), items))
        // Идентификатор вернее названия: записи с ним нет — состояния нет, даже при совпавшем названии.
        assertNull(statusFor(ChatRef("/old:sess-z", "Альфа", "sess-z"), items))
    }

    @Test
    fun keyTailNamesTheSession() {
        // Оба вида ключа строки кончаются идентификатором: незакодированный и кодированный с NUL (в атрибуте — %00).
        assertEquals(StatusKind.RUNNING, statusFor(ChatRef("/ws:sess-a", "Альфа"), items))
        assertEquals(StatusKind.RUNNING, statusFor(ChatRef("%2Fws%00sess-a", "Альфа"), items))
    }

    @Test
    fun recordWithKeyIsNotFoundByTitle() {
        assertNull(statusFor(ChatRef("/gone:sess-z", "Альфа"), items))
    }

    @Test
    fun recordWithoutKeyIsFoundByUniqueTitle() {
        assertEquals(StatusKind.ERROR, statusFor(ChatRef(null, "Бета"), items))
        // Одноимённых чатов два: без идентификатора и ключа чат не узнаётся.
        assertNull(statusFor(ChatRef(null, "Альфа"), items))
        assertNull(statusFor(null, items))
    }

    @Test
    fun codeNamesOneKind() {
        assertEquals(StatusKind.SNOOZED, StatusKind.of("snoozed"))
        assertNull(StatusKind.of("done"))
    }

    @Test
    fun longTitleIsFoundWithTheListCut() {
        // Список приходит с названиями до 80 кодовых точек: запись без идентификатора и ключа сравнивается с той же обрезкой.
        val long = "я".repeat(120)
        assertEquals(StatusKind.INPUT, statusFor(ChatRef(null, long), listOf(ActiveChat("sess-a", long.take(80), StatusKind.INPUT))))
    }

    @Test
    fun statusTitleCutKeepsSurrogatePairs() {
        // Суррогатная пара на границе не разрезается, как в шиме: 79 букв и значок целиком.
        assertEquals("я".repeat(79) + "\uD83D\uDE00", cutStatusTitle("я".repeat(79) + "\uD83D\uDE00" + "хвост"))
        assertEquals("Отчёт", cutStatusTitle("Отчёт"))
    }

    @Test
    fun refOpensTheChatById() {
        // Ключа строки у чата из индекса нет: шим найдёт его по идентификатору сессии.
        assertEquals(ChatRef(null, "Альфа", "sess-a"), running.toRef())
    }

    @Test
    fun rowStatusFollowsTheList() {
        val current = ChatRef("/ws:sess-a", "Альфа", "sess-a")
        // Активному чату — телефон, какое бы состояние у него ни было.
        assertEquals(RowStatus.Active, rowStatusOf(running.toRef(), current, items))
        assertEquals(RowStatus.Status(StatusKind.ERROR), rowStatusOf(error.toRef(), current, items))
        // Чат без состояния — пустая клетка; закрытый раньше чат — обычная строка.
        assertNull(rowStatusOf(ChatRef(null, "Готово"), current, items))
        assertNull(rowStatusOf(null, current, items))
        assertEquals(RowStatus.Status(StatusKind.ERROR), rowStatusOf(error.toRef(), null, items))
        // Чат «в фоне»: то же состояние работы, с признаком фоновой работы — знак спиннеру не вращаться.
        val busy = ActiveChat("sess-d", "Сборка", StatusKind.RUNNING, background = true)
        assertEquals(
            RowStatus.Status(StatusKind.RUNNING, background = true),
            rowStatusOf(busy.toRef(), current, listOf(busy)),
        )
    }

    @Test
    fun refCarriesProject() {
        // Имя проекта переходит в ссылку — строка списка подпишет чат; пустое — чат вне проектов.
        val named = ActiveChat("sess-a", "Альфа", StatusKind.RUNNING, project = "Проект")
        assertEquals(ChatRef(null, "Альфа", "sess-a", "Проект"), named.toRef())
        val outside = ActiveChat("sess-a", "Альфа", StatusKind.RUNNING, project = "")
        assertEquals(ChatRef(null, "Альфа", "sess-a", ""), outside.toRef())
    }
}
