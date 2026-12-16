package ru.obutrimov.zcodeagent.web

import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient.FileChooserParams
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.net.toUri
import ru.obutrimov.zcodeagent.diag.Diag
import ru.obutrimov.zcodeagent.link.PopupFlow
import ru.obutrimov.zcodeagent.link.PopupStart
import ru.obutrimov.zcodeagent.link.PopupStep
import ru.obutrimov.zcodeagent.link.decidePopupStart
import java.net.URI
import java.net.URISyntaxException

/**
 * Новые окна SPA. Окно авторизации — настоящий видимый WebView в приложении.
 * Оно живёт в том же профиле, что основной WebView (общие cookie и localStorage),
 * поэтому обмен кода идёт в браузере, который начал вход, и сервер не отвергает
 * колбэк с OAUTH_BROWSER_MISMATCH. При этом окно представляется браузером:
 * UA без маркера WebView, иначе Google блокирует OAuth. Любая первая навигация,
 * кроме OAuth, окно закрывает: внешние ссылки по-прежнему уходят в Custom Tabs.
 * Окно закрывается на следующей навигации после возврата на zcode.z.ai, а не по
 * окончанию загрузки: страница колбэка обменивает код асинхронно.
 */
class ZcodeWebChromeClient(
    private val onOAuthWindow: (OAuthPopupWindow) -> Unit,
    private val onOAuthComplete: (returnUrl: String) -> Unit,
    private val onOAuthClosed: (reason: String) -> Unit,
    private val onFileChooser: (ValueCallback<Array<Uri>>, FileChooserParams) -> Unit,
) : AppChromeClient() {

    /**
     * Страница просит выбрать файлы. Колбэк уходит в Activity через держатель
     * процесса: WebView переживает Activity. true — запрос принят, колбэк будет
     * вызван, в том числе при невозможности открыть системный выбор.
     */
    override fun onShowFileChooser(
        view: WebView?,
        filePathCallback: ValueCallback<Array<Uri>>,
        fileChooserParams: FileChooserParams,
    ): Boolean {
        if (view !is WebView) return false
        onFileChooser(filePathCallback, fileChooserParams)
        return true
    }

    override fun onCreateWindow(
        view: WebView?,
        isDialog: Boolean,
        isUserGesture: Boolean,
        resultMsg: Message?,
    ): Boolean {
        if (view == null || resultMsg == null) return false

        val window = OAuthPopupWindow(view.context)
        attachPopup(window, view, startDecided = false)

        val transport = resultMsg.obj as? WebView.WebViewTransport
        if (transport == null) {
            window.close()
            return false
        }
        transport.webView = window.webView
        resultMsg.sendToTarget()
        return true
    }

    /**
     * Страница входа начинает OAuth навигацией в той же вкладке. Навигация
     * переносится в окно авторизации: обмен кода идёт в том же cookie-jar
     * и localStorage, а IdP не уходит в Custom Tabs. Основная страница ждёт.
     */
    fun openInOAuthWindow(mainView: WebView, url: String) {
        val window = OAuthPopupWindow(mainView.context)
        attachPopup(window, mainView, startDecided = true)
        Diag.event("oauth_window", mapOf("host" to hostOf(url)))
        onOAuthWindow(window)
        window.webView.loadUrl(url)
    }

    /**
     * Колбэки окна авторизации. [startDecided] — первая навигация уже выбрана
     * вызывающим: тогда routeStart не нужен, а таймаут ожидания навигации не ставится.
     */
    private fun attachPopup(window: OAuthPopupWindow, mainView: WebView, startDecided: Boolean) {
        val context = mainView.context
        val handler = Handler(Looper.getMainLooper())

        var decided = startDecided
        val flow = PopupFlow()
        var timeout: Runnable? = null

        fun cancelTimeout() {
            timeout?.let { handler.removeCallbacks(it) }
            timeout = null
        }

        fun closeWindow() {
            cancelTimeout()
            window.close()
        }

        fun notifyClosed(reason: String) {
            if (window.isClosed) return
            Diag.event("oauth_closed", mapOf("reason" to reason))
            onOAuthClosed(reason)
            closeWindow()
        }

        fun routeStart(url: String): Boolean = when (decidePopupStart(url)) {
            PopupStart.OAUTH_WINDOW -> {
                Diag.event("oauth_window", mapOf("host" to hostOf(url)))
                onOAuthWindow(window)
                false
            }
            PopupStart.MAIN_WEBVIEW -> {
                Diag.event("nav_internal", mapOf("host" to hostOf(url)))
                mainView.loadUrl(url)
                closeWindow()
                true
            }
            PopupStart.EXTERNAL -> {
                ExternalLauncher.openExternal(context, url)
                closeWindow()
                true
            }
            PopupStart.SYSTEM -> {
                ExternalLauncher.openScheme(context, url)
                closeWindow()
                true
            }
            PopupStart.BLOCKED -> {
                Diag.event("popup_window", mapOf("host" to hostOf(url)))
                closeWindow()
                true
            }
        }

        fun routeInside(url: String): Boolean = when (flow.onNavigate(url)) {
            PopupStep.ALLOW -> false
            PopupStep.CLOSE -> {
                Diag.event("oauth_complete", mapOf("host" to hostOf(url)))
                onOAuthComplete(url)
                true
            }
            PopupStep.BLOCKED -> {
                Diag.event("oauth_blocked", mapOf("reason" to blockReason(url)))
                true
            }
        }

        window.webView.webViewClient = object : WebViewClient() {

            override fun shouldOverrideUrlLoading(popupView: WebView, request: WebResourceRequest): Boolean {
                if (!request.isForMainFrame) return false
                if (window.isClosed) return true

                val url = request.url.toString()
                return if (decided) {
                    routeInside(url)
                } else {
                    decided = true
                    cancelTimeout()
                    routeStart(url)
                }
            }

            override fun onPageStarted(popupView: WebView, url: String, favicon: Bitmap?) {
                // Отдельные версии WebView не вызывают shouldOverrideUrlLoading для
                // первой загрузки окна из window.open: решение принимаем и здесь,
                // страницу уже не остановить, но окно закрывается вместе с ней.
                if (decided || window.isClosed) return
                decided = true
                cancelTimeout()
                routeStart(url)
            }

            override fun onReceivedSslError(popupView: WebView, sslHandler: SslErrorHandler, error: SslError) {
                // proceed() не вызывается никогда, в том числе в окне авторизации.
                sslHandler.cancel()
                Diag.event("ssl_error", mapOf("errorCode" to error.primaryError))
            }

            override fun onRenderProcessGone(popupView: WebView, detail: RenderProcessGoneDetail): Boolean {
                notifyClosed("renderer_gone")
                return true
            }
        }

        window.webView.webChromeClient = PopupChromeClient { notifyClosed("js_close") }

        if (decided) return

        val timer = Runnable {
            if (window.isClosed) return@Runnable
            // Окно без единой навигации: закрываем, чтобы не висело в памяти.
            Diag.event("popup_window", mapOf("host" to (mainView.url ?: "").toUri().host))
            window.close()
        }
        timeout = timer
        handler.postDelayed(timer, POPUP_TIMEOUT_MS)
    }

    private companion object {
        const val POPUP_TIMEOUT_MS = 5_000L
    }
}

/** Хост для diag: сам URL и query в лог не попадают. */
private fun hostOf(url: String): String? = try {
    URI(url).host
} catch (_: URISyntaxException) {
    null
}

/** Причина запрета перехода: имя схемы либо malformed. */
private fun blockReason(url: String): String {
    val scheme = try {
        URI(url).scheme
    } catch (_: URISyntaxException) {
        null
    }
    return scheme?.lowercase() ?: "malformed"
}
