package ru.obutrimov.zcodeagent.web

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import ru.obutrimov.zcodeagent.bridge.BridgeMessage

/**
 * Заставка автоодобрения: команда шима показывает её, `on:0`, приём страницы или предохранитель снимают.
 * Время и область приходят снаружи — держатель проверяется JVM-тестами без Android. Повторный `on:1`
 * уточняет действие, но не продлевает предохранитель: мёртвый шим не оставит заставку навсегда.
 */
class ApprovingGate(
    private val scope: CoroutineScope? = null,
    private val durationMs: Long = DEFAULT_DURATION_MS,
) {

    private val _state = MutableStateFlow<BridgeMessage.Approving?>(null)
    private val _visible = MutableStateFlow(false)
    private var hideJob: Job? = null
    private var fallbackScope: CoroutineScope? = null

    val state: StateFlow<BridgeMessage.Approving?> = _state.asStateFlow()
    val visible: StateFlow<Boolean> = _visible.asStateFlow()

    fun onApproving(message: BridgeMessage.Approving) {
        if (!message.on) {
            clear()
            return
        }
        val first = _state.value == null
        _state.value = message
        _visible.value = true
        if (!first) return
        hideJob?.cancel()
        hideJob = targetScope().launch {
            delay(durationMs)
            clear()
        }
    }

    fun onPageReady() = clear()

    fun onPageAccepted() = clear()

    fun reset() = clear()

    private fun clear() {
        hideJob?.cancel()
        hideJob = null
        _state.value = null
        _visible.value = false
    }

    // Область по умолчанию создаётся только при первом показе: сброс держателя без показа не трогает Main.
    private fun targetScope(): CoroutineScope {
        scope?.let { return it }
        val existing = fallbackScope
        if (existing != null) return existing
        return CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).also { fallbackScope = it }
    }

    companion object {
        const val DEFAULT_DURATION_MS = 20_000L
    }
}

/** Заставка автоодобрения одна на процесс: её переживает Activity, конец сессии снимает. */
object ApprovingGateState {

    private val gate = ApprovingGate()

    val state: StateFlow<BridgeMessage.Approving?> get() = gate.state
    val visible: StateFlow<Boolean> get() = gate.visible

    fun onApproving(message: BridgeMessage.Approving) = gate.onApproving(message)

    fun onPageReady() = gate.onPageReady()

    fun onPageAccepted() = gate.onPageAccepted()

    fun reset() = gate.reset()
}