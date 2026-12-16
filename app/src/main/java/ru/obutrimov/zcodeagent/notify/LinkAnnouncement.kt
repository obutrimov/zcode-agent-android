package ru.obutrimov.zcodeagent.notify

import android.content.Context
import androidx.core.content.edit

/**
 * Признак «потеря соединения объявлена звуком» — переживает смерть процесса. Строку уведомления сессии прежнего
 * процесса система снимает, поэтому признак хранится в SharedPreferences: иначе вернувшийся процесс объявлял бы
 * ту же потерю заново.
 */
class LinkAnnouncement(context: Context) {

    private val preferences =
        context.applicationContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    var announced: Boolean
        get() = preferences.getBoolean(KEY_ANNOUNCED, false)
        set(value) {
            preferences.edit { putBoolean(KEY_ANNOUNCED, value) }
        }

    private companion object {
        const val PREFERENCES_NAME = "link_announce"
        const val KEY_ANNOUNCED = "announced"
    }
}
