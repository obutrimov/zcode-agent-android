package ru.obutrimov.zcodeagent

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.webkit.ValueCallback
import android.webkit.WebChromeClient.FileChooserParams
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalResources
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import ru.obutrimov.zcodeagent.bridge.BridgeProtocol
import ru.obutrimov.zcodeagent.bridge.ShimConfig
import ru.obutrimov.zcodeagent.chat.ActiveChat
import ru.obutrimov.zcodeagent.chat.ChatHeader
import ru.obutrimov.zcodeagent.chat.ChatRef
import ru.obutrimov.zcodeagent.chat.ChatState
import ru.obutrimov.zcodeagent.chat.PageProject
import ru.obutrimov.zcodeagent.chat.WatchSender
import ru.obutrimov.zcodeagent.diag.Diag
import ru.obutrimov.zcodeagent.icons.PageAssets
import ru.obutrimov.zcodeagent.icons.PageIcons
import ru.obutrimov.zcodeagent.link.LinkParseResult
import ru.obutrimov.zcodeagent.link.LinkParser
import ru.obutrimov.zcodeagent.link.NavigationDecision
import ru.obutrimov.zcodeagent.link.decideNavigation
import ru.obutrimov.zcodeagent.notify.AppVisibility
import ru.obutrimov.zcodeagent.notify.EventChannels
import ru.obutrimov.zcodeagent.notify.EventNotifier
import ru.obutrimov.zcodeagent.notify.NoticeClearing
import ru.obutrimov.zcodeagent.notify.SessionNotification
import ru.obutrimov.zcodeagent.notify.SoundPolicy
import ru.obutrimov.zcodeagent.service.SessionService
import ru.obutrimov.zcodeagent.session.BackgroundSession
import ru.obutrimov.zcodeagent.session.DataStoreSessionStore
import ru.obutrimov.zcodeagent.session.PhoneSettings
import ru.obutrimov.zcodeagent.session.SessionStore
import ru.obutrimov.zcodeagent.session.SessionTeardown
import ru.obutrimov.zcodeagent.session.acceptPageLink
import ru.obutrimov.zcodeagent.settings.AppLanguage
import ru.obutrimov.zcodeagent.settings.AppSettings
import ru.obutrimov.zcodeagent.settings.DataStoreSettingsStore
import ru.obutrimov.zcodeagent.settings.SessionSettings
import ru.obutrimov.zcodeagent.settings.SettingsStore
import ru.obutrimov.zcodeagent.web.AppWebView
import ru.obutrimov.zcodeagent.web.ApprovingGateState
import ru.obutrimov.zcodeagent.web.ApprovingSplash
import ru.obutrimov.zcodeagent.web.ArtifactViewerDialog
import ru.obutrimov.zcodeagent.web.ArtifactViewerState
import ru.obutrimov.zcodeagent.web.BackAction
import ru.obutrimov.zcodeagent.web.BackgroundAction
import ru.obutrimov.zcodeagent.web.BackgroundStatus
import ru.obutrimov.zcodeagent.web.ChatDialogs
import ru.obutrimov.zcodeagent.web.FileChooser
import ru.obutrimov.zcodeagent.web.LoadErrorKind
import ru.obutrimov.zcodeagent.web.MainScreen
import ru.obutrimov.zcodeagent.web.OAuthDialog
import ru.obutrimov.zcodeagent.web.OAuthPopupWindow
import ru.obutrimov.zcodeagent.web.OAuthWindowSlot
import ru.obutrimov.zcodeagent.web.OpenTaskRequest
import ru.obutrimov.zcodeagent.web.PageFailure
import ru.obutrimov.zcodeagent.web.PageSetup
import ru.obutrimov.zcodeagent.web.PageStyle
import ru.obutrimov.zcodeagent.web.PageStyleState
import ru.obutrimov.zcodeagent.web.ScanRequest
import ru.obutrimov.zcodeagent.web.ScannerState
import ru.obutrimov.zcodeagent.web.ScreenState
import ru.obutrimov.zcodeagent.web.SecureWindow
import ru.obutrimov.zcodeagent.web.SessionLifecycle
import ru.obutrimov.zcodeagent.web.SplashPolicy
import ru.obutrimov.zcodeagent.web.SplashScreen
import ru.obutrimov.zcodeagent.web.SplashState
import ru.obutrimov.zcodeagent.web.launchKind
import ru.obutrimov.zcodeagent.web.launchOf
import ru.obutrimov.zcodeagent.web.localizedResources
import ru.obutrimov.zcodeagent.web.splashOf
import ru.obutrimov.zcodeagent.web.WebViewHolder
import ru.obutrimov.zcodeagent.web.ZcodeTheme
import ru.obutrimov.zcodeagent.web.ZcodeWebChromeClient
import ru.obutrimov.zcodeagent.web.ZcodeWebViewClient
import ru.obutrimov.zcodeagent.web.approvingSplashText
import ru.obutrimov.zcodeagent.web.backAction
import ru.obutrimov.zcodeagent.web.backHomeScript
import ru.obutrimov.zcodeagent.web.backScreen
import ru.obutrimov.zcodeagent.web.chooserResult
import ru.obutrimov.zcodeagent.web.closeResult
import ru.obutrimov.zcodeagent.web.openTaskRequest
import ru.obutrimov.zcodeagent.web.readBackgroundStatus
import ru.obutrimov.zcodeagent.web.scanRequest
import ru.obutrimov.zcodeagent.web.scannerAfterPermission
import ru.obutrimov.zcodeagent.web.shouldLeaveApp
import ru.obutrimov.zcodeagent.web.trustedSchemes

/**
 * Единственная Activity: владеет состоянием экрана и меню. WebView держит WebViewHolder уровня процесса.
 * [state] читается композицией как Compose-состояние.
 */
class MainActivity : ComponentActivity() {

    private val store: SessionStore by lazy { DataStoreSessionStore(applicationContext) }
    private val settingsStore: SettingsStore by lazy { DataStoreSettingsStore(applicationContext) }

    private var state by mutableStateOf<ScreenState>(ScreenState.Loading)
    // Диалоги чатов принадлежат Activity: запрос из уведомления закрывает их до переключения чата шимом.
    private val chatDialogs = ChatDialogs()
    private var oauthWindow by mutableStateOf<OAuthPopupWindow?>(null)
    private val oauthSlot = OAuthWindowSlot<OAuthPopupWindow> { it.close() }
    private val chromeClient = ZcodeWebChromeClient(
        onOAuthWindow = ::showOAuthWindow,
        onOAuthComplete = ::onOAuthComplete,
        onOAuthClosed = { closeOAuthWindow() },
        onFileChooser = ::onFileChooser,
    )
    private var oauthStartedFromPage = false
    private var lastLink: String? = null
    private val sessionLifecycle = SessionLifecycle()
    private var batteryPromptShown = false
    private lateinit var webView: WebView

    private var settings by mutableStateOf(AppSettings())
    private val secureWindow by lazy { SecureWindow { flags, mask -> window.setFlags(flags, mask) } }
    private var background by mutableStateOf(BackgroundStatus())
    private var chat by mutableStateOf(ChatHeader())

    /** Активные чаты — из держателя уровня процесса; ими же помечаются строки избранного. */
    private var activeChats by mutableStateOf<List<ActiveChat>>(emptyList())

    /** Проекты страницы для выбора автоодобрения — из держателя уровня процесса. */
    private var projects by mutableStateOf<List<PageProject>>(emptyList())

    /** Значки, присланные страницей: переживают Activity, как чаты. */
    private var assets by mutableStateOf(PageAssets())

    /** Стиль страницы для списков чатов: из держателя уровня процесса, как значки. */
    private var page by mutableStateOf<PageStyle?>(null)

    /** Заставка запуска: состояние держателя уровня процесса. */
    private var splash by mutableStateOf(false)

    /** Запрос уведомления, который ждёт страницу с шимом; название задачи не логируется. */
    private var pendingOpenTask: OpenTaskRequest? = null

    /** Когда снимаются уведомления открытого чата: решения здесь, Android-вызовы — в clearChatNotices. */
    private val noticeClearing = NoticeClearing { AppVisibility.isActive }
    private var linkResolved = false

    /** Сканер QR-кода ссылки: наложение на экран, живёт в Activity. */
    private var scannerState by mutableStateOf(ScannerState.CLOSED)

    /** Причина экрана неудачи страницы: null — экрана нет. */
    private var pageFailure by mutableStateOf<String?>(null)

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            Diag.event("notification_permission", mapOf("granted" to granted))
            // Пока диалог был открыт, экран мог уйти с чата: сервис не стартуем,
            // а запрос снимаем, чтобы следующее принятие страницы его запустило.
            if (state is ScreenState.Content) startSession() else sessionLifecycle.onDisconnect()
        }
    private val cameraPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            Diag.event("camera_permission", mapOf("granted" to granted))
            scannerState = scannerAfterPermission(granted)
        }
    private val fileChooserLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            deliverFileChooser(result.resultCode, result.data)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WebViewHolder.activityCreated()
        enableEdgeToEdge()

        // Каналы событий создаёт сборщик настроек, когда прочитан выбранный звук.
        SessionSettings.start(this)
        ChatState.start(this)
        webView = createWebView()
        // Пересозданный экземпляр (recreate, восстановление после смерти процесса) получает
        // прежний интент: новый запрос приходит ему через onNewIntent.
        if (savedInstanceState == null) registerOpenTask(takeOpenTask(intent))

        val crashExhausted = consumeRendererCrashExhausted()
        if (crashExhausted) {
            state = ScreenState.Error(LoadErrorKind.RENDERER_CRASH, null)
        }

        setContent {
            CompositionLocalProvider(LocalResources provides localizedResources(this, settings.appLanguage)) {
                ZcodeTheme {
                    val approving = ApprovingGateState.state.collectAsState().value
                    MainScreen(
                        state = state,
                        onDraftChange = ::onDraftChange,
                        onOpen = ::onOpen,
                        onOpenSaved = ::onOpenSaved,
                        onRetry = ::onRetry,
                        onChangeLink = ::onChangeLink,
                        onReload = ::onReload,
                        onDisconnect = ::onDisconnect,
                        settings = settings,
                        onSettingsChange = ::onSettingsChange,
                        background = background,
                        onOpenBackgroundAction = ::openBackgroundAction,
                        dialogs = chatDialogs,
                        chat = chat,
                        assets = assets,
                        page = page,
                        onPreviousChat = ::onPreviousChat,
                        onToggleFavorite = ChatState::toggleFavorite,
                        onPickFavorite = ::onPickFavorite,
                        onRemoveFavorite = ChatState::removeFavorite,
                        active = activeChats,
                        onPickActiveChat = ::onPickActiveChat,
                        onPickReference = ::onPickReference,
                        projects = projects,
                        scanner = scannerState,
                        onScanQr = ::onScanQr,
                        onScanned = ::onScanned,
                        onScanRejected = ::onScanRejected,
                        onScannerUnavailable = ::onScannerUnavailable,
                        onCloseScanner = ::onCloseScanner,
                        onOpenAppSettings = ::openAppSettings,
                        pageFailure = pageFailure,
                    )
                    val artifactViewer = ArtifactViewerState.state.collectAsState().value
                    if (artifactViewer != null) {
                        ArtifactViewerDialog(artifact = artifactViewer, onClose = ArtifactViewerState::close)
                    }
                    if (approving != null) {
                        ApprovingSplash(text = approvingSplashText(approving))
                    }
                    if (splash) SplashScreen()
                    val window = oauthWindow
                    if (window != null) {
                        OAuthDialog(window = window, onClose = ::closeOAuthWindow)
                    }
                }
            }
        }

        installBackCallback()
        observeSessionActive()
        observeSettings()
        observeChats()
        observeSplash()
        observePageFailure()
        onAppLaunch(savedInstanceState)
        resolveInitialState(crashExhausted)
    }

    override fun onStart() {
        super.onStart()
        AppVisibility.isActive = true
        // Автопрокрутка имён идёт только на переднем плане: страница остаётся видимой и в фоне, шим узнаёт возврат.
        SessionSettings.current?.let { ShimConfig.apply(webView, it) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        registerOpenTask(takeOpenTask(intent))
        // Страница уже принята: нового onPageFinished не будет, запрос выполняется сразу.
        runPendingOpen()
    }

    override fun onResume() {
        super.onResume()
        refreshBackgroundStatus()
        // Загрузка могла завершиться до RESUMED: дозапускаем сервис при возврате.
        if (state is ScreenState.Content) maybeStartSession()
        // Чат, который и так на экране: снимает и после пересоздания Activity — шапку знает процесс.
        clearChatNotices(noticeClearing.onResume())
        // Состояние видимости меряем после того, как кадр уже прошёл.
        webView.post { logWebViewVisibility("resume") }
    }

    override fun onStop() {
        super.onStop()
        AppVisibility.isActive = false
        // Уход в фон останавливает автопрокрутку сразу, не дожидаясь шага опроса.
        SessionSettings.current?.let { ShimConfig.apply(webView, it) }
        noticeClearing.onStop()
        logWebViewVisibility("stop")
    }

    override fun onDestroy() {
        WebViewHolder.activityDestroyed()
        // При смене конфигурации Activity не пересоздаётся, WebView переезжает в новый контейнер.
        // При реальном завершении живая сессия оставляет страницу процессу без окна.
        if (!isChangingConfigurations) {
            closeOAuthWindow()
            WebViewHolder.detach()
            val link = lastLink
            val pageAlive = state is ScreenState.Content || state is ScreenState.Loading
            if (isSessionActive() && link != null && pageAlive) {
                BackgroundSession.keepAlive(webView, link, state is ScreenState.Content)
            } else {
                WebViewHolder.discard()
            }
        }
        super.onDestroy()
    }

    /** Синхронно: ответ DataStore может не успеть прийти до уничтожения Activity. */
    private fun isSessionActive(): Boolean = runBlocking(Dispatchers.IO) { store.sessionActive.first() }

    /**
     * Системный выбор файлов для страницы. Колбэк ждёт в держателе процесса:
     * Activity может быть пересоздана, пока открыт выбор.
     */
    private fun onFileChooser(callback: ValueCallback<Array<Uri>>, params: FileChooserParams) {
        val intent = params.createIntent().addCategory(Intent.CATEGORY_OPENABLE)
        if (params.mode == FileChooserParams.MODE_OPEN_MULTIPLE) {
            intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        if (!FileChooser.tryOffer(callback)) {
            // Прежний системный выбор ещё открыт: его результат нельзя отличить
            // от результата нового запуска, поэтому новый запрос отменяется.
            callback.onReceiveValue(null)
            Diag.event("file_chooser", mapOf("result" to "cancelled", "count" to 0))
            return
        }
        try {
            fileChooserLauncher.launch(intent)
            Diag.event("file_chooser", mapOf("result" to "opened", "count" to 0))
        } catch (_: ActivityNotFoundException) {
            FileChooser.take()?.onReceiveValue(null)
            Diag.event("file_chooser", mapOf("result" to "unavailable", "count" to 0))
        }
    }

    /**
     * Результат системного выбора. Сторонний обработчик недоверенный: странице
     * уходят только content://-адреса; пустой результат — отмена.
     */
    private fun deliverFileChooser(resultCode: Int, data: Intent?) {
        // Держатель пуст: Activity пересоздана после гибели WebView — отдавать некому.
        val callback = FileChooser.take() ?: return
        val uris = FileChooserParams.parseResult(resultCode, data).orEmpty()
        val trusted = trustedSchemes(uris.map { it.scheme })
        val picked = uris.filter { it.scheme in trusted }
        Diag.event(
            "file_chooser",
            mapOf(
                "result" to chooserResult(picked.size).name.lowercase(),
                "count" to picked.size.coerceAtMost(99),
            ),
        )
        callback.onReceiveValue(if (picked.isEmpty()) null else picked.toTypedArray())
    }

    private fun createWebView(): WebView {
        val view = WebViewHolder.obtain(this)
        view.webViewClient = ZcodeWebViewClient(
            onInternalNavigation = {
                if (state !is ScreenState.Content) state = ScreenState.Loading
            },
            onLoadAccepted = ::onPageAccepted,
            onMainFrameError = { kind, httpStatus ->
                if (state !is ScreenState.LinkInput) {
                    state = ScreenState.Error(kind, httpStatus)
                }
            },
            onRendererGone = ::onRendererGone,
            onOAuthStart = ::startOAuthFromPage,
            onPageReady = ::onPageReady,
            onPageUrl = ::onPageUrl,
        )
        // Окно авторизации показывает отдельный диалог; основной WebView продолжает
        // поллинг и остаётся единственным экземпляром процесса.
        view.webChromeClient = chromeClient

        // Мост подключается один раз при создании экземпляра — в WebViewHolder.
        return view
    }

    /**
     * Страница принята: подготовка страницы общая с восстановлением без Activity.
     * Ждущий запрос выполняется последним: страница без шима его не примет.
     */
    private fun onPageReady() {
        PageSetup.onPageReady(webView)
        runPendingOpen()
    }

    private fun observeSettings() {
        lifecycleScope.launch {
            SessionSettings.state.collect { value ->
                // Настройки применяются только после чтения DataStore: значения по умолчанию
                // не должны решать, восстанавливать ли последний чат.
                val loaded = value ?: return@collect
                secureWindow.apply(loaded.hideOnScreenshots)
                settings = loaded
                SplashState.gate().onSettings(loaded.showSplash)
                applySound(loaded.notificationSoundUri)
                applyLanguage(loaded.appLanguage, loaded.notificationSoundUri)
                ShimConfig.apply(webView, loaded)
                // Основной WebView создан классом приложения; для прочих экземпляров настройка не действует.
                (webView as? AppWebView)?.pageActiveInBackground = loaded.pageActiveInBackground
                // Щипок применяется к живому экземпляру без перезагрузки страницы; окно авторизации
                // получит ту же настройку при создании — общие настройки WebView.
                WebViewHolder.setPinchZoom(loaded.pinchZoom)
            }
        }
    }

    /**
     * Запуск приложения: вид создания Activity решает, будет ли новый показ заставки. Настройка читается на каждом
     * запуске; в diag — только вид запуска. [SessionSettings.current] равен null, пока хранилище не прочитано, —
     * тогда показ решит первый ответ настроек этой Activity.
     */
    private fun onAppLaunch(savedInstanceState: Bundle?) {
        val launch = launchOf(intent?.action, savedInstanceState != null, SplashState.takeRecreating())
        lifecycleScope.launch {
            val sessionActive = store.sessionActive.first()
            SplashState.gate().onLaunch(
                splashOf(launch, sessionActive, SplashPolicy(), SessionSettings.current?.showSplash),
            )
            Diag.event(
                "app_launch",
                mapOf("kind" to launchKind(launch, sessionActive, SplashState.isFirstActivity())),
            )
            SplashState.launched()
        }
    }

    /** Заставка держится состоянием процесса: пересозданная Activity сразу показывает её, если она ещё идёт. */
    private fun observeSplash() {
        lifecycleScope.launch {
            SplashState.gate().visible.collect { shown ->
                splash = shown
            }
        }
    }

    private fun observePageFailure() {
        lifecycleScope.launch {
            PageFailure.reason.collect { reason ->
                pageFailure = reason
            }
        }
    }

    /** Звук событий применяется к каналам один раз на каждое значение настройки: повторные чтения его не трогают. */
    private var appliedSound: String? = null

    private fun applySound(sound: String) {
        val wanted = SoundPolicy.normalize(sound)
        if (wanted == appliedSound) return
        appliedSound = wanted
        Diag.event("sound_applied", mapOf("changed" to EventChannels.applySound(this, wanted)))
    }

    /** Язык каналов меняется вместе с языком приложения; уже показанные события остаются как есть. */
    private var appliedLanguage: AppLanguage? = null

    private fun applyLanguage(language: AppLanguage, sound: String) {
        if (language == appliedLanguage) return
        appliedLanguage = language
        EventChannels.renameChannels(this, SoundPolicy.normalize(sound))
        SessionNotification.createChannels(this)
    }

    /** Ошибка записи настроек не роняет приложение: в diag остаётся только факт сбоя. */
    private fun onSettingsChange(value: AppSettings) {
        lifecycleScope.launch {
            runCatching { settingsStore.save(value) }.onFailure { error ->
                // Отмена корутины — не сбой записи.
                if (error is CancellationException) throw error
                Diag.event("settings_save", mapOf("ok" to false))
            }
        }
    }

    /** Состояние кнопок чатов — из держателя уровня процесса: страница и избранное переживают Activity. */
    private fun observeChats() {
        lifecycleScope.launch {
            // Присваивает и первое значение — чат, который и так на экране, в том числе после пересоздания
            // Activity; когда оно снимает уведомления, решает держатель.
            ChatState.header.collect {
                chat = it
                clearChatNotices(noticeClearing.onHeader(it.current))
            }
        }
        lifecycleScope.launch {
            ChatState.active.collect { activeChats = it }
        }
        lifecycleScope.launch {
            ChatState.projects.collect { projects = it }
        }
        lifecycleScope.launch {
            PageIcons.state.collect { assets = it }
        }
        lifecycleScope.launch {
            PageStyleState.style.collect { page = it }
        }
        lifecycleScope.launch {
            // Изменившийся список слежения уходит шиму на принятой странице; тот же список повторно не шлётся.
            // Приём страницы приходит в тот же сборщик: изменение до приёма (захват фоновой страницы, избранное
            // прочитано раньше) уходит вместе с ним, а не теряется.
            combine(ChatState.watched, snapshotFlow { state is ScreenState.Content }) { refs, accepted ->
                refs to accepted
            }.collect { (refs, accepted) ->
                WatchSender.onList(refs, accepted)?.let { webView.evaluateJavascript(it, null) }
            }
        }
    }

    /** «Предыдущий чат»: шим сначала возвращает страницу к списку, затем открывает чат. */
    private fun onPreviousChat() {
        val previous = chat.previous ?: return
        switchChat(previous, "previous")
    }

    private fun onPickFavorite(ref: ChatRef) = switchChat(ref, "favorite")

    private fun onPickActiveChat(ref: ChatRef) = switchChat(ref, "active")

    private fun onPickReference(ref: ChatRef) = switchChat(ref, "reference")

    /** Переключение идёт через шим: на странице другого чата списка в DOM нет. В diag — только вид переключения. */
    private fun switchChat(ref: ChatRef, kind: String) {
        if (state !is ScreenState.Content) return
        Diag.event("chat_switch", mapOf("kind" to kind))
        webView.evaluateJavascript(BridgeProtocol.openTaskScript(ref.key, ref.title, ref.id), null)
    }

    /** Запрос из интента уведомления, в том числе без названия; чужое действие даёт null. */
    private fun takeOpenTask(intent: Intent): OpenTaskRequest? {
        val title = intent.getStringExtra(EventNotifier.EXTRA_TASK_TITLE)
        val request = openTaskRequest(intent.action, title)
        if (request != null) {
            noticeClearing.noticeRequest = request
            // Дополнение снимается, чтобы повторное чтение интента не открыло задачу снова.
            intent.removeExtra(EventNotifier.EXTRA_TASK_TITLE)
        }
        return request
    }

    /**
     * Снятие уведомлений открытого чата (пункт 7.30): решения — в NoticeClearing, показ и снятие — в
     * EventNotifier.
     */
    private fun clearChatNotices(target: ChatRef?) {
        EventNotifier.shared(this).clearFor(target)
    }

    private fun registerOpenTask(request: OpenTaskRequest?) {
        // Запрос уведомления закрывает диалоги чатов; посторонний интент (null) их не трогает.
        chatDialogs.onOpenRequest(request)
        if (request == null) return
        pendingOpenTask = request
        discardOpenTaskWithoutLink()
    }

    /**
     * Без сохранённой ссылки страницу открыть нечем: запрос не ждёт, пока пользователь введёт ссылку.
     * В diag остаётся только факт запроса: pending=true — выполнен, dropped=true — отброшен.
     */
    private fun discardOpenTaskWithoutLink() {
        if (!linkResolved || lastLink != null || pendingOpenTask == null) return
        pendingOpenTask = null
        Diag.event("notify_open", mapOf("dropped" to true))
    }

    /**
     * Запрос выполняется один раз — на первой принятой странице, где уже стоит шим:
     * из [onPageReady] либо сразу из onNewIntent, если страница была принята раньше запроса.
     */
    private fun runPendingOpen() {
        val request = pendingOpenTask ?: return
        if (state !is ScreenState.Content) return
        pendingOpenTask = null
        Diag.event("notify_open", mapOf("pending" to true))
        webView.evaluateJavascript(BridgeProtocol.openTaskScript(null, request.taskTitle), null)
    }

    /** Открытие окна: предыдущее закрывается, иначе его колбэки закроют новое. */
    private fun showOAuthWindow(window: OAuthPopupWindow) {
        oauthSlot.show(window)
        oauthWindow = oauthSlot.window
    }

    /** Страница входа начала OAuth в той же вкладке: открываем его в окне, основная страница ждёт. */
    private fun startOAuthFromPage(url: String) {
        oauthStartedFromPage = true
        chromeClient.openInOAuthWindow(webView, url)
    }

    /** Завершение входа: окно закрывается, а начавшая его страница заменяется адресом возврата вендора. */
    private fun onOAuthComplete(returnUrl: String) {
        val startedFromPage = oauthStartedFromPage
        closeOAuthWindow()
        if (!startedFromPage || decideNavigation(returnUrl) !is NavigationDecision.Internal) return
        state = ScreenState.Loading
        webView.loadUrl(returnUrl)
    }

    /** Закрытие окна авторизации: крестик, back, завершение OAuth, колбэк клиента, гибель рендерера. */
    private fun closeOAuthWindow() {
        oauthSlot.close()
        oauthWindow = null
        oauthStartedFromPage = false
    }

    private fun consumeRendererCrashExhausted(): Boolean {
        val exhausted = intent.getBooleanExtra(EXTRA_RENDERER_CRASH_EXHAUSTED, false)
        if (exhausted) intent.removeExtra(EXTRA_RENDERER_CRASH_EXHAUSTED)
        return exhausted
    }

    /**
     * Начальное состояние вычисляется по первой эмиссии lastLink: до неё показывается
     * Loading, чтобы при сохранённой ссылке не мигал экран ввода.
     */
    private fun resolveInitialState(crashExhausted: Boolean) {
        lifecycleScope.launch {
            val saved = store.lastLink.first()
            lastLink = saved
            linkResolved = true
            discardOpenTaskWithoutLink()

            if (crashExhausted) return@launch
            // Сервис уже загрузил страницу без Activity: берём её, а не грузим ссылку заново.
            if (BackgroundSession.takeOver()) {
                onPageAccepted()
                runPendingOpen()
                return@launch
            }
            if (saved == null) {
                state = ScreenState.LinkInput(draft = "", error = null, savedLink = null)
            } else {
                state = ScreenState.Loading
                webView.loadUrl(saved)
            }
        }
    }

    private fun observeSessionActive() {
        lifecycleScope.launch {
            store.sessionActive.collect { active ->
                // Переход true→false решает SessionLifecycle: первое false
                // до старта сессии не считается завершением. Сессия окончена и без меню — ответом службы
                // (кнопка уведомления сессии, остановка переднего режима): экран и держатели — тем же путём.
                if (sessionLifecycle.onSessionActiveChanged(active)) {
                    // Экран ввода ссылки остаётся как есть: в нём может быть незаконченный черновик.
                    leaveSession(returnToInput = state !is ScreenState.LinkInput)
                }
            }
        }
    }

    private fun installBackCallback() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when (
                    val action = backAction(
                        splashShown = splash,
                        screen = state.backScreen(),
                        link = lastLink,
                        scanner = scannerState,
                        approvingShown = ApprovingGateState.visible.value,
                    )
                ) {
                    BackAction.SWALLOW -> Unit
                    BackAction.CLOSE_SCANNER -> onCloseScanner()
                    BackAction.PAGE -> if (webView.canGoBack()) webView.goBack() else goHomeOrLeave()
                    is BackAction.LINK_INPUT ->
                        state = ScreenState.LinkInput(draft = action.link, error = null, savedLink = action.link)
                    BackAction.LEAVE -> moveTaskToBack(true)
                }
            }
        })
    }

    /** «Назад» без истории WebView: шим уводит открытый чат в список, иначе приложение сворачивается. */
    private fun goHomeOrLeave() {
        webView.evaluateJavascript(backHomeScript()) { answer ->
            if (shouldLeaveApp(answer)) moveTaskToBack(true)
        }
    }

    private fun onDraftChange(value: String) {
        val current = state as? ScreenState.LinkInput ?: return
        state = current.copy(draft = value, error = null)
    }

    private fun onOpen() {
        val current = state as? ScreenState.LinkInput ?: return
        when (val result = LinkParser.parse(current.draft)) {
            is LinkParseResult.Valid -> openLink(result.link.url)
            is LinkParseResult.Invalid -> {
                state = current.copy(error = result.reason)
            }
        }
    }

    private fun onOpenSaved() {
        val saved = lastLink ?: return
        state = ScreenState.Loading
        webView.loadUrl(saved)
    }

    /**
     * Годная ссылка — введённая или отсканированная: сохраняется и грузится одним путём, логин не трогается.
     * Для держателей страницы это новая сессия: чаты, числа и причина экрана неудачи прежней не переходят в новую.
     */
    private fun openLink(url: String) {
        SessionTeardown.holders(this)
        lastLink = url
        lifecycleScope.launch { store.saveLastLink(url) }
        state = ScreenState.Loading
        webView.loadUrl(url)
    }

    private fun onScanQr() {
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        when (scanRequest(cameraGranted = granted)) {
            ScanRequest.OPEN -> scannerState = ScannerState.OPEN
            ScanRequest.ASK_PERMISSION -> cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun onScanned(url: String) {
        Diag.event("qr_scan", mapOf("result" to "connected"))
        scannerState = ScannerState.CLOSED
        openLink(url)
    }

    private fun onScanRejected() {
        // Отказ по одному тексту уходит один раз — за этим следит сканер.
        Diag.event("qr_scan", mapOf("result" to "rejected"))
    }

    private fun onScannerUnavailable() {
        Diag.event("qr_scan", mapOf("result" to "unavailable"))
        scannerState = ScannerState.UNAVAILABLE
    }

    private fun onCloseScanner() {
        // Один исход на прогон: у недоступности камеры он уже записан, закрытие панели его не повторяет.
        scannerState.closeResult()?.let { Diag.event("qr_scan", mapOf("result" to it)) }
        scannerState = ScannerState.CLOSED
    }

    private fun openAppSettings() {
        PhoneSettings.openAppDetails(this)
    }

    private fun onRetry() {
        val current = state as? ScreenState.Error ?: return
        val link = lastLink
        if (link == null) {
            state = ScreenState.LinkInput(draft = "", error = null, savedLink = null)
            return
        }
        if (current.kind == LoadErrorKind.RENDERER_CRASH) {
            WebViewHolder.resetCrashCounter()
        }
        state = ScreenState.Loading
        webView.loadUrl(link)
    }

    private fun onChangeLink() {
        val link = lastLink
        state = ScreenState.LinkInput(draft = link ?: "", error = null, savedLink = link)
    }

    private fun onReload() {
        val link = lastLink ?: return
        state = ScreenState.Loading
        webView.loadUrl(link)
    }

    /** Адрес страницы заменяет сохранённую ссылку, когда включена настройка «последняя рабочая ссылка». */
    private fun onPageUrl(url: String) {
        val update = acceptPageLink(SessionSettings.current?.useLastWorkingLink == true, lastLink, url) ?: return
        lastLink = update.link
        Diag.event("link_adopted", mapOf("changed" to update.changed))
        lifecycleScope.launch { store.saveLastLink(update.link) }
    }

    private fun onDisconnect() {
        startService(
            Intent(this, SessionService::class.java).setAction(SessionService.ACTION_DISCONNECT),
        )
        // Ответ службы sessionActive придёт позже; экран возвращаем сразу — кроме экрана ввода ссылки с черновиком.
        if (sessionLifecycle.onDisconnect()) {
            leaveSession(returnToInput = state !is ScreenState.LinkInput)
        }
    }

    /**
     * Сессия окончена — из меню или ответом службы (кнопка уведомления сессии, остановка переднего режима):
     * держатели страницы сбрасываются одним путём при любом экране, иначе при живой Activity списки остались бы
     * от прежней сессии. Экран ввода ссылки не заменяется ([returnToInput] — false): сессия окончилась поверх него.
     */
    private fun leaveSession(returnToInput: Boolean = true) {
        SessionTeardown.holders(this)
        webView.loadUrl("about:blank")
        if (returnToInput) {
            state = ScreenState.LinkInput(draft = lastLink ?: "", error = null, savedLink = lastLink)
        }
    }

    private fun onPageAccepted() {
        ApprovingGateState.onPageAccepted()
        // Поздний onPageFinished после отключения не возвращает экран в Content.
        if (state is ScreenState.LinkInput) return

        WebViewHolder.resetCrashCounter()
        state = ScreenState.Content
        maybeStartSession()
        maybeAutoRequestBatteryExemption()
        // Страница могла быть принята до первого кадра: меряем после него.
        webView.post { logWebViewVisibility("page_accepted") }
    }

    /** Состояние видимости WebView глазами Android: по этим полям диагностируется hidden-вкладка. */
    private fun logWebViewVisibility(stage: String) {
        Diag.event(
            "webview_visibility",
            mapOf(
                "stage" to stage,
                "shown" to webView.isShown,
                "windowVis" to webView.windowVisibility,
                "viewVis" to webView.visibility,
                "attached" to webView.isAttachedToWindow,
                "resumed" to lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED),
            ),
        )
    }

    private fun maybeStartSession() {
        if (!sessionLifecycle.onPageAccepted()) return

        val needsPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        if (needsPermission) {
            // Отказ не блокирует FGS: сервис стартует после ответа в любом случае.
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            startSession()
        }
    }

    private fun startSession() {
        val intent = Intent(this, SessionService::class.java).setAction(SessionService.ACTION_START)
        ContextCompat.startForegroundService(this, intent)
    }

    private fun onRendererGone(didCrash: Boolean) {
        // recreate() выставляет isChangingConfigurations, и onDestroy окно уже не закроет.
        closeOAuthWindow()
        val count = WebViewHolder.recordRendererGone()
        Diag.event("renderer_gone", mapOf("didCrash" to didCrash, "count" to count))

        if (WebViewHolder.shouldRecover) {
            state = ScreenState.Loading
        } else {
            Diag.event("renderer_crash_exhausted", mapOf("count" to count))
            intent.putExtra(EXTRA_RENDERER_CRASH_EXHAUSTED, true)
            state = ScreenState.Error(LoadErrorKind.RENDERER_CRASH, null)
        }

        // Инстанс с погибшим рендерером перезагрузке не подлежит.
        WebViewHolder.discard()
        // Пересозданная Activity — не запуск приложения: продолжит тот же показ заставки.
        SplashState.recreating()
        recreate()
    }

    private fun maybeAutoRequestBatteryExemption() {
        if (batteryPromptShown) return
        batteryPromptShown = true

        val powerManager = getSystemService(PowerManager::class.java)
        if (powerManager?.isIgnoringBatteryOptimizations(packageName) == true) return

        val shown = tryRequestIgnoreBatteryOptimizations()
        Diag.event("battery_opt_requested", mapOf("shown" to shown))
    }

    /** Состояние фона для раздела настроек: читается при каждом показе, чтобы быть свежим. */
    private fun refreshBackgroundStatus() {
        background = readBackgroundStatus(this)
    }

    /** Кнопки раздела «Фоновая работа» открывают системные экраны телефона. */
    private fun openBackgroundAction(action: BackgroundAction) {
        when (action) {
            BackgroundAction.REQUEST_EXEMPTION -> requestBatteryExemption()
            BackgroundAction.BATTERY_SETTINGS -> openBatterySettings()
            BackgroundAction.APP_DETAILS -> PhoneSettings.openAppDetails(this)
            BackgroundAction.CLEANER_AUTOSTART -> PhoneSettings.openCleaner(this, PhoneSettings.CLEANER_AUTOSTART)
            BackgroundAction.CLEANER_LOCK_CLEANUP -> PhoneSettings.openCleaner(this, PhoneSettings.CLEANER_LOCK_CLEANUP)
            BackgroundAction.CLEANER_PROTECTED -> PhoneSettings.openCleaner(this, "")
        }
    }

    private fun requestBatteryExemption() {
        batteryPromptShown = true

        val powerManager = getSystemService(PowerManager::class.java)
        val ignoring = powerManager?.isIgnoringBatteryOptimizations(packageName) == true
        val shown = if (ignoring) openBatterySettings() else tryRequestIgnoreBatteryOptimizations()
        Diag.event("battery_opt_requested", mapOf("shown" to shown))
    }

    private fun tryRequestIgnoreBatteryOptimizations(): Boolean = try {
        startActivity(
            Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                "package:$packageName".toUri(),
            ),
        )
        true
    } catch (_: ActivityNotFoundException) {
        openBatterySettings()
    } catch (_: SecurityException) {
        openBatterySettings()
    }

    private fun openBatterySettings(): Boolean = try {
        startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }

    companion object {
        const val EXTRA_RENDERER_CRASH_EXHAUSTED =
            "ru.obutrimov.zcodeagent.extra.RENDERER_CRASH_EXHAUSTED"
    }
}
