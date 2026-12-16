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
    const val BLOCK_TELEMETRY = "block_telemetry"
    const val PAGE_ACTIVE_IN_BACKGROUND = "page_active_in_background"
    const val NOTIFY_ALL_CHATS = "notify_all_chats"
    const val SESSION_NOTICE = "session_notice"
    const val NOTIFICATION_SOUND_URI = "notification_sound_uri"
    const val SHOW_SPLASH = "show_splash"
    const val RETAKE_WAKE_LOCK = "retake_wake_lock"
    const val CLEAR_NOTICES_ON_OPEN = "clear_notices_on_open"
    const val MERGE_CHAT_NOTICES = "merge_chat_notices"
    const val SHOW_ACTIVE_CHATS_BUTTON = "show_active_chats_button"
    const val SHOW_PREVIOUS_CHAT_BUTTON = "show_previous_chat_button"
    const val SHOW_FAVORITES_BUTTONS = "show_favorites_buttons"
    const val AUTO_SCROLL_TITLES = "auto_scroll_titles"
    const val TITLE_SCROLL_RATE = "title_scroll_rate"
    const val BACKGROUND_ICON = "background_icon"
    const val SHOW_STATUS_MINIATURE = "show_status_miniature"
    const val AUTO_APPROVE_FULL_ACCESS = "auto_approve_full_access"
    const val AUTO_APPROVE_FULL_ACCESS_CONFIRM = "auto_approve_full_access_confirm"
    const val AUTO_APPROVE_WORKFLOW = "auto_approve_workflow"
    const val AUTO_APPROVE_SUBAGENTS = "auto_approve_subagents"
    const val AUTO_APPROVE_PROJECTS = "auto_approve_projects"
    const val PINCH_ZOOM = "pinch_zoom"
    const val OPEN_ARTIFACTS = "open_artifacts"
    const val RESTORE_SESSION_NOTICE = "restore_session_notice"
    const val FAVORITES_TREE = "favorites_tree"
    const val PINNED_CHATS_GLOBAL = "pinned_chats_global"
    const val CHAT_REFS = "chat_refs"
    const val HIDE_ON_SCREENSHOTS = "hide_on_screenshots"
    const val APP_LANGUAGE = "app_language"
}
