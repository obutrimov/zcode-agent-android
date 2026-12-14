package ru.obutrimov.zcodeagent.web

import ru.obutrimov.zcodeagent.R
import ru.obutrimov.zcodeagent.session.ExitKind

/** Строка описания причины завершения процесса; null — данных нет. */
fun exitText(kind: ExitKind?): Int = when (kind) {
    ExitKind.CLEANER_KILL -> R.string.settings_exit_cleaner
    ExitKind.TASK_REMOVED -> R.string.settings_exit_task_removed
    ExitKind.LOW_MEMORY -> R.string.settings_exit_low_memory
    ExitKind.CRASH -> R.string.settings_exit_crash
    ExitKind.SYSTEM -> R.string.settings_exit_system
    null -> R.string.settings_exit_none
}
