package ru.obutrimov.zcodeagent.web

import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import ru.obutrimov.zcodeagent.R
import ru.obutrimov.zcodeagent.link.LinkError
import ru.obutrimov.zcodeagent.link.ScanDecision
import ru.obutrimov.zcodeagent.link.ScanGate

// Затемнение под строками сканера: они читаются на любом кадре камеры.
private val ScannerScrim = Color(0xCC000000)

// Цвета сканера — тёмная схема Material3: текст стоит на кадре камеры в любой теме телефона.
private val ScannerColors: ColorScheme = darkColorScheme()

private const val MATCH_PARENT = ViewGroup.LayoutParams.MATCH_PARENT

/**
 * Экран сканера QR-кода ссылки подключения: видоискатель на всю область, подсказка снизу. Годная ссылка уходит в
 * [onScanned] один раз; непринятая показывается строкой отказа, сканирование продолжается — чужой QR-код не
 * выкидывает из сканера. Камера живёт, пока экран в композиции.
 */
@Composable
fun QrScanner(
    onScanned: (String) -> Unit,
    onRejected: () -> Unit,
    onUnavailable: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner: LifecycleOwner = LocalLifecycleOwner.current
    val gate = remember { ScanGate() }
    var rejected by remember { mutableStateOf<LinkError?>(null) }
    // Решение по кадру принимается в колбэке, минуя состояние: кадры идут десятками в секунду.
    val camera = remember {
        QrCamera(
            context = context,
            lifecycleOwner = lifecycleOwner,
            onTexts = { texts ->
                when (val decision = gate.accept(texts)) {
                    is ScanDecision.Connect -> onScanned(decision.url)
                    is ScanDecision.Rejected -> {
                        rejected = decision.reason
                        onRejected()
                    }
                    ScanDecision.Ignore -> Unit
                }
            },
            onUnavailable = onUnavailable,
        )
    }
    DisposableEffect(camera) {
        onDispose { camera.release() }
    }
    Surface(modifier = modifier.fillMaxSize(), color = Color.Black) {
        MaterialTheme(colorScheme = ScannerColors) {
            Box(Modifier.fillMaxSize()) {
                // Видоискатель — в контейнере FrameLayout, как WebView: один приём для всех AndroidView приложения.
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { viewContext ->
                        val previewView = PreviewView(viewContext)
                        FrameLayout(viewContext).apply {
                            layoutParams = ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT)
                            addView(previewView, ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT))
                            camera.start(previewView)
                        }
                    },
                )
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(ScannerScrim)
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val reason = rejected
                    if (reason == null) {
                        Text(
                            text = stringResource(R.string.scanner_hint),
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                        )
                    } else {
                        Text(
                            text = stringResource(R.string.scanner_rejected, linkErrorText(reason)),
                            color = MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center,
                        )
                    }
                    OutlinedButton(onClick = onClose) {
                        Text(stringResource(R.string.action_cancel))
                    }
                }
            }
        }
    }
}

/** Разрешение на камеру не дано: ссылку вводят вручную или разрешают камеру в настройках приложения. */
@Composable
fun ScannerDenied(onOpenSettings: () -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier) {
    ScannerNotice(
        text = stringResource(R.string.camera_denied_text),
        onOpenSettings = onOpenSettings,
        onClose = onClose,
        modifier = modifier,
    )
}

/** Камера недоступна: остаётся ручной ввод ссылки. */
@Composable
fun ScannerUnavailable(onClose: () -> Unit, modifier: Modifier = Modifier) {
    ScannerNotice(
        text = stringResource(R.string.scanner_unavailable),
        onOpenSettings = null,
        onClose = onClose,
        modifier = modifier,
    )
}

@Composable
private fun ScannerNotice(
    text: String,
    onOpenSettings: (() -> Unit)?,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(modifier = modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(text = text, textAlign = TextAlign.Center)
            if (onOpenSettings != null) {
                Button(onClick = onOpenSettings) {
                    Text(stringResource(R.string.action_open_app_settings))
                }
            }
            OutlinedButton(onClick = onClose) {
                Text(stringResource(R.string.action_enter_link_manually))
            }
        }
    }
}
