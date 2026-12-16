package ru.obutrimov.zcodeagent.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionNoticeTest {

    @Test
    fun storedNameGivesItsValue() {
        assertEquals(SessionNotice.QUIET, SessionNotice.of("quiet"))
        assertEquals(SessionNotice.REGULAR, SessionNotice.of("regular"))
        assertEquals(SessionNotice.NONE, SessionNotice.of("none"))
    }

    @Test
    fun blankAndUnknownNamesGiveQuiet() {
        assertEquals(SessionNotice.QUIET, SessionNotice.of(null))
        assertEquals(SessionNotice.QUIET, SessionNotice.of(""))
        assertEquals(SessionNotice.QUIET, SessionNotice.of("loud"))
    }

    @Test
    fun storageNameIsLowercase() {
        assertEquals("regular", SessionNotice.REGULAR.storageName)
        for (notice in SessionNotice.entries) {
            assertEquals("имя в хранилище читается обратно", notice, SessionNotice.of(notice.storageName))
        }
    }

    @Test
    fun quietIsSilentAndOngoing() {
        assertTrue(SessionNotice.QUIET.silent)
        assertTrue(SessionNotice.QUIET.ongoing)
    }

    @Test
    fun regularSoundsOnceAndStaysOngoing() {
        assertFalse("«Обычное» звучит при появлении", SessionNotice.REGULAR.silent)
        assertTrue(SessionNotice.REGULAR.ongoing)
    }

    @Test
    fun noneIsSilentAndDismissable() {
        assertTrue(SessionNotice.NONE.silent)
        assertFalse("«Без уведомления» смахивается", SessionNotice.NONE.ongoing)
    }

    @Test
    fun channelsHaveDistinctTitles() {
        val titles = SessionNotice.entries.map { it.titleRes }
        assertEquals("каналы уведомления сессии называются одинаково", 3, titles.toSet().size)
    }

    @Test
    fun eachValueHasItsOwnChannel() {
        val channels = SessionNotice.entries.map { it.channelId }
        assertEquals("у значений разные каналы", channels.size, channels.toSet().size)
    }

    @Test
    fun quietUsesNewChannelId() {
        assertEquals(
            "важность прежнего канала принадлежит пользователю — тихому виду нужен новый id",
            "session_quiet",
            SessionNotice.QUIET.channelId,
        )
    }
}
