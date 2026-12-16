package ru.obutrimov.zcodeagent.web

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * HTML-артефакт показывается из собранных байтов: файл в кэше нужен только изображению. Android-путь открытия
 * в JVM не проверить, поэтому расточительный круг «запись — чтение» фиксируется по исходнику.
 */
class ArtifactOpenerTest {

    @Test
    fun htmlPathDoesNotRoundTripThroughCacheFile() {
        val source = artifactOpenerSource()
        val openHtml = source.substringAfter("private suspend fun openHtml").substringBefore("private fun fail")
        assertTrue(
            "HTML не собирается из байтов артефакта",
            openHtml.contains("artifact.bytes.toString(Charsets.UTF_8)"),
        )
        assertFalse("HTML снова пишется в кэш", openHtml.contains("ArtifactStore.write"))
        assertFalse("HTML снова читается из файла", openHtml.contains("readText"))
    }

    /** Исходник ArtifactOpener.kt: каталог тестов — app/, но user.dir бывает и корнем репозитория. */
    private fun artifactOpenerSource(): String {
        val relative = "src/main/java/ru/obutrimov/zcodeagent/web/ArtifactOpener.kt"
        var dir = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (true) {
            for (candidate in listOf(File(dir, relative), File(dir, "app/$relative"))) {
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile ?: error("ArtifactOpener.kt не найден от ${System.getProperty("user.dir")}")
        }
    }
}