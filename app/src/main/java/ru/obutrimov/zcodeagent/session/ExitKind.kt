package ru.obutrimov.zcodeagent.session

import android.app.ApplicationExitInfo

/** Чем закончился предыдущий основной процесс приложения — для раздела «Фоновая работа». */
enum class ExitKind { CLEANER_KILL, TASK_REMOVED, LOW_MEMORY, CRASH, SYSTEM }

/** SIGKILL. */
const val SIGNAL_KILL = 9

/**
 * Классифицирует причину завершения по открытым кодам ApplicationExitInfo; субпричина скрыта.
 * Сигнал 9 — почерк стороннего очистителя: собственные завершения Android приходят с другой причиной.
 */
fun classifyExit(reason: Int, status: Int): ExitKind = when (reason) {
    ApplicationExitInfo.REASON_SIGNALED ->
        if (status == SIGNAL_KILL) ExitKind.CLEANER_KILL else ExitKind.CRASH
    ApplicationExitInfo.REASON_USER_REQUESTED -> ExitKind.TASK_REMOVED
    ApplicationExitInfo.REASON_LOW_MEMORY -> ExitKind.LOW_MEMORY
    ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE, ApplicationExitInfo.REASON_ANR ->
        ExitKind.CRASH
    else -> ExitKind.SYSTEM
}
