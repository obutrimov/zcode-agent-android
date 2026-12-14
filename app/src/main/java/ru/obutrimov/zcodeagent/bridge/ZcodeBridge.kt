package ru.obutrimov.zcodeagent.bridge

import android.net.Uri
import android.webkit.WebView
import androidx.core.net.toUri
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import ru.obutrimov.zcodeagent.contract.ZcodeContract
import ru.obutrimov.zcodeagent.diag.Diag
import ru.obutrimov.zcodeagent.notify.IncomingNotification

/**
 * Нативная сторона моста: объект ZcodeNative виден только главному фрейму origin вендора.
 * Сообщения приходят на главном потоке.
 */
object ZcodeBridge {

    fun attach(
        webView: WebView,
        onMessage: (IncomingNotification) -> Unit,
        onWsState: (String) -> Unit,
        onCounter: (String) -> Unit,
        onChat: (BridgeMessage.Chat) -> Unit,
        onStats: (BridgeMessage.Stats) -> Unit,
        onLink: (Boolean) -> Unit,
        onIcon: (BridgeMessage.Icon) -> Unit,
        onTitle: (BridgeMessage.Title) -> Unit,
        onFailure: (String?) -> Unit,
        onStatuses: (BridgeMessage.Statuses) -> Unit,
        onStyle: (BridgeMessage.Style) -> Unit,
    ): Boolean {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) return false

        val listener = object : WebViewCompat.WebMessageListener {
            override fun onPostMessage(
                view: WebView,
                message: WebMessageCompat,
                sourceOrigin: Uri,
                isMainFrame: Boolean,
                replyProxy: JavaScriptReplyProxy,
            ) {
                // Правило origin у слушателя не заменяет проверки: host и origin сверяются на месте.
                if (view.url?.toUri()?.host != ZcodeContract.HOST) return dropped(REASON_HOST)
                if (!BridgeProtocol.isTrusted(sourceOrigin.toString(), isMainFrame)) return dropped(REASON_ORIGIN)

                val parsed = BridgeProtocol.parse(message.data ?: return dropped(REASON_MALFORMED))
                    ?: return dropped(REASON_MALFORMED)
                try {
                    when (parsed) {
                        is BridgeMessage.Notify -> onMessage(
                            IncomingNotification(parsed.title, parsed.body, parsed.tag, parsed.originOpen, parsed.id, parsed.taskTitle),
                        )
                        is BridgeMessage.WebSocketState -> onWsState(parsed.state)
                        is BridgeMessage.Counter -> onCounter(parsed.name)
                        is BridgeMessage.Chat -> onChat(parsed)
                        is BridgeMessage.Stats -> onStats(parsed)
                        is BridgeMessage.Link -> onLink(parsed.on)
                        is BridgeMessage.Icon -> onIcon(parsed)
                        is BridgeMessage.Title -> onTitle(parsed)
                        is BridgeMessage.Statuses -> onStatuses(parsed)
                        is BridgeMessage.PageFailure -> onFailure(parsed.reason)
                        is BridgeMessage.Style -> onStyle(parsed)
                    }
                } catch (_: Exception) {
                    // Обработчик падает на содержимом страницы: приложение должно пережить любое сообщение.
                    dropped(REASON_HANDLER)
                }
            }

            private fun dropped(reason: String) {
                Diag.event("bridge_dropped", mapOf("reason" to reason))
            }
        }

        return try {
            WebViewCompat.addWebMessageListener(
                webView,
                BridgeProtocol.JS_OBJECT,
                setOf(ZcodeContract.ORIGIN),
                listener,
            )
            true
        } catch (_: RuntimeException) {
            // Сбой подключения оставляет приложение без моста, но не без приложения.
            false
        }
    }

    private const val REASON_HOST = "host"
    private const val REASON_ORIGIN = "origin"
    private const val REASON_MALFORMED = "malformed"
    private const val REASON_HANDLER = "handler"
}
