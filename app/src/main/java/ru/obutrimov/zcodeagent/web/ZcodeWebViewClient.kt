package ru.obutrimov.zcodeagent.web

import android.content.Context
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.http.SslError
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.net.toUri
import ru.obutrimov.zcodeagent.diag.Diag
import ru.obutrimov.zcodeagent.link.NavigationDecision
import ru.obutrimov.zcodeagent.link.decideNavigation
import ru.obutrimov.zcodeagent.link.opensOAuthWindow

/**
 * Маршрутизация навигации и приём событий загрузки основного фрейма.
 * mainFrameFailed сбрасывается только в onPageStarted: поздний onPageFinished
 * после ошибки не возвращает экран в Content.
 * Начало входа страницей приложения (уход на OAuth-хост в той же вкладке)
 * передаётся наружу через [onOAuthStart] и грузится в окне авторизации.
 * После приёма страницы вызывается [onPageReady] — момент, когда DOM готов к работе шима.
 * [onPageUrl] получает адрес основного фрейма — принятой страницы и сменившийся без перезагрузки
 * (history.replaceState); адрес страницы с ошибкой основного фрейма не передаётся.
 */
class ZcodeWebViewClient(
    private val onInternalNavigation: () -> Unit,
    private val onLoadAccepted: () -> Unit,
    private val onMainFrameError: (kind: LoadErrorKind, httpStatus: Int?) -> Unit,
    private val onRendererGone: (didCrash: Boolean) -> Unit,
    private val onOAuthStart: (url: String) -> Unit,
    private val onPageReady: () -> Unit,
    private val onPageUrl: (url: String) -> Unit,
) : WebViewClient() {

    private var mainFrameFailed = false
    private var pendingMainFrameUrl: String? = null

    // С onPageStarted до onPageFinished: смена адреса в это время относится к загружаемому документу.
    private var documentLoading = false

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        if (!request.isForMainFrame) return false

        val url = request.url.toString()
        val decision = decideNavigation(url)
        // Страница входа начинает OAuth в той же вкладке: открываем его в окне авторизации.
        if (decision is NavigationDecision.InternalOauth && opensOAuthWindow(view.url, url)) {
            Diag.event("oauth_start", mapOf("host" to request.url.host))
            onOAuthStart(url)
            return true
        }
        return when (decision) {
            is NavigationDecision.Internal, is NavigationDecision.InternalOauth -> {
                Diag.event("nav_internal", mapOf("host" to request.url.host))
                onInternalNavigation()
                false
            }
            is NavigationDecision.External -> {
                ExternalLauncher.openExternal(view.context, decision.url)
                true
            }
            is NavigationDecision.NonHttpScheme -> {
                ExternalLauncher.openScheme(view.context, decision.rawUrl)
                true
            }
            is NavigationDecision.Blocked -> {
                Diag.event("nav_blocked", mapOf("reason" to decision.reason.name))
                true
            }
        }
    }

    override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
        mainFrameFailed = false
        documentLoading = true
        pendingMainFrameUrl = url
        Diag.event("load_started", mapOf("host" to url.toUri().host))
    }

    override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
        // Адрес загружаемого документа страница отдаст в onPageFinished — после приёма.
        if (!documentLoading && !mainFrameFailed) onPageUrl(url)
    }

    override fun onPageFinished(view: WebView, url: String) {
        pendingMainFrameUrl = null
        documentLoading = false
        if (mainFrameFailed) return

        val decision = decideNavigation(view.url ?: url)
        val internal = decision is NavigationDecision.Internal || decision is NavigationDecision.InternalOauth
        if (!internal) return

        val currentUrl = view.url ?: url
        Diag.event("load_finished", mapOf("host" to currentUrl.toUri().host))
        onLoadAccepted()
        onPageUrl(currentUrl)
        onPageReady()
    }

    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
        if (!request.isForMainFrame) return
        mainFrameFailed = true

        val kind = classifyLoadError(error.errorCode, isNetworkAvailable(view.context))
        Diag.event(
            "main_frame_error",
            mapOf("kind" to kind.name, "errorCode" to error.errorCode),
        )
        onMainFrameError(kind, null)
    }

    override fun onReceivedHttpError(
        view: WebView,
        request: WebResourceRequest,
        errorResponse: WebResourceResponse,
    ) {
        if (!request.isForMainFrame) return
        val status = errorResponse.statusCode
        if (status < 400) return

        mainFrameFailed = true
        Diag.event(
            "main_frame_error",
            mapOf("kind" to LoadErrorKind.HTTP_ERROR.name, "httpStatus" to status),
        )
        onMainFrameError(LoadErrorKind.HTTP_ERROR, status)
    }

    override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
        // proceed() не вызывается никогда: сертификат не обходится.
        handler.cancel()

        Diag.event("ssl_error", mapOf("errorCode" to error.primaryError))
        // У SslError нет признака основного фрейма: сверяем с URL текущей загрузки.
        val isMainFrame = error.url == pendingMainFrameUrl || error.url == view.url
        if (!isMainFrame) return

        mainFrameFailed = true
        onMainFrameError(LoadErrorKind.SSL_ERROR, null)
    }

    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
        onRendererGone(detail.didCrash())
        return true
    }

    private fun isNetworkAvailable(context: Context): Boolean {
        val manager = context.applicationContext
            .getSystemService(ConnectivityManager::class.java) ?: return true
        return manager.activeNetwork != null
    }
}
