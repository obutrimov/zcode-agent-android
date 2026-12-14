package ru.obutrimov.zcodeagent.chat

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow

private const val FAVORITES_DATASTORE_NAME = "favorites"

// Делегат гарантирует единственный экземпляр DataStore на процесс: повторный
// preferencesDataStore с тем же именем файла упал бы при создании.
private val Context.favoritesDataStore: DataStore<Preferences> by preferencesDataStore(
    name = FAVORITES_DATASTORE_NAME,
    // Повреждённый файл заменяется пустым: избранное читается как пустой список.
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

/** Единственная точка доступа к DataStore избранного. */
object FavoritesDataStoreFactory {
    fun get(context: Context): DataStore<Preferences> = context.applicationContext.favoritesDataStore
}

/** Хранение избранного — вне WebView, переживает очистку его хранилища. */
interface FavoritesStore {
    val favorites: Flow<Favorites>

    suspend fun save(favorites: Favorites)
}

/** Ключи DataStore избранного. */
object FavoritesKeys {
    const val ITEMS = "items"
}
