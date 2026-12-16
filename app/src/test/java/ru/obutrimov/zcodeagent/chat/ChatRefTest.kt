package ru.obutrimov.zcodeagent.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatRefTest {

    @Test
    fun sameIdIsSameChatEvenWithDifferentKeys() {
        assertTrue(ChatRef("k-a", "Альфа", "sess-a").sameAs(ChatRef(null, "Альфа новая", "sess-a")))
        assertTrue(ChatRef(null, "Альфа", "sess-a").sameAs(ChatRef("k-a", "Альфа", "sess-a")))
    }

    @Test
    fun differentIdsAreDifferentChats() {
        assertFalse(ChatRef("k-a", "Альфа", "sess-a").sameAs(ChatRef("k-a", "Альфа", "sess-b")))
        // Одинаковые названия без ключей и идентификаторов — как прежде, один чат.
        assertTrue(ChatRef(null, "Альфа").sameAs(ChatRef(null, "Альфа")))
        assertFalse(ChatRef(null, "Альфа").sameAs(ChatRef(null, "Бета")))
    }

    @Test
    fun idKnownForOneSideFallsBackToKeyOrTitle() {
        assertTrue(ChatRef("k-a", "Альфа", "sess-a").sameAs(ChatRef("k-a", "Старое название")))
        assertTrue(ChatRef("k-a", "Альфа", "sess-a").sameAs(ChatRef(null, "Альфа")))
        assertFalse(ChatRef("k-a", "Альфа", "sess-a").sameAs(ChatRef("k-b", "Альфа")))
        assertFalse(ChatRef("k-a", "Альфа", "sess-a").sameAs(null))
    }

    @Test
    fun sameAsIgnoresProject() {
        // Проект — подпись строки, а не признак чата: запись узнаётся и после переименования проекта.
        assertTrue(ChatRef("k-a", "Альфа", "sess-a", "Проект").sameAs(ChatRef("k-a", "Альфа", "sess-a")))
        assertTrue(ChatRef("k-a", "Альфа", "sess-a").sameAs(ChatRef("k-a", "Альфа", "sess-a", "")))
    }

    @Test
    fun sessionIdPrefersId() {
        assertEquals("sess-a", ChatRef("/ws:sess-z", "Альфа", "sess-a").sessionId())
    }

    @Test
    fun emptyIdFallsBackToKeyTail() {
        // Пустой id — не идентификатор: хвост ключа читается так же, как у обеих копий разбора.
        assertEquals("sess-a", ChatRef("/ws:sess-a", "Альфа", "").sessionId())
        assertEquals("sess-a", ChatRef("%2Fws%00sess-a", "Альфа", "").sessionId())
    }

    @Test
    fun sessionIdReadsBothKeyForms() {
        assertEquals("sess-a", ChatRef("/ws:sess-a", "Альфа").sessionId())
        assertEquals("sess-a", ChatRef("%2Fws%00sess-a", "Альфа").sessionId())
        assertEquals("sess-a", ChatRef("/ws\u0000sess-a", "Альфа").sessionId())
    }

    @Test
    fun sessionIdWithoutIdOrKeyTailIsNull() {
        assertNull(ChatRef(null, "Альфа").sessionId())
        assertNull(ChatRef("", "Альфа").sessionId())
        assertNull(ChatRef("/ws:", "Альфа").sessionId())
    }
}
