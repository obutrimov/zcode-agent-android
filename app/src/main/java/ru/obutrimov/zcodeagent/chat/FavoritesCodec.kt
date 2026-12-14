package ru.obutrimov.zcodeagent.chat

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Избранное в DataStore — одна JSON-строка: список {key, title, id, project}; повреждённая запись читается как пустая. */
object FavoritesCodec {

    fun encode(chats: List<ChatRef>): String =
        JSONArray().apply {
            chats.forEach { ref ->
                put(
                    JSONObject()
                        .put("key", ref.key ?: JSONObject.NULL)
                        .put("title", ref.title)
                        .put("id", ref.id ?: JSONObject.NULL)
                        .put("project", ref.project ?: JSONObject.NULL),
                )
            }
        }.toString()

    fun decode(raw: String?): List<ChatRef> {
        if (raw.isNullOrBlank() || !raw.trimStart().startsWith("[")) return emptyList()
        val array = try {
            JSONArray(raw)
        } catch (_: JSONException) {
            return emptyList()
        }
        return (0 until array.length())
            .mapNotNull { index -> array.optJSONObject(index)?.let(::entryOf) }
            .take(Favorites.MAX_SIZE)
    }

    private fun entryOf(item: JSONObject): ChatRef? {
        val title = (item.opt("title") as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        // Ключ строки — печатный ASCII без пробелов: прочий вид (число, пробел) означает «ключа нет».
        val key = (item.opt("key") as? String)?.takeIf { KEY.matches(it) }
        // Записи прежнего вида идентификатора не имеют: его принесёт отчёт шима о названии.
        val id = (item.opt("id") as? String)?.takeIf { ID.matches(it) }
        // Записи прежнего вида имени проекта не имеют: его принесёт сообщение чата или отчёт шима о названии.
        // Пробельное имя — проекта нет, пустое — чат вне проектов: как в мосте.
        val project = (item.opt("project") as? String)
            ?.takeIf { it.isEmpty() || it.isNotBlank() }
            ?.cutToPoints(MAX_PROJECT_LENGTH)
        return ChatRef(key, title.take(MAX_TITLE_LENGTH).cutSurrogate(), id, project)
    }

    /** Суррогатная пара на границе обрезки не разрывается. */
    private fun String.cutSurrogate(): String =
        if (lastOrNull()?.isHighSurrogate() == true) dropLast(1) else this

    private const val MAX_TITLE_LENGTH = 256
    private val KEY = Regex("[\\x21-\\x7E]{1,512}")
    private val ID = Regex("[A-Za-z0-9_.-]{1,128}")
}
