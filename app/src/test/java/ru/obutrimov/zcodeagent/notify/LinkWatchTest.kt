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

    // Стенд: соединение страницы, передний план и сигналы о публикациях уведомления сессии со звуком.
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

    // Потеря дольше порога в фоне объявлена звуком.
    private fun TestScope.announced(rig: Rig) {
        lost(rig)
        advanceTimeBy(30_000)
        runCurrent()
        assertEquals(listOf(LinkAlert.LOST), rig.alerts)
        assertEquals(true, rig.watch.announced.value)
    }

    // Объявленная потеря, возврат и 45 секунд устойчивого соединения: фаза RESTORED и звук восстановления.
    private fun TestScope.restored(rig: Rig) {
        announced(rig)
        back(rig)
        advanceTimeBy(45_000)
        runCurrent()
        assertEquals(LinkPhase.RESTORED, rig.watch.phase.value)
        assertEquals(listOf(LinkAlert.LOST, LinkAlert.RESTORED), rig.alerts)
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
        assertEquals("один разрыв — один звук", listOf(LinkAlert.LOST), rig.alerts)
    }

    @Test
    fun shortReturnKeepsSingleAlert() = runTest {
        val rig = Rig(backgroundScope)
        lost(rig)
        advanceTimeBy(30_000)
        runCurrent()
        assertEquals(listOf(LinkAlert.LOST), rig.alerts)
        back(rig)
        assertEquals("возврат — текст проверки", LinkPhase.CHECK, rig.watch.phase.value)
        assertEquals("смена текста на проверку беззвучна", listOf(LinkAlert.LOST), rig.alerts)
        advanceTimeBy(10_000)
        runCurrent()
        lost(rig)
        assertEquals("неудавшийся возврат — снова потеря", LinkPhase.DOWN, rig.watch.phase.value)
        assertEquals("возврат к тексту потери беззвучен", listOf(LinkAlert.LOST), rig.alerts)
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals("тот же разрыв — второго звука нет", listOf(LinkAlert.LOST), rig.alerts)
    }

    @Test
    fun stableReturnShowsRestoredThenNumbers() = runTest {
        val rig = Rig(backgroundScope)
        lost(rig)
        advanceTimeBy(30_000)
        runCurrent()
        back(rig)
        advanceTimeBy(44_999)
        runCurrent()
        assertEquals(LinkPhase.CHECK, rig.watch.phase.value)
        assertEquals(listOf(LinkAlert.LOST), rig.alerts)
        advanceTimeBy(1)
        runCurrent()
        assertEquals("соединение устоялось — «восстановлено»", LinkPhase.RESTORED, rig.watch.phase.value)
        assertEquals("восстановление объявлено звуком", listOf(LinkAlert.LOST, LinkAlert.RESTORED), rig.alerts)
        assertEquals("разрыв закрыт", false, rig.watch.announced.value)
        advanceTimeBy(14_999)
        runCurrent()
        assertEquals("«восстановлено» держится 15 секунд", LinkPhase.RESTORED, rig.watch.phase.value)
        advanceTimeBy(1)
        runCurrent()
        assertEquals("затем числа", LinkPhase.UP, rig.watch.phase.value)
        assertEquals("возврат к числам беззвучен", listOf(LinkAlert.LOST, LinkAlert.RESTORED), rig.alerts)
    }

    @Test
    fun newBreakAfterRestoredIsAnnouncedAgain() = runTest {
        val rig = Rig(backgroundScope)
        restored(rig)
        lost(rig)
        advanceTimeBy(5_000)
        runCurrent()
        assertEquals("потеря после «восстановлено» — снова нет соединения", LinkPhase.DOWN, rig.watch.phase.value)
        advanceTimeBy(10_000)
        runCurrent()
        assertEquals("фаза DOWN удерживается: ожидание «восстановлено» отменено сменой фазы", LinkPhase.DOWN, rig.watch.phase.value)
        advanceTimeBy(14_999)
        runCurrent()
        assertEquals(listOf(LinkAlert.LOST, LinkAlert.RESTORED), rig.alerts)
        advanceTimeBy(1)
        runCurrent()
        assertEquals("новый разрыв объявляется заново", listOf(LinkAlert.LOST, LinkAlert.RESTORED, LinkAlert.LOST), rig.alerts)
    }

    @Test
    fun shortDropDuringRestoredKeepsHold() = runTest {
        val rig = Rig(backgroundScope)
        restored(rig)
        advanceTimeBy(5_000)
        runCurrent()
        lost(rig)
        advanceTimeBy(3_000)
        runCurrent()
        back(rig)
        runCurrent()
        assertEquals(LinkPhase.RESTORED, rig.watch.phase.value)
        advanceTimeBy(6_999)
        runCurrent()
        assertEquals(LinkPhase.RESTORED, rig.watch.phase.value)
        advanceTimeBy(1)
        runCurrent()
        assertEquals("короткая потеря не отменяет и не перезапускает удержание", LinkPhase.UP, rig.watch.phase.value)
        assertEquals(listOf(LinkAlert.LOST, LinkAlert.RESTORED), rig.alerts)
    }

    @Test
    fun lossAtEndOfRestoredGoesDownWithoutUp() = runTest {
        val rig = Rig(backgroundScope)
        restored(rig)
        advanceTimeBy(12_000)
        runCurrent()
        assertEquals(LinkPhase.RESTORED, rig.watch.phase.value)
        lost(rig)
        advanceTimeBy(3_000)
        runCurrent()
        assertEquals("потеря в конце окна не показывает числа", LinkPhase.RESTORED, rig.watch.phase.value)
        advanceTimeBy(2_000)
        runCurrent()
        assertEquals("удержание ставит DOWN", LinkPhase.DOWN, rig.watch.phase.value)
        back(rig)
        assertEquals("возврат связи — обычная проверка", LinkPhase.CHECK, rig.watch.phase.value)
        advanceTimeBy(45_000)
        runCurrent()
        assertEquals(LinkPhase.UP, rig.watch.phase.value)
    }

    @Test
    fun returnDuringRestoredWindowWaitsCheck() = runTest {
        val rig = Rig(backgroundScope)
        restored(rig)
        advanceTimeBy(9_000)
        runCurrent()
        lost(rig)
        advanceTimeBy(5_000)
        runCurrent()
        assertEquals("потеря в окне «восстановлено» — нет соединения", LinkPhase.DOWN, rig.watch.phase.value)
        back(rig)
        assertEquals("возврат связи — проверка", LinkPhase.CHECK, rig.watch.phase.value)
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals("истёкшее окно «восстановлено» не подменяет проверку числами", LinkPhase.CHECK, rig.watch.phase.value)
        advanceTimeBy(44_000)
        runCurrent()
        assertEquals("проверка кончилась — числа", LinkPhase.UP, rig.watch.phase.value)
    }

    @Test
    fun noRestoredWithoutAnnouncedLoss() = runTest {
        val rig = Rig(backgroundScope)
        lost(rig)
        advanceTimeBy(10_000)
        runCurrent()
        back(rig)
        assertEquals(LinkPhase.CHECK, rig.watch.phase.value)
        advanceTimeBy(45_000)
        runCurrent()
        assertEquals("потеря короче порога не объявлялась — «восстановлено» нет", LinkPhase.UP, rig.watch.phase.value)
        assertEquals(emptyList<LinkAlert>(), rig.alerts)
    }

    @Test
    fun foregroundEndsAnnouncedBreak() = runTest {
        val rig = Rig(backgroundScope)
        announced(rig)
        rig.foreground.value = true
        runCurrent()
        assertEquals("приложение открыто — разрыв закрыт", false, rig.watch.announced.value)
        back(rig)
        advanceTimeBy(45_000)
        runCurrent()
        assertEquals("возврат в переднем плане — числа без объявления", LinkPhase.UP, rig.watch.phase.value)
        assertEquals(listOf(LinkAlert.LOST), rig.alerts)
    }

    @Test
    fun alertRepeatsAfterForeground() = runTest {
        val rig = Rig(backgroundScope)
        lost(rig)
        advanceTimeBy(30_000)
        runCurrent()
        assertEquals(listOf(LinkAlert.LOST), rig.alerts)
        rig.foreground.value = true
        runCurrent()
        rig.foreground.value = false
        advanceTimeBy(29_999)
        runCurrent()
        assertEquals(listOf(LinkAlert.LOST), rig.alerts)
        advanceTimeBy(1)
        runCurrent()
        assertEquals("снова в фоне без соединения дольше 30 секунд — новое объявление", listOf(LinkAlert.LOST, LinkAlert.LOST), rig.alerts)
    }

    @Test
    fun foregroundDuringCheckEndsAnnouncement() = runTest {
        val rig = Rig(backgroundScope)
        announced(rig)
        back(rig)
        advanceTimeBy(10_000)
        runCurrent()
        rig.foreground.value = true
        runCurrent()
        advanceTimeBy(35_000)
        runCurrent()
        assertEquals(LinkPhase.UP, rig.watch.phase.value)
        assertEquals("возврат при открытом приложении не звучит", listOf(LinkAlert.LOST), rig.alerts)
    }

    @Test
    fun sessionEndIsNotRestored() = runTest {
        val rig = Rig(backgroundScope)
        announced(rig)
        rig.link.value = null
        runCurrent()
        assertEquals("конец сессии — числа", LinkPhase.UP, rig.watch.phase.value)
        assertEquals("конец сессии — не восстановление: звука нет", listOf(LinkAlert.LOST), rig.alerts)
        assertEquals(false, rig.watch.announced.value)
    }

    @Test
    fun noAlertInForeground() = runTest {
        val rig = Rig(backgroundScope, foreground = true)
        lost(rig)
        advanceTimeBy(120_000)
        runCurrent()
        assertEquals("в переднем плане звук не объявляется", emptyList<LinkAlert>(), rig.alerts)
        assertEquals("текст уведомления сессии не следует переднему плану", LinkPhase.DOWN, rig.watch.phase.value)
    }

    @Test
    fun alertedStartLostStaysSilent() = runTest {
        val rig = Rig(backgroundScope, link = false, alerted = true)
        advanceTimeBy(120_000)
        runCurrent()
        assertEquals("потеря уже объявлена прежним процессом — нового звука нет", emptyList<LinkAlert>(), rig.alerts)
        assertEquals(LinkPhase.DOWN, rig.watch.phase.value)
        assertEquals(true, rig.watch.announced.value)
    }

    @Test
    fun alertedStartReturnChecksThenRestores() = runTest {
        val rig = Rig(backgroundScope, link = true, alerted = true)
        runCurrent()
        assertEquals(LinkPhase.CHECK, rig.watch.phase.value)
        advanceTimeBy(45_000)
        runCurrent()
        assertEquals(LinkPhase.RESTORED, rig.watch.phase.value)
        assertEquals("возврат после смерти процесса объявляется восстановлением", listOf(LinkAlert.RESTORED), rig.alerts)
        advanceTimeBy(15_000)
        runCurrent()
        assertEquals(LinkPhase.UP, rig.watch.phase.value)
    }

    @Test
    fun alertedStartShortReturnKeepsBreak() = runTest {
        val rig = Rig(backgroundScope, link = true, alerted = true)
        advanceTimeBy(10_000)
        runCurrent()
        lost(rig)
        assertEquals(LinkPhase.DOWN, rig.watch.phase.value)
        advanceTimeBy(120_000)
        runCurrent()
        assertEquals("тот же разрыв — без второго объявления", emptyList<LinkAlert>(), rig.alerts)
        assertEquals(true, rig.watch.announced.value)
    }

    @Test
    fun alertedStartWaitsForPage() = runTest {
        val rig = Rig(backgroundScope, link = null, alerted = true)
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals(LinkPhase.DOWN, rig.watch.phase.value)
        assertEquals(emptyList<LinkAlert>(), rig.alerts)
        assertEquals("страница не ответила — объявление прежнего процесса держится", true, rig.watch.announced.value)
        lost(rig)
        advanceTimeBy(120_000)
        runCurrent()
        assertEquals("без второго объявления", emptyList<LinkAlert>(), rig.alerts)
        back(rig)
        assertEquals(LinkPhase.CHECK, rig.watch.phase.value)
        advanceTimeBy(45_000)
        runCurrent()
        assertEquals(listOf(LinkAlert.RESTORED), rig.alerts)
    }

    @Test
    fun alertedStartForegroundEndsBreak() = runTest {
        val rig = Rig(backgroundScope, link = null, foreground = true, alerted = true)
        runCurrent()
        assertEquals(emptyList<LinkAlert>(), rig.alerts)
        assertEquals(false, rig.watch.announced.value)
    }

    @Test
    fun closeStopsWatching() = runTest {
        val rig = Rig(backgroundScope)
        lost(rig)
        advanceTimeBy(30_000)
        runCurrent()
        rig.watch.close()
        back(rig)
        advanceTimeBy(120_000)
        runCurrent()
        assertEquals("снятое слежение больше не объявляет", listOf(LinkAlert.LOST), rig.alerts)
        assertEquals("снятое слежение не меняет фазу", LinkPhase.DOWN, rig.watch.phase.value)
    }

    @Test
    fun closeDuringCheckAnnouncesNothing() = runTest {
        val rig = Rig(backgroundScope)
        announced(rig)
        back(rig)
        rig.watch.close()
        advanceTimeBy(120_000)
        runCurrent()
        assertEquals("снятое в проверке слежение не объявляет восстановление", listOf(LinkAlert.LOST), rig.alerts)
        assertEquals(LinkPhase.CHECK, rig.watch.phase.value)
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
        assertEquals("снятое посреди ожидания объявления слежение не объявляет", emptyList<LinkAlert>(), rig.alerts)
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
