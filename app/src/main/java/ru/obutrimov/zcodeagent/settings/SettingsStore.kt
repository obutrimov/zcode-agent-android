package ru.obutrimov.zcodeagent.settings

import kotlinx.coroutines.flow.Flow

/** Хранение настроек приложения. */
interface SettingsStore {
    val settings: Flow<AppSettings>

    suspend fun save(settings: AppSettings)
}

/** Ключи DataStore настроек. */
object SettingsKeys {
    const val DEDUP_WINDOW_SECONDS = "dedup_window_seconds"
    const val SUPPRESS_WHEN_ACTIVE = "suppress_when_active"
    const val SKIP_OPEN_CHAT_DONE = "skip_open_chat_done"
    const val SKIP_OPEN_CHAT_FAILED = "skip_open_chat_failed"
    const val SKIP_OPEN_CHAT_INPUT = "skip_open_chat_input"
    const val OPEN_LAST_CHAT = "open_last_chat"
    /** Настройка запуска из прошлой версии: значение переносится в OPEN_LAST_CHAT. */
    const val LEGACY_REOPEN_LAST_CHAT = "reopen_last_chat"
    const val KEEP_CONNECTION_AWAKE = "keep_connection_awake"
    const val USE_LAST_WORKING_LINK = "use_last_working_link"
    const val STATIC_STATUS_INDICATOR = "static_status_indicator"
    const val STATIC_STATUS_TEXT = "static_status_text"
    const val NO_BACKDROP_BLUR = "no_backdrop_blur"
    const val PAGE_ACTIVE_IN_BACKGROUND = "page_active_in_background"
    const val NOTIFY_ALL_CHATS = "notify_all_chats"
    const val SESSION_NOTICE = "session_notice"
    const val NOTIFICATION_SOUND_URI = "notification_sound_uri"
    const val SHOW_SPLASH = "show_splash"
    const val RETAKE_WAKE_LOCK = "retake_wake_lock"
}
