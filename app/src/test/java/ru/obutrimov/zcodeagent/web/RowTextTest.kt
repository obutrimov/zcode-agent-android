package ru.obutrimov.zcodeagent.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RowTextTest {

    // Стиль страницы: палитра zai-light, размеры текста — как у шрифта страницы [base] px.
    private fun page(base: Int, small: Int) =
        PageStyle(text = 0xFF171717L, surface = 0xFFFFFFFFL, base = base, small = small, muted = 0xB3171717L)

    @Test
    fun pageSizesGiveLineHeights() {
        // Стандартный шрифт страницы: название 14 с межстрочным 21, имя проекта 12 с межстрочным 16 — 37 sp,
        // строка остаётся не выше прежних 40 dp.
        val text = rowText(page(14, 12))
        assertEquals(RowText(title = 14f, titleLine = 21f, project = 12f, projectLine = 16f), text)
        assertTrue("строка выше 40 sp: ${text.titleLine + text.projectLine}", text.titleLine + text.projectLine <= 40f)
    }

    @Test
    fun lineHeightsFollowPageFontSize() {
        // Размер шрифта страницы 18 и 12 px: межстрочный — полтора размера и размер + 4 sp.
        assertEquals(RowText(title = 18f, titleLine = 27f, project = 16f, projectLine = 20f), rowText(page(18, 16)))
        assertEquals(RowText(title = 12f, titleLine = 18f, project = 10f, projectLine = 14f), rowText(page(12, 10)))
    }

    @Test
    fun withoutPageStyleTextStaysMaterial() {
        // До отчёта страницы — прежние значения: bodyLarge 16/24 и строка имени 12/16.
        assertEquals(RowText(title = 16f, titleLine = 24f, project = 12f, projectLine = 16f), rowText(null))
    }
}
