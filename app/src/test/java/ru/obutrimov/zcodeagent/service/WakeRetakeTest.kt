package ru.obutrimov.zcodeagent.service

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WakeRetakeTest {

    @Test
    fun retakesAfterDelay() = runTest {
        var retakes = 0
        val retake = WakeRetake(backgroundScope, retake = { retakes++ }, delayMs = 2_000)

        retake.onScreenOff(enabled = true, holding = true)
        advanceTimeBy(1_999)
        runCurrent()
        assertEquals("до истечения задержки замок не тронут", 0, retakes)
        advanceTimeBy(1)
        runCurrent()
        assertEquals("замок взят заново после задержки", 1, retakes)
    }

    @Test
    fun defaultDelayIsThreeSeconds() = runTest {
        var retakes = 0
        val retake = WakeRetake(backgroundScope, retake = { retakes++ })

        retake.onScreenOff(enabled = true, holding = true)
        advanceTimeBy(2_999)
        runCurrent()
        assertEquals("до трёх секунд замок не тронут", 0, retakes)
        advanceTimeBy(1)
        runCurrent()
        assertEquals("замок взят заново через три секунды", 1, retakes)
    }

    @Test
    fun newScreenOffRestartsCountdown() = runTest {
        var retakes = 0
        val retake = WakeRetake(backgroundScope, retake = { retakes++ }, delayMs = 2_000)

        retake.onScreenOff(enabled = true, holding = true)
        advanceTimeBy(1_500)
        retake.onScreenOff(enabled = true, holding = true)
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals("прежний отсчёт отменён", 0, retakes)
        advanceTimeBy(999)
        runCurrent()
        assertEquals("новый отсчёт идёт от второго гашения", 0, retakes)
        advanceTimeBy(1)
        runCurrent()
        assertEquals("захват идёт по новому отсчёту", 1, retakes)
    }

    @Test
    fun eachScreenOffRetakesAgain() = runTest {
        var retakes = 0
        val retake = WakeRetake(backgroundScope, retake = { retakes++ }, delayMs = 1_000)

        repeat(3) {
            retake.onScreenOff(enabled = true, holding = true)
            advanceTimeBy(1_000)
            runCurrent()
        }
        assertEquals("каждое гашение экрана даёт один захват", 3, retakes)
    }

    @Test
    fun disabledOrReleasedLockDoesNothing() = runTest {
        var retakes = 0
        val retake = WakeRetake(backgroundScope, retake = { retakes++ }, delayMs = 1_000)

        retake.onScreenOff(enabled = false, holding = true)
        retake.onScreenOff(enabled = true, holding = false)
        advanceTimeBy(10_000)
        runCurrent()
        assertEquals("без настройки или без замка захват не нужен", 0, retakes)
    }

    @Test
    fun cancelStopsCountdown() = runTest {
        var retakes = 0
        val retake = WakeRetake(backgroundScope, retake = { retakes++ }, delayMs = 1_000)

        retake.onScreenOff(enabled = true, holding = true)
        retake.cancel()
        advanceTimeBy(10_000)
        runCurrent()
        assertEquals("отменённый отсчёт не захватывает замок", 0, retakes)
    }

    @Test
    fun settingsOffCancelCountdown() = runTest {
        var retakes = 0
        val retake = WakeRetake(backgroundScope, retake = { retakes++ }, delayMs = 1_000)

        retake.onScreenOff(enabled = true, holding = true)
        advanceTimeBy(500)
        retake.onSettings(enabled = false, holding = true)
        advanceTimeBy(10_000)
        runCurrent()
        assertEquals("выключенная настройка не сняла запланированный захват", 0, retakes)

        retake.onScreenOff(enabled = true, holding = true)
        advanceTimeBy(500)
        retake.onSettings(enabled = true, holding = false)
        advanceTimeBy(10_000)
        runCurrent()
        assertEquals("отпущенный замок не снял запланированный захват", 0, retakes)
    }

    @Test
    fun unrelatedSettingsKeepCountdown() = runTest {
        var retakes = 0
        val retake = WakeRetake(backgroundScope, retake = { retakes++ }, delayMs = 1_000)

        retake.onScreenOff(enabled = true, holding = true)
        advanceTimeBy(500)
        retake.onSettings(enabled = true, holding = true)
        advanceTimeBy(500)
        runCurrent()
        assertEquals("смена прочей настройки отсчёт не трогает", 1, retakes)
    }

    @Test
    fun settingsAlonePlanNothing() = runTest {
        var retakes = 0
        val retake = WakeRetake(backgroundScope, retake = { retakes++ }, delayMs = 1_000)

        retake.onSettings(enabled = true, holding = true)
        advanceTimeBy(10_000)
        runCurrent()
        assertEquals("смена настроек без гашения экрана не планирует захват", 0, retakes)
    }
}
