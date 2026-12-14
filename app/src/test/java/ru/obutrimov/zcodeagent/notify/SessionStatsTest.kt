package ru.obutrimov.zcodeagent.notify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SessionStatsTest {

    private val active: (Int) -> String = { "активные $it" }
    private val attention: (Int) -> String = { "внимания $it" }

    @Test
    fun zeroNumbersGiveNoText() {
        assertNull(statsText(0, 0, active, attention))
    }

    @Test
    fun eachNumberIsShownAlone() {
        assertEquals("активные 3", statsText(3, 0, active, attention))
        assertEquals("внимания 2", statsText(0, 2, active, attention))
    }

    @Test
    fun attentionComesFirst() {
        assertEquals("внимания 2 · активные 3", statsText(3, 2, active, attention))
    }

    @Test
    fun activeIsShortWhenAttentionIsShown() {
        assertEquals("внимания 2 · короткие 3", statsText(3, 2, active, attention) { "короткие $it" })
        assertEquals("активные 3", statsText(3, 0, active, attention) { "короткие $it" })
    }

    @Test
    fun negativeNumbersAreNotShown() {
        assertNull(statsText(-1, -5, active, attention))
        assertEquals("внимания 2", statsText(-3, 2, active, attention))
    }

    @Test
    fun labelsReceiveTheirOwnNumber() {
        var asked: List<Int> = emptyList()
        val remember: (Int) -> String = {
            asked = asked + it
            "число $it"
        }
        statsText(4, 7, remember, remember)
        assertEquals(listOf(7, 4), asked)
    }

    @Test
    fun onStatsReplacesNumbers() {
        SessionStats.onStats(2, 1)
        assertEquals(SessionNumbers(2, 1), SessionStats.state.value)
        SessionStats.onStats(0, 0)
        assertEquals(SessionNumbers(), SessionStats.state.value)
    }

    @Test
    fun resetClearsNumbers() {
        SessionStats.onStats(2, 1)
        SessionStats.reset()
        assertEquals("числа прошлой сессии не сброшены", SessionNumbers(), SessionStats.state.value)
    }
}
