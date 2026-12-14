package ru.obutrimov.zcodeagent.link

import ru.obutrimov.zcodeagent.contract.ZcodeContract
import java.net.URI
import java.net.URISyntaxException

/** Причина блокировки навигации. */
enum class NavBlockReason {
    MALFORMED,
    CLEARTEXT_VENDOR_HOST,
    FORBIDDEN_SCHEME,
    PORT_NOT_DEFAULT,
}

/** Решение о маршрутизации URL. */
sealed interface NavigationDecision {
    data object Internal : NavigationDecision
    data object InternalOauth : NavigationDecision
    data class External(val url: String) : NavigationDecision
    data class NonHttpScheme(val rawUrl: String) : NavigationDecision
    data class Blocked(val reason: NavBlockReason) : NavigationDecision
}

private const val HTTP_SCHEME = "http"
private const val HTTPS_SCHEME = "https"
private const val DEFAULT_PORT = 443

private val FORBIDDEN_SCHEMES = setOf("javascript", "data", "file", "content", "about", "blob")

/** Маршрутизация URL: внутри WebView, наружу или блокировка. Порядок проверок фиксирован спецификацией. */
fun decideNavigation(rawUrl: String): NavigationDecision {
    if (rawUrl.isBlank()) return NavigationDecision.Blocked(NavBlockReason.MALFORMED)

    val uri = try {
        URI(rawUrl)
    } catch (_: URISyntaxException) {
        return NavigationDecision.Blocked(NavBlockReason.MALFORMED)
    }

    val scheme = uri.scheme?.lowercase() ?: return NavigationDecision.Blocked(NavBlockReason.MALFORMED)

    if (scheme in FORBIDDEN_SCHEMES) return NavigationDecision.Blocked(NavBlockReason.FORBIDDEN_SCHEME)
    if (scheme != HTTP_SCHEME && scheme != HTTPS_SCHEME) return NavigationDecision.NonHttpScheme(rawUrl)

    // URI.getHost() сохраняет регистр входа, поэтому сравнение идёт в нижнем регистре.
    val host = uri.host?.lowercase()

    if (isTrustedHost(host) && uri.port != -1 && uri.port != DEFAULT_PORT) {
        return NavigationDecision.Blocked(NavBlockReason.PORT_NOT_DEFAULT)
    }
    if (scheme == HTTP_SCHEME && isTrustedHost(host)) {
        return NavigationDecision.Blocked(NavBlockReason.CLEARTEXT_VENDOR_HOST)
    }

    return when (host) {
        ZcodeContract.HOST -> NavigationDecision.Internal
        ZcodeContract.OAUTH_REDIRECT_HOST -> NavigationDecision.InternalOauth
        else -> NavigationDecision.External(rawUrl)
    }
}
