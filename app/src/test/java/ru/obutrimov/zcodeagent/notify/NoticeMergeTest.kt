package ru.obutrimov.zcodeagent.notify

import org.junit.Assert.assertEquals
import org.junit.Test

class NoticeMergeTest {

    private val chat = NoticeKey.Session("sess-1")
    private val other = NoticeKey.Session("sess-2")
    private val done = "notification.completed"
    private val input = "notification.inputRequired"
    private var next = 2000
    private val newId = { next++ }

    private fun shade(vararg notices: ShownNotice) = { notices.toList() }

    @Test
    fun sameChatAndTypeReplaceTheShownNotice() {
        val posted = ShownNotice(key = chat, id = 2003, type = done, count = 2)

        assertEquals(
            NoticeSlot(chat, 2003, 3),
            noticeSlot(merge = true, key = chat, type = done, shown = shade(posted), newId = newId),
        )
        // Число берётся из показанного уведомления, а не из памяти процесса.
        assertEquals(
            NoticeSlot(chat, 2003, 2),
            noticeSlot(true, chat, done, shade(posted.copy(count = 1)), newId),
        )
    }

    @Test
    fun otherChatOrOtherTypeIsANewNotice() {
        val posted = ShownNotice(chat, 2003, done, 2)

        next = 2000
        assertEquals(NoticeSlot(other, 2000, 1), noticeSlot(true, other, done, shade(posted), newId))
        next = 2000
        assertEquals(NoticeSlot(chat, 2000, 1), noticeSlot(true, chat, input, shade(posted), newId))
    }

    @Test
    fun noticeWithoutLinkIsNeverMerged() {
        val posted = ShownNotice(null, 2003, done, 5)

        assertEquals(NoticeSlot(null, 2000, 1), noticeSlot(true, null, done, shade(posted), newId))
    }

    @Test
    fun disabledMergeGivesANewNoticeAndKeepsTheLink() {
        val posted = ShownNotice(chat, 2003, done, 2)

        assertEquals(NoticeSlot(chat, 2000, 1), noticeSlot(false, chat, done, shade(posted), newId))
    }

    @Test
    fun shadeIsReadOnlyWhenMergeIsPossible() {
        var reads = 0
        val shade = { reads++; emptyList<ShownNotice>() }

        noticeSlot(false, chat, done, shade, newId)
        noticeSlot(true, null, done, shade, newId)
        assertEquals(0, reads)
        noticeSlot(true, chat, done, shade, newId)
        assertEquals(1, reads)
    }

    @Test
    fun firstIdIsAboveTheHighestShown() {
        // Непрочитанные уведомления погибшего процесса остаются в шторке: новое событие не должно их заменять.
        assertEquals(2005, firstNoticeId(listOf(1001, 2003, 2004, 1002)))
        assertEquals(2000, firstNoticeId(emptyList()))
        assertEquals(2000, firstNoticeId(listOf(1001, 1002)))
    }

    @Test
    fun firstIdWrapsWhenTheRangeIsExhausted() {
        assertEquals(2000, firstNoticeId(listOf(2999)))
        assertEquals(2000, firstNoticeId((2000..2999).toList()))
    }
}
