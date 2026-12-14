package ru.obutrimov.zcodeagent.web

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import android.webkit.WebView
import androidx.datastore.preferences.core.edit
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import ru.obutrimov.zcodeagent.MainActivity
import ru.obutrimov.zcodeagent.R
import ru.obutrimov.zcodeagent.contract.ZcodeContract
import ru.obutrimov.zcodeagent.session.SessionDataStoreFactory

/**
 * UI-сценарии этапа 1 на реальной Activity.
 *
 * Взаимодействие идёт по дереву доступности (`UiAutomation`), а не Espresso: экран
 * целиком нарисован Compose, у узлов нет собственных View, поэтому `Espresso.onView`
 * их не видит, а `compose-ui-test` в зависимостях модуля нет (его добавление
 * потребовало бы правки build-файлов). Дерево доступности — то же, что видит
 * пользователь с TalkBack, поэтому действия «ввести текст», «нажать кнопку» и
 * проверка «виден текст» остаются наблюдаемыми снаружи.
 *
 * Строки берутся из ресурсов, а не литералами. Сети тест не требует: все ссылки
 * отбраковываются валидацией до загрузки.
 */
@RunWith(AndroidJUnit4::class)
class MainActivityUiTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext

    @Before
    fun resetSessionStore() {
        // MainActivity автозагружает lastLink: без очистки экран сразу ушёл бы в Loading.
        runBlocking {
            SessionDataStoreFactory.get(context).edit { it.clear() }
        }
    }

    @Test
    fun invalidSchemeShowsErrorAndDoesNotLoad() {
        ActivityScenario.launch(MainActivity::class.java).use {
            typeIntoLinkField("http://${ZcodeContract.HOST}/remote/v4?sid=abc")
            clickButton(context.getString(R.string.action_open))

            waitForText(context.getString(R.string.error_scheme_not_https))
            assertNull("WebView не должен начинать загрузку", currentWebViewUrl())
        }
    }

    @Test
    fun foreignHostShowsReason() {
        ActivityScenario.launch(MainActivity::class.java).use {
            // Внешний хост без sid: первым срабатывает отказ по хосту.
            typeIntoLinkField("https://example.com/")
            clickButton(context.getString(R.string.action_open))

            waitForText(context.getString(R.string.error_host_not_allowed, ZcodeContract.HOST))
            assertNull("WebView не должен начинать загрузку", currentWebViewUrl())
        }
    }

    @Test
    fun noSavedLinkShowsInputScreen() {
        ActivityScenario.launch(MainActivity::class.java).use {
            waitForNode("поле ввода") { it.isEditable }
            waitForButton(context.getString(R.string.action_open))
        }
    }

    /**
     * Смена конфигурации не пересоздаёт ни Activity, ни WebView: экземпляр
     * из [WebViewHolder] и его URL остаются прежними (инвариант 1, AGENTS.md).
     */
    @Test
    fun rotationKeepsSameWebView() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            waitForNode("поле ввода") { it.isEditable }
            val before = webViewHolderInstance()
            val urlBefore = webViewHolderUrl()

            scenario.onActivity {
                it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            }
            awaitOrientation(scenario, Configuration.ORIENTATION_LANDSCAPE)

            try {
                val after = webViewHolderInstance()
                assertSame("WebView пересоздан при повороте", before, after)
                assertEquals("URL изменился при повороте", urlBefore, webViewHolderUrl())
            } finally {
                scenario.onActivity {
                    it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                }
            }
        }
    }

    // region работа с деревом доступности

    private fun typeIntoLinkField(text: String) {
        val field = waitForNode("поле ввода") { it.isEditable }
        val arguments = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        assertTrue(
            "поле ввода не приняло ACTION_SET_TEXT",
            field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments),
        )
    }

    private fun clickButton(label: String) {
        val clickable = waitForButton(label)
        assertTrue("кнопка «$label» не нажалась", clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK))
    }

    /**
     * Кнопка в дереве Compose: подпись — дочерний узел, кликабельный узел — родитель.
     * Поэтому ищется подпись, а действие выполняется на ближайшем кликабельном предке.
     */
    private fun waitForButton(label: String): AccessibilityNodeInfo {
        val textNode = waitForNode("кнопка «$label»") { it.textMatches(label) }
        return generateSequence(textNode) { it.parent }.firstOrNull { it.isClickable }
            ?: throw AssertionError("у подписи «$label» нет кликабельного предка")
    }

    private fun waitForText(text: String) {
        waitForNode("текст «$text»") { it.textMatches(text) }
    }

    private fun AccessibilityNodeInfo.textMatches(expected: String): Boolean =
        text?.toString() == expected || contentDescription?.toString() == expected

    private fun waitForNode(
        what: String,
        timeoutMs: Long = TIMEOUT_MS,
        predicate: (AccessibilityNodeInfo) -> Boolean,
    ): AccessibilityNodeInfo {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < deadline) {
            findNode(instrumentation.uiAutomation.rootInActiveWindow, predicate)?.let { return it }
            Thread.sleep(POLL_INTERVAL_MS)
        }
        fail("не дождались узла: $what")
        throw AssertionError(what)
    }

    private fun findNode(
        root: AccessibilityNodeInfo?,
        predicate: (AccessibilityNodeInfo) -> Boolean,
    ): AccessibilityNodeInfo? {
        if (root == null) return null
        if (predicate(root)) return root
        for (index in 0 until root.childCount) {
            val child = root.getChild(index) ?: continue
            findNode(child, predicate)?.let { return it }
        }
        return null
    }

    /** URL единственного WebView процесса: null, если навигация не начиналась. */
    private fun currentWebViewUrl(): String? = webViewHolderUrl()

    private fun webViewHolderUrl(): String? {
        var url: String? = null
        instrumentation.runOnMainSync {
            url = WebViewHolder.obtain(context).url
        }
        return url
    }

    private fun webViewHolderInstance(): WebView {
        var view: WebView? = null
        instrumentation.runOnMainSync {
            view = WebViewHolder.obtain(context)
        }
        return requireNotNull(view)
    }

    private fun awaitOrientation(scenario: ActivityScenario<MainActivity>, expected: Int) {
        val deadline = SystemClock.uptimeMillis() + TIMEOUT_MS
        while (SystemClock.uptimeMillis() < deadline) {
            var orientation = Configuration.ORIENTATION_UNDEFINED
            scenario.onActivity {
                orientation = it.resources.configuration.orientation
            }
            if (orientation == expected) return
            Thread.sleep(POLL_INTERVAL_MS)
        }
        fail("ориентация не стала $expected за ${TIMEOUT_MS} мс")
    }

    // endregion

    private companion object {
        const val TIMEOUT_MS = 15_000L
        const val POLL_INTERVAL_MS = 100L
    }
}
