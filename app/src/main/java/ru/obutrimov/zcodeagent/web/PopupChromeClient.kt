package ru.obutrimov.zcodeagent.web

import android.webkit.WebView

/** Клиент окна авторизации: консоль страницы провайдера входа в logcat не уходит тем же путём, что у основного окна. */
internal class PopupChromeClient(private val onClosed: () -> Unit) : AppChromeClient() {

    override fun onCloseWindow(closedView: WebView) {
        onClosed()
    }
}
