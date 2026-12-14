package ru.obutrimov.zcodeagent.notify

import org.junit.Assert.assertEquals
import org.junit.Test

class SessionLinkTest {

    @Test
    fun followsPageAndResetsAtSessionEnd() {
        assertEquals("до ответа страницы состояние неизвестно", null, SessionLink.state.value)
        SessionLink.onLink(true)
        assertEquals(true, SessionLink.state.value)
        SessionLink.onLink(false)
        assertEquals(false, SessionLink.state.value)
        SessionLink.reset()
        assertEquals("конец сессии возвращает неизвестное состояние", null, SessionLink.state.value)
    }
}
