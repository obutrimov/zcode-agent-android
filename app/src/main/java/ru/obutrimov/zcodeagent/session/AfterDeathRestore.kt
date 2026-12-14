package ru.obutrimov.zcodeagent.session

import kotlinx.coroutines.flow.first

/** Что делает сервис после смерти процесса. */
sealed interface RestartPlan {
    /** Грузит сохранённую ссылку: страницу в процессе никто не ведёт. */
    data class Load(val link: String, val attempt: Int) : RestartPlan

    /** Ничего не грузит: страницу уже ведут — живая Activity или фоновое восстановление. */
    data class Leave(val attempt: Int) : RestartPlan

    /** Останавливается: сессии больше нет или перезапусков слишком много. */
    data class Stop(val decision: RestoreDecision, val attempt: Int) : RestartPlan
}

/**
 * План сервиса после смерти процесса: вернуть страницу или остановиться.
 *
 * Чтение хранилища — приостановка, а не блокировка потока. DataStore завершает первую инициализацию
 * на потоке первого читателя: если это коллектор Activity на главном потоке, а главный поток ждёт
 * хранилище через runBlocking, оба ждут друг друга.
 */
class AfterDeathRestore(
    private val store: SessionStore,
    private val restartsInWindow: () -> Int,
    private val taskExists: () -> Boolean,
) {
    /** pageLed вызывается после чтения хранилища: true — страницу уже ведут. */
    suspend fun plan(pageLed: () -> Boolean): RestartPlan {
        val active = store.sessionActive.first()
        val link = store.lastLink.first()
        val attempt = restartsInWindow()
        val decision = decideRestore(
            sessionActive = active,
            hasLink = link != null,
            taskExists = taskExists(),
            restartsInWindow = attempt,
        )
        if (decision != RestoreDecision.RESTORE || link == null) return RestartPlan.Stop(decision, attempt)
        return if (serviceLoadsPage(decision, pageLed())) RestartPlan.Load(link, attempt) else RestartPlan.Leave(attempt)
    }
}
