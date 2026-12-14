package ru.obutrimov.zcodeagent.settings

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.preferencesOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsCodecTest {

    private val legacy = booleanPreferencesKey(SettingsKeys.LEGACY_REOPEN_LAST_CHAT)
    private val current = booleanPreferencesKey(SettingsKeys.OPEN_LAST_CHAT)

    @Test
    fun emptyPreferencesGiveDefaults() {
        assertEquals(AppSettings(), settingsOf(preferencesOf()))
    }

    @Test
    fun legacyReopenSettingMigrates() {
        val settings = settingsOf(preferencesOf(legacy to true))

        assertTrue("включённая прежняя настройка не перенесена", settings.openLastChatOnStart)
        assertEquals("прочие настройки не по умолчанию", AppSettings(openLastChatOnStart = true), settings)
    }

    @Test
    fun newSettingWinsOverLegacy() {
        assertFalse(settingsOf(preferencesOf(legacy to true, current to false)).openLastChatOnStart)
        assertTrue(settingsOf(preferencesOf(legacy to false, current to true)).openLastChatOnStart)
    }

    @Test
    fun writeDropsLegacyKey() {
        val prefs = mutablePreferencesOf(legacy to true)

        prefs.write(AppSettings())

        assertNull("прежний ключ остался в хранилище", prefs[legacy])
        assertFalse("выключенное значение не записано", prefs[current] ?: true)
    }

    @Test
    fun storedSplashIsRead() {
        val key = booleanPreferencesKey(SettingsKeys.SHOW_SPLASH)

        assertTrue("записанное включение заставки не прочитано", settingsOf(preferencesOf(key to true)).showSplash)
        assertFalse("записанное выключение заставки не прочитано", settingsOf(preferencesOf(key to false)).showSplash)
    }

    @Test
    fun splashWritesBothWays() {
        val prefs = mutablePreferencesOf()

        prefs.write(AppSettings(showSplash = true))
        assertTrue("включённая заставка не записана", settingsOf(prefs).showSplash)

        prefs.write(AppSettings(showSplash = false))
        assertFalse("выключенная заставка не записана", settingsOf(prefs).showSplash)
    }

    @Test
    fun storedRetakeIsRead() {
        val prefs = preferencesOf(booleanPreferencesKey(SettingsKeys.RETAKE_WAKE_LOCK) to true)

        assertTrue("записанное значение повторного захвата не прочитано", settingsOf(prefs).retakeWakeLock)
    }

    @Test
    fun retakeWritesBothWays() {
        val prefs = mutablePreferencesOf()

        prefs.write(AppSettings(retakeWakeLock = true))
        assertTrue("включённый повторный захват не записан", settingsOf(prefs).retakeWakeLock)

        prefs.write(AppSettings(retakeWakeLock = false))
        assertFalse("выключенный повторный захват не записан", settingsOf(prefs).retakeWakeLock)
    }

    @Test
    fun roundTripKeepsEverySetting() {
        val changed = AppSettings(
            dedupWindowSeconds = 42,
            suppressWhenActive = true,
            skipOpenChatDone = true,
            skipOpenChatFailed = true,
            skipOpenChatInput = true,
            openLastChatOnStart = true,
            keepConnectionAwake = false,
            useLastWorkingLink = true,
            staticStatusIndicator = false,
            staticStatusText = false,
            noBackdropBlur = true,
            pageActiveInBackground = true,
            notifyAllChats = false,
            sessionNotice = SessionNotice.NONE,
            notificationSoundUri = "content://media/internal/audio/media/31",
            showSplash = false,
            retakeWakeLock = true,
        )
        val prefs = mutablePreferencesOf()

        prefs.write(changed)

        assertEquals(changed, settingsOf(prefs))
    }
}
