package ru.obutrimov.zcodeagent.web

import android.webkit.WebView
import androidx.core.net.toUri
import ru.obutrimov.zcodeagent.bridge.ShimConfig
import ru.obutrimov.zcodeagent.chat.ChatState
import ru.obutrimov.zcodeagent.chat.WatchSender
import ru.obutrimov.zcodeagent.contract.ZcodeContract
import ru.obutrimov.zcodeagent.settings.SessionSettings

/** Подготовка страницы после её приёма: общая для Activity и для восстановления без неё. */
object PageSetup {

    /** Запасной шим, если он не вставлен на старте документа, и настройки шима, если они уже прочитаны. */
    fun onPageReady(webView: WebView) {
        // Новая страница шима не пришлёт on:0 за прежнюю: заставка снимается на каждой готовой странице.
        ApprovingGateState.onPageReady()
        if (!isShimAtDocumentStart() && isVendorPage(webView)) {
            webView.evaluateJavascript(shimScript(webView.resources::getStringArray), null)
        }
        SessionSettings.current?.let { ShimConfig.apply(webView, it) }
        // Список слежения уходит при каждой загрузке страницы: переименования, сделанные без связи, закрывает сверка.
        // Отправитель один на процесс: экран не повторит этот список при приёме страницы.
        if (isVendorPage(webView)) {
            webView.evaluateJavascript(WatchSender.onPageReady(ChatState.watched.value), null)
        }
    }

    /** Запасной шим, как и вставка на старте документа, разрешён только в origin вендора. */
    fun isVendorPage(webView: WebView): Boolean {
        val pageUrl = webView.url?.toUri() ?: return false
        return pageUrl.scheme == "https" && pageUrl.host == ZcodeContract.HOST
    }
}
