package ru.obutrimov.zcodeagent.web

import android.widget.FrameLayout
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView

/**
 * Отдаёт в Compose контейнер с единственным экземпляром WebView из [WebViewHolder];
 * второй экземпляр не создаётся. Контейнер создаётся на каждую композицию, WebView переезжает
 * в новый контейнер. Фон контейнера следует теме: в тёмной теме за страницей не должен мигать белый.
 */
@Composable
fun WebViewContainer(modifier: Modifier = Modifier) {
    val background = MaterialTheme.colorScheme.background
    AndroidView(
        factory = { context -> FrameLayout(context).also { WebViewHolder.attachTo(it, context) } },
        modifier = modifier,
        update = { container -> container.setBackgroundColor(background.toArgb()) },
    )
}
