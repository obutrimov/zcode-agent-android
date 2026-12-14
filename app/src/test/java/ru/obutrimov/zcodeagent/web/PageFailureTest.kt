package ru.obutrimov.zcodeagent.web

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PageFailureTest {

    @After
    fun resetHolder() {
        PageFailure.reset()
    }

    @Test
    fun onlyExpiredReasonsAskForNewQr() {
        assertTrue("ссылка не найдена — нужен новый QR-код", linkExpired("session-not-found"))
        assertTrue("сессия закрыта — нужен новый QR-код", linkExpired("session-expired"))
    }

    @Test
    fun otherFailuresDoNotAskForNewQr() {
        val reasons = listOf("desktop-disconnected", "session-conflict", "other", "")
        for (reason in reasons) {
            assertFalse("причина $reason не требует новый QR-код", linkExpired(reason))
        }
        assertFalse("без экрана неудачи подсказки нет", linkExpired(null))
    }

    @Test
    fun holderKeepsLastReasonAndClearsIt() {
        assertNull(PageFailure.reason.value)
        PageFailure.onFailure("session-not-found")
        assertEquals("session-not-found", PageFailure.reason.value)
        PageFailure.onFailure(null)
        assertNull("ушедший экран не снят", PageFailure.reason.value)
    }

    @Test
    fun sessionEndForgetsFailure() {
        PageFailure.onFailure("session-expired")
        PageFailure.reset()
        assertNull(PageFailure.reason.value)
    }
}
