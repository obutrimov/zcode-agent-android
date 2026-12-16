package ru.obutrimov.zcodeagent.web

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test
import ru.obutrimov.zcodeagent.settings.TitleScrollSpeed

class TitleMarqueeTest {

    @Test
    fun timingScalesSpeedAndPause() {
        // Как у страницы: 40 dp/s и пауза 2 с; множитель ускоряет движение и укорачивает паузу (0,5× — вдвое).
        assertEquals(TitleMarqueeTiming(20.dp, 4000), titleMarqueeTiming(TitleScrollSpeed.SLOW))
        assertEquals(TitleMarqueeTiming(40.dp, 2000), titleMarqueeTiming(TitleScrollSpeed.DEFAULT))
        assertEquals(TitleMarqueeTiming(60.dp, 1333), titleMarqueeTiming(TitleScrollSpeed.FASTER))
        assertEquals(TitleMarqueeTiming(80.dp, 1000), titleMarqueeTiming(TitleScrollSpeed.FAST))
        assertEquals(TitleMarqueeTiming(120.dp, 667), titleMarqueeTiming(TitleScrollSpeed.VERY_FAST))
        assertEquals(TitleMarqueeTiming(160.dp, 500), titleMarqueeTiming(TitleScrollSpeed.FASTEST))
    }
}
