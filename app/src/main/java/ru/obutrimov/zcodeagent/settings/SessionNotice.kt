package ru.obutrimov.zcodeagent.settings

import ru.obutrimov.zcodeagent.R

/**
 * Вид постоянного уведомления сессии. Канал у каждого значения свой: вид уведомления задаёт канал,
 * поэтому смена значения при живом сервисе — повторный показ уведомления с другим каналом.
 */
enum class SessionNotice(
    /** Канал уведомления сессии этого значения. */
    val channelId: String,
    /** Название канала в системных настройках: у каждого значения своё, чтобы каналы различались в списке. */
    val titleRes: Int,
    /** true — уведомление показывается без звука. */
    val silent: Boolean,
    /** false — строку можно смахнуть; сервис продолжает работать. */
    val ongoing: Boolean,
) {
    /** Обычная важность, без звука, вибрации и бейджа. */
    QUIET("session_quiet", R.string.notification_session_channel, silent = true, ongoing = true),
    /** Обычная важность: звучит при появлении, обновления беззвучны. */
    REGULAR("session_regular", R.string.notification_session_channel_regular, silent = false, ongoing = true),
    /** Без значка в строке состояния и без звука. */
    NONE("session_silent", R.string.notification_session_channel_silent, silent = true, ongoing = false);


    /** Имя в хранилище настроек. */
    val storageName: String
        get() = name.lowercase()

    companion object {
        /** Значение по имени из хранилища; пустое и незнакомое имя дают «Тихое». */
        fun of(storageName: String?): SessionNotice = entries.firstOrNull { it.storageName == storageName } ?: QUIET
    }
}
