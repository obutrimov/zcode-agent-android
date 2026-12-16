package ru.obutrimov.zcodeagent

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/** Версия шага: её показывает раздел «О приложении» из BuildConfig.VERSION_NAME. */
class AppVersionTest {

    @Test
    fun versionNameIsBumpedForStep() {
        val version = Regex("""versionName\s*=\s*"([^"]+)""")
            .find(gradleSource())
            ?.groupValues
            ?.get(1)

        assertEquals("1.1.0", version)
    }

    @Test
    fun versionCodeIsPublicBuildTwo() {
        val code = Regex("""versionCode\s*=\s*(\d+)""")
            .find(gradleSource())
            ?.groupValues
            ?.get(1)
            ?.toInt()

        assertEquals(2, code)
    }

    private fun gradleSource(): String {
        val relative = "app/build.gradle.kts"
        var dir = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (true) {
            for (candidate in listOf(File(dir, relative), File(dir, "app/$relative"))) {
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile ?: error("$relative не найден от ${System.getProperty("user.dir")}")
        }
    }
}