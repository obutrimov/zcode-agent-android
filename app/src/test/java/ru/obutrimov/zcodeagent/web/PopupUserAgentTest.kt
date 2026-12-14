package ru.obutrimov.zcodeagent.web

import org.junit.Assert.assertEquals
import org.junit.Test

class PopupUserAgentTest {

    private val systemUa =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8 Build/AP1A.240505.004; wv) " +
            "AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/158.0.8127.92 Mobile Safari/537.36"

    @Test
    fun webviewMarkerRemoved() {
        assertEquals(
            "Mozilla/5.0 (Linux; Android 14; Pixel 8 Build/AP1A.240505.004) " +
                "AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/158.0.8127.92 Mobile Safari/537.36",
            popupUserAgent(systemUa),
        )
    }

    @Test
    fun reducedUserAgentSupported() {
        assertEquals(
            "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/158.0.0.0 Mobile Safari/537.36",
            popupUserAgent(
                "Mozilla/5.0 (Linux; Android 10; K; wv) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/158.0.0.0 Mobile Safari/537.36",
            ),
        )
    }

    @Test
    fun userAgentWithoutMarkerUnchanged() {
        val browserUa =
            "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/158.0.0.0 Mobile Safari/537.36"
        assertEquals(browserUa, popupUserAgent(browserUa))
    }

    @Test
    fun emptyUserAgentUnchanged() {
        assertEquals("", popupUserAgent(""))
    }

    @Test
    fun webviewBrandReplacedByBrowser() {
        assertEquals("Google Chrome", browserBrand("Android WebView"))
    }

    @Test
    fun otherBrandsKept() {
        assertEquals("Chromium", browserBrand("Chromium"))
        assertEquals("Not?A_Brand", browserBrand("Not?A_Brand"))
    }
}
