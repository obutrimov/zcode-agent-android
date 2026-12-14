package ru.obutrimov.zcodeagent.link

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkParserTest {

    private fun reasonOf(raw: String): LinkError {
        val result = LinkParser.parse(raw)
        assertTrue("ожидался Invalid для <$raw>, получено $result", result is LinkParseResult.Invalid)
        return (result as LinkParseResult.Invalid).reason
    }

    private fun validUrlOf(raw: String): String {
        val result = LinkParser.parse(raw)
        assertTrue("ожидался Valid для <$raw>, получено $result", result is LinkParseResult.Valid)
        return (result as LinkParseResult.Valid).link.url
    }

    @Test
    fun httpSchemeRejected() {
        assertEquals(LinkError.SCHEME_NOT_HTTPS, reasonOf("http://zcode.z.ai/remote/v4?sid=x"))
    }

    @Test
    fun relativeUrlRejectedAsScheme() {
        assertEquals(LinkError.SCHEME_NOT_HTTPS, reasonOf("zcode.z.ai/remote/v4?sid=x"))
    }

    @Test
    fun foreignHostRejected() {
        assertEquals(LinkError.HOST_NOT_ALLOWED, reasonOf("https://evil.com/remote/v4?sid=x"))
        assertEquals(LinkError.HOST_NOT_ALLOWED, reasonOf("https://chat.z.ai/remote/v4?sid=x"))
    }

    @Test
    fun hostLookalikeRejected() {
        assertEquals(LinkError.HOST_NOT_ALLOWED, reasonOf("https://zcode.z.ai.evil.com/remote/v4?sid=x"))
        assertEquals(LinkError.HOST_NOT_ALLOWED, reasonOf("https://zcode.z.ai@evil.com?sid=x"))
        assertEquals(LinkError.HOST_NOT_ALLOWED, reasonOf("https://evil.com#@zcode.z.ai?sid=x"))
    }

    @Test
    fun sidMissingRejected() {
        assertEquals(LinkError.SID_MISSING, reasonOf("https://zcode.z.ai/remote/v4"))
        assertEquals(LinkError.SID_MISSING, reasonOf("https://zcode.z.ai/remote/v4?sid="))
    }

    @Test
    fun sidOnlySpacesRejected() {
        assertEquals(LinkError.SID_MISSING, reasonOf("https://zcode.z.ai/remote/v4?sid=%20%20%20"))
    }

    @Test
    fun uppercaseSidParamIgnored() {
        assertEquals(LinkError.SID_MISSING, reasonOf("https://zcode.z.ai/remote/v4?SID=abcdef"))
    }

    @Test
    fun duplicateSidFirstWins() {
        assertEquals(
            "https://zcode.z.ai/remote/v4?sid=first&sid=",
            validUrlOf("https://zcode.z.ai/remote/v4?sid=first&sid="),
        )
        assertEquals(LinkError.SID_MISSING, reasonOf("https://zcode.z.ai/remote/v4?sid=&sid=second"))
    }

    @Test
    fun sidPercentDecoded() {
        assertEquals(
            "https://zcode.z.ai/remote/v4?%73%69%64=secret1",
            validUrlOf("https://zcode.z.ai/remote/v4?%73%69%64=secret1"),
        )
        assertEquals(
            "https://zcode.z.ai/remote/v4?sid=a%20b",
            validUrlOf("https://zcode.z.ai/remote/v4?sid=a%20b"),
        )
    }

    @Test
    fun sidPlusKeptLiteral() {
        assertEquals(
            "https://zcode.z.ai/remote/v4?sid=+",
            validUrlOf("https://zcode.z.ai/remote/v4?sid=+"),
        )
        assertEquals(
            "https://zcode.z.ai/remote/v4?sid=a+b",
            validUrlOf("https://zcode.z.ai/remote/v4?sid=a+b"),
        )
    }

    @Test
    fun invalidCarriesReason() {
        assertEquals(LinkError.BLANK, reasonOf(""))
        assertEquals(LinkError.BLANK, reasonOf("   "))
        assertEquals(LinkError.MALFORMED, reasonOf("https://zcode.z.ai/remote/v4?sid=abc def"))
        assertEquals(LinkError.SCHEME_NOT_HTTPS, reasonOf("ftp://zcode.z.ai/remote/v4?sid=x"))
        assertEquals(LinkError.HOST_NOT_ALLOWED, reasonOf("https://evil.com/remote/v4?sid=x"))
        assertEquals(LinkError.PORT_NOT_DEFAULT, reasonOf("https://zcode.z.ai:8443/remote/v4?sid=x"))
        assertEquals(LinkError.SID_MISSING, reasonOf("https://zcode.z.ai/remote/v4?SID=x"))
    }

    @Test
    fun validLinkNormalized() {
        assertEquals(
            "https://zcode.z.ai/remote/v4?sid=abcd1234",
            validUrlOf("  https://Zcode.Z.AI/remote/v4?sid=abcd1234#fragment  "),
        )
    }

    @Test
    fun uppercaseSchemeNormalized() {
        assertEquals(
            "https://zcode.z.ai/remote/v4?sid=x",
            validUrlOf("HTTPS://zcode.z.ai/remote/v4?sid=x"),
        )
    }

    @Test
    fun explicitDefaultPortDropped() {
        assertEquals(
            "https://zcode.z.ai/remote/v4?sid=x",
            validUrlOf("https://zcode.z.ai:443/remote/v4?sid=x"),
        )
    }

    @Test
    fun malformedRejected() {
        assertEquals(LinkError.MALFORMED, reasonOf("https://zcode.z.ai/remote/v4?sid=abc def"))
    }

    @Test
    fun nonDefaultPortRejected() {
        assertEquals(LinkError.PORT_NOT_DEFAULT, reasonOf("https://zcode.z.ai:8443/remote/v4?sid=x"))
    }
}
