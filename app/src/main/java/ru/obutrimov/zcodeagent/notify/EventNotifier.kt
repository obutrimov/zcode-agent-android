package ru.obutrimov.zcodeagent.notify

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import ru.obutrimov.zcodeagent.MainActivity
import ru.obutrimov.zcodeagent.R
import ru.obutrimov.zcodeagent.diag.Diag
import ru.obutrimov.zcodeagent.settings.AppSettings
import ru.obutrimov.zcodeagent.settings.SessionSettings

/** Показывает нативные уведомления по событиям страницы и о потере соединения. Все вызовы — на главном потоке. */
class EventNotifier(
    context: Context,
    private val visibility: AppVisibility = AppVisibility,
    private val settings: () -> AppSettings,
    private val nowMs: () -> Long,
    private val dedup: DedupGate = DedupMemory.gate,
) {

    private val appContext: Context = context.applicationContext
    private var nextId = FIRST_ID

    fun handle(input: IncomingNotification) {
        // Тип считается один раз: он нужен строке диагностики до решения и самому решению.
        val kind = classifyNotification(input.id, input.title)
        Diag.event("notify_in", mapOf("kind" to kind.name, "open" to input.originOpen))

        val decision = NotificationRules.decide(kind, input, settings(), visibility.isActive, dedup, nowMs())
        when (decision) {
            is NotificationDecision.Show -> show(decision.kind, decision.taskTitle, input)
            is NotificationDecision.Drop -> drop(decision.reason.name)
        }
    }

    /** Незнакомый тип показывается общим заголовком: заголовок страницы уходит в текст. */
    private fun show(kind: NotificationKind, taskTitle: String?, input: IncomingNotification) {
        val attention = kind == NotificationKind.ATTENTION
        val title = if (attention) appContext.getString(R.string.notification_attention_title) else input.title
        val text = if (attention) attentionBody(input.title, input.body) else input.body
        val id = takeId()

        val intent = Intent(appContext, MainActivity::class.java)
            .setAction(ACTION_OPEN_EVENT)
            .putExtra(EXTRA_KIND, kind.name)
        if (taskTitle != null) intent.putExtra(EXTRA_TASK_TITLE, taskTitle)

        // Канал под выбранный звук; недостающие каналы создаются на месте.
        val sound = settings().notificationSoundUri
        EventChannels.ensureChannels(appContext, sound)
        val notification = NotificationCompat.Builder(appContext, EventChannels.channelIdOf(kind, sound))
            .setSmallIcon(R.drawable.ic_stat_session)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(contentIntent(id, intent))
            .build()

        if (post(id, notification, EventChannels.channelIdOf(kind, sound))) {
            Diag.event("notify_shown", mapOf("kind" to kind.name))
        } else {
            drop(REASON_DISABLED)
        }
    }

    /** Код запроса совпадает с id уведомления: у каждого события свой интент, дополнения в нём обновляются. */
    private fun contentIntent(id: Int, intent: Intent): PendingIntent =
        PendingIntent.getActivity(
            appContext,
            id,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    /** Показ уведомления; false — уведомления отключены, разрешение не выдано или канал события выключен. */
    private fun post(id: Int, notification: Notification, channelId: String): Boolean {
        val manager = appContext.getSystemService(NotificationManager::class.java) ?: return false
        val channel = manager.getNotificationChannel(channelId)
        if (notificationsBlocked(manager.areNotificationsEnabled(), channel?.importance)) return false

        // Проверка разрешения оставлена инлайн вокруг notify: линт MissingPermission
        // признаёт только проверку, стоящую лексически вокруг вызова.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            manager.notify(id, notification)
            return true
        }
        return false
    }

    /**
     * Уведомление о потерянном соединении: отдельный идентификатор, нажатие открывает приложение.
     * [check] — текст проверки вместо потери; звук только при появлении уведомления, обновления беззвучны.
     * false — уведомление не показано: отключено системой или канал выключен.
     */
    fun showLinkLost(check: Boolean = false): Boolean {
        val sound = settings().notificationSoundUri
        val channel = EventChannels.channelIdOf(NotificationKind.LINK_LOST, sound)
        EventChannels.ensureChannels(appContext, sound)
        val title = appContext.getString(
            if (check) R.string.notification_link_check_title else R.string.notification_link_lost_title,
        )
        val text = appContext.getString(
            if (check) R.string.notification_link_check_text else R.string.notification_link_lost_text,
        )
        val notification = NotificationCompat.Builder(appContext, channel)
            .setSmallIcon(R.drawable.ic_stat_session)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(contentIntent(LINK_LOST_ID, Intent(appContext, MainActivity::class.java)))
            .build()

        if (post(LINK_LOST_ID, notification, channel)) {
            Diag.event("notify_shown", mapOf("kind" to NotificationKind.LINK_LOST.name))
            return true
        }
        drop(REASON_DISABLED)
        return false
    }

    /** Уведомление о потере на экране — в том числе показанное процессом, которого уже нет. */
    fun isLinkLostShown(): Boolean =
        appContext.getSystemService(NotificationManager::class.java)?.activeNotifications
            ?.any { it.id == LINK_LOST_ID } == true

    /** Снимает уведомление о потере: соединение вернулось или приложение открыто. */
    fun cancelLinkLost() {
        appContext.getSystemService(NotificationManager::class.java)?.cancel(LINK_LOST_ID)
    }

    private fun drop(reason: String) {
        Diag.event("notify_dropped", mapOf("reason" to reason))
    }

    /** Id от 2000 с оборотом: не пересекается с уведомлением сессии (1001) и о потере соединения (1002). */
    private fun takeId(): Int {
        val id = nextId
        nextId = if (nextId >= LAST_ID) FIRST_ID else nextId + 1
        return id
    }

    companion object {
        const val ACTION_OPEN_EVENT = "ru.obutrimov.zcodeagent.action.OPEN_EVENT"
        const val EXTRA_KIND = "kind"
        const val EXTRA_TASK_TITLE = "task_title"

        private const val FIRST_ID = 2000
        private const val LAST_ID = 2999
        private const val LINK_LOST_ID = 1002
        private const val REASON_DISABLED = "disabled"

        private var sharedNotifier: EventNotifier? = null

        /** Один показывающий на процесс: им пользуются Activity и восстановление без неё. */
        fun shared(context: Context): EventNotifier =
            sharedNotifier ?: EventNotifier(
                context.applicationContext,
                settings = { SessionSettings.current ?: AppSettings() },
                nowMs = { SystemClock.elapsedRealtime() },
            ).also { sharedNotifier = it }
    }
}
