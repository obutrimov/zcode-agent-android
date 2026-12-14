package ru.obutrimov.zcodeagent.session

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Round-trip [DataStoreSessionStore] на реальном DataStore устройства.
 *
 * Отдельный файл на тест невозможен: [SessionDataStoreFactory] держит единственный
 * DataStore процесса под фиксированным именем `session` (повторное создание делегата
 * с тем же именем падает). Поэтому изоляция — очистка хранилища до и после теста.
 */
@RunWith(AndroidJUnit4::class)
class DataStoreSessionStoreTest {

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
            SessionDataStoreFactory.get(context).edit { it.clear() }
        }
    }

    @Test
    fun defaultsAreNullAndFalse() {
        val store = DataStoreSessionStore(context)

        val lastLink = runBlocking { store.lastLink.first() }
        val sessionActive = runBlocking { store.sessionActive.first() }

        assertNull("lastLink по умолчанию", lastLink)
        assertFalse("sessionActive по умолчанию", sessionActive)
    }

    @Test
    fun lastLinkRoundTrip() {
        val store = DataStoreSessionStore(context)
        val link = "https://zcode.z.ai/remote/v4?sid=roundtrip"

        runBlocking { store.saveLastLink(link) }
        assertEquals(link, runBlocking { store.lastLink.first() })

        // Перезапись идёт через тот же ключ и не оставляет старого значения.
        val another = "https://zcode.z.ai/remote/v4?sid=another"
        runBlocking { store.saveLastLink(another) }
        assertEquals(another, runBlocking { store.lastLink.first() })
    }

    @Test
    fun sessionActiveRoundTrip() {
        val store = DataStoreSessionStore(context)

        runBlocking { store.setSessionActive(true) }
        assertEquals(true, runBlocking { store.sessionActive.first() })

        runBlocking { store.setSessionActive(false) }
        assertEquals(false, runBlocking { store.sessionActive.first() })
    }

    @Test
    fun valuesSurviveNewStoreInstance() {
        val link = "https://zcode.z.ai/remote/v4?sid=persisted"
        runBlocking {
            DataStoreSessionStore(context).saveLastLink(link)
            DataStoreSessionStore(context).setSessionActive(true)
        }

        // Новый объект читает тот же экземпляр DataStore, то есть значение
        // действительно записано, а не удержано в памяти первого объекта.
        val reopened = DataStoreSessionStore(context)
        assertEquals(link, runBlocking { reopened.lastLink.first() })
        assertEquals(true, runBlocking { reopened.sessionActive.first() })
    }
}
