package ru.obutrimov.zcodeagent.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChatDialogsTest {

    private val link = ScreenState.LinkInput(draft = "", error = null, savedLink = null)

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
}
