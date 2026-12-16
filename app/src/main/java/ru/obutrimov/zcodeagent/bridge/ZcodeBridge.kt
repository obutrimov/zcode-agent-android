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
        onCounter: (String, Map<String, Any?>) -> Unit,
        onChat: (BridgeMessage.Chat) -> Unit,
        onStats: (BridgeMessage.Stats) -> Unit,
        onLink: (on: Boolean, state: String?) -> Unit,
        onIcon: (BridgeMessage.Icon) -> Unit,
        onTitle: (BridgeMessage.Title) -> Unit,
        onFailure: (String?) -> Unit,
        onStatuses: (BridgeMessage.Statuses) -> Unit,
        onStyle: (BridgeMessage.Style) -> Unit,
        onProjects: (BridgeMessage.Projects) -> Unit,
        onApproved: (BridgeMessage.Approved) -> Unit,
        onApproving: (BridgeMessage.Approving) -> Unit,
        onOrder: (BridgeMessage.Orders) -> Unit = {},
        onRefs: (BridgeMessage.Refs) -> Unit = {},
        onArtifactStart: () -> Unit = {},
        onArtifact: (ArtifactReceiver.Assembled) -> Unit = {},
        onArtifactFailed: (String) -> Unit = {},
    ): Boolean {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) return false

        // Один приёмник на WebView: части артефакта идут по порядку, битая часть сбрасывает весь перенос.
        val artifacts = ArtifactReceiver()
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

                val raw = message.data ?: return dropped(REASON_MALFORMED)
                // Части артефакта идут своим путём: вид узнан до полного разбора, у него свой предел длины.
                if (BridgeProtocol.isArtifact(raw)) {
                    try {
                        when (val result = artifacts.accept(raw)) {
                            ArtifactReceiver.Result.Ignored -> Unit
                            is ArtifactReceiver.Result.Accepted ->
                                if (result.part == 0) onArtifactStart()
                            is ArtifactReceiver.Result.Complete -> onArtifact(result.artifact)
                            ArtifactReceiver.Result.TooLarge -> onArtifactFailed("too_large")
                            ArtifactReceiver.Result.Broken -> onArtifactFailed("bridge")
                        }
                    } catch (_: Exception) {
                        artifacts.reset()
                        dropped(REASON_HANDLER)
                    }
                    return
                }
                // Длинное сообщение отбрасывается своей причиной: потеря видна в diag, а не тонет в malformed.
                if (BridgeProtocol.isTooLong(raw)) return dropped(REASON_LONG)
                val parsed = BridgeProtocol.parse(raw) ?: return dropped(REASON_MALFORMED)
                try {
                    when (parsed) {
                        is BridgeMessage.Notify -> onMessage(
                            IncomingNotification(
                                parsed.title,
                                parsed.body,
                                parsed.tag,
                                parsed.originOpen,
                                parsed.id,
                                parsed.taskTitle,
                                parsed.sessionId,
                                parsed.backgroundWork,
                            ),
                        )
                        is BridgeMessage.WebSocketState -> onWsState(parsed.state)
                        is BridgeMessage.Counter -> onCounter(parsed.name, parsed.fields)
                        is BridgeMessage.Chat -> onChat(parsed)
                        is BridgeMessage.Stats -> onStats(parsed)
                        is BridgeMessage.Link -> onLink(parsed.on, parsed.state)
                        is BridgeMessage.Icon -> onIcon(parsed)
                        is BridgeMessage.Title -> onTitle(parsed)
                        is BridgeMessage.Statuses -> onStatuses(parsed)
                        is BridgeMessage.PageFailure -> onFailure(parsed.reason)
                        is BridgeMessage.Style -> onStyle(parsed)
                        is BridgeMessage.Projects -> onProjects(parsed)
                        is BridgeMessage.Approved -> onApproved(parsed)
                        is BridgeMessage.Approving -> onApproving(parsed)
                        is BridgeMessage.Orders -> onOrder(parsed)
                        is BridgeMessage.Refs -> onRefs(parsed)
                        // Части артефакта обработаны выше по сырому сообщению: здесь им делать нечего.
                        is BridgeMessage.Artifact -> Unit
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
    private const val REASON_LONG = "long"
    private const val REASON_HANDLER = "handler"
}
