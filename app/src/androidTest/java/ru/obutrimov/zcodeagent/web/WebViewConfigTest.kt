package ru.obutrimov.zcodeagent.web

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import ru.obutrimov.zcodeagent.settings.SessionSettings

/**
 * Проверяет фактические значения настроек, которые выставляет
 * [createConfiguredWebView], на устройстве: таблица «Настройки WebView» спецификации этапа 1.
 *
 * Все обращения к WebView идут на главном потоке: методы WebView проверяют поток
 * и бросают RuntimeException при вызове с другого. Поэтому значения читаются в
 * снимок на главном потоке, а утверждения делаются в тестовом потоке.
 *
 * Геттера нет у renderer priority и у флага отладки содержимого — эти два пункта
 * таблицы здесь проверяются только настолько, насколько позволяет API:
 * [rendererPriorityIsImportant] подтверждает, что экземпляр создан
 * [createConfiguredWebView] с настройками из неё, а само значение priority
 * помечается пропущенным.
 */
@RunWith(AndroidJUnit4::class)
class WebViewConfigTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var context: Context
    private lateinit var webView: WebView

    private data class Snapshot(
        val javaScriptEnabled: Boolean,
        val domStorageEnabled: Boolean,
        val databaseEnabled: Boolean,
        val mediaPlaybackRequiresUserGesture: Boolean,
        val supportMultipleWindows: Boolean,
        val javaScriptCanOpenWindowsAutomatically: Boolean,
        val mixedContentMode: Int,
        val allowFileAccess: Boolean,
        val allowContentAccess: Boolean,
        val allowFileAccessFromFileURLs: Boolean,
        val allowUniversalAccessFromFileURLs: Boolean,
        val builtInZoomControls: Boolean,
        val displayZoomControls: Boolean,
        val userAgent: String,
        val defaultUserAgent: String,
    )

    @Before
    fun createWebViewOnMainThread() {
        context = instrumentation.targetContext
        instrumentation.runOnMainSync {
            webView = createConfiguredWebView(context)
        }
    }

    @After
    fun destroyWebViewOnMainThread() {
        instrumentation.runOnMainSync {
            webView.destroy()
        }
    }

    @Test
    fun allSettingsMatchSpec() {
        val actual = snapshot()

        assertTrue("javaScriptEnabled", actual.javaScriptEnabled)
        assertTrue("domStorageEnabled", actual.domStorageEnabled)
        assertFalse("mediaPlaybackRequiresUserGesture", actual.mediaPlaybackRequiresUserGesture)
        assertTrue("supportMultipleWindows", actual.supportMultipleWindows)
        assertTrue(
            "javaScriptCanOpenWindowsAutomatically",
            actual.javaScriptCanOpenWindowsAutomatically,
        )
        assertEquals(
            "mixedContentMode",
            WebSettings.MIXED_CONTENT_NEVER_ALLOW,
            actual.mixedContentMode,
        )
        assertFalse("allowFileAccess", actual.allowFileAccess)
        assertFalse("allowContentAccess", actual.allowContentAccess)
        assertFalse("allowFileAccessFromFileURLs", actual.allowFileAccessFromFileURLs)
        assertFalse("allowUniversalAccessFromFileURLs", actual.allowUniversalAccessFromFileURLs)
        assertEquals(
            "builtInZoomControls",
            SessionSettings.current?.pinchZoom == true,
            actual.builtInZoomControls,
        )
        assertFalse("displayZoomControls", actual.displayZoomControls)
    }

    @Test
    fun pinchZoomControlsFollowSetting() {
        instrumentation.runOnMainSync {
            applyCommonSettings(webView, pinchZoom = true)
        }
        var actual = snapshot()
        assertTrue("builtInZoomControls", actual.builtInZoomControls)
        assertFalse("displayZoomControls", actual.displayZoomControls)

        instrumentation.runOnMainSync {
            applyCommonSettings(webView, pinchZoom = false)
        }
        actual = snapshot()
        assertFalse("builtInZoomControls", actual.builtInZoomControls)
        assertFalse("displayZoomControls", actual.displayZoomControls)
    }

    /**
     * `setDatabaseEnabled` устарел с API 19, и современный Chromium игнорирует
     * присваивание: геттер возвращает false. Требование спецификации к коду —
     * присваивание `databaseEnabled = true` ([createConfiguredWebView]) — проверяемо
     * только там, где платформа его сохраняет. Эталон — пригодный WebView с тем же
     * присваиванием: если платформа значение не сохраняет, проверять нечего, и тест
     * помечается пропущенным, а не выдаёт ложный провал.
     */
    @Test
    fun databaseEnabledIsApplied() {
        Assume.assumeTrue(
            "платформа игнорирует setDatabaseEnabled (устарел с API 19): " +
                "эталонный WebView тоже читает false",
            referenceDatabaseEnabled(),
        )
        assertTrue("databaseEnabled", snapshot().databaseEnabled)
    }

    @Test
    fun userAgentIsSystemDefault() {
        // UA не присваивается: любое отличие означало бы подмену, запрещённую спецификацией.
        val actual = snapshot()
        assertEquals(
            "settings.userAgentString",
            actual.defaultUserAgent,
            actual.userAgent,
        )
    }

    /**
     * Renderer priority задаётся в [createConfiguredWebView], но прочитать значение
     * через API нельзя: у `setRendererPriorityPolicy` нет геттера. Проверяем
     * доступное — экземпляр создан этой фабрикой и её настройки применены,
     * остальное помечаем пропущенным.
     */
    @Test
    fun rendererPriorityIsImportant() {
        val actual = snapshot()
        assertTrue("javaScriptEnabled", actual.javaScriptEnabled)
        assertTrue("domStorageEnabled", actual.domStorageEnabled)
        assertFalse("mediaPlaybackRequiresUserGesture", actual.mediaPlaybackRequiresUserGesture)
        assertTrue("supportMultipleWindows", actual.supportMultipleWindows)
        assertEquals(
            "mixedContentMode",
            WebSettings.MIXED_CONTENT_NEVER_ALLOW,
            actual.mixedContentMode,
        )

        Assume.assumeTrue(
            "RENDERER_PRIORITY_IMPORTANT нельзя прочитать через API WebView: " +
                "у setRendererPriorityPolicy нет геттера",
            false,
        )
    }

    @Test
    fun cookiesAccepted() {
        assertTrue("CookieManager.acceptCookie", CookieManager.getInstance().acceptCookie())
    }

    @Test
    fun thirdPartyCookiesAcceptedForThisWebView() {
        // Геттер CookieManager.acceptThirdPartyCookies(webView) читает флаг
        // именно этого инстанса WebView (API 21+), а не процесса.
        var accepted = false
        instrumentation.runOnMainSync {
            accepted = CookieManager.getInstance().acceptThirdPartyCookies(webView)
        }
        assertTrue("CookieManager.acceptThirdPartyCookies", accepted)
    }

    /**
     * Класс приложения создаётся только для основного WebView: по настройке он держит окно видимым
     * при остановке Activity. Окно авторизации живёт в диалоге и остаётся обычным.
     */
    @Test
    fun mainWebViewIsAppWebView() {
        assertTrue("createConfiguredWebView создал не AppWebView: ${webView.javaClass.name}", webView is AppWebView)
        lateinit var popup: WebView
        instrumentation.runOnMainSync {
            popup = createPopupWebView(context)
        }
        try {
            assertFalse("окно авторизации создано классом приложения", popup is AppWebView)
        } finally {
            instrumentation.runOnMainSync {
                popup.destroy()
            }
        }
    }

    @Test
    fun popupUserAgentHasNoWebviewMarker() {
        // Окно авторизации представляется браузером: иначе Google блокирует OAuth (disallowed_useragent).
        lateinit var popup: WebView
        instrumentation.runOnMainSync {
            popup = createPopupWebView(context)
        }
        try {
            var userAgent = ""
            var defaultUserAgent = ""
            instrumentation.runOnMainSync {
                userAgent = popup.settings.userAgentString
                defaultUserAgent = WebSettings.getDefaultUserAgent(context)
            }
            assertEquals(defaultUserAgent.replace("; wv)", ")"), userAgent)
            assertFalse(userAgent.contains("; wv"))
        } finally {
            instrumentation.runOnMainSync {
                popup.destroy()
            }
        }
    }

    /** Читает databaseEnabled эталонного WebView сразу после присваивания. */
    @Suppress("DEPRECATION")
    private fun referenceDatabaseEnabled(): Boolean {
        var value = false
        instrumentation.runOnMainSync {
            val reference = WebView(context)
            reference.settings.databaseEnabled = true
            value = reference.settings.databaseEnabled
            reference.destroy()
        }
        return value
    }

    @Suppress("DEPRECATION")
    private fun snapshot(): Snapshot {
        lateinit var result: Snapshot
        instrumentation.runOnMainSync {
            val settings = webView.settings
            result = Snapshot(
                javaScriptEnabled = settings.javaScriptEnabled,
                domStorageEnabled = settings.domStorageEnabled,
                databaseEnabled = settings.databaseEnabled,
                mediaPlaybackRequiresUserGesture = settings.mediaPlaybackRequiresUserGesture,
                supportMultipleWindows = settings.supportMultipleWindows(),
                javaScriptCanOpenWindowsAutomatically =
                    settings.javaScriptCanOpenWindowsAutomatically,
                mixedContentMode = settings.mixedContentMode,
                allowFileAccess = settings.allowFileAccess,
                allowContentAccess = settings.allowContentAccess,
                allowFileAccessFromFileURLs = settings.allowFileAccessFromFileURLs,
                allowUniversalAccessFromFileURLs = settings.allowUniversalAccessFromFileURLs,
                builtInZoomControls = settings.builtInZoomControls,
                displayZoomControls = settings.displayZoomControls,
                userAgent = settings.userAgentString,
                defaultUserAgent = WebSettings.getDefaultUserAgent(context),
            )
        }
        return result
    }
}
