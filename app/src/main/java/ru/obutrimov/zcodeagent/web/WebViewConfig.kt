package ru.obutrimov.zcodeagent.web

import android.content.Context
import android.os.Build
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.webkit.UserAgentMetadata
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import ru.obutrimov.zcodeagent.BuildConfig
import ru.obutrimov.zcodeagent.R
import ru.obutrimov.zcodeagent.contract.ZcodeContract
import ru.obutrimov.zcodeagent.contract.ZcodeShim
import ru.obutrimov.zcodeagent.diag.Diag
import ru.obutrimov.zcodeagent.settings.SessionSettings

/**
 * Единственное место настройки WebView. Значения зафиксированы спецификацией
 * этапа 1 и проверяются на устройстве в WebViewConfigTest.
 */
fun createConfiguredWebView(context: Context): WebView {
    // Класс приложения: только он по настройке держит окно видимым при остановке Activity.
    val webView: WebView = AppWebView(context)
    applyCommonSettings(webView)
    installShim(webView)

    webView.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)

    // Отладка содержимого только в debug-сборке: release не должен быть виден в chrome://inspect.
    if (BuildConfig.DEBUG) {
        WebView.setWebContentsDebuggingEnabled(true)
    }

    Diag.event("webview_created", mapOf("sdkInt" to Build.VERSION.SDK_INT))
    return webView
}

/** Шим поддерживает вставку на старте документа; без неё он ставится после загрузки страницы. */
fun isShimAtDocumentStart(): Boolean =
    WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)

/** Скрипт шима для документа: таблицы заголовков из ресурсов и сам шим — таблицы раньше шима, одним скриптом. */
internal fun shimScript(strings: (Int) -> Array<String>): String =
    ZcodeShim.withTables(
        inputTitles = strings(R.array.vendor_titles_needs_input).toList(),
        prefixes = strings(R.array.vendor_body_prefixes).toList(),
    )

/**
 * Шим вставляется до первого скрипта страницы, иначе она успевает сохранить исходный
 * window.Notification. Ставится только в origin вендора и только в основной WebView:
 * окно авторизации создаётся без шима. Скрипт несёт и таблицы заголовков — [shimScript].
 */
fun installShim(webView: WebView) {
    if (isShimAtDocumentStart()) {
        WebViewCompat.addDocumentStartJavaScript(
            webView,
            shimScript(webView.resources::getStringArray),
            setOf(ZcodeContract.ORIGIN),
        )
        Diag.event("shim_injected", mapOf("stage" to "document_start"))
    } else {
        Diag.event("shim_injected", mapOf("stage" to "fallback"))
    }
}

/**
 * Окно авторизации живёт в том же процессе и профиле, что основной WebView:
 * общие настройки и cookie дают серверу тот же браузер. Renderer priority и
 * отладочный флаг касаются основного WebView и здесь не дублируются.
 * Окно представляется браузером (UA и Client Hints), чтобы Google не блокировал OAuth.
 */
fun createPopupWebView(context: Context): WebView {
    val webView = WebView(context)
    applyCommonSettings(webView)
    applyBrowserIdentity(webView, context)
    return webView
}

/**
 * Окно авторизации представляется браузером: Google блокирует OAuth во встроенных
 * WebView, опознавая маркер в UA и бренд в Client Hints. Без явных метаданных WebView
 * оставляет системный бренд, поэтому метаданные задаются отдельно от UA.
 */
private fun applyBrowserIdentity(webView: WebView, context: Context) {
    val settings = webView.settings
    settings.userAgentString = popupUserAgent(WebSettings.getDefaultUserAgent(context))

    if (WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) {
        val defaultMetadata = WebSettingsCompat.getUserAgentMetadata(settings)
        if (defaultMetadata != null) {
            val brands = defaultMetadata.brandVersionList.orEmpty().map { brand ->
                UserAgentMetadata.BrandVersion.Builder(brand).setBrand(browserBrand(brand.brand)).build()
            }
            WebSettingsCompat.setUserAgentMetadata(
                settings,
                UserAgentMetadata.Builder(defaultMetadata).setBrandVersionList(brands).build(),
            )
        }
    }
}

/**
 * Общие настройки WebView. Масштаб страницы: настройка управляет щипком, системные кнопки +/-
 * не показываются никогда; до чтения DataStore [pinchZoom] по умолчанию false — зум выключен,
 * как и шим не настраивается значениями по умолчанию (инвариант 18).
 * layout viewport зум не меняет (инвариант 12).
 */
internal fun applyCommonSettings(
    webView: WebView,
    pinchZoom: Boolean = SessionSettings.current?.pinchZoom == true,
) {
    webView.settings.apply {
        javaScriptEnabled = true
        domStorageEnabled = true
        databaseEnabled = true
        mediaPlaybackRequiresUserGesture = false
        setSupportMultipleWindows(true)
        javaScriptCanOpenWindowsAutomatically = true
        // UA не присваивается: используется системный по умолчанию.
        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        allowFileAccess = false
        allowContentAccess = false
        allowFileAccessFromFileURLs = false
        allowUniversalAccessFromFileURLs = false
        builtInZoomControls = pinchZoom
        displayZoomControls = false
    }

    CookieManager.getInstance().apply {
        setAcceptCookie(true)
        setAcceptThirdPartyCookies(webView, true)
    }
}
