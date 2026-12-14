package ru.obutrimov.zcodeagent.session

/** Решение сервиса, который система запустила заново после смерти процесса. */
enum class RestoreDecision { RESTORE, STOP_NO_SESSION, STOP_NO_LINK, STOP_TASK_REMOVED, STOP_BACKOFF }

/** Число перезапусков в окне, начиная с которого восстановление прекращается. */
const val RESTART_LIMIT = 4

/** Число повторных загрузок страницы после ошибки, которое восстановление делает само. */
const val RESTORE_RETRY_LIMIT = 3

/**
 * Порядок проверки: сессия → ссылка → задача в недавних → частота перезапусков.
 * Смахнутая задача означает отключение: сервис, вернувшийся после смерти процесса из-за гонки
 * со смахиванием, не должен вернуть сессию.
 */
fun decideRestore(
    sessionActive: Boolean,
    hasLink: Boolean,
    taskExists: Boolean,
    restartsInWindow: Int,
    limit: Int = RESTART_LIMIT,
): RestoreDecision = when {
    !sessionActive -> RestoreDecision.STOP_NO_SESSION
    !hasLink -> RestoreDecision.STOP_NO_LINK
    !taskExists -> RestoreDecision.STOP_TASK_REMOVED
    restartsInWindow >= limit -> RestoreDecision.STOP_BACKOFF
    else -> RestoreDecision.RESTORE
}

/** Повторять ли загрузку после очередной ошибки: failures — число ошибок, включая последнюю. */
fun shouldRetryRestore(failures: Int, limit: Int = RESTORE_RETRY_LIMIT): Boolean = failures <= limit

/** Ссылку грузит сервис, только если страницы нет: живую страницу Activity или фона не перезагружают. */
fun serviceLoadsPage(decision: RestoreDecision, pageAlive: Boolean): Boolean =
    decision == RestoreDecision.RESTORE && !pageAlive

/** Activity забирает страницу без перезагрузки, только когда та уже загружена. */
fun canTakeOver(restoring: Boolean, pageLoaded: Boolean): Boolean = restoring && pageLoaded
