package ru.obutrimov.zcodeagent.chat

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

/** DataStore-реализация хранилища избранного. */
class DataStoreFavoritesStore(context: Context) : FavoritesStore {

    private val store: DataStore<Preferences> = FavoritesDataStoreFactory.get(context)

    private val itemsKey = stringPreferencesKey(FavoritesKeys.ITEMS)

    override val favorites: Flow<Favorites> = store.data
        // Ошибка чтения (нет файла, нет прав) даёт пустое избранное, прочее не маскируем.
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { Favorites(FavoritesCodec.decode(it[itemsKey])) }

    override suspend fun save(favorites: Favorites) {
        store.edit { it[itemsKey] = FavoritesCodec.encode(favorites.chats) }
    }
}
