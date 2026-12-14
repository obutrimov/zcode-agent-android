package ru.obutrimov.zcodeagent.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WakeLockPolicyTest {

    @Test
    fun holdsOnlyWhileForegroundAndEnabled() {
        assertTrue(shouldHoldWakeLock(serviceForeground = true, settingEnabled = true))
        assertFalse(shouldHoldWakeLock(serviceForeground = false, settingEnabled = true))
        assertFalse(shouldHoldWakeLock(serviceForeground = true, settingEnabled = false))
        assertFalse(shouldHoldWakeLock(serviceForeground = false, settingEnabled = false))
    }
}
