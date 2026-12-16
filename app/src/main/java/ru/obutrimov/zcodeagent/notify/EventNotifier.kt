package ru.obutrimov.zcodeagent.notify

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import ru.obutrimov.zcodeagent.MainActivity
import ru.obutrimov.zcodeagent.R
import ru.obutrimov.zcodeagent.chat.ChatRef
import ru.obutrimov.zcodeagent.diag.Diag
import ru.obutrimov.zcodeagent.settings.AppLanguage
import ru.obutrimov.zcodeagent.settings.AppSettings
import ru.obutrimov.zcodeagent.settings.SessionSettings
import ru.obutrimov.zcodeagent.web.localizedContext

/**
 * Показывает нативные уведомления по событиям страницы. Событие чата показывается с тегом — связью с чатом
 * (NoticeKey): по ней уведомления чата снимаются открытием чата (clearFor) и объединяются с непрочитанными того
 * же чата и типа. Все вызовы — на главном потоке.
 */
class EventNotifier(
    context: Context,
    private val visibility: AppVisibility = AppVisibility,
    private val settings: () -> AppSettings,
    private val nowMs: () -> Long,
    private val dedup: DedupGate = DedupMemory.gate,
) {

    private val appContext: Context = context.applicationContext
    private var nextId = FIRST_NOTICE_ID

    /** Тексты уведомления — на языке приложения; до чтения хранилища — на языке системы. */
    private fun localized(): Context =
        localizedContext(appContext, SessionSettings.current?.appLanguage ?: AppLanguage.SYSTEM)

    init {
        // Таблицы заголовков страницы читаются из ресурсов один раз — вместе с показывающим уведомления.
        NotificationTitles.install { id -> appContext.resources.getStringArray(id) }
    }

    init {
        // Номер выше наибольшего из показанных: непрочитанные уведомления погибшего процесса остаются в шторке, и
        // первое событие нового процесса не должно заменять уведомление с тем же номером.
        nextId = firstNoticeId(shownNotices().map { it.id })
    }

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
        val title = when {
            attention -> localized().getString(R.string.notification_attention_title)
            // «Задача завершена» при живой фоновой работе — новое сообщение в чате: ход окончен, работа идёт.
            isChatMessage(kind, input.backgroundWork) -> localized().getString(R.string.notification_message_title)
            else -> input.title
        }
        // Текст завершения и ошибки — название чата, без названия — текст страницы; вопрос не меняется (7.43).
        val text = if (attention) attentionBody(input.title, input.body)
            else eventText(kind, taskTitle, input.body)
        // Тип — как его видит пользователь: ключ переводов, без него заголовок; «Задача завершена» и «Новое
        // сообщение в чате» — разные типы.
        val type = mergeType(kind, input.id, input.title, input.backgroundWork)
        val key = NoticeKey.of(input.sessionId, taskTitle)
        val slot = noticeSlot(settings().mergeChatNotices, key, type, ::shownNotices, ::takeId)
        val id = slot.id
        val shownText = countedText(text, slot.count)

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
            // Свёрнутое уведомление показывает первую строку текста — название чата у вопроса; развёрнутое
            // (ниже, BigTextStyle) — весь текст: запрос и число событий не обрезаются.
            .setContentText(collapsedLine(shownText))
            .setStyle(NotificationCompat.BigTextStyle().bigText(shownText))
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(contentIntent(id, intent))
            .addExtras(
                Bundle().apply {
                    putString(EXTRA_NOTICE_TYPE, type)
                    putInt(EXTRA_NOTICE_COUNT, slot.count)
                },
            )
            .build()

        if (post(id, notification, EventChannels.channelIdOf(kind, sound), key?.tag())) {
            Diag.event("notify_shown", mapOf("kind" to kind.name))
            // Число событий после объединения — без названия чата и текста уведомления.
            if (slot.count > 1) Diag.event("notify_merged", mapOf("n" to slot.count))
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

    /**
     * Показ уведомления; false — уведомления отключены, разрешение не выдано или канал события выключен.
     * [tag] — связь уведомления с чатом: с ней уведомление снимается открытием чата и объединяется.
     */
    private fun post(id: Int, notification: Notification, channelId: String, tag: String? = null): Boolean {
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
            if (tag != null) manager.notify(tag, id, notification) else manager.notify(id, notification)
            return true
        }
        return false
    }

    /**
     * Снимает уведомления о событиях чата [ref]: связь читается по тегу показанного уведомления, поэтому переживает
     * гибель процесса. Только при включённой настройке; в diag — одно число снятых и только когда снято хотя бы
     * одно. Уведомление сессии и без связи с чатом остаются.
     */
    fun clearFor(ref: ChatRef?) {
        if (!settings().clearNoticesOnOpen || ref == null) return
        val manager = appContext.getSystemService(NotificationManager::class.java) ?: return
        val linked = manager.activeNotifications.filter { linkedTo(it, ref) }
        linked.forEach { manager.cancel(it.tag, it.id) }
        if (linked.isNotEmpty()) Diag.event("notify_cleared", mapOf("n" to linked.size))
    }

    private fun linkedTo(notice: StatusBarNotification, ref: ChatRef): Boolean =
        notice.id in FIRST_NOTICE_ID..LAST_NOTICE_ID && NoticeKey.fromTag(notice.tag)?.matches(ref) == true

    /** Показанные уведомления событий: ключ связи по тегу, тип и число событий из extras уведомления. */
    private fun shownNotices(): List<ShownNotice> =
        appContext.getSystemService(NotificationManager::class.java)?.activeNotifications
            ?.filter { it.id in FIRST_NOTICE_ID..LAST_NOTICE_ID }
            ?.map { notice ->
                val extras = notice.notification.extras
                ShownNotice(
                    NoticeKey.fromTag(notice.tag),
                    notice.id,
                    extras.getString(EXTRA_NOTICE_TYPE) ?: "",
                    extras.getInt(EXTRA_NOTICE_COUNT, 1),
                )
            }
            ?: emptyList()

    /** Текст объединённого уведомления: число событий сверх первого дописывается к тексту последнего события. */
    private fun countedText(text: String, count: Int): String =
        if (count <= 1) text else "$text · ${localized().getString(R.string.notification_more_events, count - 1)}"

    private fun drop(reason: String) {
        Diag.event("notify_dropped", mapOf("reason" to reason))
    }

    /** Id от 2000 с оборотом: не пересекается с уведомлением сессии (1001). */
    private fun takeId(): Int {
        val id = nextId
        nextId = if (nextId >= LAST_NOTICE_ID) FIRST_NOTICE_ID else nextId + 1
        return id
    }

    companion object {
        const val ACTION_OPEN_EVENT = "ru.obutrimov.zcodeagent.action.OPEN_EVENT"
        const val EXTRA_KIND = "kind"
        const val EXTRA_TASK_TITLE = "task_title"

        private const val EXTRA_NOTICE_TYPE = "zcode.notice_type"
        private const val EXTRA_NOTICE_COUNT = "zcode.notice_count"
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
