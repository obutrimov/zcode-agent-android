package ru.obutrimov.zcodeagent.link

import ru.obutrimov.zcodeagent.contract.ZcodeContract
import java.net.URI
import java.net.URISyntaxException

/** Куда направить первую навигацию открытого окна авторизации. */
enum class PopupStart {
    OAUTH_WINDOW,
    MAIN_WEBVIEW,
    EXTERNAL,
    SYSTEM,
    BLOCKED,
}

/** Что делать с переходом внутри уже открытого окна авторизации. */
enum class PopupNavigation {
    ALLOW,
    RETURNED,
    BLOCKED,
}

private const val HTTP_SCHEME = "http"
private const val HTTPS_SCHEME = "https"

/**
 * Первая навигация popup: маршрут берётся из того же [decideNavigation], что и у
 * основного WebView, поэтому allowlist остаётся единственным источником правды.
 */
fun decidePopupStart(url: String): PopupStart = when (decideNavigation(url)) {
    is NavigationDecision.InternalOauth -> PopupStart.OAUTH_WINDOW
    is NavigationDecision.Internal -> PopupStart.MAIN_WEBVIEW
    is NavigationDecision.External -> PopupStart.EXTERNAL
    is NavigationDecision.NonHttpScheme -> PopupStart.SYSTEM
    is NavigationDecision.Blocked -> PopupStart.BLOCKED
}

/**
 * Переход внутри окна авторизации: IdP и промежуточные страницы chat.z.ai
 * разрешены. [PopupNavigation.RETURNED] — URL на хосте приложения: грузится
 * страница колбэка, окно ещё не закрывается. Порт не ограничивается — внешние
 * IdP приходят с любым. Cleartext-переход на хост приложения внутри окна запрещён.
 */
fun decidePopupNavigation(url: String): PopupNavigation {
    if (url.isBlank()) return PopupNavigation.BLOCKED

    val uri = try {
        URI(url)
    } catch (_: URISyntaxException) {
        return PopupNavigation.BLOCKED
    }

    val scheme = uri.scheme?.lowercase() ?: return PopupNavigation.BLOCKED
    // javascript:, data:, file:, about:, intent:, market:, tel: и прочие
    // не-сетевые схемы внутри окна авторизации не выполняются.
    if (scheme != HTTP_SCHEME && scheme != HTTPS_SCHEME) return PopupNavigation.BLOCKED

    val host = uri.host?.lowercase() ?: return PopupNavigation.BLOCKED
    // Cleartext на хосте приложения запрещён, как и в основном WebView.
    if (scheme == HTTP_SCHEME && host == ZcodeContract.HOST) return PopupNavigation.BLOCKED
    return if (scheme == HTTPS_SCHEME && host == ZcodeContract.HOST) {
        PopupNavigation.RETURNED
    } else {
        PopupNavigation.ALLOW
    }
}

/** Что делать с переходом основного фрейма уже открытого окна авторизации. */
enum class PopupStep {
    ALLOW,
    CLOSE,
    BLOCKED,
}

/**
 * Состояние окна авторизации: окно закрывается на следующей навигации после
 * возврата на хост приложения, а не по окончанию загрузки страницы колбэка.
 */
class PopupFlow {
    private var returned = false
    private var completed = false

    val isCompleted: Boolean get() = completed

    fun onNavigate(url: String): PopupStep {
        if (completed) return PopupStep.BLOCKED
        return when (decidePopupNavigation(url)) {
            PopupNavigation.BLOCKED -> PopupStep.BLOCKED
            PopupNavigation.RETURNED -> if (returned) {
                completed = true
                PopupStep.CLOSE
            } else {
                returned = true
                PopupStep.ALLOW
            }
            PopupNavigation.ALLOW -> if (returned) {
                completed = true
                PopupStep.CLOSE
            } else {
                PopupStep.ALLOW
            }
        }
    }
}
