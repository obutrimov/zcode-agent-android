package ru.obutrimov.zcodeagent.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ru.obutrimov.zcodeagent.notify.EventNotifier

private const val FOREIGN_ACTION = "ru.obutrimov.zcodeagent.action.OTHER"

class OpenTaskRequestTest {

    @Test
    fun foreignActionIsNull() {
        assertNull("чужое действие", openTaskRequest(FOREIGN_ACTION, "Задача"))
        assertNull("действие null", openTaskRequest(null, "Задача"))
    }

    @Test
    fun kindOnlyIntentOpensWaitingChat() {
        // Без названия запрос ведёт к единственному ожидающему чату.
        assertEquals(OpenTaskRequest(null), openTaskRequest(EventNotifier.ACTION_OPEN_EVENT, null))
    }

    @Test
    fun blankTitleMeansPending() {
        assertEquals(OpenTaskRequest(null), openTaskRequest(EventNotifier.ACTION_OPEN_EVENT, ""))
        assertEquals(OpenTaskRequest(null), openTaskRequest(EventNotifier.ACTION_OPEN_EVENT, "   "))
    }

    @Test
    fun titleIsTrimmed() {
        assertEquals(
            OpenTaskRequest("Задача"),
            openTaskRequest(EventNotifier.ACTION_OPEN_EVENT, "  Задача  "),
        )
    }

    @Test
    fun longTitleIsCut() {
        val longTitle = buildString { repeat(300) { append('a') } }
        val request = openTaskRequest(EventNotifier.ACTION_OPEN_EVENT, longTitle)

        assertEquals("название обрезается до 256 символов", 256, request?.taskTitle?.length)
    }
}
