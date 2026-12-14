package ru.obutrimov.zcodeagent.web

private const val WEBVIEW_MARKER = "; wv)"

/**
 * User-Agent окна авторизации: системный без маркера встроенного браузера —
 * по нему Google блокирует OAuth в WebView (disallowed_useragent).
 */
fun popupUserAgent(defaultUserAgent: String): String = defaultUserAgent.replace(WEBVIEW_MARKER, ")")

/** Бренд Client Hints вместо «Android WebView»: иначе Sec-CH-UA выдаёт встроенный браузер. */
fun browserBrand(brand: String): String = if (brand == "Android WebView") "Google Chrome" else brand
