package ru.obutrimov.zcodeagent.link

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrustedHostTest {

    @Test
    fun vendorHostIsTrusted() {
        assertTrue(isTrustedHost("zcode.z.ai"))
    }

    @Test
    fun oauthHostIsTrusted() {
        assertTrue(isTrustedHost("chat.z.ai"))
    }

    @Test
    fun nullIsNotTrusted() {
        assertFalse(isTrustedHost(null))
    }

    @Test
    fun subdomainIsNotTrusted() {
        assertFalse(isTrustedHost("sub.zcode.z.ai"))
    }

    @Test
    fun lookalikeIsNotTrusted() {
        assertFalse(isTrustedHost("zcode.z.ai.evil.com"))
        assertFalse(isTrustedHost("zcode.z.ai.com"))
    }

    @Test
    fun caseInsensitive() {
        assertTrue(isTrustedHost("ZCODE.Z.AI"))
        assertTrue(isTrustedHost("Chat.Z.AI"))
    }
}
