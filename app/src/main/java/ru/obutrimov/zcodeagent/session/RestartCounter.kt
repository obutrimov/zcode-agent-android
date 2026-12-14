package ru.obutrimov.zcodeagent.session

import android.content.Context
import androidx.core.content.edit

/** Долговременное хранилище счётчика перезапусков: номер дня и счётчик. */
interface RestartCountStorage {
    val day: Long
    val count: Int
    fun save(day: Long, count: Int)
}

/** Считает перезапуски сервиса за день; переживает завершение процесса. */
class RestartCounter(private val storage: RestartCountStorage) {

    /** Записывает перезапуск и возвращает счётчик за день. */
    fun record(day: Long): Int {
        val next = if (storage.day == day) storage.count + 1 else 1
        storage.save(day, next)
        return next
    }

    fun today(day: Long): Int = if (storage.day == day) storage.count else 0
}

/** Счётчик в SharedPreferences той же записи, что и метки окна: чтение синхронное. */
class SharedPreferencesRestartCountStorage(context: Context) : RestartCountStorage {

    private val preferences =
        context.applicationContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    override val day: Long
        get() = preferences.getLong(KEY_DAY, 0L)

    override val count: Int
        get() = preferences.getInt(KEY_COUNT, 0)

    override fun save(day: Long, count: Int) {
        preferences.edit {
            putLong(KEY_DAY, day)
            putInt(KEY_COUNT, count)
        }
    }

    private companion object {
        const val PREFERENCES_NAME = "session_restart"
        const val KEY_DAY = "day"
        const val KEY_COUNT = "count"
    }
}
