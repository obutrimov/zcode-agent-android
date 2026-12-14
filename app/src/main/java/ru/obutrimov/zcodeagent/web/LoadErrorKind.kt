package ru.obutrimov.zcodeagent.web

/** Классификация ошибки загрузки основного фрейма. */
enum class LoadErrorKind {
    NO_NETWORK,
    DESKTOP_UNREACHABLE,
    HTTP_ERROR,
    SSL_ERROR,
    RENDERER_CRASH,
    UNKNOWN,
}

// Коды WebViewClient.ERROR_* передаются числами: файл остаётся чистым и тестируется на JVM.
private const val ERROR_HOST_LOOKUP = -2
private const val ERROR_CONNECT = -6
private const val ERROR_TIMEOUT = -8
private const val ERROR_ADDRESS_UNREACHABLE = -9

/** Отсутствие сети приоритетнее кода ошибки. */
fun classifyLoadError(errorCode: Int, networkAvailable: Boolean): LoadErrorKind {
    if (!networkAvailable) return LoadErrorKind.NO_NETWORK
    return when (errorCode) {
        ERROR_HOST_LOOKUP, ERROR_CONNECT, ERROR_TIMEOUT, ERROR_ADDRESS_UNREACHABLE -> LoadErrorKind.DESKTOP_UNREACHABLE
        else -> LoadErrorKind.UNKNOWN
    }
}
