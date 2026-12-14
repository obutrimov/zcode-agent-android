package ru.obutrimov.zcodeagent.notify

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LinkWatchTest {

    // Стенд: соединение страницы, передний план и сигналы слежения об отдельном уведомлении о потере.
    private class Rig(
        scope: CoroutineScope,
        link: Boolean? = null,
        foreground: Boolean = false,
        alerted: Boolean = false,
    ) {
        val link = MutableStateFlow<Boolean?>(link)
        val foreground = MutableStateFlow(foreground)
        val alerts = mutableListOf<LinkAlert>()
        val watch = LinkWatch(scope, this.link, this.foreground, alerted = alerted, onAlert = { alerts.add(it) })
    }

    private fun TestScope.lost(rig: Rig) {
        rig.link.value = false
        runCurrent()
    }

    private fun TestScope.back(rig: Rig) {
        rig.link.value = true
        runCurrent()
    }

    @Test
    fun downHoldsForFiveSeconds() = runTest {
        val rig = Rig(backgroundScope)
        lost(rig)
        advanceTimeBy(4_999)
        runCurrent()
        assertEquals("потеря короче удержания не названа", LinkPhase.UP, rig.watch.phase.value)
        advanceTimeBy(1)
        runCurrent()
        assertEquals("соединения нет дольше удержания", LinkPhase.DOWN, rig.watch.phase.value)
    }

    @Test
    fun returnStartsCheck() = runTest {
        val rig = Rig(backgroundScope)
        lost(rig)
        advanceTimeBy(5_000)
        runCurrent()
        back(rig)
        assertEquals("возврат сразу начинает проверку", LinkPhase.CHECK, rig.watch.phase.value)
        advanceTimeBy(44_999)
        runCurrent()
        assertEquals("соединение ещё не устоялось", LinkPhase.CHECK, rig.watch.phase.value)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(LinkPhase.UP, rig.watch.phase.value)
    }

    @Test
    fun checkNeedsContinuousLink() = runTest {
        val rig = Rig(backgroundScope)
        lost(rig)
        advanceTimeBy(5_000)
        runCurrent()
        back(rig)
        advanceTimeBy(20_000)
        runCurrent()
        lost(rig)
        assertEquals("неудавшийся возврат — сразу потеря", LinkPhase.DOWN, rig.watch.phase.value)
        back(rig)
        assertEquals("проверка считается с нуля", LinkPhase.CHECK, rig.watch.phase.value)
        advanceTimeBy(44_999)
        runCurrent()
        assertEquals(LinkPhase.CHECK, rig.watch.phase.value)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(LinkPhase.UP, rig.watch.phase.value)
    }

    @Test
    fun shortDropDoesNotBlink() = runTest {
        val rig = Rig(backgroundScope)
        lost(rig)
        advanceTimeBy(5_000)
        runCurrent()
        back(rig)
        advanceTimeBy(3_000)
        runCurrent()
        lost(rig)
        back(rig)
        advanceTimeBy(10_000)
        runCurrent()
        assertEquals("короткий возврат не вернул «подключено»", LinkPhase.CHECK, rig.watch.phase.value)
    }

    @Test
    fun unknownLinkIsNotDown() = runTest {
        val rig = Rig(backgroundScope)
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals("о связи ещё ничего не известно", LinkPhase.UP, rig.watch.phase.value)
        lost(rig)
        advanceTimeBy(5_000)
        runCurrent()
        assertEquals(LinkPhase.DOWN, rig.watch.phase.value)
        rig.link.value = null
        runCurrent()
        assertEquals("конец сессии", LinkPhase.UP, rig.watch.phase.value)
    }

    @Test
    fun phaseDoesNotDependOnForeground() = runTest {
        val rig = Rig(backgroundScope, foreground = true)
        lost(rig)
        advanceTimeBy(5_000)
        runCurrent()
        assertEquals(LinkPhase.DOWN, rig.watch.phase.value)
        back(rig)
        assertEquals(LinkPhase.CHECK, rig.watch.phase.value)
        advanceTimeBy(45_000)
        runCurrent()
        assertEquals(LinkPhase.UP, rig.watch.phase.value)
    }

    @Test
    fun alertWaitsAndStaysSingle() = runTest {
        val rig = Rig(backgroundScope)
        lost(rig)
        advanceTimeBy(29_999)
        runCurrent()
        assertEquals(emptyList<LinkAlert>(), rig.alerts)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf(LinkAlert.LOST), rig.alerts)
        advanceTimeBy(120_000)
        runCurrent()
        assertEquals("один разрыв — одно уведомление", listOf(LinkAlert.LOST), rig.alerts)
    }

    @Test
    fun shortReturnShowsCheckAndKeepsAlert() = runTest {
        val rig = Rig(backgroundScope)
        lost(rig)
        advanceTimeBy(30_000)
        runCurrent()
        assertEquals(listOf(LinkAlert.LOST), rig.alerts)
        back(rig)
        assertEquals("возврат при показанном уведомлении — текст проверки", listOf(LinkAlert.LOST, LinkAlert.CHECK), rig.alerts)
        advanceTimeBy(10_000)
        runCurrent()
        lost(rig)
        assertEquals("неудавшийся возврат возвращает текст потери", listOf(LinkAlert.LOST, LinkAlert.CHECK, LinkAlert.LOST), rig.alerts)
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals("нового показа нет", listOf(LinkAlert.LOST, LinkAlert.CHECK, LinkAlert.LOST), rig.alerts)
    }

    @Test
    fun stableReturnCancelsAlert() = runTest {
        val rig = Rig(backgroundScope)
        lost(rig)
        advanceTimeBy(30_000)
        runCurrent()
        back(rig)
        assertEquals(listOf(LinkAlert.LOST, LinkAlert.CHECK), rig.alerts)
        advanceTimeBy(44_999)
        runCurrent()
        assertEquals(listOf(LinkAlert.LOST, LinkAlert.CHECK), rig.alerts)
        advanceTimeBy(1)
        runCurrent()
        assertEquals("соединение устоялось — уведомление снято", listOf(LinkAlert.LOST, LinkAlert.CHECK, LinkAlert.NONE), rig.alerts)
    }

    @Test
    fun noCheckWithoutAlert() = runTest {
        val rig = Rig(backgroundScope)
        lost(rig)
        advanceTimeBy(10_000)
        runCurrent()
        back(rig)
        assertEquals("потеря короче порога — уведомления не было", emptyList<LinkAlert>(), rig.alerts)
        assertEquals(LinkPhase.CHECK, rig.watch.phase.value)
    }

    @Test
    fun noAlertInForeground() = runTest {
        val rig = Rig(backgroundScope, foreground = true)
        lost(rig)
        advanceTimeBy(120_000)
        runCurrent()
        assertEquals("в переднем плане уведомления о потере нет", emptyList<LinkAlert>(), rig.alerts)
        assertEquals("текст уведомления сессии не следует переднему плану", LinkPhase.DOWN, rig.watch.phase.value)
    }

    @Test
    fun foregroundBeforeTermCancelsAlert() = runTest {
        val rig = Rig(backgroundScope)
        lost(rig)
        advanceTimeBy(20_000)
        rig.foreground.value = true
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals(emptyList<LinkAlert>(), rig.alerts)
    }

    @Test
    fun alertRepeatsAfterForeground() = runTest {
        val rig = Rig(backgroundScope)
        lost(rig)
        advanceTimeBy(30_000)
        runCurrent()
        rig.foreground.value = true
        runCurrent()
        assertEquals("приложение открыто — уведомление снято", listOf(LinkAlert.LOST, LinkAlert.NONE), rig.alerts)
        rig.foreground.value = false
        advanceTimeBy(29_999)
        runCurrent()
        assertEquals(listOf(LinkAlert.LOST, LinkAlert.NONE), rig.alerts)
        advanceTimeBy(1)
        runCurrent()
        assertEquals("снова в фоне без соединения дольше 30 секунд", listOf(LinkAlert.LOST, LinkAlert.NONE, LinkAlert.LOST), rig.alerts)
    }

    @Test
    fun foregroundDuringCheckCancelsAlertAtOnce() = runTest {
        val rig = Rig(backgroundScope)
        lost(rig)
        advanceTimeBy(30_000)
        runCurrent()
        back(rig)
        advanceTimeBy(10_000)
        runCurrent()
        rig.foreground.value = true
        runCurrent()
        assertEquals(listOf(LinkAlert.LOST, LinkAlert.CHECK, LinkAlert.NONE), rig.alerts)
    }

    @Test
    fun sessionEndCancelsAlertAtOnce() = runTest {
        val rig = Rig(backgroundScope)
        lost(rig)
        advanceTimeBy(30_000)
        runCurrent()
        rig.link.value = null
        runCurrent()
        assertEquals(listOf(LinkAlert.LOST, LinkAlert.NONE), rig.alerts)
    }

    @Test
    fun alertedStartLostStaysSilent() = runTest {
        val rig = Rig(backgroundScope, link = false, alerted = true)
        advanceTimeBy(120_000)
        runCurrent()
        assertEquals("сигнал есть, новой публикации нет", listOf(LinkAlert.LOST), rig.alerts)
        assertEquals(LinkPhase.DOWN, rig.watch.phase.value)
    }

    @Test
    fun alertedStartReturnChecksThenCancels() = runTest {
        val rig = Rig(backgroundScope, link = true, alerted = true)
        runCurrent()
        assertEquals(listOf(LinkAlert.CHECK), rig.alerts)
        advanceTimeBy(45_000)
        runCurrent()
        assertEquals(listOf(LinkAlert.CHECK, LinkAlert.NONE), rig.alerts)
        assertEquals(LinkPhase.UP, rig.watch.phase.value)
    }

    @Test
    fun alertedStartShortReturnKeepsAlert() = runTest {
        val rig = Rig(backgroundScope, link = true, alerted = true)
        advanceTimeBy(10_000)
        runCurrent()
        lost(rig)
        assertEquals(listOf(LinkAlert.CHECK, LinkAlert.LOST), rig.alerts)
        advanceTimeBy(120_000)
        runCurrent()
        assertEquals(listOf(LinkAlert.CHECK, LinkAlert.LOST), rig.alerts)
    }

    @Test
    fun alertedStartWaitsForPage() = runTest {
        val rig = Rig(backgroundScope, link = null, alerted = true)
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals("страница не ответила — уведомление не тронуто", emptyList<LinkAlert>(), rig.alerts)
        assertEquals(LinkPhase.DOWN, rig.watch.phase.value)
        lost(rig)
        assertEquals("потеря при показанном уведомлении — сигнал без публикации", listOf(LinkAlert.LOST), rig.alerts)
        advanceTimeBy(120_000)
        runCurrent()
        assertEquals("без второго показа", listOf(LinkAlert.LOST), rig.alerts)
        back(rig)
        assertEquals(listOf(LinkAlert.LOST, LinkAlert.CHECK), rig.alerts)
        advanceTimeBy(45_000)
        runCurrent()
        assertEquals(listOf(LinkAlert.LOST, LinkAlert.CHECK, LinkAlert.NONE), rig.alerts)
    }

    @Test
    fun alertedStartForegroundCancelsAtOnce() = runTest {
        val rig = Rig(backgroundScope, link = null, foreground = true, alerted = true)
        runCurrent()
        assertEquals(listOf(LinkAlert.NONE), rig.alerts)
    }

    @Test
    fun closeStopsWatching() = runTest {
        val rig = Rig(backgroundScope)
        lost(rig)
        advanceTimeBy(30_000)
        runCurrent()
        rig.foreground.value = true
        runCurrent()
        rig.watch.close()
        rig.foreground.value = false
        advanceTimeBy(120_000)
        runCurrent()
        assertEquals("снятое слежение больше не уведомляет", listOf(LinkAlert.LOST, LinkAlert.NONE), rig.alerts)
        assertEquals("снятое слежение не меняет фазу", LinkPhase.DOWN, rig.watch.phase.value)
    }

    @Test
    fun closeDuringAlertWaitCancelsAlert() = runTest {
        val rig = Rig(backgroundScope)
        lost(rig)
        advanceTimeBy(10_000)
        runCurrent()
        rig.watch.close()
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals("снятое посреди ожидания тревоги слежение не уведомляет", emptyList<LinkAlert>(), rig.alerts)
    }

    @Test
    fun closeDuringHoldKeepsDown() = runTest {
        val rig = Rig(backgroundScope)
        lost(rig)
        advanceTimeBy(2_000)
        runCurrent()
        rig.watch.close()
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals(emptyList<LinkAlert>(), rig.alerts)
        assertEquals("снятое посреди удержания слежение не меняет фазу", LinkPhase.UP, rig.watch.phase.value)
    }
}
