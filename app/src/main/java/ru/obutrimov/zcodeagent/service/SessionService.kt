package ru.obutrimov.zcodeagent.service

import android.app.ActivityManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.time.LocalDate
import ru.obutrimov.zcodeagent.diag.Diag
import ru.obutrimov.zcodeagent.notify.AppVisibility
import ru.obutrimov.zcodeagent.notify.EventNotifier
import ru.obutrimov.zcodeagent.notify.LinkAlertTracker
import ru.obutrimov.zcodeagent.notify.LinkWatch
import ru.obutrimov.zcodeagent.notify.LinkPhase
import ru.obutrimov.zcodeagent.notify.SessionLink
import ru.obutrimov.zcodeagent.notify.SessionNumbers
import ru.obutrimov.zcodeagent.notify.SessionNotification
import ru.obutrimov.zcodeagent.notify.SessionStats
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
import ru.obutrimov.zcodeagent.settings.AppSettings
import ru.obutrimov.zcodeagent.settings.SessionNotice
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
    private var screenOffRegistered = false
    private var settingsJob: Job? = null
    private var restartJob: Job? = null
    private var statsJob: Job? = null
    private var linkJob: Job? = null
    private var linkWatch: LinkWatch? = null
    private var linkAlerts: LinkAlertTracker? = null
    private var linkPhase = LinkPhase.UP
    private var postedNotice: SessionNotice? = null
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
        startForegroundSession()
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

    private fun startForegroundSession() {
        startForegroundWithType()
        isForegroundStarted = true
        observeSettings()
        observeStats()
        observeLink()
        applyWakeLock()
        registerScreenOff()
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
        // Слежение за соединением и его уведомление живут, пока сервис передний.
        linkJob?.cancel()
        linkJob = null
        linkWatch?.close()
        linkWatch = null
        linkPhase = LinkPhase.UP
        linkAlerts?.clear()
        linkAlerts = null
    }

    private fun startForegroundWithType() {
        val id = SessionNotification.NOTIFICATION_ID
        val notice = currentNotice()
        val notification = SessionNotification.build(this, notice = notice, phase = linkPhase)
        postedNotice = notice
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

    /** Числа уведомления сессии следуют сообщениям шима, пока сервис передний. */
    private fun observeStats() {
        if (statsJob != null) return
        statsJob = scope.launch {
            // Текущее значение уже в уведомлении: обновлять нужно только при изменении.
            SessionStats.state.drop(1).collect { numbers ->
                refreshSession(numbers)
            }
        }
    }

    private fun refreshSession(numbers: SessionNumbers) {
        if (isForegroundStarted) {
            SessionNotification.refresh(this@SessionService, numbers, postedNotice ?: SessionNotice.QUIET, linkPhase)
        }
    }

    /** Соединение страницы: текст уведомления сессии и отдельное уведомление о потере в фоне. */
    private fun observeLink() {
        if (linkJob != null) return
        // Уведомление, пережившее смерть процесса, считается показанным: нового показа и звука не будет.
        val notifier = EventNotifier.shared(this)
        val kept = notifier.isLinkLostShown()
        if (kept) Diag.event("link_alert", mapOf("on" to 1, "kept" to 1))
        val alerts = LinkAlertTracker(
            alerted = kept,
            isShown = notifier::isLinkLostShown,
            publish = notifier::showLinkLost,
            cancel = notifier::cancelLinkLost,
            diag = Diag::event,
        )
        linkAlerts = alerts
        val watch = LinkWatch(
            scope,
            SessionLink.state,
            AppVisibility.active,
            alerted = kept,
            onAlert = alerts::onSignal,
        )
        linkWatch = watch
        linkJob = scope.launch {
            // Состояние на старте не меняет уведомление: обновлять нужно только при изменении.
            watch.phase.collect { phase ->
                if (phase == linkPhase) return@collect
                linkPhase = phase
                refreshSession(SessionStats.state.value)
            }
        }
    }

    /** Вид уведомления сессии: настройка либо её значение по умолчанию, пока хранилище не прочитано. */
    private fun currentNotice(): SessionNotice =
        SessionSettings.current?.sessionNotice ?: AppSettings().sessionNotice

    /** Смена вида уведомления при живом сервисе показывает уведомление заново, с каналом нового вида. */
    private fun applyNotice() {
        val notice = currentNotice()
        if (isForegroundStarted && notice != postedNotice) startForegroundWithType()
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
