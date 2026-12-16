package ru.obutrimov.zcodeagent.notify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.obutrimov.zcodeagent.chat.ChatRef
import ru.obutrimov.zcodeagent.web.OpenTaskRequest

class NoticeKeyTest {

    private val bySession = NoticeKey.Session("sess-1")
    private val byTitle = NoticeKey.Title("Отчёт")
    private val chat = ChatRef(key = null, title = "Отчёт", id = "sess-1")

    @Test
    fun keyPrefersSessionIdThenTitle() {
        assertEquals(bySession, NoticeKey.of("sess-1", "Отчёт"))
        assertEquals(bySession, NoticeKey.of("sess-1", null))
        assertEquals(byTitle, NoticeKey.of(null, "Отчёт"))
        // Без идентификатора и названия связи нет: общее «Требует внимания».
        assertNull(NoticeKey.of(null, null))
        assertNull(NoticeKey.of(null, ""))
        assertNull(NoticeKey.of(null, "   "))
    }

    @Test
    fun tagNamesTheChatAndParsesBack() {
        assertEquals("sid:sess-1", bySession.tag())
        assertEquals("title:Отчёт", byTitle.tag())
        assertEquals(bySession, NoticeKey.fromTag("sid:sess-1"))
        assertEquals(byTitle, NoticeKey.fromTag("title:Отчёт"))
        // Двоеточие в названии — часть тега, а не граница.
        assertEquals(NoticeKey.Title("a:b"), NoticeKey.fromTag("title:a:b"))
    }

    @Test
    fun foreignTagGivesNoLink() {
        // Уведомление сессии и о потере соединения — без тега; чужой префикс и пустая часть — не связь.
        for (tag in listOf<String?>(null, "", "session", "sid", "sid:", "title:", "SID:sess-1", "title")) {
            assertNull("тег «$tag» разобран в ключ", NoticeKey.fromTag(tag))
        }
    }

    @Test
    fun sessionKeyMatchesOnlyByIdAndTitleKeyOnlyByTitle() {
        assertTrue(bySession.matches(chat))
        assertTrue(byTitle.matches(chat))
        // Ключ по идентификатору не подходит чату с тем же названием и другим идентификатором…
        assertFalse(bySession.matches(ChatRef(key = null, title = "Отчёт", id = "sess-2")))
        assertFalse(bySession.matches(ChatRef(key = null, title = "Отчёт")))
        // …а ключ по названию — чату с тем же идентификатором и другим названием.
        assertFalse(byTitle.matches(ChatRef(key = null, title = "Альфа", id = "sess-1")))
        assertFalse(NoticeKey.Title("Альфа").matches(chat))
    }

    @Test
    fun titleKeyIgnoresInnerWhitespace() {
        // Строка списка даёт название с едиными пробелами, текст уведомления — название сессии как есть.
        val neat = ChatRef(key = null, title = "Отчёт за год")
        assertEquals(NoticeKey.Title("Отчёт за год"), NoticeKey.of(null, "Отчёт  за\nгод"))
        assertTrue(NoticeKey.Title("Отчёт за год").matches(neat.copy(title = "Отчёт  за год")))
    }

    @Test
    fun clearTargetNeedsActiveAppNoNoticeRequestAndAChat() {
        assertEquals(chat, clearTarget(appActive = true, openingFromNotice = false, current = chat))
        // Приложение в фоне — восстановление без окна: чат пользователь не видел.
        assertNull(clearTarget(appActive = false, openingFromNotice = false, current = chat))
        // Выход на экран по уведомлению: пока чат переключается, уведомления не снимаются.
        assertNull(clearTarget(appActive = true, openingFromNotice = true, current = chat))
        // Чата нет — список или черновик.
        assertNull(clearTarget(appActive = true, openingFromNotice = false, current = null))
    }

    @Test
    fun titlelessRequestIsFulfilledByNoChat() {
        // Запрос без названия не называет чат: исполнить его не может ни один показанный чат — снятие ждёт ухода
        // из приложения.
        assertFalse(OpenTaskRequest(null).fulfilledBy(chat))
        assertFalse(OpenTaskRequest(null).fulfilledBy(null))
        assertTrue(OpenTaskRequest("Отчёт").fulfilledBy(chat))
        assertFalse(OpenTaskRequest("Отчёт").fulfilledBy(null))
        assertFalse(OpenTaskRequest("Другой").fulfilledBy(chat))
    }

    @Test
    fun titleKeyTreatsSpacesAsTheShimDoes() {
        // Пробелы — как в normTitle шима (JS \s): весь набор, сверенный исполнением в node, — от табуляции до
        // математического пробела и BOM. Похожие на пробел (нулевой ширины, монгольский разделитель) — не пробелы.
        val jsSpaces =
            listOf(0x09, 0x0A, 0x0B, 0x0C, 0x0D, 0x20, 0xA0, 0x1680) + (0x2000..0x200A) +
                listOf(0x2028, 0x2029, 0x202F, 0x205F, 0x3000, 0xFEFF)
        val every = jsSpaces.joinToString("") { it.toChar().toString() }
        assertEquals(NoticeKey.Title("Отчёт за год"), NoticeKey.of(null, "Отчёт${every}за год"))
        assertTrue(NoticeKey.Title("Отчёт за год").matches(ChatRef(key = null, title = "Отчёт\u205Fза год")))
        assertEquals(NoticeKey.Title("Отчёт\u200Bза год"), NoticeKey.of(null, "Отчёт\u200Bза год"))
        assertEquals(NoticeKey.Title("Отчёт\u180Eза год"), NoticeKey.of(null, "Отчёт\u180Eза год"))
    }

    @Test
    fun titleKeyIsCutLikeTheShimCutsTitles() {
        // Название дольше 256 знаков обрезается как cutTask шима — без половины суррогатной пары: так сравнимы
        // название из запасного разбора текста уведомления (до 2048 знаков) и название строки списка.
        val long = "x".repeat(300)
        assertEquals(NoticeKey.Title("x".repeat(256)), NoticeKey.of(null, long))
        assertTrue(NoticeKey.Title("x".repeat(256)).matches(ChatRef(key = null, title = long)))
        val pair = "y".repeat(255) + "\uD83D\uDE00" + "z".repeat(40)
        assertEquals(NoticeKey.Title("y".repeat(255)), NoticeKey.of(null, pair))
    }
}
