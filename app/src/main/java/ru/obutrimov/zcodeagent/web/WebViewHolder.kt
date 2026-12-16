package ru.obutrimov.zcodeagent.web

import android.annotation.SuppressLint
import android.content.Context
import android.content.MutableContextWrapper
import android.os.SystemClock
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import ru.obutrimov.zcodeagent.bridge.BridgeProtocol
import ru.obutrimov.zcodeagent.bridge.ZcodeBridge
import ru.obutrimov.zcodeagent.chat.ChatOrder
import ru.obutrimov.zcodeagent.chat.ChatState
import ru.obutrimov.zcodeagent.chat.sessionId
import ru.obutrimov.zcodeagent.diag.Diag
import ru.obutrimov.zcodeagent.icons.PageIcons
import ru.obutrimov.zcodeagent.notify.EventNotifier
import ru.obutrimov.zcodeagent.notify.SessionLink
import ru.obutrimov.zcodeagent.notify.SessionStats
import ru.obutrimov.zcodeagent.session.SessionTeardown

/**
 * Единственный экземпляр WebView уровня процесса. Он переживает Activity: пока сессия активна,
 * страница остаётся процессу и без окна — сервис возвращает её после смерти процесса.
 * Контекст — обёртка над контекстом приложения; базой она подменяется на контекст Activity
 * только на время подключения к её контейнеру, чтобы WebView не держал уничтоженную Activity.
 * Настройки применяются только при создании.
 */
@SuppressLint("StaticFieldLeak")
object WebViewHolder {

    private const val CRASH_WINDOW_MS = 60_000L
    private const val MAX_RECOVERIES = 2

    private var instance: WebView? = null
    private var appContext: Context? = null
    private var host: FrameLayout? = null
    private var activities = 0
    private var crashCount = 0
    private var lastCrashAt = 0L

    /** true — WebView подключён к контейнеру живой Activity. */
    val hosted: Boolean
        get() = host != null

    /** true — в процессе жива Activity: страница у неё, сервис её не грузит. */
    val activityAlive: Boolean
        get() = activities > 0

    fun activityCreated() {
        activities += 1
    }

    fun activityDestroyed() {
        activities = (activities - 1).coerceAtLeast(0)
    }

    fun obtain(context: Context): WebView =
        instance ?: create(context.applicationContext).also { instance = it }

    fun peek(): WebView? = instance

    /** Применяет масштабирование щипком к единственному экземпляру, если он создан. */
    fun setPinchZoom(enabled: Boolean) {
        instance?.let { applyCommonSettings(it, enabled) }
    }

    /**
     * Подключает WebView к контейнеру Activity. WebView не может быть прямым ребёнком фабрики Compose —
     * тогда layout viewport для CSS получает высоту 0 и 100vh/dvh на странице равны нулю.
     * Обёртка FrameLayout с MATCH_PARENT-ребёнком восстанавливает высоту layout viewport.
     */
    fun attachTo(frame: FrameLayout, context: Context) {
        val view = obtain(context)
        host = frame
        (view.context as? MutableContextWrapper)?.baseContext = context
        if (view.parent !== frame) {
            (view.parent as? ViewGroup)?.removeView(view)
            frame.addView(
                view,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
        }
    }

    /** Отключает WebView от контейнера Activity; экземпляр остаётся процессу. */
    fun detach() {
        val view = instance ?: return
        (view.parent as? ViewGroup)?.removeView(view)
        host = null
        val base = appContext ?: return
        (view.context as? MutableContextWrapper)?.baseContext = base
    }

    /**
     * Уничтожает экземпляр — только когда сессия закончилась. Счётчик гибелей рендерера
     * не сбрасывается: он должен пережить recreate(), иначе защита от цикла падений не работает.
     */
    fun discard() {
        // Экземпляр уничтожается вместе с сессией: чаты прежнего подключения больше не открываются,
        // числа и состояние соединения прошлой сессии не попадают в уведомление новой, значки новая страница
        // присылает свои.
        SessionTeardown.holders(appContext)
        val view = instance
        instance = null
        host = null
        (view?.parent as? ViewGroup)?.removeView(view)
        // destroy() допустим только после отвязки от иерархии View.
        view?.destroy()
    }

    /**
     * Фиксирует гибель рендерера. Если с предыдущей гибели прошло больше 60 с,
     * счётчик обнуляется: серия считается новой.
     */
    fun recordRendererGone(): Int {
        val now = SystemClock.elapsedRealtime()
        if (now - lastCrashAt > CRASH_WINDOW_MS) crashCount = 0
        lastCrashAt = now
        crashCount += 1
        return crashCount
    }

    /** true, пока попыток восстановления не больше [MAX_RECOVERIES]. */
    val shouldRecover: Boolean
        get() = crashCount <= MAX_RECOVERIES

    /** Сброс при принятой загрузке и по «Повторить» после Error(RENDERER_CRASH). */
    fun resetCrashCounter() {
        crashCount = 0
        lastCrashAt = 0L
    }

    private fun create(context: Context): WebView {
        appContext = context
        val view = createConfiguredWebView(MutableContextWrapper(context))
        // Мост подключается один раз на экземпляр: повторное подключение дало бы два слушателя.
        val attached = ZcodeBridge.attach(
            view,
            onMessage = EventNotifier.shared(context)::handle,
            onWsState = { value -> Diag.event("ws_state", mapOf("state" to value)) },
            onCounter = { name, fields ->
                val (event, eventFields) = BridgeProtocol.counterEvent(name, fields)
                Diag.event(event, eventFields)
                // Начало переноса артефакта: прежний файл убирается до чтения; счётчик artifact_fail с причиной
                // даёт событие открытия (сам счётчик остаётся в bridge_counter).
                if (name == "artifact_fetch") appContext?.let { ArtifactOpener.clear(it) }
                BridgeProtocol.artifactFailureReason(name, fields)?.let { reason ->
                    Diag.event("artifact_open_failed", mapOf("reason" to reason))
                }
            },
            onChat = { message -> ChatState.onChat(message.open, message.chat) },
            onTitle = { message ->
                ChatState.onTitle(message.key, message.from, message.id, message.title, message.project)
            },
            onStats = { message ->
                SessionStats.onStats(message.active, message.attention)
                Diag.event("session_stats", mapOf("active" to message.active, "attention" to message.attention))
            },
            onLink = { on, state ->
                SessionLink.onLink(on)
                // Точное состояние транспорта — только когда шим его прислал.
                Diag.event(
                    "link_state",
                    buildMap<String, Any> {
                        put("on", if (on) 1 else 0)
                        state?.let { put("state", it) }
                    },
                )
            },
            onIcon = { message ->
                val nodes = message.nodes
                if (nodes != null) PageIcons.onIcon(message.name, nodes)
                message.color?.let { PageIcons.onColor(message.name, it) }
            },
            onFailure = { reason ->
                PageFailure.onFailure(reason)
                Diag.event("page_failure", mapOf("reason" to (reason ?: "none")))
            },
            onStatuses = { message -> ChatState.onStatuses(message.items) },
            onRefs = { ChatState.onRefs(it.items) },
            onStyle = { message -> PageStyleState.onStyle(message) },
            onProjects = { message -> ChatState.onProjects(message.items) },
            onApproved = { message ->
                val text = approvedNoticeText(context, message.action, message.title, message.project)
                if (text.isNotEmpty()) ApprovedNoticeState.show(text)
            },
            onApproving = { message -> ApprovingGateState.onApproving(message) },
            onOrder = { message ->
                // Ранги относятся к текущему списку слежения: чужие идентификаторы держатель не запоминает.
                val known = ChatState.watched.value.mapNotNullTo(HashSet()) { it.sessionId() }
                ChatOrder.onOrder(message.items, known)
            },
            onArtifactStart = { appContext?.let { ArtifactOpener.clear(it) } },
            onArtifact = { artifact ->
                appContext?.let { ArtifactOpener.open(it, artifact) }
            },
            onArtifactFailed = { reason ->
                appContext?.let { ArtifactOpener.clear(it) }
                Diag.event("artifact_open_failed", mapOf("reason" to reason))
            },
        )
        Diag.event("bridge_attached", mapOf("ok" to attached))
        return view
    }
}
