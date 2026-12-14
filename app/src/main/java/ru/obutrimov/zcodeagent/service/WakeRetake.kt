package ru.obutrimov.zcodeagent.service

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Повторный захват замка после гашения экрана. На некоторых телефонах система снимает замок при переходе ко сну,
 * и приложение этого не видит; замок берётся заново через [delayMs] после каждого гашения, пока настройка включена
 * и замок должен держаться.
 */
class WakeRetake(
    private val scope: CoroutineScope,
    private val retake: () -> Unit,
    private val delayMs: Long = DEFAULT_DELAY_MS,
) {

    private var job: Job? = null

    fun onScreenOff(enabled: Boolean, holding: Boolean) {
        cancel()
        if (!enabled || !holding) return
        job = scope.launch {
            delay(delayMs)
            retake()
        }
    }

    /** Настройка выключена или замок больше не должен держаться: запланированный захват снимается. */
    fun onSettings(enabled: Boolean, holding: Boolean) {
        if (enabled && holding) return
        cancel()
    }

    /** Отсчёт снимается, когда условие захвата пропало: сервис остановлен или настройка выключена. */
    fun cancel() {
        job?.cancel()
        job = null
    }

    companion object {
        const val DEFAULT_DELAY_MS = 3_000L
    }
}
