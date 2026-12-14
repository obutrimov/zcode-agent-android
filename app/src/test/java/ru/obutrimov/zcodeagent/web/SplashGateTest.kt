package ru.obutrimov.zcodeagent.web

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SplashGateTest {

    @Test
    fun launchShowsForGivenDurationThenHides() = runTest {
        val gate = SplashGate(backgroundScope, durationMs = 3_000)

        gate.onLaunch(true)
        runCurrent()
        assertTrue("заставка показана", gate.visible.value)
        advanceTimeBy(2_999)
        runCurrent()
        assertTrue("заставка держится до конца срока", gate.visible.value)
        advanceTimeBy(1)
        runCurrent()
        assertFalse("заставка скрыта по истечении срока", gate.visible.value)
    }

    @Test
    fun defaultDurationIsFiveSeconds() = runTest {
        val gate = SplashGate(backgroundScope)

        gate.onLaunch(true)
        advanceTimeBy(4_999)
        runCurrent()
        assertTrue("до пяти секунд заставка показана", gate.visible.value)
        advanceTimeBy(1)
        runCurrent()
        assertFalse("через пять секунд заставка скрыта", gate.visible.value)
    }

    @Test
    fun nextLaunchShowsAgain() = runTest {
        val gate = SplashGate(backgroundScope, durationMs = 1_000)

        gate.onLaunch(true)
        advanceTimeBy(1_000)
        runCurrent()
        assertFalse("первый показ окончен", gate.visible.value)

        gate.onLaunch(true)
        runCurrent()
        assertTrue("следующий запуск показывает заставку снова", gate.visible.value)
    }

    @Test
    fun launchDuringShowContinuesSameShow() = runTest {
        var shown = 0
        val gate = SplashGate(backgroundScope, durationMs = 1_000, onShown = { shown++ })

        gate.onLaunch(true)
        runCurrent()
        advanceTimeBy(400)
        runCurrent()

        // Пересоздание Activity посреди показа и запуск, которому заставка не положена.
        gate.onLaunch(false)
        gate.onLaunch(true)
        runCurrent()
        assertTrue("показ продолжается", gate.visible.value)
        assertEquals("идущий показ не начинается заново", 1, shown)
        advanceTimeBy(599)
        runCurrent()
        assertTrue("показ идёт свой срок от начала, а не от пересоздания", gate.visible.value)
        advanceTimeBy(1)
        runCurrent()
        assertFalse("показ окончен в исходный срок", gate.visible.value)
    }

    @Test
    fun launchWithoutSplashShowsNothing() = runTest {
        val gate = SplashGate(backgroundScope, durationMs = 1_000)

        gate.onLaunch(false)
        runCurrent()
        assertFalse("запуск без заставки ничего не показывает", gate.visible.value)

        gate.onSettings(true)
        runCurrent()
        assertFalse("поздняя настройка не включает заставку в этом запуске", gate.visible.value)
        advanceTimeBy(1_000)
        runCurrent()
        assertFalse("короткого показа не было и до конца секунды", gate.visible.value)
    }

    @Test
    fun launchWaitsForSettings() = runTest {
        val gate = SplashGate(backgroundScope, durationMs = 1_000)

        gate.onLaunch(null)
        runCurrent()
        assertFalse("до чтения настройки заставки нет", gate.visible.value)

        gate.onSettings(true)
        runCurrent()
        assertTrue("первый ответ настроек показывает заставку", gate.visible.value)
    }

    @Test
    fun lateSettingsDoNotReshowAfterDecidedLaunch() = runTest {
        val gate = SplashGate(backgroundScope, durationMs = 1_000)

        gate.onLaunch(null)
        gate.onSettings(false)
        gate.onSettings(true)
        runCurrent()
        assertFalse("после решения запуска настройки заставку не меняют", gate.visible.value)
    }

    @Test
    fun nextLaunchFollowsChangedSetting() = runTest {
        val gate = SplashGate(backgroundScope, durationMs = 1_000)

        gate.onLaunch(false)
        gate.onSettings(true)
        runCurrent()
        assertFalse("смена настройки при открытом приложении заставку не запускает", gate.visible.value)

        gate.onLaunch(true)
        runCurrent()
        assertTrue("следующий запуск следует новой настройке", gate.visible.value)
    }

    @Test
    fun settingChangeDuringShowDoesNotHide() = runTest {
        val gate = SplashGate(backgroundScope, durationMs = 1_000)

        gate.onLaunch(true)
        gate.onSettings(false)
        advanceTimeBy(999)
        runCurrent()
        assertTrue("выключение во время показа не снимает заставку", gate.visible.value)
        advanceTimeBy(1)
        runCurrent()
        assertFalse(gate.visible.value)
    }

    @Test
    fun startsHidden() = runTest {
        assertFalse(SplashGate(backgroundScope).visible.value)
    }

    @Test
    fun showReportsOnce() = runTest {
        var shown = 0
        val gate = SplashGate(backgroundScope, durationMs = 1_000, onShown = { shown++ })

        gate.onLaunch(true)
        gate.onLaunch(true)
        gate.onSettings(true)
        runCurrent()
        assertEquals("показ не сообщён или сообщён повторно", 1, shown)
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals("окончание показа не сообщено как показ", 1, shown)
    }
}
