package ru.obutrimov.zcodeagent.notify

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.view.View
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import ru.obutrimov.zcodeagent.MainActivity
import ru.obutrimov.zcodeagent.R
import ru.obutrimov.zcodeagent.chat.ActiveChat
import ru.obutrimov.zcodeagent.chat.ChatState
import ru.obutrimov.zcodeagent.chat.StatusKind
import ru.obutrimov.zcodeagent.icons.PageAssets
import ru.obutrimov.zcodeagent.icons.PageIcons
import ru.obutrimov.zcodeagent.service.SessionService
import ru.obutrimov.zcodeagent.settings.AppLanguage
import ru.obutrimov.zcodeagent.settings.BackgroundIcon
import ru.obutrimov.zcodeagent.settings.SessionNotice
import ru.obutrimov.zcodeagent.settings.SessionSettings
import ru.obutrimov.zcodeagent.web.PageStyleState
import ru.obutrimov.zcodeagent.web.localizedContext

/** Чистое описание канала уведомления сессии: id, важность и признаки звука, вибрации и бейджа. */
data class SessionChannelSpec(
    val id: String,
    val importance: Int,
    val sound: Boolean,
    val vibration: Boolean,
    val badge: Boolean,
)

/** Чистое описание показа уведомления сессии: канал и приоритет. */
data class SessionNotificationSpec(
    val channel: SessionChannelSpec,
    val priority: Int,
)

/**
 * Описание канала и приоритета для вида [notice] без Android API — ради JVM-тестов.
 * «Тихое» — обычная важность без звука, вибрации и бейджа: секция Alerting, но без heads-up;
 * приоритет PRIORITY_MAX ставит строку сессии выше событий той же важности.
 */
fun sessionNotificationSpec(notice: SessionNotice): SessionNotificationSpec {
    val channel = when (notice) {
        SessionNotice.QUIET -> SessionChannelSpec(
            id = notice.channelId,
            importance = NotificationManager.IMPORTANCE_DEFAULT,
            sound = false,
            vibration = false,
            badge = false,
        )
        SessionNotice.REGULAR -> SessionChannelSpec(
            id = notice.channelId,
            importance = NotificationManager.IMPORTANCE_DEFAULT,
            sound = true,
            vibration = false,
            badge = true,
        )
        SessionNotice.NONE -> SessionChannelSpec(
            id = notice.channelId,
            importance = NotificationManager.IMPORTANCE_MIN,
            sound = false,
            vibration = false,
            badge = false,
        )
    }
    return SessionNotificationSpec(channel, priority = NotificationCompat.PRIORITY_MAX)
}

/**
 * Беззвучность публикации уведомления сессии: тихий вид молчит всегда, а при включённом возврате беззвучна
 * публикация, за которой уведомления нет на экране, — иначе «Обычное» звучало бы при смене вида после смахивания.
 */
fun sessionNotificationSilent(notice: SessionNotice, restore: Boolean, shown: Boolean): Boolean =
    notice.silent || (restore && !shown)

/**
 * Каналы и постоянное уведомление активной сессии. Вид уведомления задаёт настройка «Уведомление о сессии»:
 * у каждого значения свой канал, поэтому смена значения при живом сервисе — показ уведомления с другим каналом.
 * Без соединения страницы уведомление говорит об этом вместо чисел; объявленные звуком потеря и
 * восстановление публикуются без `setOnlyAlertOnce`.
 */
object SessionNotification {

    const val NOTIFICATION_ID = 1001

    private const val REQUEST_CONTENT = 1
    private const val REQUEST_DISCONNECT = 2

    /** Прежний id тихого канала: его важность LOW могла остаться у пользователя — канал удаляется. */
    private const val LEGACY_QUIET_CHANNEL_ID = "session_active"

    /** Тексты уведомления — на языке приложения; до чтения хранилища — на языке системы. */
    private fun localized(context: Context): Context =
        localizedContext(context, SessionSettings.current?.appLanguage ?: AppLanguage.SYSTEM)

    /**
     * Каналы трёх видов уведомления сессии; тихий и «без уведомления» — без звука, вибрации и бейджа.
     * Важность созданного канала принадлежит пользователю, поэтому «Тихое» получило новый id:
     * прежний `session_active` с LOW удаляется до первого показа.
     */
    fun createChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (LEGACY_QUIET_CHANNEL_ID != SessionNotice.QUIET.channelId) {
            manager.deleteNotificationChannel(LEGACY_QUIET_CHANNEL_ID)
        }
        val localized = localized(context)
        val channels = SessionNotice.entries.map { notice ->
            val spec = sessionNotificationSpec(notice).channel
            NotificationChannel(spec.id, localized.getString(notice.titleRes), spec.importance).apply {
                if (!spec.sound) setSound(null, null)
                enableVibration(spec.vibration)
                setShowBadge(spec.badge)
            }
        }
        manager.createNotificationChannels(channels)
    }

    /**
     * Уведомление с числами [numbers] и видом [notice]; при потере и проверке соединения ([phase]) — предупреждение
     * вместо чисел, при восстановлении — числа под заголовком о восстановлении, без чисел — подсказка вернуться в
     * чат. Развёрнутый вид — строка чисел и строки чатов по проектам из списка активных чатов (`SessionRows`);
     * при потере и проверке — прежний текст фазы.
     * [alert] — публикация со звуком: платформа не озвучивает обновление показанного уведомления с
     * `setOnlyAlertOnce` и озвучивает без него. Звучит только канал вида «Обычное».
     */
    fun build(
        context: Context,
        numbers: SessionNumbers = SessionStats.state.value,
        notice: SessionNotice = SessionNotice.QUIET,
        phase: LinkPhase = LinkPhase.UP,
        // Смахнутое уведомление возвращается беззвучно: иначе «Обычное» звучало бы при каждом возврате.
        silent: Boolean = notice.silent,
        alert: Boolean = false,
    ): Notification {
        val text = localized(context)
        val stats = statsText(
            active = numbers.active,
            attention = numbers.attention,
            activeLabel = { count ->
                text.resources.getQuantityString(R.plurals.notification_session_active, count, count)
            },
            attentionLabel = { count ->
                text.resources.getQuantityString(R.plurals.notification_session_attention, count, count)
            },
            shortActiveLabel = { count ->
                text.resources.getQuantityString(R.plurals.notification_session_active_short, count, count)
            },
        )
        val downText = text.getString(R.string.notification_session_link_down)
        val checkText = text.getString(R.string.notification_session_link_check)
        val hint = text.getString(R.string.notification_session_text)
        // Развёрнутый вид — строки чатов, когда есть числа; при потере и проверке — прежний текст фазы.
        val rows = if (phase == LinkPhase.UP || phase == LinkPhase.RESTORED) {
            sessionRows(
                totals = stats,
                chats = ChatState.active.value,
                numbers = numbers,
                outsideLabel = { text.getString(R.string.chat_project_tasks) },
            )
        } else {
            null
        }
        val builder = NotificationCompat.Builder(context, notice.channelId)
            .setSmallIcon(R.drawable.ic_stat_session)
            .setContentTitle(text.getString(sessionTitle(phase)))
            .setContentText(sessionText(phase, stats, downText, checkText, hint))
            .setOngoing(notice.ongoing)
            .setOnlyAlertOnce(!alert)
            .setSilent(silent)
            // При равной важности с событиями поле priority ставит строку сессии выше них; вопросы (HIGH) выше.
            .setPriority(sessionNotificationSpec(notice).priority)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(contentIntent(context))
            .addAction(
                0,
                text.getString(R.string.notification_action_disconnect),
                disconnectIntent(context),
            )
        if (rows != null) {
            builder.setStyle(NotificationCompat.DecoratedCustomViewStyle())
            builder.setCustomBigContentView(bigContent(text, rows))
        } else {
            builder.setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText(sessionDetail(phase, stats, downText, checkText, hint))
            )
        }
        return builder.build()
    }

    /**
     * Развёрнутый вид уведомления: строка чисел, заголовки проектов и по строке на чат. Слоты разметки постоянны,
     * лишние скрыты; значки — статичные контуры страницы, анимации в шторке нет.
     */
    private fun bigContent(context: Context, rows: SessionRows): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.notification_session_big)
        val dark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val page = PageStyleState.style.value
        val textColor = page?.text?.toInt() ?: if (dark) 0xFFE8E8E8.toInt() else 0xFF1C1C1C.toInt()
        val muted = page?.muted?.toInt() ?: page?.text?.toInt()
            ?: if (dark) 0xFF9BA1A6.toInt() else 0xFF5A5A5A.toInt()
        val assets = PageIcons.state.value
        val density = context.resources.displayMetrics.density
        val backgroundIcon = SessionSettings.current?.backgroundIcon ?: BackgroundIcon.STATIC

        views.setTextViewText(R.id.session_totals, rows.totals.orEmpty())
        views.setTextColor(R.id.session_totals, textColor)
        var slot = 0
        var pendingProject: String? = null
        for (row in rows.rows) {
            when (row) {
                is SessionRow.Project -> pendingProject = row.name
                is SessionRow.Chat -> {
                    if (slot >= ROW_IDS.size) break
                    views.setViewVisibility(ROW_IDS[slot], View.VISIBLE)
                    views.setViewVisibility(CHAT_IDS[slot], View.VISIBLE)
                    val project = pendingProject
                    if (project != null) {
                        views.setViewVisibility(PROJECT_IDS[slot], View.VISIBLE)
                        views.setTextViewText(PROJECT_IDS[slot], project)
                        views.setTextColor(PROJECT_IDS[slot], muted)
                        pendingProject = null
                    } else {
                        views.setViewVisibility(PROJECT_IDS[slot], View.GONE)
                    }
                    val chat = row.chat
                    views.setTextViewText(TITLE_IDS[slot], chat.title)
                    views.setTextColor(TITLE_IDS[slot], textColor)
                    val bitmap = chatBitmap(chat, assets, dark, muted, backgroundIcon, density)
                    views.setImageViewBitmap(ICON_IDS[slot], bitmap)
                    views.setViewVisibility(ICON_IDS[slot], View.VISIBLE)
                    if (chat.pinned) {
                        views.setImageViewBitmap(
                            PIN_IDS[slot],
                            PageIconBitmap.icon(assets, PageAssets.PIN, muted, PIN_SIZE_DP, density),
                        )
                        views.setViewVisibility(PIN_IDS[slot], View.VISIBLE)
                    } else {
                        views.setViewVisibility(PIN_IDS[slot], View.GONE)
                    }
                    slot++
                }
            }
        }
        if (rows.more > 0) {
            views.setViewVisibility(R.id.session_more, View.VISIBLE)
            views.setTextViewText(
                R.id.session_more,
                context.resources.getQuantityString(
                    R.plurals.notification_session_more,
                    rows.more,
                    rows.more,
                ),
            )
            views.setTextColor(R.id.session_more, muted)
        } else {
            views.setViewVisibility(R.id.session_more, View.GONE)
        }
        return views
    }

    /** Значок строки: непросмотренное — точка, чат в работе — кружок, фон — по настройке, прочее — контур страницы. */
    private fun chatBitmap(
        chat: ActiveChat,
        assets: PageAssets,
        dark: Boolean,
        muted: Int,
        backgroundIcon: BackgroundIcon,
        density: Float,
    ): android.graphics.Bitmap {
        if (chat.kind == StatusKind.UNREAD) {
            val color = assets.tintArgb(PageAssets.UNREAD, dark) ?: muted
            return PageIconBitmap.dot(color, UNREAD_DOT_DP, density)
        }
        val name = when (chat.kind) {
            StatusKind.ERROR -> PageAssets.ERROR
            StatusKind.PERMISSION -> PageAssets.PERMISSION
            StatusKind.INPUT -> PageAssets.INPUT
            StatusKind.SNOOZED -> PageAssets.SNOOZED
            StatusKind.RUNNING ->
                if (chat.background && backgroundIcon == BackgroundIcon.HOURGLASS) {
                    PageAssets.BACKGROUND
                } else {
                    PageAssets.RUNNING
                }
            StatusKind.UNREAD -> PageAssets.UNREAD
        }
        val color = when (chat.kind) {
            StatusKind.ERROR -> assets.tintArgb(PageAssets.DESTRUCTIVE, dark)
            StatusKind.PERMISSION -> assets.tintArgb(PageAssets.WARNING, dark)
            else -> null
        } ?: muted
        return PageIconBitmap.icon(assets, name, color, ICON_SIZE_DP, density)
    }

    private const val ICON_SIZE_DP = 14f
    private const val PIN_SIZE_DP = 14f
    private const val UNREAD_DOT_DP = 7f

    private val ROW_IDS = intArrayOf(
        R.id.session_row_1, R.id.session_row_2, R.id.session_row_3, R.id.session_row_4, R.id.session_row_5,
        R.id.session_row_6, R.id.session_row_7, R.id.session_row_8, R.id.session_row_9, R.id.session_row_10,
    )
    private val PROJECT_IDS = intArrayOf(
        R.id.session_project_1, R.id.session_project_2, R.id.session_project_3, R.id.session_project_4,
        R.id.session_project_5, R.id.session_project_6, R.id.session_project_7, R.id.session_project_8,
        R.id.session_project_9, R.id.session_project_10,
    )
    private val CHAT_IDS = intArrayOf(
        R.id.session_chat_1, R.id.session_chat_2, R.id.session_chat_3, R.id.session_chat_4, R.id.session_chat_5,
        R.id.session_chat_6, R.id.session_chat_7, R.id.session_chat_8, R.id.session_chat_9, R.id.session_chat_10,
    )
    private val TITLE_IDS = intArrayOf(
        R.id.session_title_1, R.id.session_title_2, R.id.session_title_3, R.id.session_title_4,
        R.id.session_title_5, R.id.session_title_6, R.id.session_title_7, R.id.session_title_8,
        R.id.session_title_9, R.id.session_title_10,
    )
    private val ICON_IDS = intArrayOf(
        R.id.session_icon_1, R.id.session_icon_2, R.id.session_icon_3, R.id.session_icon_4,
        R.id.session_icon_5, R.id.session_icon_6, R.id.session_icon_7, R.id.session_icon_8,
        R.id.session_icon_9, R.id.session_icon_10,
    )
    private val PIN_IDS = intArrayOf(
        R.id.session_pin_1, R.id.session_pin_2, R.id.session_pin_3, R.id.session_pin_4,
        R.id.session_pin_5, R.id.session_pin_6, R.id.session_pin_7, R.id.session_pin_8,
        R.id.session_pin_9, R.id.session_pin_10,
    )

    /**
     * Обновление уведомления сессии при изменении чисел, списка активных чатов и фазы соединения. Проверка
     * разрешения оставлена инлайн вокруг notify: линт MissingPermission признаёт только проверку, стоящую
     * лексически вокруг вызова.
     */
    fun refresh(
        context: Context,
        numbers: SessionNumbers,
        notice: SessionNotice,
        phase: LinkPhase = LinkPhase.UP,
        restore: Boolean = false,
        alert: Boolean = false,
    ) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        // «Без уведомления» без настройки возврата: смахнутая строка не возвращается до следующего старта сервиса.
        if (notice == SessionNotice.NONE && !restore) return
        // Публикация, за которой уведомления нет на экране, возвращает его — беззвучно.
        val silent = sessionNotificationSilent(notice, restore, isShown(manager))
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            manager.notify(
                NOTIFICATION_ID,
                build(context, numbers, notice, phase, silent = silent, alert = alert),
            )
        }
    }

    /** Уведомление сессии на экране — в том числе показанное процессом, которого уже нет. */
    fun isShown(context: Context): Boolean =
        context.getSystemService(NotificationManager::class.java)?.let(::isShown) == true

    private fun isShown(manager: NotificationManager): Boolean =
        manager.activeNotifications.any { it.id == NOTIFICATION_ID }

    /**
     * Возврат смахнутого уведомления сессии без звука и вибрации. false — уведомление на экране или публикация
     * не пройдёт: уведомления отключены системой, канал вида выключен или разрешение не выдано.
     */
    fun restore(
        context: Context,
        numbers: SessionNumbers = SessionStats.state.value,
        notice: SessionNotice = SessionNotice.QUIET,
        phase: LinkPhase = LinkPhase.UP,
    ): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        if (isShown(manager)) return false
        if (notificationsBlocked(
                manager.areNotificationsEnabled(),
                manager.getNotificationChannel(notice.channelId)?.importance,
            )
        ) {
            return false
        }
        // Проверка разрешения оставлена инлайн вокруг notify: линт MissingPermission
        // признаёт только проверку, стоящую лексически вокруг вызова.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            manager.notify(NOTIFICATION_ID, build(context, numbers, notice, phase, silent = true))
            return true
        }
        return false
    }

    private fun contentIntent(context: Context): PendingIntent =
        PendingIntent.getActivity(
            context,
            REQUEST_CONTENT,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun disconnectIntent(context: Context): PendingIntent =
        PendingIntent.getService(
            context,
            REQUEST_DISCONNECT,
            Intent(context, SessionService::class.java).setAction(SessionService.ACTION_DISCONNECT),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
}
