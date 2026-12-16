package ru.obutrimov.zcodeagent.notify

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.net.Uri
import ru.obutrimov.zcodeagent.R
import ru.obutrimov.zcodeagent.settings.AppLanguage
import ru.obutrimov.zcodeagent.settings.SessionSettings
import ru.obutrimov.zcodeagent.web.localizedContext

/**
 * Каналы уведомлений событий чата: вопросы — высокая важность, остальные — обычная. Звук у всех один — выбранный
 * настройкой «Звук уведомлений»; под каждый звук свой id канала, каналы того же типа с другим звуком удаляются.
 */
object EventChannels {

    /** Звук, чьи каналы уже готовы в этом процессе: перед уведомлением повторная проверка не нужна. */
    private var ensured: String? = null

    /** Канал события под выбранный звук; пустая строка — системный звук по умолчанию. */
    fun channelIdOf(kind: NotificationKind, sound: String): String = SoundPolicy.channelId(kind.channelId, sound)

    /** Создаёт недостающие каналы текущего звука; ничего не удаляет. */
    fun ensureChannels(context: Context, sound: String) {
        val wanted = SoundPolicy.normalize(sound)
        if (ensured == wanted) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val localized = localizedContext(context, SessionSettings.current?.appLanguage ?: AppLanguage.SYSTEM)
        for (kind in NotificationKind.entries) {
            if (manager.getNotificationChannel(channelIdOf(kind, wanted)) == null) {
                manager.createNotificationChannel(channel(localized, manager, kind, wanted))
            }
        }
        ensured = wanted
    }

    /**
     * Приводит каналы событий к выбранному звуку: создаёт недостающие и удаляет каналы того же типа с другим звуком.
     * true — платформа получила новые каналы.
     */
    fun applySound(context: Context, sound: String): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        val wanted = SoundPolicy.normalize(sound)
        val localized = localizedContext(context, SessionSettings.current?.appLanguage ?: AppLanguage.SYSTEM)
        var created = false
        for (kind in NotificationKind.entries) {
            if (manager.getNotificationChannel(channelIdOf(kind, wanted)) == null) {
                manager.createNotificationChannel(channel(localized, manager, kind, wanted))
                created = true
            }
            val stale = manager.notificationChannels.filter { it.id != channelIdOf(kind, wanted) && isSameKind(it.id, kind) }
            for (channel in stale) manager.deleteNotificationChannel(channel.id)
        }
        ensured = wanted
        return created
    }

    /**
     * Пересоздаёт каналы текущего звука с именами на языке приложения. Существующий канал получает только новое
     * имя: важность, звук и прочие поля принадлежат пользователю и не меняются.
     */
    fun renameChannels(context: Context, sound: String) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val wanted = SoundPolicy.normalize(sound)
        val localized = localizedContext(context, SessionSettings.current?.appLanguage ?: AppLanguage.SYSTEM)
        for (kind in NotificationKind.entries) {
            manager.createNotificationChannel(channel(localized, manager, kind, wanted))
        }
        ensured = wanted
    }

    // Важность прежнего канала этого типа сохраняется: выбора пользователя в системе настройка не отменяет.
    private fun channel(
        context: Context,
        manager: NotificationManager,
        kind: NotificationKind,
        sound: String,
    ): NotificationChannel {
        val id = channelIdOf(kind, sound)
        val importance = manager.getNotificationChannel(id)?.importance
            ?: manager.notificationChannels.firstOrNull { isSameKind(it.id, kind) }?.importance
            ?: defaultImportance(kind)
        return NotificationChannel(id, context.getString(kind.titleRes), importance).apply {
            if (sound.isNotEmpty()) setSound(Uri.parse(sound), SOUND_ATTRIBUTES)
        }
    }

    /** Канал этого типа: исходный id либо id с суффиксом звука. */
    private fun isSameKind(channelId: String, kind: NotificationKind): Boolean =
        channelId == kind.channelId || channelId.startsWith(kind.channelId + "_")

    private fun defaultImportance(kind: NotificationKind): Int = when (kind) {
        NotificationKind.NEEDS_INPUT -> NotificationManager.IMPORTANCE_HIGH
        NotificationKind.TASK_DONE, NotificationKind.TASK_FAILED, NotificationKind.ATTENTION ->
            NotificationManager.IMPORTANCE_DEFAULT
    }

    private val NotificationKind.titleRes: Int
        get() = when (this) {
            NotificationKind.TASK_DONE -> R.string.channel_task_done
            NotificationKind.TASK_FAILED -> R.string.channel_task_failed
            NotificationKind.NEEDS_INPUT -> R.string.channel_needs_input
            NotificationKind.ATTENTION -> R.string.channel_attention
        }

    /**
     * Отдельное уведомление о потере соединения (id 1002, каналы `link_lost`) снято: о соединении говорит
     * уведомление сессии. Сборка, обновлённая поверх прежней, убирает оставшуюся строку и каналы.
     */
    fun dropLinkLost(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.cancel(LINK_LOST_ID)
        for (channel in manager.notificationChannels) {
            if (channel.id == LINK_LOST_CHANNEL || channel.id.startsWith(LINK_LOST_CHANNEL + "_")) {
                manager.deleteNotificationChannel(channel.id)
            }
        }
    }

    private const val LINK_LOST_ID = 1002
    private const val LINK_LOST_CHANNEL = "link_lost"

    private val SOUND_ATTRIBUTES = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_NOTIFICATION)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()
}
