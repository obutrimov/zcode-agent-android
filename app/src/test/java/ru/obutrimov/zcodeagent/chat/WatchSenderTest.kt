package ru.obutrimov.zcodeagent.chat

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ru.obutrimov.zcodeagent.bridge.BridgeProtocol

class WatchSenderTest {

    private val alpha = listOf(ChatRef("k-a", "Альфа", "sess-a"))
    private val beta = listOf(ChatRef("k-b", "Бета", "sess-b"))

    private fun scriptOf(refs: List<ChatRef>) = BridgeProtocol.watchChatsScript(refs)

    @After
    fun resetSender() {
        WatchSender.reset()
    }

    @Test
    fun pageReadyAlwaysSendsTheList() {
        assertEquals(scriptOf(alpha), WatchSender.onPageReady(alpha))
        // Страница перезагружена: у нового шима списка нет, даже если он не менялся.
        assertEquals("перезагруженной странице список не отправлен", scriptOf(alpha), WatchSender.onPageReady(alpha))
    }

    @Test
    fun listSentByPageReadyIsNotRepeatedByScreen() {
        assertEquals(scriptOf(alpha), WatchSender.onPageReady(alpha))
        // Первый приём страницы: готовность и приём экраном идут подряд, список уходит один раз.
        assertNull(
            "экран повторил список, отправленный при готовности страницы",
            WatchSender.onList(alpha, pageAccepted = true),
        )
    }

    @Test
    fun changeBeforePageIsAcceptedIsSentWhenScreenTakesOver() {
        assertEquals(scriptOf(alpha), WatchSender.onPageReady(alpha))
        // Захват фоновой страницы: экран не принят, а готовность страницы больше не придёт.
        assertNull("список ушёл на непринятую страницу", WatchSender.onList(beta, pageAccepted = false))
        assertEquals(
            "изменение до приёма страницы потерялось",
            scriptOf(beta),
            WatchSender.onList(beta, pageAccepted = true),
        )
    }

    @Test
    fun changedListIsSentAtOnce() {
        assertEquals(scriptOf(alpha), WatchSender.onList(alpha, pageAccepted = true))
        assertEquals("изменившийся список не ушёл", scriptOf(beta), WatchSender.onList(beta, pageAccepted = true))
    }

    @Test
    fun sameListIsNotSentTwice() {
        assertEquals(scriptOf(alpha), WatchSender.onList(alpha, pageAccepted = true))
        assertNull("тот же список ушёл повторно", WatchSender.onList(alpha, pageAccepted = true))
    }
}
