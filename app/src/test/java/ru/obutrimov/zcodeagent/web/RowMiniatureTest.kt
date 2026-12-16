package ru.obutrimov.zcodeagent.web

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.obutrimov.zcodeagent.chat.RowStatus
import ru.obutrimov.zcodeagent.chat.StatusKind
import ru.obutrimov.zcodeagent.icons.PageAssets
import ru.obutrimov.zcodeagent.settings.BackgroundIcon

class RowMiniatureTest {

    private fun miniature(
        kind: StatusKind,
        background: Boolean = false,
        icon: BackgroundIcon = BackgroundIcon.STATIC,
    ): RowGlyph? = RowStatus.Active(RowStatus.Status(kind, background)).miniature(shown = true, background = icon)

    @Test
    fun miniatureFollowsTheRowGlyphAtEveryBackgroundSetting() {
        for (icon in BackgroundIcon.entries) {
            for (kind in StatusKind.entries) {
                for (background in listOf(false, true)) {
                    assertEquals(
                        "состояние $kind, фон $background, положение $icon",
                        RowStatus.Status(kind, background).glyph(icon),
                        miniature(kind, background, icon),
                    )
                }
            }
        }
    }

    @Test
    fun runningMiniatureTurnsOneSecondAtAnySetting() {
        for (icon in BackgroundIcon.entries) {
            assertEquals(
                "чат в работе при положении $icon",
                RowGlyph(PageAssets.RUNNING, 1000),
                miniature(StatusKind.RUNNING, icon = icon),
            )
        }
    }

    @Test
    fun backgroundMiniatureFollowsBackgroundIcon() {
        assertEquals(
            RowGlyph(PageAssets.RUNNING, null),
            miniature(StatusKind.RUNNING, background = true, icon = BackgroundIcon.STATIC),
        )
        assertEquals(
            RowGlyph(PageAssets.BACKGROUND, null),
            miniature(StatusKind.RUNNING, background = true, icon = BackgroundIcon.HOURGLASS),
        )
    }

    @Test
    fun hiddenOrAbsentStatusGivesNoMiniature() {
        for (icon in BackgroundIcon.entries) {
            assertNull(RowStatus.Active(null).miniature(shown = true, background = icon))
            assertNull(RowStatus.Active(null).miniature(shown = false, background = icon))
            assertNull(
                RowStatus.Active(RowStatus.Status(StatusKind.ERROR))
                    .miniature(shown = false, background = icon),
            )
        }
    }

    @Test
    fun cutoutLeavesRoomForTitle() {
        assertTrue(
            "от выреза до названия остаётся меньше 4 dp",
            ICON_GAP - MINI_OVERHANG >= 4.dp,
        )
        assertTrue("вырез меньше миниатюры", MINI_CUT >= MINI_SIZE)
    }
}