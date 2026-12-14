package ru.obutrimov.zcodeagent.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppSettingsTest {

    @Test
    fun defaultsMatchUserDecision() {
        val defaults = AppSettings()

        assertEquals("окно дедупликации по умолчанию", 10, defaults.dedupWindowSeconds)
        assertFalse("suppressWhenActive по умолчанию", defaults.suppressWhenActive)
        assertFalse("skipOpenChatDone по умолчанию", defaults.skipOpenChatDone)
        assertFalse("skipOpenChatFailed по умолчанию", defaults.skipOpenChatFailed)
        assertFalse("skipOpenChatInput по умолчанию", defaults.skipOpenChatInput)
        assertFalse("openLastChatOnStart по умолчанию", defaults.openLastChatOnStart)
        assertTrue("keepConnectionAwake по умолчанию", defaults.keepConnectionAwake)
        assertFalse("useLastWorkingLink по умолчанию", defaults.useLastWorkingLink)
        assertTrue("staticStatusIndicator по умолчанию", defaults.staticStatusIndicator)
        assertTrue("staticStatusText по умолчанию", defaults.staticStatusText)
        assertFalse("noBackdropBlur по умолчанию", defaults.noBackdropBlur)
        assertFalse("pageActiveInBackground по умолчанию", defaults.pageActiveInBackground)
        assertTrue("notifyAllChats по умолчанию", defaults.notifyAllChats)
        assertEquals("sessionNotice по умолчанию", SessionNotice.QUIET, defaults.sessionNotice)
        assertEquals("notificationSoundUri по умолчанию", "", defaults.notificationSoundUri)
        assertTrue("showSplash по умолчанию", defaults.showSplash)
        assertFalse("retakeWakeLock по умолчанию", defaults.retakeWakeLock)
    }

    @Test
    fun blankInputGivesDefault() {
        assertEquals(10, normalizeDedupWindowSeconds(""))
        assertEquals(10, normalizeDedupWindowSeconds("   "))
    }

    @Test
    fun nonNumericInputGivesDefault() {
        assertEquals(10, normalizeDedupWindowSeconds("abc"))
        assertEquals(10, normalizeDedupWindowSeconds("12s"))
        assertEquals(10, normalizeDedupWindowSeconds("1.5"))
    }

    @Test
    fun valueIsClampedToRange() {
        assertEquals(0, normalizeDedupWindowSeconds("-5"))
        assertEquals(3600, normalizeDedupWindowSeconds("99999"))
        assertEquals(0, normalizeDedupWindowSeconds("0"))
        assertEquals(3600, normalizeDedupWindowSeconds("3600"))
    }

    @Test
    fun inRangeValuesPassThrough() {
        assertEquals(7, normalizeDedupWindowSeconds("7"))
        assertEquals(3599, normalizeDedupWindowSeconds("3599"))
    }

    @Test
    fun surroundingWhitespaceIsTrimmed() {
        assertEquals(7, normalizeDedupWindowSeconds(" 7 "))
    }
}
