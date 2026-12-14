package ru.obutrimov.zcodeagent.link

import org.junit.Assert.assertEquals
import org.junit.Test

class ScanGateTest {

    private val link = "https://zcode.z.ai/remote/v4?sid=abcd1234"
    private val foreign = "https://example.com/"

    @Test
    fun validLinkIsDeliveredOnce() {
        val gate = ScanGate()
        assertEquals(ScanDecision.Connect(link), gate.accept(listOf(link)))
        assertEquals("годная ссылка ушла повторно", ScanDecision.Ignore, gate.accept(listOf(link)))
    }

    @Test
    fun sameRejectedTextIsReportedOnce() {
        val gate = ScanGate()
        assertEquals(ScanDecision.Rejected(LinkError.HOST_NOT_ALLOWED, foreign), gate.accept(listOf(foreign)))
        assertEquals("тот же отказ показан повторно", ScanDecision.Ignore, gate.accept(listOf(foreign)))
    }

    @Test
    fun otherRejectedTextIsReported() {
        val gate = ScanGate()
        gate.accept(listOf(foreign))
        val http = "http://zcode.z.ai/remote/v4?sid=abcd1234"
        assertEquals(ScanDecision.Rejected(LinkError.SCHEME_NOT_HTTPS, http), gate.accept(listOf(http)))
    }

    @Test
    fun rejectionDoesNotBlockLaterLink() {
        val gate = ScanGate()
        gate.accept(listOf(foreign))
        assertEquals(ScanDecision.Connect(link), gate.accept(listOf(foreign, link)))
    }
}
