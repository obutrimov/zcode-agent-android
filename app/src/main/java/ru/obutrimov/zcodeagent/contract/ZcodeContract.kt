package ru.obutrimov.zcodeagent.contract

/**
 * Вендорские константы веб-клиента ZCode Remote.
 */
object ZcodeContract {

    /** Хост веб-клиента без схемы и порта. */
    const val HOST = "zcode.z.ai"

    /** Origin, на котором ставится JS-шим и живут ключи localStorage. */
    const val ORIGIN = "https://$HOST"

    /** Префикс пути remote-клиента. */
    const val PATH_PREFIX = "/remote/v4"

    /** Хост OAuth-редиректа. */
    const val OAUTH_REDIRECT_HOST = "chat.z.ai"

    /** Параметр ссылки подключения с идентификатором компьютера. */
    const val SID_QUERY_PARAM = "sid"

    /** Ключ localStorage с JWT-токеном входа. */
    const val LOCAL_STORAGE_TOKEN_KEY = "zcodejwmtoken"

    /** Ключ localStorage с активным OAuth-провайдером. */
    const val LOCAL_STORAGE_OAUTH_PROVIDER_KEY = "oauth:active_provider"

    /** Префикс ключей localStorage с токенами OAuth-провайдеров. */
    const val OAUTH_ACCESS_TOKEN_KEY_PREFIX = "oauth:"

    /** Суффикс ключей localStorage с токенами OAuth-провайдеров. */
    const val OAUTH_ACCESS_TOKEN_KEY_SUFFIX = ":access_token"

    /** Диагностические состояния SPA, которые распознаёт клиент. */
    val SPA_DIAGNOSTIC_STATES: List<String> = listOf(
        "session-not-found",
        "session-expired",
        "session-conflict",
        "workspace-closed",
        "desktop-disconnected",
        "invalid-mobile-connection",
        "relay-unavailable",
        "desktop-bootstrap-timeout",
        "connection-recovery-timeout",
    )
}
