package ru.obutrimov.zcodeagent.web

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.obutrimov.zcodeagent.settings.AppSettings

class ChatButtonsTest {

    @Test
    fun defaultsShowAllButtons() {
        assertEquals(ChatButtons(true, true, true), chatButtons(AppSettings()))
    }

    @Test
    fun hiddenActiveChatsRemovesOnlyItsButton() {
        assertEquals(ChatButtons(false, true, true), chatButtons(AppSettings(showActiveChatsButton = false)))
    }

    @Test
    fun hiddenPreviousChatRemovesOnlyItsButton() {
        assertEquals(ChatButtons(true, false, true), chatButtons(AppSettings(showPreviousChatButton = false)))
    }

    @Test
    fun hiddenFavoritesRemovesStarAndList() {
        assertEquals(ChatButtons(true, true, false), chatButtons(AppSettings(showFavoritesButtons = false)))
    }

    @Test
    fun allHiddenShowsNoButtons() {
        assertEquals(
            ChatButtons(false, false, false),
            chatButtons(
                AppSettings(
                    showActiveChatsButton = false,
                    showPreviousChatButton = false,
                    showFavoritesButtons = false,
                ),
            ),
        )
    }
}
