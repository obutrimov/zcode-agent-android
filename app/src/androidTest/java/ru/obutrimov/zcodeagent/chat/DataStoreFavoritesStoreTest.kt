package ru.obutrimov.zcodeagent.chat

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Round-trip [DataStoreFavoritesStore] на реальном DataStore устройства.
 *
 * [FavoritesDataStoreFactory] держит единственный DataStore процесса под фиксированным
 * именем `favorites`, поэтому изоляция — очистка хранилища до и после теста.
 */
@RunWith(AndroidJUnit4::class)
class DataStoreFavoritesStoreTest {

    private lateinit var context: Context

    @Before
    fun clearStoreBeforeTest() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        clearDataStore()
    }

    @After
    fun clearStoreAfterTest() {
        clearDataStore()
    }

    private fun clearDataStore() {
        runBlocking {
            FavoritesDataStoreFactory.get(context).edit { it.clear() }
        }
    }

    @Test
    fun emptyWhenNoItems() {
        val favorites = runBlocking { DataStoreFavoritesStore(context).favorites.first() }

        assertEquals(emptyList<ChatRef>(), favorites.chats)
    }

    @Test
    fun favoritesRoundTrip() {
        val saved = Favorites().with(ChatRef("proj%3A%3Asess-a", "Альфа")).with(ChatRef(null, "Без ключа"))

        runBlocking { DataStoreFavoritesStore(context).save(saved) }

        assertEquals(saved.chats, runBlocking { DataStoreFavoritesStore(context).favorites.first() }.chats)
    }
}
