package ru.obutrimov.zcodeagent.web

import android.annotation.SuppressLint
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import ru.obutrimov.zcodeagent.BuildConfig
import ru.obutrimov.zcodeagent.R

/** HTML-артефакт, показанный наложением: имя для заголовка и готовый текст страницы. */
data class HtmlArtifact(val name: String, val html: String)

/** Открытое наложение артефакта — состояние процесса, переживает пересоздание Activity. */
object ArtifactViewerState {

    private val current = MutableStateFlow<HtmlArtifact?>(null)

    /** Текущий HTML-артефакт; null — наложение закрыто. */
    val state: StateFlow<HtmlArtifact?> = current

    fun show(artifact: HtmlArtifact) {
        current.value = artifact
    }

    fun close() {
        current.value = null
    }
}

/** Клиент второго WebView: консоль HTML-артефакта подчиняется общей политике (инвариант 9). */
internal fun artifactChromeClient(debug: Boolean = BuildConfig.DEBUG): AppChromeClient = AppChromeClient(debug)

/**
 * Второй WebView поверх приложения: не экземпляр [WebViewHolder]. Обёртка FrameLayout сохраняет layout viewport
 * (инвариант 12), страница чата под наложением не перезагружается. Закрытие — кнопкой и системным «Назад»
 * (диалог сам перехватывает его), WebView уничтожается вместе с наложением.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ArtifactViewerDialog(artifact: HtmlArtifact, onClose: () -> Unit) {
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false),
    ) {
        key(artifact) {
            Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                Column(modifier = Modifier.fillMaxSize()) {
                    val fallbackTitle = stringResource(R.string.artifact_viewer_title)
                    val title = artifact.name.ifBlank { fallbackTitle }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = title,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Button(onClick = onClose) {
                            Text(stringResource(R.string.artifact_close))
                        }
                    }
                    val holder = remember { arrayOfNulls<WebView>(1) }
                    DisposableEffect(Unit) {
                        onDispose {
                            holder[0]?.destroy()
                            holder[0] = null
                        }
                    }
                    AndroidView(
                        factory = { context ->
                            FrameLayout(context).also { frame ->
                                val webView = WebView(context)
                                webView.webViewClient = WebViewClient()
                                webView.webChromeClient = artifactChromeClient()
                                webView.settings.apply {
                                    javaScriptEnabled = true
                                    domStorageEnabled = true
                                    allowFileAccess = false
                                    allowContentAccess = false
                                }
                                webView.loadDataWithBaseURL(null, artifact.html, "text/html", "UTF-8", null)
                                holder[0] = webView
                                frame.addView(
                                    webView,
                                    FrameLayout.LayoutParams(
                                        FrameLayout.LayoutParams.MATCH_PARENT,
                                        FrameLayout.LayoutParams.MATCH_PARENT,
                                    ),
                                )
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
}