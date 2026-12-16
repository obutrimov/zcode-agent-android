package ru.obutrimov.zcodeagent.notify

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.obutrimov.zcodeagent.settings.SessionNotice

class SessionNotificationSilentTest {

    @Test
    fun quietAndNoneAreAlwaysSilent() {
        for (notice in listOf(SessionNotice.QUIET, SessionNotice.NONE)) {
            assertTrue(sessionNotificationSilent(notice, restore = false, shown = true))
            assertTrue(sessionNotificationSilent(notice, restore = false, shown = false))
            assertTrue(sessionNotificationSilent(notice, restore = true, shown = false))
        }
    }

    @Test
    fun regularSoundsWhenNotificationIsShown() {
        assertFalse(sessionNotificationSilent(SessionNotice.REGULAR, restore = false, shown = true))
        assertFalse(sessionNotificationSilent(SessionNotice.REGULAR, restore = true, shown = true))
    }

    @Test
    fun regularKeepsSoundingWhenDismissedWithoutRestore() {
        assertFalse(sessionNotificationSilent(SessionNotice.REGULAR, restore = false, shown = false))
    }

    @Test
    fun regularIsSilentWhenDismissedWithRestore() {
        assertTrue(sessionNotificationSilent(SessionNotice.REGULAR, restore = true, shown = false))
    }
}