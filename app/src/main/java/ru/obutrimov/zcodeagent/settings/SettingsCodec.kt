package ru.obutrimov.zcodeagent.settings

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey

private val DEDUP_WINDOW_SECONDS = intPreferencesKey(SettingsKeys.DEDUP_WINDOW_SECONDS)
private val SUPPRESS_WHEN_ACTIVE = booleanPreferencesKey(SettingsKeys.SUPPRESS_WHEN_ACTIVE)
private val SKIP_OPEN_CHAT_DONE = booleanPreferencesKey(SettingsKeys.SKIP_OPEN_CHAT_DONE)
private val SKIP_OPEN_CHAT_FAILED = booleanPreferencesKey(SettingsKeys.SKIP_OPEN_CHAT_FAILED)
private val SKIP_OPEN_CHAT_INPUT = booleanPreferencesKey(SettingsKeys.SKIP_OPEN_CHAT_INPUT)
private val OPEN_LAST_CHAT = booleanPreferencesKey(SettingsKeys.OPEN_LAST_CHAT)
private val LEGACY_REOPEN_LAST_CHAT = booleanPreferencesKey(SettingsKeys.LEGACY_REOPEN_LAST_CHAT)
private val KEEP_CONNECTION_AWAKE = booleanPreferencesKey(SettingsKeys.KEEP_CONNECTION_AWAKE)
private val USE_LAST_WORKING_LINK = booleanPreferencesKey(SettingsKeys.USE_LAST_WORKING_LINK)
private val STATIC_STATUS_INDICATOR = booleanPreferencesKey(SettingsKeys.STATIC_STATUS_INDICATOR)
private val STATIC_STATUS_TEXT = booleanPreferencesKey(SettingsKeys.STATIC_STATUS_TEXT)
private val NO_BACKDROP_BLUR = booleanPreferencesKey(SettingsKeys.NO_BACKDROP_BLUR)
private val PAGE_ACTIVE_IN_BACKGROUND = booleanPreferencesKey(SettingsKeys.PAGE_ACTIVE_IN_BACKGROUND)
private val NOTIFY_ALL_CHATS = booleanPreferencesKey(SettingsKeys.NOTIFY_ALL_CHATS)
private val SESSION_NOTICE = stringPreferencesKey(SettingsKeys.SESSION_NOTICE)
private val NOTIFICATION_SOUND_URI = stringPreferencesKey(SettingsKeys.NOTIFICATION_SOUND_URI)
private val SHOW_SPLASH = booleanPreferencesKey(SettingsKeys.SHOW_SPLASH)
private val RETAKE_WAKE_LOCK = booleanPreferencesKey(SettingsKeys.RETAKE_WAKE_LOCK)

/** Настройки из DataStore; значения по умолчанию берутся из AppSettings(), чтобы их источник был один. */
fun settingsOf(prefs: Preferences, defaults: AppSettings = AppSettings()): AppSettings = AppSettings(
    dedupWindowSeconds = prefs[DEDUP_WINDOW_SECONDS] ?: defaults.dedupWindowSeconds,
    suppressWhenActive = prefs[SUPPRESS_WHEN_ACTIVE] ?: defaults.suppressWhenActive,
    skipOpenChatDone = prefs[SKIP_OPEN_CHAT_DONE] ?: defaults.skipOpenChatDone,
    skipOpenChatFailed = prefs[SKIP_OPEN_CHAT_FAILED] ?: defaults.skipOpenChatFailed,
    skipOpenChatInput = prefs[SKIP_OPEN_CHAT_INPUT] ?: defaults.skipOpenChatInput,
    // Настройка запуска из прошлой версии: включённое значение переносится, пока новая не записана.
    openLastChatOnStart = prefs[OPEN_LAST_CHAT] ?: prefs[LEGACY_REOPEN_LAST_CHAT] ?: defaults.openLastChatOnStart,
    keepConnectionAwake = prefs[KEEP_CONNECTION_AWAKE] ?: defaults.keepConnectionAwake,
    useLastWorkingLink = prefs[USE_LAST_WORKING_LINK] ?: defaults.useLastWorkingLink,
    staticStatusIndicator = prefs[STATIC_STATUS_INDICATOR] ?: defaults.staticStatusIndicator,
    staticStatusText = prefs[STATIC_STATUS_TEXT] ?: defaults.staticStatusText,
    noBackdropBlur = prefs[NO_BACKDROP_BLUR] ?: defaults.noBackdropBlur,
    pageActiveInBackground = prefs[PAGE_ACTIVE_IN_BACKGROUND] ?: defaults.pageActiveInBackground,
    notifyAllChats = prefs[NOTIFY_ALL_CHATS] ?: defaults.notifyAllChats,
    sessionNotice = SessionNotice.of(prefs[SESSION_NOTICE]),
    notificationSoundUri = prefs[NOTIFICATION_SOUND_URI] ?: defaults.notificationSoundUri,
    showSplash = prefs[SHOW_SPLASH] ?: defaults.showSplash,
    retakeWakeLock = prefs[RETAKE_WAKE_LOCK] ?: defaults.retakeWakeLock,
)

/** Запись настроек в DataStore. */
fun MutablePreferences.write(settings: AppSettings) {
    this[DEDUP_WINDOW_SECONDS] = settings.dedupWindowSeconds
    this[SUPPRESS_WHEN_ACTIVE] = settings.suppressWhenActive
    this[SKIP_OPEN_CHAT_DONE] = settings.skipOpenChatDone
    this[SKIP_OPEN_CHAT_FAILED] = settings.skipOpenChatFailed
    this[SKIP_OPEN_CHAT_INPUT] = settings.skipOpenChatInput
    this[OPEN_LAST_CHAT] = settings.openLastChatOnStart
    this[KEEP_CONNECTION_AWAKE] = settings.keepConnectionAwake
    this[USE_LAST_WORKING_LINK] = settings.useLastWorkingLink
    this[STATIC_STATUS_INDICATOR] = settings.staticStatusIndicator
    this[STATIC_STATUS_TEXT] = settings.staticStatusText
    this[NO_BACKDROP_BLUR] = settings.noBackdropBlur
    this[PAGE_ACTIVE_IN_BACKGROUND] = settings.pageActiveInBackground
    this[NOTIFY_ALL_CHATS] = settings.notifyAllChats
    this[SESSION_NOTICE] = settings.sessionNotice.storageName
    this[NOTIFICATION_SOUND_URI] = settings.notificationSoundUri
    this[SHOW_SPLASH] = settings.showSplash
    this[RETAKE_WAKE_LOCK] = settings.retakeWakeLock
    // После первой записи остаётся один источник значения настройки запуска.
    remove(LEGACY_REOPEN_LAST_CHAT)
}
