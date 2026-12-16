package ru.obutrimov.zcodeagent.web

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.obutrimov.zcodeagent.chat.RowStatus
import ru.obutrimov.zcodeagent.chat.StatusKind
import ru.obutrimov.zcodeagent.icons.PageAssets
import ru.obutrimov.zcodeagent.settings.BackgroundIcon

class RowGlyphTest {

    private fun glyph(kind: StatusKind, background: Boolean = false, icon: BackgroundIcon = BackgroundIcon.STATIC) =
        RowStatus.Status(kind, background).glyph(icon)

    @Test
    fun runningSpinsOneSecondAtAnySetting() {
        for (icon in BackgroundIcon.entries) {
            assertEquals(
                "чат в работе при положении $icon",
                RowGlyph(PageAssets.RUNNING, 1000),
                glyph(StatusKind.RUNNING, icon = icon),
            )
        }
    }

    @Test
    fun backgroundStaticKeepsStillCircle() {
        assertEquals(
            RowGlyph(PageAssets.RUNNING, null),
            glyph(StatusKind.RUNNING, background = true, icon = BackgroundIcon.STATIC),
        )
    }

    @Test
    fun backgroundSlowTurnsThreeSeconds() {
        assertEquals(
            RowGlyph(PageAssets.RUNNING, 3000),
            glyph(StatusKind.RUNNING, background = true, icon = BackgroundIcon.SLOW),
        )
    }

    @Test
    fun backgroundMediumTurnsTwoSeconds() {
        assertEquals(
            RowGlyph(PageAssets.RUNNING, 2000),
            glyph(StatusKind.RUNNING, background = true, icon = BackgroundIcon.MEDIUM),
        )
    }

    @Test
    fun backgroundFastTurnsOneSecond() {
        assertEquals(
            RowGlyph(PageAssets.RUNNING, 1000),
            glyph(StatusKind.RUNNING, background = true, icon = BackgroundIcon.FAST),
        )
    }

    @Test
    fun backgroundHourglassIsStillHourglass() {
        assertEquals(
            RowGlyph(PageAssets.BACKGROUND, null),
            glyph(StatusKind.RUNNING, background = true, icon = BackgroundIcon.HOURGLASS),
        )
    }

    @Test
    fun otherStatusesKeepTheirIconsAtAnySetting() {
        val icons = mapOf(
            StatusKind.ERROR to PageAssets.ERROR,
            StatusKind.PERMISSION to PageAssets.PERMISSION,
            StatusKind.INPUT to PageAssets.INPUT,
            StatusKind.SNOOZED to PageAssets.SNOOZED,
            StatusKind.UNREAD to PageAssets.UNREAD,
        )
        for (icon in BackgroundIcon.entries) {
            for ((kind, name) in icons) {
                assertEquals(
                    "состояние $kind при положении $icon",
                    RowGlyph(name, null),
                    glyph(kind, background = false, icon = icon),
                )
                assertEquals(
                    "состояние $kind с признаком фона при положении $icon",
                    RowGlyph(name, null),
                    glyph(kind, background = true, icon = icon),
                )
            }
        }
    }
}