package ru.obutrimov.zcodeagent.chat

import org.junit.Assert.assertFalse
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
}
