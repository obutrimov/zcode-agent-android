package ru.obutrimov.zcodeagent.web

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionLifecycleTest {

    @Test
    fun repeatedPageAcceptedRequestsServiceOnce() {
        val lifecycle = SessionLifecycle()

        assertTrue(lifecycle.onPageAccepted())
        assertTrue(lifecycle.isServiceRequested())
        assertFalse(lifecycle.onPageAccepted())
    }

    @Test
    fun pageAcceptedAfterDisconnectRequestsServiceAgain() {
        val lifecycle = SessionLifecycle()
        assertTrue(lifecycle.onPageAccepted())
        assertTrue(lifecycle.onDisconnect())

        assertFalse(lifecycle.isServiceRequested())
        assertTrue(lifecycle.onPageAccepted())
        assertTrue(lifecycle.isServiceRequested())
    }

    @Test
    fun disconnectWithoutSessionActiveReturnsToLinkInput() {
        val lifecycle = SessionLifecycle()

        assertFalse(lifecycle.isSessionActive())
        assertTrue(lifecycle.onDisconnect())
    }

    @Test
    fun disconnectAfterSessionActiveReturnsToLinkInput() {
        val lifecycle = SessionLifecycle()
        lifecycle.onPageAccepted()
        lifecycle.onSessionActiveChanged(true)

        assertTrue(lifecycle.onDisconnect())
        assertFalse(lifecycle.isServiceRequested())
    }

    @Test
    fun firstInactiveBeforeStartIsIgnored() {
        val lifecycle = SessionLifecycle()

        assertFalse(lifecycle.onSessionActiveChanged(false))
        assertFalse(lifecycle.isSessionActive())
        assertFalse(lifecycle.onSessionActiveChanged(false))

        // Устаревшее false не блокирует первый запуск сервиса.
        assertTrue(lifecycle.onPageAccepted())
    }

    @Test
    fun inactiveAfterActiveReturnsToLinkInput() {
        val lifecycle = SessionLifecycle()
        lifecycle.onPageAccepted()
        assertFalse(lifecycle.onSessionActiveChanged(true))

        assertTrue(lifecycle.onSessionActiveChanged(false))
        assertFalse(lifecycle.isSessionActive())
        assertFalse(lifecycle.onSessionActiveChanged(false))
    }

    @Test
    fun pageAcceptedAfterSessionEndedRequestsServiceAgain() {
        val lifecycle = SessionLifecycle()
        assertTrue(lifecycle.onPageAccepted())
        lifecycle.onSessionActiveChanged(true)
        assertTrue(lifecycle.onSessionActiveChanged(false))

        assertTrue(lifecycle.onPageAccepted())
        assertTrue(lifecycle.isServiceRequested())
    }

    @Test
    fun doubleDisconnectKeepsConsistentState() {
        val lifecycle = SessionLifecycle()
        assertTrue(lifecycle.onPageAccepted())

        assertTrue(lifecycle.onDisconnect())
        assertTrue(lifecycle.onDisconnect())
        assertFalse(lifecycle.isServiceRequested())

        assertTrue(lifecycle.onPageAccepted())
        assertTrue(lifecycle.isServiceRequested())
    }
}
