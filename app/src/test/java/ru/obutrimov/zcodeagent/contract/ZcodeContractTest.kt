package ru.obutrimov.zcodeagent.contract

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ZcodeContractTest {

    @Test
    fun hostIsBareDomainWithoutSchemeOrPort() {
        assertEquals("zcode.z.ai", ZcodeContract.HOST)
        assertFalse(ZcodeContract.HOST.contains("://"))
        assertFalse(ZcodeContract.HOST.contains(':'))
    }

    @Test
    fun originIsHttpsHost() {
        assertEquals("https://" + ZcodeContract.HOST, ZcodeContract.ORIGIN)
        assertEquals("https://zcode.z.ai", ZcodeContract.ORIGIN)
    }

    @Test
    fun pathPrefixIsRemoteV4() {
        assertTrue(ZcodeContract.PATH_PREFIX.startsWith("/remote/v4"))
        assertEquals("/remote/v4", ZcodeContract.PATH_PREFIX)
    }

    @Test
    fun diagnosticStatesContainSessionExpiredAndDesktopDisconnected() {
        assertTrue(ZcodeContract.SPA_DIAGNOSTIC_STATES.contains("session-expired"))
        assertTrue(ZcodeContract.SPA_DIAGNOSTIC_STATES.contains("desktop-disconnected"))
        assertEquals(9, ZcodeContract.SPA_DIAGNOSTIC_STATES.size)
        assertEquals(
            ZcodeContract.SPA_DIAGNOSTIC_STATES.size,
            ZcodeContract.SPA_DIAGNOSTIC_STATES.toSet().size,
        )
    }

    @Test
    fun sidStorageKeyIsNotEmpty() {
        assertTrue(ZcodeContract.SID_QUERY_PARAM.isNotBlank())
        assertEquals("sid", ZcodeContract.SID_QUERY_PARAM)
    }

    @Test
    fun localStorageKeysMatchVendorValues() {
        assertEquals("zcodejwmtoken", ZcodeContract.LOCAL_STORAGE_TOKEN_KEY)
        assertEquals("oauth:active_provider", ZcodeContract.LOCAL_STORAGE_OAUTH_PROVIDER_KEY)
        assertEquals(
            "oauth:github:access_token",
            ZcodeContract.OAUTH_ACCESS_TOKEN_KEY_PREFIX + "github" + ZcodeContract.OAUTH_ACCESS_TOKEN_KEY_SUFFIX,
        )
    }

    @Test
    fun oauthRedirectHostDiffersFromClientHost() {
        assertEquals("chat.z.ai", ZcodeContract.OAUTH_REDIRECT_HOST)
        assertTrue(ZcodeContract.OAUTH_REDIRECT_HOST != ZcodeContract.HOST)
    }
}
