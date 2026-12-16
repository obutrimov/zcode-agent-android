package ru.obutrimov.zcodeagent.web

import org.junit.Assert.assertEquals
import org.junit.Test

class ArtifactFilesTest {

    @Test
    fun cleanNameDropsPathAndControlCharacters() {
        assertEquals("report.png", ArtifactFiles.cleanName("../../report.png"))
        assertEquals("report.png", ArtifactFiles.cleanName("..\\..\\report.png"))
        assertEquals("отчёт.png", ArtifactFiles.cleanName("отчёт\n.png"))
        assertEquals("diagram.png", ArtifactFiles.cleanName("diagram.png"))
    }

    @Test
    fun cleanNameHasSafeFallback() {
        assertEquals("artifact", ArtifactFiles.cleanName(""))
        assertEquals("artifact", ArtifactFiles.cleanName(" \n\t "))
        assertEquals("artifact", ArtifactFiles.cleanName("../.."))
    }
}