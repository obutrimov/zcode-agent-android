package ru.obutrimov.zcodeagent.web

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import org.junit.Assert.assertEquals
import org.junit.Test

class ListColorsTest {

    // Стиль zai-light при стандартном шрифте страницы.
    private val page =
        PageStyle(text = 0xFF171717L, surface = 0xFFFFFFFFL, base = 14, small = 12, muted = 0xB3171717L)

    // Запасные цвета — произвольные и разные: так видно, откуда взят каждый.
    private val fallback = ListColors(Color(0xFF102030L), Color(0xFF405060L), Color(0xFF708090L))
    private val theme = Color(0xFF010203L)

    @Test
    fun titleColorComesFromPage() {
        assertEquals(0xFF171717.toInt(), page.textColor().toArgb())
        // Без стиля цвет не задан: строка наследует цвет текста диалога.
        assertEquals(Color.Unspecified, (null as PageStyle?).textColor())
    }

    @Test
    fun mutedColorComesFromPage() {
        assertEquals(0xB3171717.toInt(), page.mutedColor(theme).toArgb())
        assertEquals(theme, (null as PageStyle?).mutedColor(theme))
    }

    @Test
    fun pageWithoutMutedKeepsItsOwnText() {
        // Страница без приглушённого цвета не возвращает к теме приложения: на её фоне остаётся цвет её текста.
        assertEquals(0xFF171717.toInt(), page.copy(muted = null).mutedColor(theme).toArgb())
    }

    @Test
    fun dialogColorsComeFromPage() {
        val colors = listColors(page, fallback)
        assertEquals(0xFFFFFFFF.toInt(), colors.container.toArgb())
        assertEquals(0xFF171717.toInt(), colors.title.toArgb())
        assertEquals(0xFF171717.toInt(), colors.text.toArgb())
    }

    @Test
    fun withoutPageDialogKeepsFallback() {
        assertEquals(fallback, listColors(null, fallback))
    }

    @Test
    fun rowSurfaceComesFromPage() {
        assertEquals(0xFFFFFFFF.toInt(), page.rowSurface(theme).toArgb())
        // Без стиля вырез закрашивается запасным фоном диалога.
        assertEquals(theme, (null as PageStyle?).rowSurface(theme))
    }
}
