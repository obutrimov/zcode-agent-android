package ru.obutrimov.zcodeagent.web

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.obutrimov.zcodeagent.R
import ru.obutrimov.zcodeagent.session.ExitKind

class ExitTextTest {

    @Test
    fun everyKindHasItsText() {
        assertEquals(R.string.settings_exit_cleaner, exitText(ExitKind.CLEANER_KILL))
        assertEquals(R.string.settings_exit_task_removed, exitText(ExitKind.TASK_REMOVED))
        assertEquals(R.string.settings_exit_low_memory, exitText(ExitKind.LOW_MEMORY))
        assertEquals(R.string.settings_exit_crash, exitText(ExitKind.CRASH))
        assertEquals(R.string.settings_exit_system, exitText(ExitKind.SYSTEM))
        assertEquals(R.string.settings_exit_none, exitText(null))
    }
}
