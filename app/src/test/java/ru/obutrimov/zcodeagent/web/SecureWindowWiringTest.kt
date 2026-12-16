package ru.obutrimov.zcodeagent.web

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Проводка настройки защищённого окна: JVM не поднимает Activity, поэтому требование фиксируется по исходникам. */
class SecureWindowWiringTest {

    @Test
    fun activityAppliesSettingToWindowAfterSettingsLoad() {
        val source = source("src/main/java/ru/obutrimov/zcodeagent/MainActivity.kt")

        assertTrue(
            "Activity должна применять настройку к своему окну",
            source.contains("secureWindow.apply(loaded.hideOnScreenshots)"),
        )
        assertTrue(
            "окно должно получать флаги через setFlags",
            source.contains("SecureWindow { flags, mask -> window.setFlags(flags, mask) }"),
        )
    }

    @Test
    fun settingsDialogHasHideOnScreenshotsSwitch() {
        val source = source("src/main/java/ru/obutrimov/zcodeagent/web/SettingsDialog.kt")

        assertTrue(
            "переключатель должен менять hideOnScreenshots",
            source.contains("local.copy(hideOnScreenshots = it)"),
        )
        assertTrue(
            "подпись переключателя должна быть из ресурсов",
            source.contains("R.string.settings_hide_on_screenshots"),
        )
    }

    private fun source(relative: String): String {
        var dir = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (true) {
            for (candidate in listOf(File(dir, relative), File(dir, "app/$relative"))) {
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile ?: error("$relative не найден от ${System.getProperty("user.dir")}")
        }
    }
}