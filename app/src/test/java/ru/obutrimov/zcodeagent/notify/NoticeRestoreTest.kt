package ru.obutrimov.zcodeagent.notify

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class NoticeRestoreTest {

    private var shown = false
    private var interactive = true
    private var shownAsks = 0

    private fun TestScope.restorer(restores: () -> Unit = {}) = NoticeRestore(
        backgroundScope,
        isShown = { shownAsks++; shown },
        restore = restores,
        isInteractive = { interactive },
    )

    @Test
    fun dismissedNoticeIsRestoredRightAway() = runTest {
        var restores = 0
        val restorer = restorer { restores++ }

        restorer.start()
        runCurrent()

        assertEquals("смахнутое уведомление возвращено первой же сверкой", 1, restores)
    }

    @Test
    fun shownNoticeIsLeftAlone() = runTest {
        var restores = 0
        val restorer = restorer { restores++ }
        shown = true

        restorer.start()
        advanceTimeBy(20_000)
        runCurrent()

        assertEquals("уведомление на экране публикуется заново только по числам", 0, restores)
    }

    @Test
    fun screenOffAsksNothing() = runTest {
        var restores = 0
        val restorer = restorer { restores++ }
        interactive = false

        restorer.start()
        advanceTimeBy(20_000)
        runCurrent()

        assertEquals("при выключенном экране уведомление не сверяется с экраном", 0, shownAsks)
        assertEquals("при выключенном экране публикаций нет", 0, restores)
    }

    @Test
    fun nextDismissalIsRestoredWithinPeriod() = runTest {
        var restores = 0
        val restorer = restorer { restores++ }

        restorer.start()
        runCurrent()
        shown = true
        advanceTimeBy(5_000)
        runCurrent()
        assertEquals("показанное уведомление не публикуется", 1, restores)

        shown = false
        advanceTimeBy(4_999)
        runCurrent()
        assertEquals("до следующей сверки возврата нет", 1, restores)
        advanceTimeBy(1)
        runCurrent()
        assertEquals("второе смахивание возвращено следующей сверкой", 2, restores)
    }

    @Test
    fun defaultPeriodIsFiveSeconds() = runTest {
        val restorer = restorer()
        shown = true

        restorer.start()
        advanceTimeBy(4_999)
        runCurrent()
        assertEquals("до пяти секунд экран сверен один раз", 1, shownAsks)
        advanceTimeBy(1)
        runCurrent()
        assertEquals("вторая сверка — через пять секунд после первой", 2, shownAsks)
    }

    @Test
    fun stopEndsChecks() = runTest {
        val restorer = restorer()
        shown = true

        restorer.start()
        runCurrent()
        restorer.stop()
        advanceTimeBy(60_000)
        runCurrent()

        assertEquals("после остановки сверок нет", 1, shownAsks)
    }

    @Test
    fun startTwiceRunsOneLoop() = runTest {
        val restorer = restorer()
        shown = true

        restorer.start()
        restorer.start()
        advanceTimeBy(10_000)
        runCurrent()

        assertEquals("повторный старт не заводит вторую петлю", 3, shownAsks)
    }

    @Test
    fun restartAfterStopChecksAgain() = runTest {
        var restores = 0
        val restorer = restorer { restores++ }

        restorer.start()
        runCurrent()
        restorer.stop()
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals("остановленная петля не возвращает уведомление", 1, restores)

        shown = true
        restorer.start()
        runCurrent()
        assertEquals("новый старт снова сверяет экран", 2, shownAsks)
    }
}