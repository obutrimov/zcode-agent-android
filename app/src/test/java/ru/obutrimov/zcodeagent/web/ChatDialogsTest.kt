package ru.obutrimov.zcodeagent.web

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import ru.obutrimov.zcodeagent.chat.ChatRef
import ru.obutrimov.zcodeagent.chat.ChatState

class ChatDialogsTest {

    private val link = ScreenState.LinkInput(draft = "", error = null, savedLink = null)
    private val refs = listOf(ChatRef(null, "Альфа", "sess-a", "Проект"))

    @Before
    fun clearReferences() {
        ChatState.onRefs(emptyList())
    }

    @After
    fun clearReferencesAfter() {
        ChatState.onRefs(emptyList())
    }

    @Test
    fun dialogClosesWhenPageLeavesAcceptedContent() {
        val dialogs = ChatDialogs()
        dialogs.show(ChatDialog.ACTIVE)
        // Сессия окончена — из меню или кнопкой уведомления: экран ввода ссылки, диалога над ним нет.
        dialogs.onPage(link)
        assertNull("диалог остался над экраном без сессии", dialogs.shown.value)
    }

    @Test
    fun dialogStaysOnAcceptedPage() {
        val dialogs = ChatDialogs()
        dialogs.show(ChatDialog.FAVORITES)
        dialogs.onPage(ScreenState.Content)
        assertEquals(ChatDialog.FAVORITES, dialogs.shown.value)
    }

    @Test
    fun loadingClosesDialogAndDoesNotBringItBack() {
        val dialogs = ChatDialogs()
        dialogs.show(ChatDialog.ACTIVE)
        dialogs.onPage(ScreenState.Loading)
        dialogs.onPage(ScreenState.Content)
        assertNull("диалог вернулся в новой сессии", dialogs.shown.value)
    }

    @Test
    fun hideClosesDialog() {
        val dialogs = ChatDialogs()
        dialogs.show(ChatDialog.ACTIVE)
        dialogs.hide()
        assertNull(dialogs.shown.value)
    }

    @Test
    fun noticeRequestClosesDialog() {
        val dialogs = ChatDialogs()
        dialogs.show(ChatDialog.ACTIVE)

        dialogs.onOpenRequest(OpenTaskRequest("Чат"))

        assertNull("запрос уведомления не закрыл диалог", dialogs.shown.value)
    }

    @Test
    fun foreignIntentKeepsDialog() {
        val dialogs = ChatDialogs()
        dialogs.show(ChatDialog.FAVORITES)

        dialogs.onOpenRequest(null)

        assertEquals("посторонний интент закрыл диалог", ChatDialog.FAVORITES, dialogs.shown.value)
    }

    @Test
    fun refsIsThirdDialogKind() {
        assertEquals("REFS должен быть третьим видом диалога", 2, ChatDialog.REFS.ordinal)
    }

    @Test
    fun refsDialogOpensOnAcceptedPage() {
        val dialogs = ChatDialogs()
        dialogs.show(ChatDialog.REFS)

        dialogs.onPage(ScreenState.Content)

        assertEquals("диалог отсылок не открылся на принятой странице", ChatDialog.REFS, dialogs.shown.value)
    }

    @Test
    fun refsDialogClosesWhenPageLeaves() {
        val dialogs = ChatDialogs()
        dialogs.show(ChatDialog.REFS)

        dialogs.onPage(link)

        assertNull("диалог отсылок остался над экраном без сессии", dialogs.shown.value)
    }

    @Test
    fun refsDialogClosesOnNoticeRequest() {
        val dialogs = ChatDialogs()
        dialogs.show(ChatDialog.REFS)

        dialogs.onOpenRequest(OpenTaskRequest("Чат"))

        assertNull("запрос уведомления не закрыл диалог отсылок", dialogs.shown.value)
    }

    @Test
    fun leavingPageClearsReferenceCandidates() {
        ChatState.onRefs(refs)
        val dialogs = ChatDialogs()
        dialogs.show(ChatDialog.REFS)

        dialogs.onPage(link)

        assertNull(dialogs.shown.value)
        assertEquals(
            "кандидаты пережили уход страницы — тот же список не откроет диалог повторно",
            emptyList<ChatRef>(),
            ChatState.references.value,
        )
    }

    @Test
    fun noticeRequestClearsReferenceCandidates() {
        ChatState.onRefs(refs)
        val dialogs = ChatDialogs()
        dialogs.show(ChatDialog.REFS)

        dialogs.onOpenRequest(OpenTaskRequest("Чат"))

        assertNull(dialogs.shown.value)
        assertEquals(
            "кандидаты пережили запрос уведомления — тот же список не откроет диалог повторно",
            emptyList<ChatRef>(),
            ChatState.references.value,
        )
    }

    @Test
    fun acceptedPageKeepsReferenceCandidates() {
        ChatState.onRefs(refs)
        val dialogs = ChatDialogs()
        dialogs.show(ChatDialog.REFS)

        dialogs.onPage(ScreenState.Content)

        assertEquals(ChatDialog.REFS, dialogs.shown.value)
        assertEquals("принятая страница очистила кандидатов", refs, ChatState.references.value)
    }

    @Test
    fun foreignIntentKeepsReferenceCandidates() {
        ChatState.onRefs(refs)
        val dialogs = ChatDialogs()
        dialogs.show(ChatDialog.REFS)

        dialogs.onOpenRequest(null)

        assertEquals(ChatDialog.REFS, dialogs.shown.value)
        assertEquals("посторонний интент очистил кандидатов", refs, ChatState.references.value)
    }
}
