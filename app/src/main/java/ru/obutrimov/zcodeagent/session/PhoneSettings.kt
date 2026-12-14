package ru.obutrimov.zcodeagent.session

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.core.net.toUri

/** Экраны телефона для раздела «Фоновая работа». Настройки в них меняет пользователь. */
object PhoneSettings {

    const val CLEANER_PACKAGE = "com.transsion.phonemaster"
    const val CLEANER_AUTOSTART = "com.cyin.himgr.autostart.AutoStartActivity"
    const val CLEANER_LOCK_CLEANUP = "com.cyin.himgr.applicationmanager.view.activities.LockScreenCleanupActivity"

    /** Очиститель «Диспетчер» (Phone Master) виден по кнопке запуска. */
    fun cleanerInstalled(context: Context): Boolean =
        context.packageManager.getLaunchIntentForPackage(CLEANER_PACKAGE) != null

    /** Открывает экран очистителя; пустое имя — его главный экран: «Защищенные приложения» не экспортирован. */
    fun openCleaner(context: Context, screen: String): Boolean {
        val intent = if (screen.isEmpty()) {
            context.packageManager.getLaunchIntentForPackage(CLEANER_PACKAGE) ?: return false
        } else {
            Intent().setClassName(CLEANER_PACKAGE, screen)
        }
        return start(context, intent)
    }

    fun openAppDetails(context: Context): Boolean = start(
        context,
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri()),
    )

    private fun start(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}
