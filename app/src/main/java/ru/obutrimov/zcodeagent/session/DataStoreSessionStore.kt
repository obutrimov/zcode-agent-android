package ru.obutrimov.zcodeagent.session

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private const val SESSION_DATASTORE_NAME = "session"

// Делегат гарантирует единственный экземпляр DataStore на процесс: повторный
// preferencesDataStore с тем же именем файла упал бы при создании.
private val Context.sessionDataStore: DataStore<Preferences> by
    preferencesDataStore(name = SESSION_DATASTORE_NAME)

/** Единственная точка доступа к DataStore сессии. */
object SessionDataStoreFactory {
    fun get(context: Context): DataStore<Preferences> = context.applicationContext.sessionDataStore
}

/** DataStore-реализация хранилища сессии. */
class DataStoreSessionStore(context: Context) : SessionStore {

    private val store: DataStore<Preferences> = SessionDataStoreFactory.get(context)

    private val lastLinkKey = stringPreferencesKey(SessionKeys.LAST_LINK)
    private val sessionActiveKey = booleanPreferencesKey(SessionKeys.SESSION_ACTIVE)

    override val lastLink: Flow<String?> = store.data.map { it[lastLinkKey] }

    override val sessionActive: Flow<Boolean> = store.data.map { it[sessionActiveKey] ?: false }

    override suspend fun saveLastLink(link: String) {
        store.edit { it[lastLinkKey] = link }
    }

    override suspend fun setSessionActive(active: Boolean) {
        store.edit { it[sessionActiveKey] = active }
    }
}
