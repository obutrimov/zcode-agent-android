package ru.obutrimov.zcodeagent.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FavoritesCodecTest {

    @Test
    fun roundTripKeepsKeysAndTitles() {
        val chats = listOf(ChatRef("proj%3A%3Asess-a", "Альфа"), ChatRef(null, "Без ключа"))

        assertEquals(chats, FavoritesCodec.decode(FavoritesCodec.encode(chats)))
    }

    @Test
    fun damagedInputGivesEmptyList() {
        assertTrue(FavoritesCodec.decode(null).isEmpty())
        assertTrue(FavoritesCodec.decode("").isEmpty())
        assertTrue(FavoritesCodec.decode("not json").isEmpty())
        assertTrue(FavoritesCodec.decode("{\"a\":1}").isEmpty())
    }

    @Test
    fun badEntriesAreSkipped() {
        val raw = """[{"key":"k-a","title":"Альфа"},{"key":5,"title":7},{"title":"Без ключа"},{}]"""

        assertEquals(listOf(ChatRef("k-a", "Альфа"), ChatRef(null, "Без ключа")), FavoritesCodec.decode(raw))
    }

    @Test
    fun keyWithSpacesIsDropped() {
        assertEquals(ChatRef(null, "Альфа"), FavoritesCodec.decode("""[{"key":"k a","title":"Альфа"}]""").single())
    }

    @Test
    fun blankTitleIsSkipped() {
        assertTrue(FavoritesCodec.decode("""[{"key":"k-a","title":"  "}]""").isEmpty())
    }

    @Test
    fun roundTripKeepsSessionId() {
        val chats = listOf(ChatRef("proj%3A%3Asess-a", "Альфа", "sess-a"), ChatRef(null, "Без ключа"))

        assertEquals(chats, FavoritesCodec.decode(FavoritesCodec.encode(chats)))
    }

    @Test
    fun roundTripKeepsProjectAndOldRecordHasNone() {
        val chats = listOf(ChatRef("k-a", "Альфа", "sess-a", "Проект"), ChatRef(null, "Вне проекта", "sess-b", ""))

        assertEquals(chats, FavoritesCodec.decode(FavoritesCodec.encode(chats)))
        // Записи прежнего вида имени проекта не имеют: прочий вид поля — проекта нет, длинное обрезается.
        assertEquals(ChatRef("k-a", "Альфа"), FavoritesCodec.decode("""[{"key":"k-a","title":"Альфа"}]""").single())
        assertEquals(ChatRef("k-a", "Альфа"), FavoritesCodec.decode("""[{"key":"k-a","title":"Альфа","project":7}]""").single())
        assertEquals(
            ChatRef("k-a", "Альфа", null, "П".repeat(128)),
            FavoritesCodec.decode("""[{"key":"k-a","title":"Альфа","project":"${"П".repeat(200)}"}]""").single(),
        )
    }

    @Test
    fun oldRecordAndBadIdGiveNoId() {
        // Записи прежнего вида идентификатор приносит отчёт шима о названии.
        assertEquals(ChatRef("k-a", "Альфа"), FavoritesCodec.decode("""[{"key":"k-a","title":"Альфа"}]""").single())
        assertEquals(ChatRef("k-a", "Альфа"), FavoritesCodec.decode("""[{"key":"k-a","title":"Альфа","id":"sess a"}]""").single())
        assertEquals(ChatRef("k-a", "Альфа"), FavoritesCodec.decode("""[{"key":"k-a","title":"Альфа","id":7}]""").single())
    }

    @Test
    fun projectIsCutByCodePoints() {
        // Как в шиме: до 128 кодовых точек, суррогатная пара на границе не разрезается.
        val star = "\uD83D\uDE80"
        val chats = listOf(ChatRef("k-a", "Альфа", null, star.repeat(128)))

        assertEquals(chats, FavoritesCodec.decode("""[{"key":"k-a","title":"Альфа","project":"${star.repeat(130)}"}]"""))
    }

    @Test
    fun blankProjectReadsAsUnknown() {
        // Как в мосте: пробельное имя — проекта нет; пустое — известное «чат вне проектов».
        assertEquals(ChatRef("k-a", "Альфа"), FavoritesCodec.decode("""[{"key":"k-a","title":"Альфа","project":"   "}]""").single())
        assertEquals(ChatRef("k-a", "Альфа", null, ""), FavoritesCodec.decode("""[{"key":"k-a","title":"Альфа","project":""}]""").single())
    }
}
