package ru.obutrimov.zcodeagent.web

/**
 * Состояние сессии Activity без зависимостей от Android: решает, когда запускать
 * сервис и когда возвращать экран к вводу ссылки.
 *
 * [serviceRequested] — guard из спецификации: повторный запрос сервиса в этом
 * экземпляре Activity не нужен, пока сессия не закончилась. `sessionActiveStarted`
 * повторяет `sessionActive.dropWhile { !it }`: первое `false` до старта
 * игнорируется, а переход `true→false` срабатывает один раз.
 */
class SessionLifecycle {

    private var serviceRequested = false
    private var sessionActive = false
    private var sessionActiveStarted = false

    /** true — сервис нужно запустить; до завершения сессии повторный вызов даёт false. */
    fun onPageAccepted(): Boolean {
        if (serviceRequested) return false
        serviceRequested = true
        return true
    }

    /** true — экран вернуть в LinkInput; запрос сервиса снимается. */
    fun onDisconnect(): Boolean {
        serviceRequested = false
        sessionActive = false
        return true
    }

    /**
     * true — переход `true→false` произошёл в этом экземпляре и экран нужно
     * вернуть в LinkInput. `false` до первого `true` игнорируется.
     */
    fun onSessionActiveChanged(active: Boolean): Boolean {
        if (!active) {
            if (!sessionActiveStarted || !sessionActive) return false
            sessionActive = false
            // Сервис остановился: следующее принятие страницы снова его запустит.
            serviceRequested = false
            return true
        }
        sessionActive = true
        sessionActiveStarted = true
        return false
    }

    fun isServiceRequested(): Boolean = serviceRequested

    fun isSessionActive(): Boolean = sessionActive
}
