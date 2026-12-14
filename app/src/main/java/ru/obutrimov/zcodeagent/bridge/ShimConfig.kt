package ru.obutrimov.zcodeagent.bridge

import android.webkit.WebView
import ru.obutrimov.zcodeagent.settings.AppSettings

/** Передаёт настройки шиму страницы; до первой настройки шим не восстанавливает последний чат. */
object ShimConfig {

    fun apply(webView: WebView, settings: AppSettings) {
        webView.evaluateJavascript(
            "window.ZcodeShim && window.ZcodeShim.configure(" + BridgeProtocol.shimConfig(settings) + ")",
            null,
        )
    }
}
