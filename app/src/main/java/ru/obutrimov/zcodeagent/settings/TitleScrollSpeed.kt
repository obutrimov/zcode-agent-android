package ru.obutrimov.zcodeagent.settings

import ru.obutrimov.zcodeagent.R

/**
 * Скорость автоматической прокрутки имён чатов — множитель скорости страницы: страница ведёт название со
 * скоростью 40 пикселей в секунду и держит его 2 секунды в конце. Множитель ускоряет и движение, и паузу.
 */
enum class TitleScrollSpeed(val rate: Float, val titleRes: Int, val hintRes: Int) {
    SLOW(0.5f, R.string.settings_scroll_rate_slow, R.string.settings_scroll_rate_slow_hint),
    DEFAULT(1f, R.string.settings_scroll_rate_default, R.string.settings_scroll_rate_default_hint),
    FASTER(1.5f, R.string.settings_scroll_rate_faster, R.string.settings_scroll_rate_faster_hint),
    FAST(2f, R.string.settings_scroll_rate_fast, R.string.settings_scroll_rate_fast_hint),
    VERY_FAST(3f, R.string.settings_scroll_rate_very_fast, R.string.settings_scroll_rate_very_fast_hint),
    FASTEST(4f, R.string.settings_scroll_rate_fastest, R.string.settings_scroll_rate_fastest_hint);

    companion object {
        /** Значение по множителю из хранилища; отсутствующий и незнакомый множитель дают «По умолчанию». */
        fun of(rate: Float?): TitleScrollSpeed = entries.firstOrNull { it.rate == rate } ?: DEFAULT
    }
}
