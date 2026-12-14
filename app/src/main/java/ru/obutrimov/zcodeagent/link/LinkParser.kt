package ru.obutrimov.zcodeagent.link

import ru.obutrimov.zcodeagent.contract.ZcodeContract
import java.io.ByteArrayOutputStream
import java.net.URI
import java.net.URISyntaxException

/** Нормализованная ссылка подключения. */
@JvmInline
value class ConnectionLink(val url: String)

/** Результат валидации ссылки: нормализованная ссылка либо причина отказа. */
sealed interface LinkParseResult {
    data class Valid(val link: ConnectionLink) : LinkParseResult
    data class Invalid(val reason: LinkError) : LinkParseResult
}

object LinkParser {

    private const val HTTPS_SCHEME = "https"
    private const val DEFAULT_PORT = 443

    fun parse(raw: String): LinkParseResult {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return LinkParseResult.Invalid(LinkError.BLANK)

        val uri = try {
            URI(trimmed)
        } catch (_: URISyntaxException) {
            return LinkParseResult.Invalid(LinkError.MALFORMED)
        }

        if (uri.scheme?.lowercase() != HTTPS_SCHEME) return LinkParseResult.Invalid(LinkError.SCHEME_NOT_HTTPS)

        val host = uri.host?.lowercase()
        if (host != ZcodeContract.HOST) return LinkParseResult.Invalid(LinkError.HOST_NOT_ALLOWED)

        if (uri.port != -1 && uri.port != DEFAULT_PORT) return LinkParseResult.Invalid(LinkError.PORT_NOT_DEFAULT)

        val query = uri.rawQuery ?: return LinkParseResult.Invalid(LinkError.SID_MISSING)
        if (extractSid(query) == null) return LinkParseResult.Invalid(LinkError.SID_MISSING)

        val path = uri.rawPath ?: ""
        return LinkParseResult.Valid(ConnectionLink("https://$host$path?$query"))
    }

    /**
     * Возвращает декодированное значение первого вхождения [ZcodeContract.SID_QUERY_PARAM]
     * или null, если ключ не найден либо значение пустое после декодирования.
     */
    private fun extractSid(rawQuery: String): String? {
        for (pair in rawQuery.split('&')) {
            val separator = pair.indexOf('=')
            val rawName = if (separator < 0) pair else pair.substring(0, separator)
            if (percentDecode(rawName) != ZcodeContract.SID_QUERY_PARAM) continue
            val rawValue = if (separator < 0) "" else pair.substring(separator + 1)
            val value = percentDecode(rawValue).trim()
            return value.ifEmpty { null }
        }
        return null
    }

    /** Percent-декодирование UTF-8; "+" остаётся литеральным плюсом, поэтому URLDecoder не используется. */
    private fun percentDecode(input: String): String {
        if (input.indexOf('%') < 0) return input
        val out = StringBuilder(input.length)
        val pending = ByteArrayOutputStream()

        fun flushPending() {
            if (pending.size() > 0) {
                out.append(pending.toByteArray().toString(Charsets.UTF_8))
                pending.reset()
            }
        }

        var index = 0
        while (index < input.length) {
            val decoded = if (input[index] == '%') hexByteAt(input, index) else null
            if (decoded != null) {
                pending.write(decoded)
                index += 3
            } else {
                flushPending()
                out.append(input[index])
                index++
            }
        }
        flushPending()
        return out.toString()
    }

    private fun hexByteAt(input: String, percentIndex: Int): Int? {
        if (percentIndex + 2 >= input.length) return null
        val high = Character.digit(input[percentIndex + 1], 16)
        val low = Character.digit(input[percentIndex + 2], 16)
        if (high < 0 || low < 0) return null
        return high * 16 + low
    }
}
