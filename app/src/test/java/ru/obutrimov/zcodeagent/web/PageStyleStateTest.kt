package ru.obutrimov.zcodeagent.web

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ru.obutrimov.zcodeagent.bridge.BridgeMessage

class PageStyleStateTest {

    // Стиль zai-light при стандартном шрифте страницы — как его разбирает мост.
    private val light =
        BridgeMessage.Style(text = 0xFF171717L, surface = 0xFFFFFFFFL, base = 14, small = 12, muted = 0xB3171717L)

    @After
    fun resetHolder() {
        PageStyleState.reset()
    }

    @Test
    fun holderKeepsSentStyle() {
        PageStyleState.onStyle(light)
        assertEquals(
            PageStyle(text = 0xFF171717L, surface = 0xFFFFFFFFL, base = 14, small = 12, muted = 0xB3171717L),
            PageStyleState.style.value,
        )
        // Новый отчёт заменяет прежний целиком: без приглушённого цвета его и нет.
        PageStyleState.onStyle(BridgeMessage.Style(text = 0xFFF5F5F5L, surface = 0xFF2B2B2BL, base = 18, small = 16))
        assertEquals(
            PageStyle(text = 0xFFF5F5F5L, surface = 0xFF2B2B2BL, base = 18, small = 16, muted = null),
            PageStyleState.style.value,
        )
    }

    @Test
    fun resetClearsTheStyle() {
        PageStyleState.onStyle(light)
        PageStyleState.reset()
        assertNull(PageStyleState.style.value)
    }
}
