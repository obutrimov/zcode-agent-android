package ru.obutrimov.zcodeagent.notify

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import ru.obutrimov.zcodeagent.MainActivity
import ru.obutrimov.zcodeagent.R
import ru.obutrimov.zcodeagent.service.SessionService
import ru.obutrimov.zcodeagent.settings.SessionNotice

/**
 * Каналы и постоянное уведомление активной сессии. Вид уведомления задаёт настройка «Уведомление о сессии»:
 * у каждого значения свой канал, поэтому смена значения при живом сервисе — показ уведомления с другим каналом.
 * Без соединения страницы уведомление говорит об этом вместо чисел задач.
 */
object SessionNotification {

    const val NOTIFICATION_ID = 1001

    private const val REQUEST_CONTENT = 1
    private const val REQUEST_DISCONNECT = 2

    /** Каналы трёх видов уведомления сессии; тихий и «без уведомления» — без звука, вибрации и бейджа. */
    fun createChannels(context: Context) {
        fun silent(channelId: String, title: Int, importance: Int): NotificationChannel =
            NotificationChannel(channelId, context.getString(title), importance).apply {
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
            }
        // «Обычное» звучит системным звуком при появлении: выбранный звук событий к уведомлению сессии не применяется.
        val channels = listOf(
            silent(
                SessionNotice.QUIET.channelId,
                R.string.notification_session_channel,
                NotificationManager.IMPORTANCE_LOW,
            ),
            NotificationChannel(
                SessionNotice.REGULAR.channelId,
                context.getString(SessionNotice.REGULAR.titleRes),
                NotificationManager.IMPORTANCE_DEFAULT,
            ),
            silent(
                SessionNotice.NONE.channelId,
                R.string.notification_session_channel_silent,
                NotificationManager.IMPORTANCE_MIN,
            ),
        )
        context.getSystemService(NotificationManager::class.java)
            ?.createNotificationChannels(channels)
    }

    /** Уведомление с числами [numbers] и видом [notice]; при потере и проверке соединения ([phase]) — предупреждение
     * вместо чисел, без чисел — подсказка вернуться в чат. */
    fun build(
        context: Context,
        numbers: SessionNumbers = SessionStats.state.value,
        notice: SessionNotice = SessionNotice.QUIET,
        phase: LinkPhase = LinkPhase.UP,
    ): Notification {
        val stats = statsText(
            active = numbers.active,
            attention = numbers.attention,
            activeLabel = { count ->
                context.resources.getQuantityString(R.plurals.notification_session_active, count, count)
            },
            attentionLabel = { count ->
                context.resources.getQuantityString(R.plurals.notification_session_attention, count, count)
            },
            shortActiveLabel = { count ->
                context.resources.getQuantityString(R.plurals.notification_session_active_short, count, count)
            },
        )
        // Развёрнутое уведомление показывает текст целиком: строка из двух чисел не умещается в свёрнутом виде.
        val text = sessionText(
            phase = phase,
            stats = stats,
            downText = context.getString(R.string.notification_session_link_down),
            checkText = context.getString(R.string.notification_session_link_check),
            hint = context.getString(R.string.notification_session_text),
        )
        return NotificationCompat.Builder(context, notice.channelId)
            .setSmallIcon(R.drawable.ic_stat_session)
            .setContentTitle(context.getString(sessionTitle(phase)))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setOngoing(notice.ongoing)
            .setOnlyAlertOnce(true)
            .setSilent(notice.silent)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(contentIntent(context))
            .addAction(
                0,
                context.getString(R.string.notification_action_disconnect),
                disconnectIntent(context),
            )
            .build()
    }

    /**
     * Обновление уведомления сессии при изменении чисел. Проверка разрешения оставлена инлайн вокруг notify:
     * линт MissingPermission признаёт только проверку, стоящую лексически вокруг вызова.
     */
    fun refresh(context: Context, numbers: SessionNumbers, notice: SessionNotice, phase: LinkPhase = LinkPhase.UP) {
        // «Без уведомления»: смахнутая строка не возвращается до следующего старта сервиса.
        if (notice == SessionNotice.NONE) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            manager.notify(NOTIFICATION_ID, build(context, numbers, notice, phase))
        }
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
