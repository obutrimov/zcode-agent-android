package ru.obutrimov.zcodeagent.web

import androidx.compose.foundation.MarqueeSpacing
import androidx.compose.foundation.basicMarquee
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import ru.obutrimov.zcodeagent.settings.TitleScrollSpeed

/** Скорость страницы: как у бегущей строки вендора — 40 dp/s. */
private val PAGE_TITLE_SPEED = 40.dp

/** Пауза страницы в конце прохода: 2 с. */
private const val PAGE_TITLE_PAUSE_MILLIS = 2000

/** Параметры бегущей строки названия: скорость и пауза страницы с множителем настройки. */
data class TitleMarqueeTiming(val velocity: Dp, val repeatDelayMillis: Int)

fun titleMarqueeTiming(speed: TitleScrollSpeed): TitleMarqueeTiming = TitleMarqueeTiming(
    velocity = PAGE_TITLE_SPEED * speed.rate,
    repeatDelayMillis = (PAGE_TITLE_PAUSE_MILLIS / speed.rate).roundToInt(),
)

/** Бегущая строка названия чата: как у страницы, с множителем настройки (пункт 7.29, шаг B). */
fun Modifier.titleMarquee(speed: TitleScrollSpeed): Modifier {
    val timing = titleMarqueeTiming(speed)
    return basicMarquee(
        // Без Int.MAX_VALUE бегущая строка останавливается после трёх проходов; начальная задержка — как у страницы.
        iterations = Int.MAX_VALUE,
        repeatDelayMillis = timing.repeatDelayMillis,
        initialDelayMillis = 1000,
        spacing = MarqueeSpacing(24.dp),
        velocity = timing.velocity,
    )
}
