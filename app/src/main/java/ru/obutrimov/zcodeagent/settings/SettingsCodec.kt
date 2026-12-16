package ru.obutrimov.zcodeagent.settings

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import org.json.JSONArray
import org.json.JSONException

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
private val BLOCK_TELEMETRY = booleanPreferencesKey(SettingsKeys.BLOCK_TELEMETRY)
private val PAGE_ACTIVE_IN_BACKGROUND = booleanPreferencesKey(SettingsKeys.PAGE_ACTIVE_IN_BACKGROUND)
private val NOTIFY_ALL_CHATS = booleanPreferencesKey(SettingsKeys.NOTIFY_ALL_CHATS)
private val SESSION_NOTICE = stringPreferencesKey(SettingsKeys.SESSION_NOTICE)
private val NOTIFICATION_SOUND_URI = stringPreferencesKey(SettingsKeys.NOTIFICATION_SOUND_URI)
private val SHOW_SPLASH = booleanPreferencesKey(SettingsKeys.SHOW_SPLASH)
private val RETAKE_WAKE_LOCK = booleanPreferencesKey(SettingsKeys.RETAKE_WAKE_LOCK)
private val CLEAR_NOTICES_ON_OPEN = booleanPreferencesKey(SettingsKeys.CLEAR_NOTICES_ON_OPEN)
private val MERGE_CHAT_NOTICES = booleanPreferencesKey(SettingsKeys.MERGE_CHAT_NOTICES)
private val SHOW_ACTIVE_CHATS_BUTTON = booleanPreferencesKey(SettingsKeys.SHOW_ACTIVE_CHATS_BUTTON)
private val SHOW_PREVIOUS_CHAT_BUTTON = booleanPreferencesKey(SettingsKeys.SHOW_PREVIOUS_CHAT_BUTTON)
private val SHOW_FAVORITES_BUTTONS = booleanPreferencesKey(SettingsKeys.SHOW_FAVORITES_BUTTONS)
private val AUTO_SCROLL_TITLES = booleanPreferencesKey(SettingsKeys.AUTO_SCROLL_TITLES)
private val TITLE_SCROLL_RATE = floatPreferencesKey(SettingsKeys.TITLE_SCROLL_RATE)
private val BACKGROUND_ICON = stringPreferencesKey(SettingsKeys.BACKGROUND_ICON)
private val SHOW_STATUS_MINIATURE = booleanPreferencesKey(SettingsKeys.SHOW_STATUS_MINIATURE)
private val AUTO_APPROVE_FULL_ACCESS = booleanPreferencesKey(SettingsKeys.AUTO_APPROVE_FULL_ACCESS)
private val AUTO_APPROVE_FULL_ACCESS_CONFIRM = booleanPreferencesKey(SettingsKeys.AUTO_APPROVE_FULL_ACCESS_CONFIRM)
private val AUTO_APPROVE_WORKFLOW = booleanPreferencesKey(SettingsKeys.AUTO_APPROVE_WORKFLOW)
private val AUTO_APPROVE_SUBAGENTS = booleanPreferencesKey(SettingsKeys.AUTO_APPROVE_SUBAGENTS)
private val AUTO_APPROVE_PROJECTS = stringPreferencesKey(SettingsKeys.AUTO_APPROVE_PROJECTS)
private val PINCH_ZOOM = booleanPreferencesKey(SettingsKeys.PINCH_ZOOM)
private val OPEN_ARTIFACTS = booleanPreferencesKey(SettingsKeys.OPEN_ARTIFACTS)
private val RESTORE_SESSION_NOTICE = booleanPreferencesKey(SettingsKeys.RESTORE_SESSION_NOTICE)
private val FAVORITES_TREE = booleanPreferencesKey(SettingsKeys.FAVORITES_TREE)
private val PINNED_CHATS_GLOBAL = booleanPreferencesKey(SettingsKeys.PINNED_CHATS_GLOBAL)
private val CHAT_REFS = booleanPreferencesKey(SettingsKeys.CHAT_REFS)
private val HIDE_ON_SCREENSHOTS = booleanPreferencesKey(SettingsKeys.HIDE_ON_SCREENSHOTS)
private val APP_LANGUAGE = stringPreferencesKey(SettingsKeys.APP_LANGUAGE)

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
    blockTelemetry = prefs[BLOCK_TELEMETRY] ?: defaults.blockTelemetry,
    pageActiveInBackground = prefs[PAGE_ACTIVE_IN_BACKGROUND] ?: defaults.pageActiveInBackground,
    notifyAllChats = prefs[NOTIFY_ALL_CHATS] ?: defaults.notifyAllChats,
    sessionNotice = SessionNotice.of(prefs[SESSION_NOTICE]),
    notificationSoundUri = prefs[NOTIFICATION_SOUND_URI] ?: defaults.notificationSoundUri,
    showSplash = prefs[SHOW_SPLASH] ?: defaults.showSplash,
    retakeWakeLock = prefs[RETAKE_WAKE_LOCK] ?: defaults.retakeWakeLock,
    clearNoticesOnOpen = prefs[CLEAR_NOTICES_ON_OPEN] ?: defaults.clearNoticesOnOpen,
    mergeChatNotices = prefs[MERGE_CHAT_NOTICES] ?: defaults.mergeChatNotices,
    showActiveChatsButton = prefs[SHOW_ACTIVE_CHATS_BUTTON] ?: defaults.showActiveChatsButton,
    showPreviousChatButton = prefs[SHOW_PREVIOUS_CHAT_BUTTON] ?: defaults.showPreviousChatButton,
    showFavoritesButtons = prefs[SHOW_FAVORITES_BUTTONS] ?: defaults.showFavoritesButtons,
    autoScrollTitles = prefs[AUTO_SCROLL_TITLES] ?: defaults.autoScrollTitles,
    titleScrollSpeed = prefs[TITLE_SCROLL_RATE]?.let(TitleScrollSpeed::of) ?: defaults.titleScrollSpeed,
    backgroundIcon = BackgroundIcon.of(prefs[BACKGROUND_ICON]),
    showStatusMiniature = prefs[SHOW_STATUS_MINIATURE] ?: defaults.showStatusMiniature,
    autoApproveFullAccess = prefs[AUTO_APPROVE_FULL_ACCESS] ?: defaults.autoApproveFullAccess,
    autoApproveFullAccessConfirm = prefs[AUTO_APPROVE_FULL_ACCESS_CONFIRM] ?: defaults.autoApproveFullAccessConfirm,
    autoApproveWorkflow = prefs[AUTO_APPROVE_WORKFLOW] ?: defaults.autoApproveWorkflow,
    autoApproveSubagents = prefs[AUTO_APPROVE_SUBAGENTS] ?: defaults.autoApproveSubagents,
    // Битый JSON читается пустым списком: настройка не должна включать проекты из повреждённой записи.
    autoApproveProjects = prefs[AUTO_APPROVE_PROJECTS]?.let(::autoApproveProjectsOf) ?: defaults.autoApproveProjects,
    pinchZoom = prefs[PINCH_ZOOM] ?: defaults.pinchZoom,
    openArtifacts = prefs[OPEN_ARTIFACTS] ?: defaults.openArtifacts,
    restoreSessionNotice = prefs[RESTORE_SESSION_NOTICE] ?: defaults.restoreSessionNotice,
    favoritesTree = prefs[FAVORITES_TREE] ?: defaults.favoritesTree,
    pinnedChatsGlobal = prefs[PINNED_CHATS_GLOBAL] ?: defaults.pinnedChatsGlobal,
    // Ключ того же имени с чужим типом не должен ронять чтение: настройка остаётся значением по умолчанию.
    chatRefs = try {
        prefs[CHAT_REFS] ?: defaults.chatRefs
    } catch (_: ClassCastException) {
        defaults.chatRefs
    },
    // Чужой тип ключа не должен ронять чтение: настройка остаётся значением по умолчанию.
    hideOnScreenshots = try {
        prefs[HIDE_ON_SCREENSHOTS] ?: defaults.hideOnScreenshots
    } catch (_: ClassCastException) {
        defaults.hideOnScreenshots
    },
    // Чужой тип ключа и незнакомое имя не должны ронять чтение: язык остаётся системным.
    appLanguage = try {
        AppLanguage.of(prefs[APP_LANGUAGE])
    } catch (_: ClassCastException) {
        AppLanguage.SYSTEM
    },
)

/** Список ключей проектов из JSON-массива; битый JSON и нестроковые элементы дают пустой список. */
private fun autoApproveProjectsOf(raw: String): List<String> =
    try {
        val array = JSONArray(raw)
        (0 until array.length()).map { array.getString(it) }
    } catch (_: JSONException) {
        emptyList()
    }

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
    this[BLOCK_TELEMETRY] = settings.blockTelemetry
    this[PAGE_ACTIVE_IN_BACKGROUND] = settings.pageActiveInBackground
    this[NOTIFY_ALL_CHATS] = settings.notifyAllChats
    this[SESSION_NOTICE] = settings.sessionNotice.storageName
    this[NOTIFICATION_SOUND_URI] = settings.notificationSoundUri
    this[SHOW_SPLASH] = settings.showSplash
    this[RETAKE_WAKE_LOCK] = settings.retakeWakeLock
    this[CLEAR_NOTICES_ON_OPEN] = settings.clearNoticesOnOpen
    this[MERGE_CHAT_NOTICES] = settings.mergeChatNotices
    this[SHOW_ACTIVE_CHATS_BUTTON] = settings.showActiveChatsButton
    this[SHOW_PREVIOUS_CHAT_BUTTON] = settings.showPreviousChatButton
    this[SHOW_FAVORITES_BUTTONS] = settings.showFavoritesButtons
    this[AUTO_SCROLL_TITLES] = settings.autoScrollTitles
    this[TITLE_SCROLL_RATE] = settings.titleScrollSpeed.rate
    this[BACKGROUND_ICON] = settings.backgroundIcon.storageName
    this[SHOW_STATUS_MINIATURE] = settings.showStatusMiniature
    this[AUTO_APPROVE_FULL_ACCESS] = settings.autoApproveFullAccess
    this[AUTO_APPROVE_FULL_ACCESS_CONFIRM] = settings.autoApproveFullAccessConfirm
    this[AUTO_APPROVE_WORKFLOW] = settings.autoApproveWorkflow
    this[AUTO_APPROVE_SUBAGENTS] = settings.autoApproveSubagents
    this[AUTO_APPROVE_PROJECTS] = JSONArray().apply { settings.autoApproveProjects.forEach { put(it) } }.toString()
    this[PINCH_ZOOM] = settings.pinchZoom
    this[OPEN_ARTIFACTS] = settings.openArtifacts
    this[RESTORE_SESSION_NOTICE] = settings.restoreSessionNotice
    this[FAVORITES_TREE] = settings.favoritesTree
    this[PINNED_CHATS_GLOBAL] = settings.pinnedChatsGlobal
    this[CHAT_REFS] = settings.chatRefs
    this[HIDE_ON_SCREENSHOTS] = settings.hideOnScreenshots
    this[APP_LANGUAGE] = settings.appLanguage.storageName
    // После первой записи остаётся один источник значения настройки запуска.
    remove(LEGACY_REOPEN_LAST_CHAT)
}
