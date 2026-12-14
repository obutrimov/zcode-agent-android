package ru.obutrimov.zcodeagent.link

/** Причины отказа валидации ссылки подключения. */
enum class LinkError {
    BLANK,
    MALFORMED,
    SCHEME_NOT_HTTPS,
    HOST_NOT_ALLOWED,
    PORT_NOT_DEFAULT,
    SID_MISSING,
}
