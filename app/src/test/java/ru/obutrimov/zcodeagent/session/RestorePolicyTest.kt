package ru.obutrimov.zcodeagent.session

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RestorePolicyTest {

    @Test
    fun restoresWhenSessionLinkTaskAndRestartsAllow() {
        assertEquals(
            RestoreDecision.RESTORE,
            decideRestore(sessionActive = true, hasLink = true, taskExists = true, restartsInWindow = 3),
        )
    }

    @Test
    fun stopsWithoutSession() {
        assertEquals(
            RestoreDecision.STOP_NO_SESSION,
            decideRestore(sessionActive = false, hasLink = true, taskExists = true, restartsInWindow = 0),
        )
    }

    @Test
    fun stopsWithoutLink() {
        assertEquals(
            RestoreDecision.STOP_NO_LINK,
            decideRestore(sessionActive = true, hasLink = false, taskExists = true, restartsInWindow = 0),
        )
    }

    @Test
    fun stopsWhenTaskWasSwipedAway() {
        assertEquals(
            RestoreDecision.STOP_TASK_REMOVED,
            decideRestore(sessionActive = true, hasLink = true, taskExists = false, restartsInWindow = 0),
        )
    }

    @Test
    fun stopsWhenRestartsAreTooFrequent() {
        val limit = RESTART_LIMIT
        assertEquals(RestoreDecision.RESTORE, decideRestore(true, true, true, restartsInWindow = limit - 1))
        assertEquals(RestoreDecision.STOP_BACKOFF, decideRestore(true, true, true, restartsInWindow = limit))
    }

    @Test
    fun sessionIsCheckedBeforeLink() {
        assertEquals(RestoreDecision.STOP_NO_SESSION, decideRestore(false, false, false, restartsInWindow = 99))
    }

    @Test
    fun retriesWhileFailuresNotAboveLimit() {
        assertTrue(shouldRetryRestore(failures = 1))
        assertTrue(shouldRetryRestore(failures = RESTORE_RETRY_LIMIT))
        assertFalse(shouldRetryRestore(failures = RESTORE_RETRY_LIMIT + 1))
    }

    @Test
    fun serviceDoesNotReloadLivePage() {
        assertFalse(serviceLoadsPage(RestoreDecision.RESTORE, pageAlive = true))
    }

    @Test
    fun serviceLoadsPageWhenNoneIsAlive() {
        assertTrue(serviceLoadsPage(RestoreDecision.RESTORE, pageAlive = false))
        assertFalse(serviceLoadsPage(RestoreDecision.STOP_BACKOFF, pageAlive = false))
    }

    @Test
    fun takesOverOnlyLoadedPage() {
        assertTrue(canTakeOver(restoring = true, pageLoaded = true))
        assertFalse(canTakeOver(restoring = true, pageLoaded = false))
    }

    @Test
    fun nothingIsTakenWithoutRestoring() {
        assertFalse(canTakeOver(restoring = false, pageLoaded = true))
    }
}
