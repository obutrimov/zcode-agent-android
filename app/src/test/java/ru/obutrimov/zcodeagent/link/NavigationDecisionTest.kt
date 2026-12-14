package ru.obutrimov.zcodeagent.link

import org.junit.Assert.assertEquals
import org.junit.Test

class NavigationDecisionTest {

    @Test
    fun vendorHostIsInternal() {
        assertEquals(NavigationDecision.Internal, decideNavigation("https://zcode.z.ai/remote/v4?sid=x"))
    }

    @Test
    fun explicitDefaultPortIsInternal() {
        assertEquals(NavigationDecision.Internal, decideNavigation("https://zcode.z.ai:443/remote/v4?sid=x"))
    }

    @Test
    fun oauthHostIsInternal() {
        assertEquals(NavigationDecision.InternalOauth, decideNavigation("https://chat.z.ai/web-remote"))
    }

    @Test
    fun otherHttpsHostIsExternal() {
        assertEquals(NavigationDecision.External("https://example.com/page"), decideNavigation("https://example.com/page"))
        assertEquals(
            NavigationDecision.External("https://example.com:8080/page"),
            decideNavigation("https://example.com:8080/page"),
        )
    }

    @Test
    fun intentSchemeIsNonHttp() {
        val rawUrl = "intent://scan/#Intent;scheme=https;end"
        assertEquals(NavigationDecision.NonHttpScheme(rawUrl), decideNavigation(rawUrl))
    }

    @Test
    fun customSchemeIsNonHttp() {
        assertEquals(NavigationDecision.NonHttpScheme("mailto:support@example.com"), decideNavigation("mailto:support@example.com"))
    }

    @Test
    fun httpVendorHostBlocked() {
        assertEquals(
            NavigationDecision.Blocked(NavBlockReason.CLEARTEXT_VENDOR_HOST),
            decideNavigation("http://zcode.z.ai/remote/v4?sid=x"),
        )
    }

    @Test
    fun forbiddenSchemesBlocked() {
        val forbidden = listOf(
            "javascript:alert(1)",
            "data:text/html;base64,SGVsbG8=",
            "file:///data/local/tmp/poc.html",
            "content://media/external/images/1",
            "blob:https://zcode.z.ai/8c57e5a0",
        )
        for (url in forbidden) {
            assertEquals(NavigationDecision.Blocked(NavBlockReason.FORBIDDEN_SCHEME), decideNavigation(url))
        }
    }

    @Test
    fun aboutBlankIsForbidden() {
        assertEquals(NavigationDecision.Blocked(NavBlockReason.FORBIDDEN_SCHEME), decideNavigation("about:blank"))
    }

    @Test
    fun nonDefaultPortBlocked() {
        assertEquals(
            NavigationDecision.Blocked(NavBlockReason.PORT_NOT_DEFAULT),
            decideNavigation("https://zcode.z.ai:8443/remote/v4?sid=x"),
        )
    }

    @Test
    fun cleartextWithPortPrefersPortReason() {
        assertEquals(
            NavigationDecision.Blocked(NavBlockReason.PORT_NOT_DEFAULT),
            decideNavigation("http://zcode.z.ai:8080/remote/v4?sid=x"),
        )
    }

    @Test
    fun uppercaseHostIsInternal() {
        assertEquals(NavigationDecision.Internal, decideNavigation("https://ZCODE.Z.AI/remote/v4?sid=x"))
    }

    @Test
    fun malformedUrlBlocked() {
        assertEquals(NavigationDecision.Blocked(NavBlockReason.MALFORMED), decideNavigation(""))
        assertEquals(NavigationDecision.Blocked(NavBlockReason.MALFORMED), decideNavigation("https://exa mple.com/"))
        assertEquals(NavigationDecision.Blocked(NavBlockReason.MALFORMED), decideNavigation("zcode.z.ai/remote/v4?sid=x"))
    }
}
