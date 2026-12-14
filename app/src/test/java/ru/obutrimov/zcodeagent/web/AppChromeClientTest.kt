package ru.obutrimov.zcodeagent.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppChromeClientTest {

    @Test
    fun releaseHandlesConsoleMessages() {
        assertTrue("в release сообщение консоли обрабатывает приложение", consoleMessageHandled(debug = false))
    }

    @Test
    fun debugLeavesConsoleMessagesToWebView() {
        assertFalse("в debug сообщение консоли уходит поведению WebView по умолчанию", consoleMessageHandled(debug = true))
    }

    @Test
    fun baseClientOverridesConsoleMessage() {
        val overrides = AppChromeClient::class.java.declaredMethods.filter { it.name == "onConsoleMessage" }
        assertTrue("базовый клиент приложения не переопределяет onConsoleMessage", overrides.size == 1)
        assertEquals(AppChromeClient::class.java, overrides.single().declaringClass)
    }

    @Test
    fun allClientsInheritConsolePolicy() {
        assertTrue(
            "основной клиент не наследует AppChromeClient",
            AppChromeClient::class.java.isAssignableFrom(ZcodeWebChromeClient::class.java),
        )
        assertTrue(
            "клиент окна авторизации не наследует AppChromeClient",
            AppChromeClient::class.java.isAssignableFrom(PopupChromeClient::class.java),
        )
        assertTrue(
            "клиент страницы без окна не наследует AppChromeClient",
            AppChromeClient::class.java.isAssignableFrom(BackgroundChromeClient::class.java),
        )
    }

    @Test
    fun baseClientAnswersByBuildKind() {
        assertTrue(
            "в release базовый клиент не обрабатывает сообщение консоли",
            AppChromeClient(debug = false).onConsoleMessage(null),
        )
        assertFalse(
            "в debug базовый клиент забирает сообщение консоли у WebView",
            AppChromeClient(debug = true).onConsoleMessage(null),
        )
    }

    @Test
    fun clientsLeaveConsoleMessageToBase() {
        val clients = listOf(
            "основной клиент" to ZcodeWebChromeClient::class.java,
            "клиент окна авторизации" to PopupChromeClient::class.java,
            "клиент страницы без окна" to BackgroundChromeClient::class.java,
        )
        for ((name, client) in clients) {
            assertTrue(
                "$name переопределяет onConsoleMessage сам",
                client.declaredMethods.none { it.name == "onConsoleMessage" },
            )
        }
    }
}
