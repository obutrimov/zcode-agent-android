package ru.obutrimov.zcodeagent.settings

/** Пользовательские настройки: язык текстов приложения, показ уведомлений, последний чат при запуске, поведение при выключенном экране, последняя рабочая ссылка, производительность страницы, блокировка телеметрии страницы, уведомления о вопросах во всех чатах, вид уведомления сессии, звук уведомлений о событиях, заставка запуска, повторный захват замка после гашения экрана, снятие уведомлений по открытому чату, объединение уведомлений одного чата, показ кнопок шапки, автоодобрение запросов агента, открытие артефактов, миниатюра состояния на значке телефона. */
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
    /** Не передавать в соединение кадры телеметрии страницы вендора; настройка не поддерживается ZCode. */
    val blockTelemetry: Boolean = false,
    val pageActiveInBackground: Boolean = false,
    val notifyAllChats: Boolean = true,
    val sessionNotice: SessionNotice = SessionNotice.QUIET,
    val notificationSoundUri: String = "",
    /** Заставка запуска с уведомлением о неофициальной обёртке; показывается один раз за запуск приложения. */
    val showSplash: Boolean = true,
    /** Заново брать замок процессора после гашения экрана: некоторые телефоны снимают его при засыпании. */
    val retakeWakeLock: Boolean = false,
    /** Снимать уведомления о событиях чата, когда чат показан в приложении на переднем плане. */
    val clearNoticesOnOpen: Boolean = true,
    /** Непрочитанные уведомления об одном и том же событии одного чата — одно уведомление с числом событий. */
    val mergeChatNotices: Boolean = true,
    /** Показывать кнопку «Активные чаты» в шапке принятой страницы. */
    val showActiveChatsButton: Boolean = true,
    /** Показывать кнопку «Предыдущий чат» в шапке принятой страницы. */
    val showPreviousChatButton: Boolean = true,
    /** Показывать избранное в шапке: звезду текущего чата и список избранного — одной настройкой. */
    val showFavoritesButtons: Boolean = true,
    /** Автоматически прокручивать длинные названия чатов в списке страницы — строкам на экране, без долгого нажатия. */
    val autoScrollTitles: Boolean = false,
    /** Скорость автопрокрутки имён — множитель скорости страницы. */
    val titleScrollSpeed: TitleScrollSpeed = TitleScrollSpeed.DEFAULT,
    /** Значок чата с оконченным ходом и идущей фоновой работой в списках чатов. */
    val backgroundIcon: BackgroundIcon = BackgroundIcon.STATIC,
    /** Миниатюра состояния в углу значка телефона активного чата. */
    val showStatusMiniature: Boolean = true,
    /** Выбирать полный доступ на карточке разрешения. */
    val autoApproveFullAccess: Boolean = false,
    /** Подтверждать окно включения полного доступа. */
    val autoApproveFullAccessConfirm: Boolean = false,
    /** Разрешать запуск рабочих процессов. */
    val autoApproveWorkflow: Boolean = false,
    /** Разрешать запросы субагентов. */
    val autoApproveSubagents: Boolean = false,
    /** Ключи проектов, в которых действует автоодобрение: `hostId::id`; пустая строка — чаты вне проектов. */
    val autoApproveProjects: List<String> = emptyList(),
    /** Масштабирование страницы щипком двумя пальцами; системные кнопки масштаба не показываются. */
    val pinchZoom: Boolean = true,
    /** Открывать артефакты side view: изображения — системным просмотрщиком, HTML — наложением. */
    val openArtifacts: Boolean = false,
    /** Смахнутое уведомление сессии возвращается без звука. */
    val restoreSessionNotice: Boolean = false,
    /** Избранное показывается деревом по проектам в порядке страницы; выключено — прежний плоский список. */
    val favoritesTree: Boolean = true,
    /** Закреплённые чаты показываются общим разделом первыми (вид B); выключено — первыми в своём проекте (вид A). */
    val pinnedChatsGlobal: Boolean = false,
    /** Помечать в тексте открытого чата отсылки к другим чатам: идентификаторы и названия становятся нажимаемыми. */
    val chatRefs: Boolean = false,
    /** Скрывать окно приложения на снимках экрана и в меню недавних. */
    val hideOnScreenshots: Boolean = false,
    /** Язык текстов приложения; SYSTEM — язык системы. */
    val appLanguage: AppLanguage = AppLanguage.SYSTEM,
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
