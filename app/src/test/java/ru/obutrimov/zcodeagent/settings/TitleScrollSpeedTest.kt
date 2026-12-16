package ru.obutrimov.zcodeagent.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class TitleScrollSpeedTest {

    @Test
    fun ratesFollowPageScale() {
        // Шесть положений по возрастанию множителя: 0,5×, 1×, 1,5×, 2×, 3×, 4× — как у шкалы страницы.
        assertEquals(
            listOf(0.5f, 1f, 1.5f, 2f, 3f, 4f),
            TitleScrollSpeed.entries.map { it.rate },
        )
    }

    @Test
    fun ofReadsKnownRates() {
        // Знакомый множитель читается своим положением; отсутствующий и незнакомый — «По умолчанию».
        assertEquals(TitleScrollSpeed.SLOW, TitleScrollSpeed.of(0.5f))
        assertEquals(TitleScrollSpeed.FASTEST, TitleScrollSpeed.of(4f))
        assertEquals(TitleScrollSpeed.DEFAULT, TitleScrollSpeed.of(null))
        assertEquals(TitleScrollSpeed.DEFAULT, TitleScrollSpeed.of(0.25f))
        assertEquals(TitleScrollSpeed.DEFAULT, TitleScrollSpeed.of(3.5f))
        assertEquals(TitleScrollSpeed.DEFAULT, TitleScrollSpeed.of(Float.NaN))
    }
}
