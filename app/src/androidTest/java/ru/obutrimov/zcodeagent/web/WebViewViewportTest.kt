package ru.obutrimov.zcodeagent.web

import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Воспроизводит дефект «layout viewport высоты 0»: когда [WebViewContainer] отдаёт
 * WebView напрямую ребёнком фабрики AndroidView, CSS-высота 100vh равна нулю,
 * хотя сам View разложен на всю высоту экрана.
 *
 * Тест красный до исправления: сравнение 100vh с высотой WebView в CSS-пикселях
 * падает по ассерту. Экземпляр берётся из [WebViewHolder] — второй WebView не создаётся.
 */
@RunWith(AndroidJUnit4::class)
class WebViewViewportTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext

    @Before
    fun discardLeftover() {
        // Холдер уровня процесса может хранить экземпляр от предыдущего теста.
        onMain { WebViewHolder.discard() }
    }

    @After
    fun discardWebView() {
        // Общий экземпляр не должен протекать в другие тесты процесса.
        onMain { WebViewHolder.discard() }
    }

    @Test
    fun hundredVhMatchesWebViewHeight() {
        composeRule.setContent {
            WebViewContainer(Modifier.fillMaxSize())
        }
        composeRule.waitForIdle()

        var view: WebView? = null
        var heightPx = 0
        var density = 0f
        var attached = false
        onMain {
            val instance = WebViewHolder.obtain(context)
            view = instance
            heightPx = instance.height
            density = context.resources.displayMetrics.density
            attached = instance.isAttachedToWindow
        }
        val webView = requireNotNull(view)
        assertTrue(
            "WebView из WebViewHolder не прикреплён к окну: значит, в композиции создан другой экземпляр",
            attached,
        )
        assertTrue("WebView не разложен: height=$heightPx px", heightPx > 0)

        awaitPageLoaded(webView)

        val vh = evaluateHundredVh(webView)
        val expected = heightPx / density.toDouble()
        assertEquals(
            "100vh не совпадает с высотой WebView (${heightPx}px / $density = $expected CSS px): " +
                "layout viewport схлопнут",
            expected,
            vh,
            TOLERANCE_CSS_PX,
        )
    }

    private fun awaitPageLoaded(webView: WebView) {
        val loaded = CountDownLatch(1)
        onMain {
            webView.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) {
                    loaded.countDown()
                }
            }
            webView.loadUrl("about:blank")
        }
        assertTrue(
            "about:blank не загрузился за $LOAD_TIMEOUT_MS мс",
            loaded.await(LOAD_TIMEOUT_MS, TimeUnit.MILLISECONDS),
        )
    }

    /** Выполняет замер 100vh и дожидается ответа: assertion вне колбэка JUnit не видит. */
    private fun evaluateHundredVh(webView: WebView): Double {
        val answered = CountDownLatch(1)
        var raw: String? = null
        onMain {
            webView.evaluateJavascript(HUNDRED_VH_SCRIPT) { value ->
                raw = value
                answered.countDown()
            }
        }
        assertTrue(
            "evaluateJavascript не ответил за $EVAL_TIMEOUT_MS мс",
            answered.await(EVAL_TIMEOUT_MS, TimeUnit.MILLISECONDS),
        )
        val value = raw?.trim()?.toDoubleOrNull()
        assertNotNull("100vh не число: $raw", value)
        return value!!
    }

    private fun onMain(block: () -> Unit) {
        instrumentation.runOnMainSync(block)
    }

    private companion object {
        const val TOLERANCE_CSS_PX = 1.0
        const val LOAD_TIMEOUT_MS = 20_000L
        const val EVAL_TIMEOUT_MS = 10_000L
        const val HUNDRED_VH_SCRIPT =
            "(function(){var d=document.createElement('div');d.style.height='100vh';" +
                "document.body.appendChild(d);var h=d.getBoundingClientRect().height;" +
                "d.remove();return h})()"
    }
}
