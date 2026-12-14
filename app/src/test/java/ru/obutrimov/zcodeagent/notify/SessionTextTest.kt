package ru.obutrimov.zcodeagent.notify

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.obutrimov.zcodeagent.R

class SessionTextTest {

    @Test
    fun downWinsOverNumbersAndHint() {
        assertEquals(
            "потеря важнее чисел",
            "нет соединения",
            sessionText(LinkPhase.DOWN, "3 · 1", "нет соединения", "проверка", "подсказка"),
        )
        assertEquals(
            "потеря без чисел",
            "нет соединения",
            sessionText(LinkPhase.DOWN, null, "нет соединения", "проверка", "подсказка"),
        )
    }

    @Test
    fun checkWinsOverNumbersAndHint() {
        assertEquals(
            "проверка важнее чисел",
            "проверка",
            sessionText(LinkPhase.CHECK, "3 · 1", "нет соединения", "проверка", "подсказка"),
        )
        assertEquals(
            "проверка без чисел",
            "проверка",
            sessionText(LinkPhase.CHECK, null, "нет соединения", "проверка", "подсказка"),
        )
    }

    @Test
    fun upShowsNumbersOrHint() {
        assertEquals(
            "числа при соединении",
            "3 · 1",
            sessionText(LinkPhase.UP, "3 · 1", "нет соединения", "проверка", "подсказка"),
        )
        assertEquals(
            "подсказка без чисел",
            "подсказка",
            sessionText(LinkPhase.UP, null, "нет соединения", "проверка", "подсказка"),
        )
    }

    @Test
    fun titleFollowsPhase() {
        assertEquals(R.string.notification_session_title_down, sessionTitle(LinkPhase.DOWN))
        assertEquals(R.string.notification_session_title_check, sessionTitle(LinkPhase.CHECK))
        assertEquals(R.string.notification_session_title, sessionTitle(LinkPhase.UP))
    }
}
