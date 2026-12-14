package ru.obutrimov.zcodeagent.link

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PopupFlowTest {

    @Test
    fun callbackPageStaysOpenUntilItNavigates() {
        val flow = PopupFlow()
        assertEquals(
            PopupStep.ALLOW,
            flow.onNavigate("https://chat.z.ai/api/oauth/authorize?provider=google&redirect_uri=x"),
        )
        assertEquals(
            PopupStep.ALLOW,
            flow.onNavigate("https://zcode.z.ai/web-remote/callback?code=abc&state=xyz"),
        )
        assertFalse(flow.isCompleted)
        assertEquals(PopupStep.CLOSE, flow.onNavigate("https://zcode.z.ai/web-remote"))
        assertTrue(flow.isCompleted)
    }

    @Test
    fun anyNavigationAfterReturnClosesWindow() {
        val flow = PopupFlow()
        assertEquals(
            PopupStep.ALLOW,
            flow.onNavigate("https://zcode.z.ai/web-remote/callback?code=abc&state=xyz"),
        )
        assertEquals(PopupStep.CLOSE, flow.onNavigate("https://example.com/docs"))
        assertTrue(flow.isCompleted)
    }

    @Test
    fun blockedSchemeKeepsFlowOpen() {
        val flow = PopupFlow()
        assertEquals(
            PopupStep.ALLOW,
            flow.onNavigate("https://accounts.google.com/signin/oauth"),
        )
        assertEquals(
            PopupStep.BLOCKED,
            flow.onNavigate("intent://accounts.google.com/signin#Intent;scheme=https;package=com.google.android.gms;end"),
        )
        assertFalse(flow.isCompleted)
        assertEquals(
            PopupStep.ALLOW,
            flow.onNavigate("https://zcode.z.ai/web-remote/callback?code=abc&state=xyz"),
        )
    }

    @Test
    fun blockedSchemeAfterReturnKeepsFlowOpen() {
        val flow = PopupFlow()
        assertEquals(
            PopupStep.ALLOW,
            flow.onNavigate("https://zcode.z.ai/web-remote/callback?code=abc&state=xyz"),
        )
        assertEquals(
            PopupStep.BLOCKED,
            flow.onNavigate("intent://accounts.google.com/signin#Intent;end"),
        )
        assertFalse(flow.isCompleted)
        assertEquals(PopupStep.CLOSE, flow.onNavigate("https://zcode.z.ai/web-remote"))
    }

    @Test
    fun idpChainKeepsFlowOpen() {
        val flow = PopupFlow()
        val chain = listOf(
            "https://chat.z.ai/api/oauth/authorize?provider=google",
            "https://accounts.google.com/signin/oauth?client_id=x",
            "https://chat.z.ai/oauth/callback?code=abc&state=xyz",
            "http://example.com/page",
        )
        for (url in chain) {
            assertEquals(url, PopupStep.ALLOW, flow.onNavigate(url))
        }
        assertFalse(flow.isCompleted)
    }

    @Test
    fun navigationAfterCompletionIsIgnored() {
        val flow = PopupFlow()
        assertEquals(
            PopupStep.ALLOW,
            flow.onNavigate("https://zcode.z.ai/web-remote/callback?code=abc&state=xyz"),
        )
        assertEquals(PopupStep.CLOSE, flow.onNavigate("https://zcode.z.ai/web-remote"))
        assertEquals(PopupStep.BLOCKED, flow.onNavigate("https://zcode.z.ai/remote/v4?sid=abc"))
        assertTrue(flow.isCompleted)
    }

    @Test
    fun freshFlowIsNotCompleted() {
        assertFalse(PopupFlow().isCompleted)
    }
}
