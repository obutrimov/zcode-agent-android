package ru.obutrimov.zcodeagent.session

import android.app.ActivityManager
import android.content.Context
import android.os.Build

/** Последнее завершение основного процесса приложения до текущего запуска. */
data class LastExit(val kind: ExitKind, val timestampMs: Long)

/** Читает историю завершений (API 30+); на более старых версиях причина недоступна. */
object ExitProbe {

    fun latest(context: Context): LastExit? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val manager = context.getSystemService(ActivityManager::class.java) ?: return null
        // Рендерер WebView умирает чаще основного процесса и вытесняет его запись: берём самую свежую
        // запись только основного процесса.
        val exit = runCatching {
            manager.getHistoricalProcessExitReasons(context.packageName, 0, 32)
        }.getOrNull()
            ?.filter { it.processName == context.packageName }
            ?.maxByOrNull { it.timestamp }
            ?: return null
        return LastExit(classifyExit(exit.reason, exit.status), exit.timestamp)
    }
}
