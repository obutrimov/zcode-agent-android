package ru.obutrimov.zcodeagent.bridge

import java.io.ByteArrayOutputStream

/**
 * Приём частей одного артефакта: проверяет вид сообщения, порядок частей и потолок размера, собирает файл.
 * Части идут с нуля подряд; новая нулевая часть начинает новый перенос. Битая, чужая или не по порядку часть
 * сбрасывает весь перенос: собрать файл из остатка нельзя.
 */
class ArtifactReceiver(private val maxBytes: Long = BridgeProtocol.MAX_ARTIFACT_BYTES.toLong()) {

    /** Собранный артефакт: имя, MIME и байты в порядке частей. */
    data class Assembled(val name: String, val mime: String, val bytes: ByteArray) {
        override fun equals(other: Any?): Boolean =
            other is Assembled && name == other.name && mime == other.mime && java.util.Arrays.equals(bytes, other.bytes)

        override fun hashCode(): Int = 31 * (31 * name.hashCode() + mime.hashCode()) + java.util.Arrays.hashCode(bytes)
    }

    /** Исход приёма одного сообщения моста. */
    sealed interface Result {
        /** Сообщение не относится к артефакту. */
        data object Ignored : Result

        /** Часть принята; перенос продолжается. */
        data class Accepted(val part: Int, val total: Int) : Result

        /** Пришла последняя часть: артефакт собран. */
        data class Complete(val artifact: Assembled) : Result

        /** Битая или не по порядку часть: весь перенос сброшен. */
        data object Broken : Result

        /** Превышен потолок размера: перенос сброшен. */
        data object TooLarge : Result
    }

    private var name: String? = null
    private var mime: String? = null
    private var total: Int = 0
    private var nextPart: Int = 0
    private var bytes: ByteArrayOutputStream? = null

    /** Идёт ли перенос. */
    val active: Boolean
        get() = bytes != null

    fun accept(raw: String): Result {
        if (!BridgeProtocol.isArtifact(raw)) return Result.Ignored
        val part = BridgeProtocol.parse(raw) as? BridgeMessage.Artifact
        if (part == null) {
            reset()
            return Result.Broken
        }
        if (part.part == 0) {
            // Новая нулевая часть начинает новый перенос, даже если прежний не дошёл до конца.
            reset()
            name = part.name
            mime = part.mime
            total = part.total
            bytes = ByteArrayOutputStream()
        } else if (bytes == null || part.part != nextPart || part.total != total ||
            part.name != name || part.mime != mime
        ) {
            reset()
            return Result.Broken
        }
        // Разбор уже декодировал base64 один раз и проверил его: повторного декодирования на главном потоке нет.
        val decoded = part.bytes
        if (bytes!!.size().toLong() + decoded.size > maxBytes) {
            reset()
            return Result.TooLarge
        }
        bytes!!.write(decoded)
        nextPart += 1
        if (nextPart < total) return Result.Accepted(part.part, total)
        val assembled = Assembled(name!!, mime!!, bytes!!.toByteArray())
        reset()
        return Result.Complete(assembled)
    }

    fun reset() {
        name = null
        mime = null
        total = 0
        nextPart = 0
        bytes = null
    }
}