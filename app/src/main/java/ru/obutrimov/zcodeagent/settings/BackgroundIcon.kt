package ru.obutrimov.zcodeagent.settings

import ru.obutrimov.zcodeagent.R

/**
 * Значок чата «в фоне» в списках избранного и активных чатов: чат с оконченным ходом, у которого ещё идёт
 * фоновая работа. По умолчанию вид прежний — неподвижный кружок.
 */
enum class BackgroundIcon(
    /** Название положения в выпадающем списке настроек. */
    val labelRes: Int,
    /** Пояснение положения под списком. */
    val hintRes: Int,
) {
    /** Неподвижный кружок — как было до настройки. */
    STATIC(R.string.settings_background_icon_static, R.string.settings_background_icon_static_hint),

    /** Кружок на трети скорости: оборот за 3 секунды. */
    SLOW(R.string.settings_background_icon_slow, R.string.settings_background_icon_slow_hint),

    /** Кружок на половине скорости: оборот за 2 секунды. */
    MEDIUM(R.string.settings_background_icon_medium, R.string.settings_background_icon_medium_hint),

    /** Кружок на полной скорости: как у чата в работе. */
    FAST(R.string.settings_background_icon_fast, R.string.settings_background_icon_fast_hint),

    /** Неподвижный значок песочных часов. */
    HOURGLASS(R.string.settings_background_icon_hourglass, R.string.settings_background_icon_hourglass_hint);

    /** Имя в хранилище настроек. */
    val storageName: String
        get() = name.lowercase()

    companion object {
        /** Значение по имени из хранилища; пустое и незнакомое имя дают «Без анимации». */
        fun of(storageName: String?): BackgroundIcon =
            entries.firstOrNull { it.storageName == storageName } ?: STATIC
    }
}