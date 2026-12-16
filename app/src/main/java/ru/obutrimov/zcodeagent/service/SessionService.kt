package ru.obutrimov.zcodeagent.service

import android.app.ActivityManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.time.LocalDate
import ru.obutrimov.zcodeagent.chat.ChatState
import ru.obutrimov.zcodeagent.diag.Diag
import ru.obutrimov.zcodeagent.notify.AppVisibility
import ru.obutrimov.zcodeagent.notify.EventChannels
import ru.obutrimov.zcodeagent.notify.LinkAlert
import ru.obutrimov.zcodeagent.notify.LinkAnnouncement
import ru.obutrimov.zcodeagent.notify.LinkWatch
import ru.obutrimov.zcodeagent.notify.LinkPhase
import ru.obutrimov.zcodeagent.notify.NoticeRestore
import ru.obutrimov.zcodeagent.notify.SessionLink
import ru.obutrimov.zcodeagent.notify.SessionNumbers
import ru.obutrimov.zcodeagent.notify.SessionNotification
import ru.obutrimov.zcodeagent.notify.SessionStats
import ru.obutrimov.zcodeagent.notify.sessionNotificationSilent
import ru.obutrimov.zcodeagent.session.AfterDeathRestore
import ru.obutrimov.zcodeagent.session.BackgroundSession
import ru.obutrimov.zcodeagent.session.DataStoreSessionStore
import ru.obutrimov.zcodeagent.session.ExitProbe
import ru.obutrimov.zcodeagent.session.RestartCounter
import ru.obutrimov.zcodeagent.session.RestartWindow
import ru.obutrimov.zcodeagent.session.RestartPlan
import ru.obutrimov.zcodeagent.session.RestoreDecision
import ru.obutrimov.zcodeagent.session.SessionStore
import ru.obutrimov.zcodeagent.session.SharedPreferencesRestartCountStorage
import ru.obutrimov.zcodeagent.session.SharedPreferencesRestartStorage
import ru.obutrimov.zcodeagent.settings.AppLanguage
import ru.obutrimov.zcodeagent.settings.AppSettings
import ru.obutrimov.zcodeagent.settings.SessionNotice
import ru.obutrimov.zcodeagent.settings.appLocaleTag
import ru.obutrimov.zcodeagent.settings.SessionSettings
import ru.obutrimov.zcodeagent.web.WebViewHolder

/**
 * Foreground service активной сессии: держит процесс живым, пока открыт чат, и по настройке
 * не даёт процессору уснуть при выключенном экране. После смерти процесса система запускает
 * его заново (START_STICKY), и он возвращает страницу по сохранённой ссылке.
 */
class SessionService : Service() {

    private val store: SessionStore by lazy { DataStoreSessionStore(applicationContext) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val keepAwake by lazy { KeepAwake(this) }
    private val wakeRetake =
        WakeRetake(scope, retake = {
            keepAwake.retake()
            Diag.event("wake_retake", emptyMap())
        })
    private val linkAnnouncement by lazy { LinkAnnouncement(this) }
    private var screenOffRegistered = false
    private var settingsJob: Job? = null
    private var restartJob: Job? = null
    private var statsJob: Job? = null
    private var linkJob: Job? = null
    private var linkWatch: LinkWatch? = null
    private var linkPhase = LinkPhase.UP
    private var postedNotice: SessionNotice? = null
    private var postedLanguage: AppLanguage? = null
    private var postedLocaleTag: String? = null
    private var noticeRestore: NoticeRestore? = null
    private var startLogged = false
    private var isForegroundStarted = false

    /** Экран погас: замок берётся заново, пока сервис передний и держит его по настройке. */
    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != Intent.ACTION_SCREEN_OFF) return
            val (enabled, holding) = retakeConditions()
            wakeRetake.onScreenOff(enabled = enabled, holding = holding)
        }
    }

    override fun onCreate() {
        super.onCreate()
        SessionNotification.createChannels(this)
        // Отдельное уведомление о потере соединения снято: обновлённая поверх прежней сборка убирает его строку
        // и каналы.
        EventChannels.dropLinkLost(this)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // «Как в системе»: настройка прежняя, но после смены локали язык ресурсов другой.
        applyLanguage()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Явный запрос отменяет план после смерти: сессию начинает или заканчивает Activity.
        if (intent != null) restartJob?.cancel()

        // Явное отключение до запуска сервиса: foreground не поднимаем, только сбрасываем сессию.
        if (intent?.action == ACTION_DISCONNECT && !isForegroundStarted) {
            setSessionActive(false)
            BackgroundSession.drop()
            Diag.event("service_stop", mapOf("reason" to REASON_DISCONNECT))
            stopSelf()
            return START_NOT_STICKY
        }

        // Перезапуск после смерти процесса приходит без интента.
        if (intent == null) {
            restartAfterDeath()
            return START_STICKY
        }

        startForegroundSession()

        if (intent.action == ACTION_DISCONNECT) {
            stopSession(REASON_DISCONNECT)
            return START_NOT_STICKY
        }
        if (!startLogged) {
            startLogged = true
            val fgsType = selectFgsType(Build.VERSION.SDK_INT)
            Diag.event(
                "service_start",
                mapOf("fgsType" to fgsType.name, "sdkInt" to Build.VERSION.SDK_INT),
            )
        }
        setSessionActive(true)
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        stopSession(REASON_TASK_REMOVED)
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        // Сервис уничтожается и без остановки переднего режима: приёмник снят быть обязан.
        if (screenOffRegistered) {
            unregisterReceiver(screenOffReceiver)
            screenOffRegistered = false
        }
        keepAwake.release()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /**
     * Сервис вернулся после смерти процесса: возвращает страницу или останавливается.
     * План выполняется после возврата из onStartCommand: чтение DataStore блокирует главный поток,
     * а первая инициализация хранилища может ждать его сама — коллектором Activity.
     */
    private fun restartAfterDeath() {
        // Строку уведомления прежнего процесса система снимает: объявленная им потеря читается из хранилища.
        startForegroundSession(kept = linkAnnouncement.announced)
        restartJob = scope.launch {
            val plan = AfterDeathRestore(
                store = store,
                restartsInWindow = {
                    RestartWindow(SharedPreferencesRestartStorage(this@SessionService))
                        .record(SystemClock.elapsedRealtime())
                },
                taskExists = { taskExists() },
            ).plan(pageLed = { WebViewHolder.activityAlive || BackgroundSession.restoring })
            when (plan) {
                is RestartPlan.Load -> {
                    reportRestart(plan.attempt, RestoreDecision.RESTORE)
                    BackgroundSession.restore(this@SessionService, plan.link, plan.attempt)
                }
                is RestartPlan.Leave -> reportRestart(plan.attempt, RestoreDecision.RESTORE)
                is RestartPlan.Stop -> {
                    reportRestart(plan.attempt, plan.decision)
                    stopAfterDeath(plan.decision)
                }
            }
        }
    }

    private fun reportRestart(attempt: Int, decision: RestoreDecision) {
        Diag.event(
            "service_restart",
            mapOf("attempt" to attempt, "decision" to decision.name.lowercase()),
        )
        // Причина прошлой смерти процесса идёт в диагностику только видом завершения.
        ExitProbe.latest(this)?.let { Diag.event("prev_exit", mapOf("kind" to it.kind.name.lowercase())) }
        RestartCounter(SharedPreferencesRestartCountStorage(this)).record(LocalDate.now().toEpochDay())
    }

    private suspend fun stopAfterDeath(decision: RestoreDecision) {
        // Без ссылки или после смахивания сессии больше нет: приложение начнёт её заново.
        if (decision != RestoreDecision.STOP_BACKOFF) store.setSessionActive(false)
        if (decision == RestoreDecision.STOP_TASK_REMOVED) {
            Diag.event("service_stop", mapOf("reason" to REASON_TASK_REMOVED))
        }
        stopForegroundSession()
        stopSelf()
    }

    /**
     * @param kept потеря соединения уже объявлена звуком прежним процессом: строка сразу говорит о ней,
     * нового объявления не будет.
     */
    private fun startForegroundSession(kept: Boolean = false) {
        if (kept) linkPhase = LinkPhase.DOWN
        // В хранилище — текущее значение слежения: явный старт сессии не наследует объявление прежнего процесса.
        linkAnnouncement.announced = if (isForegroundStarted) linkWatch?.announced?.value == true else kept
        startForegroundWithType()
        isForegroundStarted = true
        observeSettings()
        observeStats()
        observeLink(kept)
        applyWakeLock()
        registerScreenOff()
        observeRestore()
    }

    /** Приёмник живёт, пока сервис передний: гашение экрана вне сессии замок не возвращает. */
    private fun registerScreenOff() {
        if (screenOffRegistered) return
        // Приёмник слушает только системную трансляцию: по документации платформы флаг экспорта таким не задаётся.
        registerReceiver(screenOffReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF))
        screenOffRegistered = true
    }

    private fun stopForegroundSession() {
        wakeRetake.cancel()
        if (screenOffRegistered) {
            unregisterReceiver(screenOffReceiver)
            screenOffRegistered = false
        }
        keepAwake.release()
        stopForeground(STOP_FOREGROUND_REMOVE)
        isForegroundStarted = false
        // Возврат смахнутого уведомления живёт, пока сервис передний.
        noticeRestore?.stop()
        noticeRestore = null
        // Слежение за соединением живёт, пока сервис передний; объявленная им потеря забывается.
        linkJob?.cancel()
        linkJob = null
        linkWatch?.close()
        linkWatch = null
        linkPhase = LinkPhase.UP
        linkAnnouncement.announced = false
    }

    private fun startForegroundWithType(silent: Boolean? = null) {
        val id = SessionNotification.NOTIFICATION_ID
        val notice = currentNotice()
        val notification = SessionNotification.build(
            this,
            notice = notice,
            phase = linkPhase,
            silent = silent ?: notice.silent,
        )
        postedNotice = notice
        postedLanguage = currentLanguage()
        postedLocaleTag = currentLocaleTag()
        when (selectFgsType(Build.VERSION.SDK_INT)) {
            FgsType.NONE -> startForeground(id, notification)
            FgsType.DATA_SYNC -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(id, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            }
            FgsType.REMOTE_MESSAGING -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(id, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING)
            }
        }
    }

    /** Числа и список активных чатов уведомления сессии следуют сообщениям шима, пока сервис передний. */
    private fun observeStats() {
        if (statsJob != null) return
        statsJob = scope.launch {
            // Текущие значения уже в уведомлении: обновлять нужно только при изменении.
            combine(SessionStats.state, ChatState.active) { _, _ -> Unit }
                .drop(1)
                .collect { refreshSession(SessionStats.state.value) }
        }
    }

    /** [alert] — публикация со звуком: объявленная потеря и восстановление; прочие обновления беззвучны. */
    private fun refreshSession(numbers: SessionNumbers, alert: Boolean = false) {
        if (isForegroundStarted) {
            SessionNotification.refresh(
                this@SessionService,
                numbers,
                postedNotice ?: SessionNotice.QUIET,
                linkPhase,
                restore = restoreEnabled(),
                alert = alert,
            )
        }
    }

    /**
     * Соединение страницы: фаза ведёт текст уведомления сессии, объявленная потеря и восстановление — его звук.
     *
     * @param kept потеря уже объявлена прежним процессом.
     */
    private fun observeLink(kept: Boolean) {
        if (linkJob != null) return
        if (kept) Diag.event("link_alert", mapOf("on" to 1, "kept" to 1))
        val watch = LinkWatch(
            scope,
            SessionLink.state,
            AppVisibility.active,
            alerted = kept,
            onAlert = ::onLinkAlert,
        )
        linkWatch = watch
        linkJob = scope.launch {
            launch {
                watch.phase.collect { phase ->
                    if (phase == linkPhase) return@collect
                    linkPhase = phase
                    refreshSession(SessionStats.state.value)
                }
            }
            launch {
                // Текущее значение уже в хранилище: записывать нужно только при изменении.
                watch.announced.drop(1).collect { linkAnnouncement.announced = it }
            }
        }
    }

    private fun onLinkAlert(alert: LinkAlert) {
        when (alert) {
            LinkAlert.LOST -> Diag.event("link_alert", mapOf("on" to 1))
            LinkAlert.RESTORED -> Diag.event("link_restored", emptyMap())
        }
        refreshSession(SessionStats.state.value, alert = true)
    }

    /** Вид уведомления сессии: настройка либо её значение по умолчанию, пока хранилище не прочитано. */
    private fun currentNotice(): SessionNotice =
        SessionSettings.current?.sessionNotice ?: AppSettings().sessionNotice

    /** Язык уведомления сессии: настройка либо язык системы, пока хранилище не прочитано. */
    private fun currentLanguage(): AppLanguage =
        SessionSettings.current?.appLanguage ?: AppSettings().appLanguage

    /** Эффективный язык уведомления сессии: явный выбор либо язык системы. */
    private fun currentLocaleTag(): String =
        appLocaleTag(currentLanguage(), resources.configuration.locales.toLanguageTags().split(","))

    /** Смена языка при живом сервисе обновляет имена каналов и текст уведомления сессии. */
    private fun applyLanguage() {
        val language = currentLanguage()
        val localeTag = currentLocaleTag()
        if (language == postedLanguage && localeTag == postedLocaleTag) return
        postedLanguage = language
        postedLocaleTag = localeTag
        if (isForegroundStarted) {
            SessionNotification.createChannels(this)
            EventChannels.renameChannels(
                this,
                (SessionSettings.current ?: AppSettings()).notificationSoundUri,
            )
            refreshSession(SessionStats.state.value)
        }
    }

    /** Возврат смахнутого уведомления сессии: проверки идут, пока сервис передний и настройка включена. */
    private fun observeRestore() {
        if (noticeRestore != null) return
        val power = getSystemService(PowerManager::class.java)
        noticeRestore = NoticeRestore(
            scope,
            isShown = { SessionNotification.isShown(this) },
            restore = {
                val restored = SessionNotification.restore(
                    this,
                    SessionStats.state.value,
                    postedNotice ?: SessionNotice.QUIET,
                    linkPhase,
                )
                if (restored) Diag.event("notice_restored", emptyMap())
            },
            isInteractive = { power?.isInteractive == true },
        ).also { if (restoreEnabled()) it.start() }
    }

    /** Настройка включена — проверки начинаются (экран сверяется сразу); выключена — снимаются. */
    private fun applyRestore() {
        val restorer = noticeRestore ?: return
        if (restoreEnabled()) restorer.start() else restorer.stop()
    }

    private fun restoreEnabled(): Boolean =
        (SessionSettings.current ?: AppSettings()).restoreSessionNotice

    /** Смена вида уведомления при живом сервисе показывает уведомление заново, с каналом нового вида. */
    private fun applyNotice() {
        val notice = currentNotice()
        if (isForegroundStarted && notice != postedNotice) {
            // Смахнутая строка при включённом возврате не звучит: публикация после смахивания считается новой.
            val silent = sessionNotificationSilent(
                notice = notice,
                restore = restoreEnabled(),
                shown = SessionNotification.isShown(this),
            )
            startForegroundWithType(silent = silent)
        }
    }

    /** Условия повторного захвата по текущим настройкам: включённая настройка и замок, который должен держаться. */
    private fun retakeConditions(): Pair<Boolean, Boolean> {
        val settings = SessionSettings.current ?: AppSettings()
        return settings.retakeWakeLock to shouldHoldWakeLock(isForegroundStarted, settings.keepConnectionAwake)
    }

    /** Замок следует настройке, пока сервис передний. */
    private fun applyWakeLock() {
        val setting = SessionSettings.current?.keepConnectionAwake ?: AppSettings().keepConnectionAwake
        keepAwake.apply(shouldHoldWakeLock(isForegroundStarted, setting))
    }

    private fun observeSettings() {
        if (settingsJob != null) return
        SessionSettings.start(this)
        settingsJob = scope.launch {
            SessionSettings.state.collect {
                applyWakeLock()
                retakeConditions().let { (enabled, holding) -> wakeRetake.onSettings(enabled, holding) }
                applyNotice()
                applyLanguage()
                applyRestore()
            }
        }
    }

    /** Задача приложения в недавних: смахнутая задача означает отключение сессии. */
    private fun taskExists(): Boolean =
        getSystemService(ActivityManager::class.java)?.appTasks?.isNotEmpty() == true

    private fun stopSession(reason: String) {
        // Синхронно: запись не должна потеряться при stopSelf.
        runBlocking(Dispatchers.IO) { store.setSessionActive(false) }
        BackgroundSession.drop()
        stopForegroundSession()
        Diag.event("service_stop", mapOf("reason" to reason))
        stopSelf()
    }

    private fun setSessionActive(active: Boolean) {
        runBlocking(Dispatchers.IO) { store.setSessionActive(active) }
    }

    companion object {
        const val ACTION_START = "ru.obutrimov.zcodeagent.action.START"
        const val ACTION_DISCONNECT = "ru.obutrimov.zcodeagent.action.DISCONNECT"

        private const val REASON_DISCONNECT = "disconnect"
        private const val REASON_TASK_REMOVED = "task_removed"
    }
}
