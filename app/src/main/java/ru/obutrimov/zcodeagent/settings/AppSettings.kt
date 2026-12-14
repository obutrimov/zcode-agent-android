package ru.obutrimov.zcodeagent.settings

/** Пользовательские настройки: показ уведомлений, последний чат при запуске, поведение при выключенном экране, последняя рабочая ссылка, производительность страницы, уведомления о вопросах во всех чатах, вид уведомления сессии, звук уведомлений о событиях, заставка запуска, повторный захват замка после гашения экрана. */
data class AppSettings(
    val dedupWindowSeconds: Int = 10,
    val suppressWhenActive: Boolean = false,
    val skipOpenChatDone: Boolean = false,
    val skipOpenChatFailed: Boolean = false,
    val skipOpenChatInput: Boolean = false,
    val openLastChatOnStart: Boolean = false,
    val keepConnectionAwake: Boolean = true,
    val useLastWorkingLink: Boolean = false,
    val staticStatusIndicator: Boolean = true,
    val staticStatusText: Boolean = true,
    val noBackdropBlur: Boolean = false,
    val pageActiveInBackground: Boolean = false,
    val notifyAllChats: Boolean = true,
    val sessionNotice: SessionNotice = SessionNotice.QUIET,
    val notificationSoundUri: String = "",
    /** Заставка запуска с уведомлением о неофициальной обёртке; показывается один раз за запуск приложения. */
    val showSplash: Boolean = true,
    /** Заново брать замок процессора после гашения экрана: некоторые телефоны снимают его при засыпании. */
    val retakeWakeLock: Boolean = false,
)

private const val MIN_DEDUP_WINDOW_SECONDS = 0
private const val MAX_DEDUP_WINDOW_SECONDS = 3600

/**
 * Приводит ввод поля окна дедупликации к допустимому числу секунд: пустой,
 * пробельный и нечисловой ввод дают значение по умолчанию, число обрезается
 * до диапазона 0..3600.
 */
fun normalizeDedupWindowSeconds(raw: String): Int =
    raw.trim().toIntOrNull()?.coerceIn(MIN_DEDUP_WINDOW_SECONDS, MAX_DEDUP_WINDOW_SECONDS)
        ?: AppSettings().dedupWindowSeconds
