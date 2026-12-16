package ru.obutrimov.zcodeagent.notify

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Возврат смахнутого уведомления сессии по настройке. Пока настройка включена и сервис передний, уведомление
 * сверяется с экраном каждые [periodMs]; смахнутое возвращается без звука. При выключенном экране сверки нет:
 * смахнуть уведомление можно только при включённом. Все вызовы — на главном потоке.
 */
class NoticeRestore(
    private val scope: CoroutineScope,
    private val isShown: () -> Boolean,
    private val restore: () -> Unit,
    private val isInteractive: () -> Boolean,
    private val periodMs: Long = DEFAULT_PERIOD_MS,
) {

    private var job: Job? = null

    /** Проверки начинаются со сверки экрана; повторный вызов при идущих проверках ничего не меняет. */
    fun start() {
        if (job != null) return
        job = scope.launch {
            while (isActive) {
                check()
                delay(periodMs)
            }
        }
    }

    /** Смахнутое уведомление возвращается; на экране или при выключенном экране — ничего. */
    fun check() {
        if (!isInteractive() || isShown()) return
        restore()
    }

    /** Остановка переднего режима или выключение настройки: сверок больше нет. */
    fun stop() {
        job?.cancel()
        job = null
    }

    companion object {
        const val DEFAULT_PERIOD_MS = 5_000L
    }
}