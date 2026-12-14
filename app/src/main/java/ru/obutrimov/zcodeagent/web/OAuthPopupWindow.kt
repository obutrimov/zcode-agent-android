package ru.obutrimov.zcodeagent.web

import android.content.Context
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout

/**
 * Окно авторизации: отдельный WebView в FrameLayout-контейнере. WebView не может
 * быть прямым ребёнком фабрики Compose (инвариант 12 AGENTS.md): layout viewport
 * обнуляется, и страница вендора не рисуется.
 */
class OAuthPopupWindow(context: Context) {

    val webView: WebView = createPopupWebView(context)

    val frame: FrameLayout = FrameLayout(context).apply {
        addView(
            webView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
    }

    private var closed = false

    /** true после [close]: повторные закрытия и колбэки окна игнорируются. */
    val isClosed: Boolean get() = closed

    /** Отвязывает контейнер от иерархии и уничтожает WebView ровно один раз. */
    fun close() {
        if (closed) return
        closed = true
        (frame.parent as? ViewGroup)?.removeView(frame)
        frame.removeAllViews()
        webView.destroy()
    }
}
