package ru.obutrimov.zcodeagent.session

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test
import ru.obutrimov.zcodeagent.bridge.BridgeMessage
import ru.obutrimov.zcodeagent.chat.ActiveChat
import ru.obutrimov.zcodeagent.chat.ChatHeader
import ru.obutrimov.zcodeagent.chat.ChatOrder
import ru.obutrimov.zcodeagent.chat.ChatOrderEntry
import ru.obutrimov.zcodeagent.chat.ChatRef
import ru.obutrimov.zcodeagent.chat.ChatState
import ru.obutrimov.zcodeagent.chat.StatusKind
import ru.obutrimov.zcodeagent.icons.PageAssets
import ru.obutrimov.zcodeagent.icons.PageIcons
import ru.obutrimov.zcodeagent.notify.SessionLink
import ru.obutrimov.zcodeagent.notify.SessionNumbers
import ru.obutrimov.zcodeagent.notify.SessionStats
import ru.obutrimov.zcodeagent.web.PageFailure
import ru.obutrimov.zcodeagent.web.PageStyleState

class SessionTeardownTest {

    @Before
    fun cleanHolders() {
        ChatState.reset()
        ChatOrder.reset()
        SessionStats.reset()
        SessionLink.reset()
        PageFailure.reset()
        PageIcons.reset()
        PageStyleState.reset()
    }

    @After
    fun cleanAfter() {
        cleanHolders()
    }

    @Test
    fun endOfSessionClearsPageHolders() {
        // Состояние живой страницы: список активных чатов, числа, соединение, присланный цвет роли и стиль.
        ChatState.onStatuses(listOf(ActiveChat("sess-a", "Альфа", StatusKind.RUNNING)))
        SessionStats.onStats(2, 1)
        SessionLink.onLink(true)
        PageIcons.onColor(PageAssets.SUCCESS, 0xFF16A34A.toInt())
        PageStyleState.onStyle(BridgeMessage.Style(text = 0xFF171717L, surface = 0xFFFFFFFFL, base = 14, small = 12))

        SessionTeardown.holders()

        assertTrue("список активных чатов остался от прежней сессии", ChatState.active.value.isEmpty())
        assertEquals(SessionNumbers(), SessionStats.state.value)
        assertNull(SessionLink.state.value)
        assertEquals(PageAssets(), PageIcons.state.value)
        assertNull("стиль страницы остался от прежней сессии", PageStyleState.style.value)
    }

    @Test
    fun endOfSessionClearsOpenChatAndFailureReason() {
        // Открытый чат со списком слежения и причина экрана неудачи — тоже состояние страницы.
        ChatState.onChat(true, ChatRef("key-a", "Альфа", "sess-a"))
        PageFailure.onFailure("session-not-found")

        SessionTeardown.holders()

        assertEquals(ChatHeader(), ChatState.header.value)
        assertTrue("список слежения остался от прежней сессии", ChatState.watched.value.isEmpty())
        assertNull("причина экрана неудачи осталась от прежней сессии", PageFailure.reason.value)
    }

    @Test
    fun endOfSessionClearsChatOrder() {
        // Порядок страницы относится к прежнему подключению: ранги и признаки закрепления не переживают его.
        ChatOrder.onOrder(listOf(ChatOrderEntry("sess-a", 0, pinned = true)), setOf("sess-a"))

        SessionTeardown.holders()

        assertTrue("порядок чатов остался от прежней сессии", ChatOrder.state.value.isEmpty())
    }
}
