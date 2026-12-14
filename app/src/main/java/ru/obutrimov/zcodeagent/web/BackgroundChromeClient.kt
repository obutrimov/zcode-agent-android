package ru.obutrimov.zcodeagent.web

import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.WebView

/**
 * Клиент страницы без окна (восстановление без Activity): диалоги JavaScript показать нельзя —
 * подтверждение и ввод закрываются отказом; консоль страницы в logcat не уходит тем же путём,
 * что у основного окна.
 */
internal class BackgroundChromeClient : AppChromeClient() {

    override fun onJsAlert(view: WebView, url: String, message: String, result: JsResult): Boolean {
        result.confirm()
        return true
    }

    override fun onJsConfirm(view: WebView, url: String, message: String, result: JsResult): Boolean {
        result.cancel()
        return true
    }

    override fun onJsPrompt(
        view: WebView,
        url: String,
        message: String,
        defaultValue: String?,
        result: JsPromptResult,
    ): Boolean {
        result.cancel()
        return true
    }
}
