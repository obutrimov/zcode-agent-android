package ru.obutrimov.zcodeagent.web

import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import ru.obutrimov.zcodeagent.BuildConfig

/** true — сообщение консоли обработано приложением и в logcat не попадает. */
fun consoleMessageHandled(debug: Boolean = BuildConfig.DEBUG): Boolean = !debug

/**
 * Общий предок клиентов приложения. Сообщения консоли страницы в release-сборке не доходят
 * до logcat: иначе их печатает WebView по флагу устройства webview-log-js-console-messages —
 * вместе с адресами ресурсов и их query. В debug-сборке сообщение не обработано приложением:
 * решает WebView — консоль печатается только при включённом флаге.
 */
open class AppChromeClient(private val debug: Boolean = BuildConfig.DEBUG) : WebChromeClient() {

    override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean = consoleMessageHandled(debug)
}
