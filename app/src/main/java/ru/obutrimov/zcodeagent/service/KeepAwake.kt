package ru.obutrimov.zcodeagent.service

import android.annotation.SuppressLint
import android.content.Context
import android.os.PowerManager
import ru.obutrimov.zcodeagent.diag.Diag

/**
 * Partial wake lock на время переднего сервиса: при выключенном экране процессор не засыпает,
 * таймеры страницы идут и соединение не рвётся. Замок живёт, пока жив процесс: после смерти
 * процесса система отпускает его сама. Без исключения из экономии энергии система игнорирует
 * замок в Doze — приложение запрашивает исключение при первом подключении.
 */
class KeepAwake(context: Context) {

    private val powerManager = context.applicationContext.getSystemService(PowerManager::class.java)
    private var wakeLock: PowerManager.WakeLock? = null

    fun apply(hold: Boolean) {
        if (hold) acquire() else release()
    }

    /**
     * Замок берётся заново: система может снять его при засыпании, не сообщив приложению, поэтому
     * удерживаемый замок сначала отпускается.
     */
    fun retake() {
        wakeLock?.takeIf { it.isHeld }?.release()
        acquire()
    }

    // Замок держится всё время сервиса и освобождается при остановке: таймаут здесь не нужен.
    @SuppressLint("WakelockTimeout")
    private fun acquire() {
        if (wakeLock?.isHeld == true) return
        val lock = wakeLock
            ?: powerManager?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, TAG)?.also { wakeLock = it }
            ?: return
        // Без учёта ссылок: повторный acquire не требует парного release.
        lock.setReferenceCounted(false)
        lock.acquire()
        Diag.event("wake_lock", mapOf("on" to true))
    }

    fun release() {
        val lock = wakeLock ?: return
        if (!lock.isHeld) return
        lock.release()
        Diag.event("wake_lock", mapOf("on" to false))
    }

    private companion object {
        const val TAG = "zcode:session"
    }
}
