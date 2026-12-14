package ru.obutrimov.zcodeagent.session

import android.content.Context
import androidx.core.content.edit

/** Долговременное хранилище меток перезапуска: переживает смерть процесса. */
interface RestartStorage {
    fun load(): List<Long>
    fun save(marks: List<Long>)
}

/** Окно, в котором считается число перезапусков. */
const val RESTART_WINDOW_MS = 10 * 60_000L

/**
 * Метки недавних перезапусков по SystemClock.elapsedRealtime. После перезагрузки телефона эти часы
 * идут заново, поэтому метки из будущего отбрасываются: иначе они закрыли бы первый перезапуск.
 */
class RestartWindow(private val storage: RestartStorage, private val windowMs: Long = RESTART_WINDOW_MS) {

    /** Записывает перезапуск в момент nowMs и возвращает число перезапусков в окне. */
    fun record(nowMs: Long): Int {
        val marks = fresh(nowMs) + nowMs
        storage.save(marks)
        return marks.size
    }

    fun count(nowMs: Long): Int = fresh(nowMs).size

    private fun fresh(nowMs: Long): List<Long> =
        storage.load().filter { it in (nowMs - windowMs) until nowMs }
}

/** Метки в SharedPreferences: чтение синхронное, решение принимается в onStartCommand. */
class SharedPreferencesRestartStorage(context: Context) : RestartStorage {

    private val preferences =
        context.applicationContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    override fun load(): List<Long> =
        preferences.getString(KEY_MARKS, "").orEmpty().split(SEPARATOR)
            .filter { it.isNotEmpty() }
            .mapNotNull { it.toLongOrNull() }

    override fun save(marks: List<Long>) {
        preferences.edit { putString(KEY_MARKS, marks.joinToString(SEPARATOR.toString())) }
    }

    private companion object {
        const val PREFERENCES_NAME = "session_restart"
        const val KEY_MARKS = "marks"
        const val SEPARATOR = ','
    }
}
