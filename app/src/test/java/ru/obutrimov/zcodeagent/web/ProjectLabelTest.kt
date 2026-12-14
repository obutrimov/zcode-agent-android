package ru.obutrimov.zcodeagent.web

import org.junit.Assert.assertEquals
import org.junit.Test

class ProjectLabelTest {

    @Test
    fun projectLineShowsTheProject() {
        assertEquals("Проект", projectLabel("Проект", "Задачи"))
    }

    @Test
    fun chatOutsideProjectsTakesTheAppLabel() {
        // «Задачи» — ресурс приложения: тексты интерфейса через мост не ходят.
        assertEquals("Задачи", projectLabel("", "Задачи"))
    }

    @Test
    fun unknownProjectLeavesTheLineEmpty() {
        assertEquals("", projectLabel(null, "Задачи"))
        assertEquals("", projectLabel("  ", "Задачи"))
    }
}
