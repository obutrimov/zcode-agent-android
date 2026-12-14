package ru.obutrimov.zcodeagent.web

import android.content.Context
import android.view.View
import android.webkit.WebView
import ru.obutrimov.zcodeagent.diag.Diag

/** true — окно остаётся видимым для WebView, несмотря на скрытие системой. */
fun shouldKeepWindowVisible(enabled: Boolean, visibility: Int): Boolean =
    enabled && visibility != View.VISIBLE

/**
 * Основной WebView приложения. Blink замораживает скрытую страницу через минуту (StopInBackground):
 * соединение с компьютером деградирует, на возврате страница перезагружается. Публичного отключения нет;
 * видимость страницы решает окно WebView. При включённой настройке скрытие окна сразу подменяется
 * видимостью: обновления видимости WebContents схлопываются в одно, и страница остаётся активной.
 */
class AppWebView(context: Context) : WebView(context) {

    /** Устанавливается после чтения хранилища; до этого false, поведение обычное. */
    var pageActiveInBackground: Boolean = false

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (shouldKeepWindowVisible(pageActiveInBackground, visibility)) {
            dispatchWindowVisibilityChanged(View.VISIBLE)
            Diag.event(VISIBILITY_KEPT, emptyMap())
        }
    }

    private companion object {
        const val VISIBILITY_KEPT = "webview_visibility_kept"
    }
}
