package ru.obutrimov.zcodeagent.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundActionsTest {

    @Test
    fun exemptionIsRequestedUntilGranted() {
        assertTrue(BackgroundAction.REQUEST_EXEMPTION in backgroundActions(BackgroundStatus(batteryExempt = false)))
        assertFalse(BackgroundAction.REQUEST_EXEMPTION in backgroundActions(BackgroundStatus(batteryExempt = true)))
    }

    @Test
    fun cleanerPhoneGetsCleanerScreens() {
        assertEquals(
            listOf(
                BackgroundAction.CLEANER_AUTOSTART,
                BackgroundAction.CLEANER_LOCK_CLEANUP,
                BackgroundAction.CLEANER_PROTECTED,
            ),
            backgroundActions(BackgroundStatus(batteryExempt = true, cleanerInstalled = true)),
        )
    }

    @Test
    fun otherPhonesGetSystemScreens() {
        assertEquals(
            listOf(BackgroundAction.BATTERY_SETTINGS, BackgroundAction.APP_DETAILS),
            backgroundActions(BackgroundStatus(batteryExempt = true, cleanerInstalled = false)),
        )
    }
}
