package ru.obutrimov.zcodeagent.link

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OAuthStartPolicyTest {

    @Test
    fun sameTabOAuthStartOpensWindow() {
        val actual = opensOAuthWindow(
            "https://zcode.z.ai/remote/v4?sid=abc",
            "https://chat.z.ai/api/oauth/authorize?state=x",
        )
        assertTrue("вход со страницы приложения должен открывать окно авторизации", actual)
    }

    @Test
    fun startFromOAuthPageIgnored() {
        val actual = opensOAuthWindow(
            "https://chat.z.ai/auth?x",
            "https://chat.z.ai/api/oauth/authorize?state=x",
        )
        assertFalse("из окна авторизации новая попытка входа не начинается", actual)
    }

    @Test
    fun vendorTargetRoutedAsUsual() {
        val actual = opensOAuthWindow(
            "https://zcode.z.ai/remote/v4?sid=abc",
            "https://zcode.z.ai/remote/v4",
        )
        assertFalse("навигация внутри хоста приложения идёт штатно", actual)
    }

    @Test
    fun foreignTargetRoutedAsUsual() {
        val actual = opensOAuthWindow(
            "https://zcode.z.ai/remote/v4?sid=abc",
            "https://accounts.google.com/o/oauth2/auth",
        )
        assertFalse("внешний IdP из основной вкладки идёт штатным маршрутом", actual)
    }

    @Test
    fun cleartextTargetRoutedAsUsual() {
        val actual = opensOAuthWindow(
            "https://zcode.z.ai/remote/v4?sid=abc",
            "http://chat.z.ai/api/oauth/authorize",
        )
        assertFalse("cleartext-цель окно авторизации не открывает", actual)
    }

    @Test
    fun missingCurrentPageIgnored() {
        assertFalse(
            "без текущей страницы окно не открывается",
            opensOAuthWindow(null, "https://chat.z.ai/api/oauth/authorize"),
        )
        assertFalse(
            "пустая текущая страница окно не открывает",
            opensOAuthWindow("", "https://chat.z.ai/api/oauth/authorize"),
        )
    }
}
