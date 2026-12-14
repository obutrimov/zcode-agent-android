package ru.obutrimov.zcodeagent.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatRenameTest {

    private val alpha = ChatRef("k-a", "Альфа")
    private val beta = ChatRef("k-b", "Бета")

    @Test
    fun renameReplacesMatchingChatEverywhere() {
        val current = ChatRef("k-c", "Гамма", "sess-c")
        val renamed = renameChat(
            report = ChatRef("k-c", "Гамма", "sess-c"),
            title = "Гамма новая",
            favorites = Favorites().with(alpha).with(current),
            history = ChatHistory().pushed(beta).pushed(current),
            currentChat = current,
        )

        assertTrue(renamed.renamed)
        // Ключ и место записи сохраняются, соседние чаты не задеваются.
        assertEquals(listOf(ChatRef("k-c", "Гамма новая", "sess-c"), alpha), renamed.favorites.chats)
        assertEquals(listOf(ChatRef("k-c", "Гамма новая", "sess-c"), beta), renamed.history.chats)
        assertEquals(ChatRef("k-c", "Гамма новая", "sess-c"), renamed.current)
    }

    @Test
    fun recordWithoutIdIsRecognizedByKey() {
        val renamed = renameChat(
            report = ChatRef("k-a", "Альфа", "sess-a"),
            title = "Альфа два",
            favorites = Favorites().with(ChatRef("k-a", "Альфа")).with(beta),
            history = ChatHistory(),
            currentChat = null,
        )

        assertEquals(listOf(beta, ChatRef("k-a", "Альфа два", "sess-a")), renamed.favorites.chats)
    }

    @Test
    fun recordIsRecognizedByIdWhenKeysDiffer() {
        val renamed = renameChat(
            report = ChatRef("k-new", "Старое", "sess-z"),
            title = "Новое",
            favorites = Favorites(listOf(ChatRef(null, "Старое", "sess-z"), beta)),
            history = ChatHistory(),
            currentChat = null,
        )

        assertEquals(listOf(ChatRef(null, "Новое", "sess-z"), beta), renamed.favorites.chats)
    }

    @Test
    fun keylessReportDoesNotTouchKeyedChatOfSameTitle() {
        val favorites = Favorites(listOf(ChatRef("k-b", "Альфа"), ChatRef(null, "Альфа")))
        val renamed = renameChat(ChatRef(null, "Альфа", "sess-a"), "Альфа новая", favorites, ChatHistory(), null)

        // Отчёт без ключа узнаёт только запись без ключа: ключ записи не выдумывается.
        assertEquals(listOf(ChatRef("k-b", "Альфа"), ChatRef(null, "Альфа новая", "sess-a")), renamed.favorites.chats)
    }

    @Test
    fun foreignReportChangesNothing() {
        val favorites = Favorites().with(alpha)
        val history = ChatHistory().pushed(alpha)
        val renamed = renameChat(ChatRef("k-z", "Дзета", "sess-z"), "Иное", favorites, history, alpha)

        assertFalse(renamed.renamed)
        assertTrue(renamed.favorites === favorites && renamed.history === history)
        assertEquals(alpha, renamed.current)
    }

    @Test
    fun reportProjectReplacesStoredAndUnknownKeepsIt() {
        val stored = ChatRef("k-a", "Альфа", "sess-a", "Прежний проект")

        // Имя проекта в отчёте заменяет сохранённое — в избранном, истории и текущем чате.
        val renamed = renameChat(
            report = ChatRef("k-a", "Альфа", "sess-a", "Новый проект"),
            title = "Альфа новая",
            favorites = Favorites().with(ChatRef("k-a", "Альфа", "sess-a", "Прежний проект")),
            history = ChatHistory().pushed(stored),
            currentChat = stored,
        )

        val expected = ChatRef("k-a", "Альфа новая", "sess-a", "Новый проект")
        assertTrue(renamed.renamed)
        assertEquals(listOf(expected), renamed.favorites.chats)
        assertEquals(listOf(expected), renamed.history.chats)
        assertEquals(expected, renamed.current)
        // Пустое имя — тоже известное: чат вне проектов.
        val outside = renameChat(ChatRef("k-a", "Альфа новая", "sess-a", ""), "Альфа новая", Favorites(), ChatHistory(), expected)
        assertEquals(ChatRef("k-a", "Альфа новая", "sess-a", ""), outside.current)
        // Отчёт без имени проекта — дерево его не знает: сохранённое остаётся.
        val kept = renameChat(ChatRef("k-a", "Альфа новая", "sess-a"), "Альфа", Favorites(), ChatHistory(), expected)
        assertEquals(ChatRef("k-a", "Альфа", "sess-a", "Новый проект"), kept.current)
    }

    @Test
    fun knownProjectFillsTheRecordOfTheSameChat() {
        val stored = ChatRef("k-a", "Альфа", "sess-a", "Проект")

        // Сообщение без проекта узнаёт тот же чат по идентификатору: иное название и ключ не мешают, чужая запись
        // имени не даёт.
        val message = ChatRef("k-new", "Альфа новая", "sess-a")
        assertEquals(
            ChatRef("k-new", "Альфа новая", "sess-a", "Проект"),
            message.withKnownProject(listOf(ChatRef("k-z", "Другой", "sess-z", "Чужой"), stored)),
        )
        // Проект в записи есть — остаётся её собственный, новый или пустой (чат вне проектов).
        assertEquals(
            ChatRef("k-a", "Альфа", "sess-a", "Новый"),
            ChatRef("k-a", "Альфа", "sess-a", "Новый").withKnownProject(listOf(stored)),
        )
        assertEquals(ChatRef("k-b", "Бета", "sess-b", ""), ChatRef("k-b", "Бета", "sess-b", "").withKnownProject(listOf(stored)))
        // Идентификаторы и ключи расходятся — записи чужого чата имя не достаётся.
        assertEquals(ChatRef("k-b", "Бета", "sess-b"), ChatRef("k-b", "Бета", "sess-b").withKnownProject(listOf(stored)))
        // Запись с ключом сообщением без ключа не узнаётся — как в отчёте о названии.
        assertEquals(ChatRef(null, "Альфа"), ChatRef(null, "Альфа").withKnownProject(listOf(ChatRef("k-a", "Альфа", "sess-a", "Проект"))))
        // Без ключа и идентификатора у обоих — по названию, как отчёт о названии: узнавание одно.
        assertEquals(
            ChatRef(null, "Альфа", null, "Проект"),
            ChatRef(null, "Альфа").withKnownProject(listOf(ChatRef(null, "Альфа", null, "Проект"))),
        )
    }

    @Test
    fun watchedListsFavoritesThenHistoryThenCurrentWithoutRepeats() {
        val gamma = ChatRef("k-c", "Гамма", "sess-c")
        val favorites = Favorites().with(alpha).with(beta)
        val history = ChatHistory().pushed(alpha).pushed(gamma)

        assertEquals(listOf(beta, alpha, gamma), watchedChats(favorites, history, ChatRef("k-c", "Гамма")))
        // Текущий чат узнаётся по названию, пока у записей нет идентификаторов: повтора в списке нет.
        assertEquals(listOf(beta, alpha, gamma), watchedChats(favorites, history, ChatRef(null, "Альфа")))
    }

    @Test
    fun watchedListIsCapped() {
        val favorites = Favorites((1..60).map { ChatRef("k-$it", "Чат $it") })
        val history = (61..70).fold(ChatHistory()) { acc, at -> acc.pushed(ChatRef("k-$at", "Чат $at")) }

        // Недавние в истории идут первыми: за пределом остаются самые давние.
        val expected = (1..60).map { ChatRef("k-$it", "Чат $it") } + listOf(70, 69, 68, 67).map { ChatRef("k-$it", "Чат $it") }
        assertEquals(expected, watchedChats(favorites, history, null))
    }
}
