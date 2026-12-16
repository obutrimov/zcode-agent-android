package ru.obutrimov.zcodeagent.notify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ru.obutrimov.zcodeagent.chat.ChatRef
import ru.obutrimov.zcodeagent.web.OpenTaskRequest

class NoticeClearingTest {

    private var active = true
    private val clearing = NoticeClearing { active }
    private val x = ChatRef(key = null, title = "X", id = "sess-x")
    private val y = ChatRef(key = null, title = "Y", id = "sess-y")

    @Test
    fun firstHeaderIsOnlyRemembered() {
        // Чат, который и так на экране: по нему снятие идёт на возврате в приложение, а не по первому значению —
        // в том числе когда Activity пересоздана, а шапка процесса не менялась.
        assertNull(clearing.onHeader(x))
        assertEquals(x, clearing.onResume())
    }

    @Test
    fun anotherChatShownOnScreenClearsItsNotices() {
        clearing.onHeader(x)
        assertEquals(y, clearing.onHeader(y))
    }

    @Test
    fun anotherChatShownInBackgroundIsClearedOnReturn() {
        clearing.onHeader(x)
        active = false
        assertNull(clearing.onHeader(y))
        active = true
        assertEquals(y, clearing.onResume())
    }

    @Test
    fun sameChatChangesDoNotClear() {
        // Переименование и правка избранного меняют шапку, но не открытый чат.
        clearing.onHeader(x)
        assertNull(clearing.onHeader(x.copy(title = "X renamed")))
        assertNull(clearing.onHeader(x))
    }

    @Test
    fun noticeRequestHoldsClearingUntilItsChatIsShown() {
        clearing.onHeader(null)
        clearing.noticeRequest = OpenTaskRequest("Y")
        // Страница восстановила прежний чат — показался лишь на миг: его уведомления остаются.
        assertNull(clearing.onHeader(x))
        assertNull(clearing.onResume())
        // Открыт чат, которого просил запрос: запрос исполнен, уведомления этого чата снимаются.
        assertEquals(y, clearing.onHeader(y))
        assertNull(clearing.noticeRequest)
        assertEquals(y, clearing.onResume())
    }

    @Test
    fun noticeRequestWithoutTitleHoldsClearingUntilTheAppIsLeft() {
        // Запрос без названия открывает единственный ожидающий чат — приложение не знает какой. Показанный на миг
        // восстановленный чат от него не отличить: в приложении снятие не снимает ни тот, ни другой.
        clearing.onHeader(null)
        clearing.noticeRequest = OpenTaskRequest(null)
        assertNull(clearing.onHeader(x))
        assertNull(clearing.onResume())
        assertNull(clearing.onHeader(y))
        assertEquals(OpenTaskRequest(null), clearing.noticeRequest)
        // Уход из приложения кончает запрос: возврат снимает уведомления чата на экране.
        clearing.onStop()
        assertEquals(y, clearing.onResume())
    }

    @Test
    fun requestTitleIsComparedWithSingleSpaces() {
        clearing.onHeader(x)
        clearing.noticeRequest = OpenTaskRequest("Отчёт  за год")
        val shown = ChatRef(key = null, title = "Отчёт за год", id = "sess-r")
        assertEquals(shown, clearing.onHeader(shown))
    }

    @Test
    fun leavingTheAppDropsTheNoticeRequest() {
        clearing.onHeader(x)
        clearing.noticeRequest = OpenTaskRequest("Y")
        clearing.onStop()
        assertEquals(x, clearing.onResume())
    }
}
