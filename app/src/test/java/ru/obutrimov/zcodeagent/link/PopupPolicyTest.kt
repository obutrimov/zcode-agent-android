package ru.obutrimov.zcodeagent.link

import org.junit.Assert.assertEquals
import org.junit.Test

class PopupPolicyTest {

    @Test
    fun oauthStartOpensWindow() {
        assertEquals(
            PopupStart.OAUTH_WINDOW,
            decidePopupStart("https://chat.z.ai/api/oauth/authorize?provider=google&redirect_uri=x"),
        )
        assertEquals(PopupStart.OAUTH_WINDOW, decidePopupStart("https://chat.z.ai/oauth/google/login"))
        assertEquals(PopupStart.OAUTH_WINDOW, decidePopupStart("https://CHAT.Z.AI/oauth/callback?code=abc&state=xyz"))
    }

    @Test
    fun vendorStartGoesToMainWebView() {
        assertEquals(PopupStart.MAIN_WEBVIEW, decidePopupStart("https://zcode.z.ai/remote/v4?sid=abc"))
        assertEquals(PopupStart.MAIN_WEBVIEW, decidePopupStart("https://zcode.z.ai:443/web-remote/callback?code=abc"))
    }

    @Test
    fun externalStartGoesToCustomTabs() {
        assertEquals(
            PopupStart.EXTERNAL,
            decidePopupStart("https://accounts.google.com/o/oauth2/v2/auth?client_id=x"),
        )
        assertEquals(PopupStart.EXTERNAL, decidePopupStart("https://open.bigmodel.cn/oauth/authorize"))
        assertEquals(PopupStart.EXTERNAL, decidePopupStart("http://example.com/page"))
    }

    @Test
    fun schemeStartGoesToSystem() {
        assertEquals(
            PopupStart.SYSTEM,
            decidePopupStart("intent://scan/#Intent;scheme=https;package=com.example;end"),
        )
        assertEquals(PopupStart.SYSTEM, decidePopupStart("mailto:support@example.com"))
    }

    @Test
    fun blockedStartIsBlocked() {
        val blocked = listOf(
            "javascript:alert(1)",
            "data:text/html;base64,SGVsbG8=",
            "about:blank",
            "http://zcode.z.ai/remote/v4?sid=abc",
            "https://zcode.z.ai:8443/remote/v4?sid=abc",
            "",
            "https://exa mple.com/",
            "zcode.z.ai/remote/v4?sid=abc",
        )
        for (url in blocked) {
            assertEquals(url, PopupStart.BLOCKED, decidePopupStart(url))
        }
    }

    @Test
    fun returnToVendorHostIsRecognised() {
        assertEquals(
            PopupNavigation.RETURNED,
            decidePopupNavigation("https://zcode.z.ai/web-remote/callback?code=abc&state=xyz"),
        )
        assertEquals(PopupNavigation.RETURNED, decidePopupNavigation("https://zcode.z.ai/remote/v4?sid=abc"))
    }

    @Test
    fun idpHostsAreAllowed() {
        val allowed = listOf(
            "https://accounts.google.com/signin/oauth",
            "http://accounts.google.com/signin/oauth",
            "https://github.com/login/oauth/authorize?client_id=x",
            "https://chat.z.ai/oauth/google/login",
            "https://chat.z.ai/oauth/callback?code=abc&state=xyz",
            "https://open.bigmodel.cn/oauth/authorize",
            "https://accounts.google.com:8443/signin/oauth",
            "http://accounts.google.com:8080/signin/oauth",
        )
        for (url in allowed) {
            assertEquals(url, PopupNavigation.ALLOW, decidePopupNavigation(url))
        }
    }

    @Test
    fun forbiddenSchemesBlockedInsideWindow() {
        val blocked = listOf(
            "javascript:window.close()",
            "data:text/html;base64,SGVsbG8=",
            "file:///data/local/tmp/poc.html",
            "about:blank",
            "blob:https://accounts.google.com/1234",
            "content://contacts/people/1",
        )
        for (url in blocked) {
            assertEquals(url, PopupNavigation.BLOCKED, decidePopupNavigation(url))
        }
    }

    @Test
    fun cleartextVendorHostBlockedInsideWindow() {
        assertEquals(PopupNavigation.BLOCKED, decidePopupNavigation("http://zcode.z.ai/remote/v4?sid=abc"))
    }

    @Test
    fun nonHttpSchemesBlockedInsideWindow() {
        val blocked = listOf(
            "intent://accounts.google.com/signin#Intent;scheme=https;package=com.google.android.gms;end",
            "market://details?id=com.example",
            "tel:+71234567890",
        )
        for (url in blocked) {
            assertEquals(url, PopupNavigation.BLOCKED, decidePopupNavigation(url))
        }
    }

    @Test
    fun malformedUrlBlocked() {
        val malformed = listOf(
            "",
            "   ",
            "https://exa mple.com/",
            "zcode.z.ai/web-remote/callback?code=abc",
        )
        for (url in malformed) {
            assertEquals(url, PopupNavigation.BLOCKED, decidePopupNavigation(url))
            assertEquals(url, PopupStart.BLOCKED, decidePopupStart(url))
        }
    }
}
