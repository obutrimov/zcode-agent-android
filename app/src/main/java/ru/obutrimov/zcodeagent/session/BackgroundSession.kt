package ru.obutrimov.zcodeagent.session

import android.content.Context
import android.webkit.WebView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ru.obutrimov.zcodeagent.bridge.ShimConfig
import ru.obutrimov.zcodeagent.diag.Diag
import ru.obutrimov.zcodeagent.settings.SessionSettings
import ru.obutrimov.zcodeagent.web.BackgroundChromeClient
import ru.obutrimov.zcodeagent.web.PageSetup
import ru.obutrimov.zcodeagent.web.WebViewHolder
import ru.obutrimov.zcodeagent.web.ZcodeWebViewClient

/** Пауза между повторными загрузками страницы после ошибки сети. */
const val RESTORE_RETRY_MS = 15_000L

/**
 * Страница без Activity: сервис возвращает её после смерти процесса, пока пользователь не открыл
 * приложение. Вход в аккаунт здесь не выполняется: начатая страницей авторизация отменяется,
 * и Activity загружает ссылку заново уже на экране.
 */
object BackgroundSession {

    /** true — страница грузится или загружена без Activity: Activity берёт её, а не грузит ссылку заново. */
    @Volatile
    var restoring: Boolean = false
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var appContext: Context? = null
    private var link: String? = null
    private var attempt = 0
    private var failures = 0
    private var doneReported = false
    private var settingsJob: Job? = null

    /** Загружает сохранённую ссылку без Activity; attempt — число перезапусков в окне. */
    fun restore(context: Context, link: String, attempt: Int) {
        appContext = context.applicationContext
        this.link = link
        this.attempt = attempt
        failures = 0
        doneReported = false
        restoring = true
        SessionSettings.start(context)
        observeSettings()
        val view = WebViewHolder.obtain(context)
        attachClient(view)
        view.loadUrl(link)
    }

    /** Activity уничтожается, а сессия жива: страница остаётся процессу под фоновыми колбэками. */
    fun keepAlive(view: WebView, link: String, pageLoaded: Boolean) {
        appContext = view.context.applicationContext
        this.link = link
        restoring = true
        doneReported = pageLoaded
        attachClient(view)
    }

    /** Фоновые колбэки вместо колбэков Activity: страница живёт без окна и без ссылки на Activity. */
    fun attachClient(webView: WebView) {
        webView.webViewClient = ZcodeWebViewClient(
            onInternalNavigation = {},
            onLoadAccepted = ::onAccepted,
            onMainFrameError = { kind, _ -> onLoadFailed(webView, kind.name.lowercase()) },
            onRendererGone = ::onRendererGone,
            onOAuthStart = { restoring = false },
            onPageReady = { PageSetup.onPageReady(webView) },
            onPageUrl = ::onPageUrl,
        )
        webView.webChromeClient = BackgroundChromeClient()
    }

    /** Activity забирает страницу: true — она загружена и ссылку грузить заново не нужно. */
    fun takeOver(): Boolean {
        val take = canTakeOver(restoring, doneReported)
        restoring = false
        if (!take) return false
        Diag.event("page_takeover", mapOf("attempt" to attempt))
        return true
    }

    /** Отключение: страница без Activity не нужна, страница Activity не трогается. */
    fun drop() {
        restoring = false
        link = null
        if (!WebViewHolder.hosted) WebViewHolder.discard()
    }

    private fun onAccepted() {
        if (!restoring || doneReported) return
        doneReported = true
        Diag.event("restore_done", mapOf("attempt" to attempt))
    }

    /** Адрес страницы заменяет сохранённую ссылку: повтор и восстановление после гибели рендерера пойдут по ней. */
    private fun onPageUrl(url: String) {
        val context = appContext
        val update = acceptPageLink(SessionSettings.current?.useLastWorkingLink == true, link, url)
        if (context == null || update == null) return
        link = update.link
        Diag.event("link_adopted", mapOf("changed" to update.changed))
        scope.launch { DataStoreSessionStore(context).saveLastLink(update.link) }
    }

    private fun onLoadFailed(webView: WebView, reason: String) {
        Diag.event("restore_failed", mapOf("reason" to reason))
        failures += 1
        if (!shouldRetryRestore(failures)) {
            restoring = false
            return
        }
        val saved = link ?: return
        scope.launch {
            delay(RESTORE_RETRY_MS)
            if (restoring) webView.loadUrl(saved)
        }
    }

    private fun onRendererGone(didCrash: Boolean) {
        val count = WebViewHolder.recordRendererGone()
        Diag.event("renderer_gone", mapOf("didCrash" to didCrash, "count" to count))
        val saved = link
        val context = appContext
        if (!WebViewHolder.shouldRecover || saved == null || context == null) {
            restoring = false
            Diag.event("renderer_crash_exhausted", mapOf("count" to count))
            return
        }
        // Инстанс с погибшим рендерером перезагрузке не подлежит.
        WebViewHolder.discard()
        restore(context, saved, attempt)
    }

    private fun observeSettings() {
        if (settingsJob != null) return
        settingsJob = scope.launch {
            SessionSettings.state.collect { settings ->
                val view = WebViewHolder.peek()
                if (restoring && settings != null && view != null) ShimConfig.apply(view, settings)
            }
        }
    }
}
