package ru.obutrimov.zcodeagent.link

import org.junit.Assert.assertEquals
import org.junit.Test

class ScanDecisionTest {

    // Адрес, который кодирует QR-код десктопа: параметры кодированы URL.searchParams.
    private val desktopQr =
        "https://zcode.z.ai/remote/v4?sid=abcd1234&mid=m-1&name=%D0%9C%D0%BE%D0%B9+%D0%9F%D0%9A&app_version=4.2.0"

    @Test
    fun validLinkAmongGarbageConnects() {
        val decision = decideScan(listOf("WIFI:S:home;P:secret;;", desktopQr))
        assertEquals(ScanDecision.Connect(desktopQr), decision)
    }

    @Test
    fun firstValidLinkWins() {
        val second = "https://zcode.z.ai/remote/v4?sid=second"
        assertEquals(ScanDecision.Connect(desktopQr), decideScan(listOf(desktopQr, second)))
    }

    @Test
    fun emptyFrameIsIgnored() {
        assertEquals(ScanDecision.Ignore, decideScan(emptyList()))
        assertEquals(ScanDecision.Ignore, decideScan(listOf("", "   ")))
    }

    @Test
    fun foreignTextIsIgnored() {
        assertEquals(ScanDecision.Ignore, decideScan(listOf("WIFI:S:home;P:secret;;", "hello world")))
    }

    @Test
    fun rejectedLinkKeepsParserReason() {
        val text = "http://zcode.z.ai/remote/v4?sid=abcd1234"
        assertEquals(ScanDecision.Rejected(LinkError.SCHEME_NOT_HTTPS, text), decideScan(listOf(text)))
    }

    @Test
    fun foreignHostAndMissingSidAreRejected() {
        val foreign = "https://example.com/?sid=abcd1234"
        assertEquals(ScanDecision.Rejected(LinkError.HOST_NOT_ALLOWED, foreign), decideScan(listOf(foreign)))
        val noSid = "https://zcode.z.ai/remote/v4"
        assertEquals(ScanDecision.Rejected(LinkError.SID_MISSING, noSid), decideScan(listOf(noSid)))
    }

    @Test
    fun portIsRejectedWithParserReason() {
        val port = "https://zcode.z.ai:8443/remote/v4?sid=abcd1234"
        assertEquals(ScanDecision.Rejected(LinkError.PORT_NOT_DEFAULT, port), decideScan(listOf(port)))
    }

    @Test
    fun rejectedLinkBeatsIgnoredText() {
        val foreign = "https://example.com/"
        assertEquals(ScanDecision.Rejected(LinkError.HOST_NOT_ALLOWED, foreign), decideScan(listOf("hello world", foreign)))
    }

    @Test
    fun brokenUrlLookingTextIsRejected() {
        val broken = "https://zcode.z.ai/rem ote?sid=abcd1234"
        assertEquals(ScanDecision.Rejected(LinkError.MALFORMED, broken), decideScan(listOf(broken)))
    }

    @Test
    fun scannedTextIsTrimmed() {
        val foreign = "https://example.com/"
        assertEquals(ScanDecision.Rejected(LinkError.HOST_NOT_ALLOWED, foreign), decideScan(listOf("  $foreign\n")))
    }
}
