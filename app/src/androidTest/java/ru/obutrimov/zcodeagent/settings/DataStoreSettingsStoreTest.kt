package ru.obutrimov.zcodeagent.settings

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Round-trip [DataStoreSettingsStore] на реальном DataStore устройства.
 *
 * [SettingsDataStoreFactory] держит единственный DataStore процесса под фиксированным
 * именем `settings`, поэтому изоляция — очистка хранилища до и после теста.
 */
@RunWith(AndroidJUnit4::class)
class DataStoreSettingsStoreTest {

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
            SettingsDataStoreFactory.get(context).edit { it.clear() }
        }
    }

    @Test
    fun defaultsWhenEmpty() {
        val settings = runBlocking { DataStoreSettingsStore(context).settings.first() }

        assertEquals(AppSettings(), settings)
    }

    @Test
    fun settingsRoundTrip() {
        val changed = AppSettings(
            dedupWindowSeconds = 42,
            suppressWhenActive = true,
            skipOpenChatDone = true,
            skipOpenChatFailed = true,
            skipOpenChatInput = true,
            openLastChatOnStart = true,
            keepConnectionAwake = true,
            useLastWorkingLink = true,
            staticStatusIndicator = true,
            staticStatusText = true,
            noBackdropBlur = true,
            pageActiveInBackground = true,
            notifyAllChats = true,
            sessionNotice = SessionNotice.REGULAR,
            notificationSoundUri = "content://media/internal/audio/media/31",
            showSplash = false,
            retakeWakeLock = true,
        )

        runBlocking { DataStoreSettingsStore(context).save(changed) }

        assertEquals(changed, runBlocking { DataStoreSettingsStore(context).settings.first() })

        // Явная запись false отбрасывает реализацию, которая хранила бы только true.
        val store = DataStoreSettingsStore(context)
        runBlocking { store.save(changed.copy(openLastChatOnStart = false)) }
        assertEquals(
            "openLastChatOnStart после перезаписи",
            false,
            runBlocking { store.settings.first() }.openLastChatOnStart,
        )
        runBlocking { store.save(changed.copy(keepConnectionAwake = false)) }
        assertEquals(
            "keepConnectionAwake после перезаписи",
            false,
            runBlocking { store.settings.first() }.keepConnectionAwake,
        )
        runBlocking { store.save(changed.copy(useLastWorkingLink = false)) }
        assertEquals(
            "useLastWorkingLink после перезаписи",
            false,
            runBlocking { store.settings.first() }.useLastWorkingLink,
        )
        // Два поля включены по умолчанию: хранится записанный false, а не значение по умолчанию.
        runBlocking { store.save(changed.copy(staticStatusIndicator = false, staticStatusText = false)) }
        val performance = runBlocking { store.settings.first() }
        assertFalse("staticStatusIndicator после перезаписи", performance.staticStatusIndicator)
        assertFalse("staticStatusText после перезаписи", performance.staticStatusText)
        assertTrue("noBackdropBlur после перезаписи", performance.noBackdropBlur)
        assertTrue("pageActiveInBackground после перезаписи", performance.pageActiveInBackground)
        // Включено по умолчанию: хранится записанный false, а не значение по умолчанию.
        runBlocking { store.save(changed.copy(notifyAllChats = false)) }
        assertFalse("notifyAllChats после перезаписи", runBlocking { store.settings.first() }.notifyAllChats)
        runBlocking { store.save(changed.copy(sessionNotice = SessionNotice.NONE)) }
        assertEquals(
            "sessionNotice после перезаписи",
            SessionNotice.NONE,
            runBlocking { store.settings.first() }.sessionNotice,
        )
        runBlocking { store.save(changed.copy(notificationSoundUri = "")) }
        assertEquals(
            "notificationSoundUri после перезаписи",
            "",
            runBlocking { store.settings.first() }.notificationSoundUri,
        )
    }
}
