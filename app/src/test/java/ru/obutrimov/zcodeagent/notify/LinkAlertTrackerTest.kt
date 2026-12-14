package ru.obutrimov.zcodeagent.notify

import org.junit.Assert.assertEquals
import org.junit.Test

class LinkAlertTrackerTest {

    // Стенд: уведомление на экране или смахнуто; удачная публикация ставит уведомление на экран.
    private class Rig(alerted: Boolean = false, shown: Boolean = false, publishOk: Boolean = true) {
        var onScreen = shown
        var publishOk = publishOk
        val published = mutableListOf<Boolean>()
        var cancelled = 0
        val diag = mutableListOf<String>()
        val tracker = LinkAlertTracker(
            alerted = alerted,
            isShown = { onScreen },
            publish = { text ->
                published.add(text)
                if (!publishOk) {
                    false
                } else {
                    onScreen = true
                    true
                }
            },
            cancel = {
                cancelled++
                onScreen = false
            },
            diag = { name, fields -> diag.add("$name ${fields["on"]}") },
        )

        fun lost() = tracker.onSignal(LinkAlert.LOST)

        fun check() = tracker.onSignal(LinkAlert.CHECK)

        fun none() = tracker.onSignal(LinkAlert.NONE)
    }

    @Test
    fun lossPublishesOncePerBreak() {
        val rig = Rig()
        rig.lost()
        assertEquals("потеря дольше порога — уведомление о потере", listOf(false), rig.published)
        assertEquals(listOf("link_alert 1"), rig.diag)
        rig.lost()
        assertEquals("один разрыв — одна публикация", listOf(false), rig.published)
        rig.none()
        rig.lost()
        assertEquals("новый разрыв — новое уведомление", listOf(false, false), rig.published)
    }

    @Test
    fun failedPublicationIsNotRetriedInBreak() {
        val rig = Rig(publishOk = false)
        rig.lost()
        assertEquals("показа не было — одна попытка", listOf(false), rig.published)
        assertEquals("событие говорит только о показанном уведомлении", emptyList<String>(), rig.diag)
        rig.check()
        rig.lost()
        assertEquals("до конца разрыва показ не повторяется", listOf(false), rig.published)
        rig.none()
        assertEquals("снимать нечего — события нет", emptyList<String>(), rig.diag)
    }

    @Test
    fun returnShowsCheckTextAndStableReturnCancels() {
        val rig = Rig()
        rig.lost()
        rig.check()
        assertEquals("возврат при показанном уведомлении — текст проверки", listOf(false, true), rig.published)
        rig.none()
        assertEquals("соединение устоялось — уведомление снято", 1, rig.cancelled)
        assertEquals(listOf("link_alert 1", "link_alert 0"), rig.diag)
    }

    @Test
    fun shortReturnRestoresLostText() {
        val rig = Rig()
        rig.lost()
        rig.check()
        rig.lost()
        assertEquals("неудавшийся возврат возвращает текст потери", listOf(false, true, false), rig.published)
        assertEquals("короткий возврат отмечен один раз", listOf("link_alert 1", "link_short_return null"), rig.diag)
        assertEquals("уведомление остаётся на экране", 0, rig.cancelled)
    }

    @Test
    fun swipedDuringCheckIsNotReturnedInBreak() {
        val rig = Rig()
        rig.lost()
        rig.check()
        rig.onScreen = false
        rig.lost()
        assertEquals(
            "смахнутое во время проверки не возвращается коротким возвратом",
            listOf(false, true),
            rig.published,
        )
        rig.check()
        rig.lost()
        assertEquals(listOf(false, true), rig.published)
        assertEquals("короткого возврата не было", listOf("link_alert 1"), rig.diag)
        rig.none()
        assertEquals("снимать нечего", 0, rig.cancelled)
        assertEquals(listOf("link_alert 1"), rig.diag)
    }

    @Test
    fun swipedLostIsNotReturnedByCheck() {
        val rig = Rig()
        rig.lost()
        rig.onScreen = false
        rig.check()
        assertEquals("смахнутое вручную уведомление проверкой не возвращается", listOf(false), rig.published)
        rig.lost()
        assertEquals(listOf(false), rig.published)
        rig.none()
        rig.lost()
        assertEquals("со следующим разрывом уведомление возвращается", listOf(false, false), rig.published)
        assertEquals(listOf("link_alert 1", "link_alert 1"), rig.diag)
    }

    @Test
    fun keptLostTurnsStaleCheckTextToLost() {
        val rig = Rig(alerted = true, shown = true)
        rig.lost()
        assertEquals("потеря продолжается — текст потери, обновление беззвучно", listOf(false), rig.published)
        assertEquals("новой публикации нет", emptyList<String>(), rig.diag)
    }

    @Test
    fun keptReturnShowsCheckThenShortReturn() {
        val rig = Rig(alerted = true, shown = true)
        rig.check()
        assertEquals(listOf(true), rig.published)
        rig.lost()
        assertEquals(listOf(true, false), rig.published)
        assertEquals("короткий возврат после смерти процесса отмечен", listOf("link_short_return null"), rig.diag)
    }

    @Test
    fun keptSwipedIsNotShownAgain() {
        val rig = Rig(alerted = true, shown = false)
        rig.lost()
        rig.check()
        assertEquals(
            "пережившее смерть процесса уведомление смахнули — оно не возвращается",
            emptyList<Boolean>(),
            rig.published,
        )
        rig.none()
        rig.lost()
        assertEquals("новый разрыв показывает уведомление", listOf(false), rig.published)
    }

    @Test
    fun checkWithoutAlertDoesNothing() {
        val rig = Rig()
        rig.check()
        rig.none()
        assertEquals("возврат без уведомления ничего не публикует и не снимает", emptyList<Boolean>(), rig.published)
        assertEquals(0, rig.cancelled)
        rig.lost()
        assertEquals("разрыв всё ещё не показан — публикация со звуком", listOf(false), rig.published)
        assertEquals(listOf("link_alert 1"), rig.diag)
    }

    @Test
    fun stopClearsAlertForNextBreak() {
        val rig = Rig()
        rig.lost()
        rig.check()
        rig.tracker.clear()
        assertEquals("остановка переднего режима снимает уведомление", 1, rig.cancelled)
        assertEquals(listOf("link_alert 1", "link_alert 0"), rig.diag)
        rig.lost()
        assertEquals("следующий разрыв показывает уведомление заново", listOf(false, true, false), rig.published)
    }

    @Test
    fun foregroundCancelsShownAlert() {
        val rig = Rig()
        rig.lost()
        rig.none()
        assertEquals("приложение открыто — уведомление снято", 1, rig.cancelled)
        assertEquals(listOf("link_alert 1", "link_alert 0"), rig.diag)
        rig.none()
        assertEquals("второй сигнал ничего не снимает", 1, rig.cancelled)
    }
}
