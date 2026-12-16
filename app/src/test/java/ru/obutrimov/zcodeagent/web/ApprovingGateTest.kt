package ru.obutrimov.zcodeagent.web

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.obutrimov.zcodeagent.bridge.BridgeMessage
import ru.obutrimov.zcodeagent.session.SessionTeardown

@OptIn(ExperimentalCoroutinesApi::class)
class ApprovingGateTest {

    private val started = BridgeMessage.Approving(on = true, title = "Соседний", project = "Проект")

    @Test
    fun approvalShowsForTwentySeconds() = runTest {
        val gate = ApprovingGate(backgroundScope)

        gate.onApproving(started)
        runCurrent()
        assertEquals("заставка не показана", started, gate.state.value)
        assertTrue("признак показа не выставлен", gate.visible.value)

        advanceTimeBy(19_999)
        runCurrent()
        assertEquals("заставка снята раньше предохранителя", started, gate.state.value)

        advanceTimeBy(1)
        runCurrent()
        assertNull("предохранитель не снял заставку через 20 секунд", gate.state.value)
        assertFalse("признак показа остался после предохранителя", gate.visible.value)
    }

    @Test
    fun repeatedOnUpdatesCommandWithoutRestartingFuse() = runTest {
        val gate = ApprovingGate(backgroundScope)
        gate.onApproving(started)
        runCurrent()
        advanceTimeBy(10_000)
        runCurrent()

        val action = started.copy(action = "full_access")
        gate.onApproving(action)
        runCurrent()
        assertEquals("уточнение действия не показано", action, gate.state.value)

        advanceTimeBy(9_999)
        runCurrent()
        assertEquals("уточнение продлило предохранитель", action, gate.state.value)
        advanceTimeBy(1)
        runCurrent()
        assertNull("предохранитель не сработал от первого сообщения", gate.state.value)
    }

    @Test
    fun offCommandClearsImmediately() = runTest {
        val gate = ApprovingGate(backgroundScope)
        gate.onApproving(started)
        runCurrent()

        gate.onApproving(BridgeMessage.Approving(on = false))
        runCurrent()
        assertNull("команда on:0 не сняла заставку", gate.state.value)
        assertFalse("признак показа остался после on:0", gate.visible.value)
    }

    @Test
    fun pageReadyAndAcceptedClearTheSplash() = runTest {
        val gate = ApprovingGate(backgroundScope)
        gate.onApproving(started)
        runCurrent()
        gate.onPageReady()
        runCurrent()
        assertNull("готовность страницы не сняла заставку", gate.state.value)

        gate.onApproving(started)
        runCurrent()
        gate.onPageAccepted()
        runCurrent()
        assertNull("приём страницы не снял заставку", gate.state.value)
    }

    @Test
    fun resetClearsTheSplash() = runTest {
        val gate = ApprovingGate(backgroundScope)
        gate.onApproving(started)
        runCurrent()

        gate.reset()
        runCurrent()
        assertNull("сброс держателя не снял заставку", gate.state.value)
        assertFalse("признак показа остался после сброса", gate.visible.value)
    }

    @Test
    fun processHolderIsClearedAtSessionEnd() {
        val dispatcher = StandardTestDispatcher()
        Dispatchers.setMain(dispatcher)
        try {
            runTest(dispatcher) {
                ApprovingGateState.onApproving(started)
                runCurrent()
                assertEquals("держатель показывает заставку", started, ApprovingGateState.state.value)

                SessionTeardown.holders()
                assertNull("конец сессии снимает заставку", ApprovingGateState.state.value)
            }
        } finally {
            ApprovingGateState.reset()
            Dispatchers.resetMain()
        }
    }
}