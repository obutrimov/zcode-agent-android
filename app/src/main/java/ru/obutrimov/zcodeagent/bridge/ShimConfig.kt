package ru.obutrimov.zcodeagent.bridge

import android.webkit.WebView
import ru.obutrimov.zcodeagent.notify.AppVisibility
import ru.obutrimov.zcodeagent.settings.AppSettings

/** Передаёт настройки шиму страницы; до первой настройки шим не восстанавливает последний чат. */
object ShimConfig {

    /** [foreground] — приложение на переднем плане: автопрокрутка имён на странице идёт только на нём. */
    fun apply(webView: WebView, settings: AppSettings, foreground: Boolean = AppVisibility.isActive) {
        webView.evaluateJavascript(configureScript(settings, foreground), null)
    }

    /** Скрипт настройки шима: чистая часть проводки, проверяется юнит-тестами без WebView. */
    internal fun configureScript(settings: AppSettings, foreground: Boolean): String =
        "window.ZcodeShim && window.ZcodeShim.configure(" +
            BridgeProtocol.shimConfig(settings, foreground) +
            ")"
}
