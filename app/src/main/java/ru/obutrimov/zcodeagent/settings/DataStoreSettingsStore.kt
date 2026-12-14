package ru.obutrimov.zcodeagent.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private const val SETTINGS_DATASTORE_NAME = "settings"

// Делегат гарантирует единственный экземпляр DataStore на процесс: повторный
// preferencesDataStore с тем же именем файла упал бы при создании.
private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = SETTINGS_DATASTORE_NAME,
    // Повреждённый файл заменяется пустым: приложение стартует на значениях по умолчанию.
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

/** Единственная точка доступа к DataStore настроек. */
object SettingsDataStoreFactory {
    fun get(context: Context): DataStore<Preferences> = context.applicationContext.settingsDataStore
}

/** DataStore-реализация хранилища настроек; чтение и запись — в SettingsCodec. */
class DataStoreSettingsStore(context: Context) : SettingsStore {

    private val store: DataStore<Preferences> = SettingsDataStoreFactory.get(context)

    override val settings: Flow<AppSettings> = store.data
        // Ошибка чтения (нет файла, нет прав) отдаёт значения по умолчанию, прочее не маскируем.
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { prefs -> settingsOf(prefs) }

    override suspend fun save(settings: AppSettings) {
        store.edit { prefs -> prefs.write(settings) }
    }
}
