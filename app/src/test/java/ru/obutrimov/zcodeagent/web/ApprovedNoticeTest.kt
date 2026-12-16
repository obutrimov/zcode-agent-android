package ru.obutrimov.zcodeagent.web

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ru.obutrimov.zcodeagent.session.SessionTeardown

@OptIn(ExperimentalCoroutinesApi::class)
class ApprovedNoticeTest {

    @Test
    fun showsForThreeSeconds() = runTest {
        val notice = ApprovedNotice(backgroundScope)

        notice.show("Одобрено: полный доступ — Отчёт")
        runCurrent()
        assertEquals("строка показана", "Одобрено: полный доступ — Отчёт", notice.text.value)
        advanceTimeBy(2_999)
        runCurrent()
        assertEquals("до трёх секунд строка держится", "Одобрено: полный доступ — Отчёт", notice.text.value)
        advanceTimeBy(1)
        runCurrent()
        assertNull("через три секунды строка скрыта", notice.text.value)
    }

    @Test
    fun replacementRestartsTheTimer() = runTest {
        val notice = ApprovedNotice(backgroundScope)

        notice.show("первая")
        advanceTimeBy(2_000)
        runCurrent()
        notice.show("вторая")
        runCurrent()
        assertEquals("замена показана", "вторая", notice.text.value)
        advanceTimeBy(2_999)
        runCurrent()
        assertEquals("замена держится свой срок", "вторая", notice.text.value)
        advanceTimeBy(1)
        runCurrent()
        assertNull("срок замены истёк", notice.text.value)
    }

    @Test
    fun resetHidesImmediately() = runTest {
        val notice = ApprovedNotice(backgroundScope)

        notice.show("строка")
        runCurrent()
        notice.reset()
        assertNull("reset скрывает строку", notice.text.value)
        advanceTimeBy(5_000)
        runCurrent()
        assertNull("отложенное скрытие не воскрешает строку", notice.text.value)
    }

    @Test
    fun emptyTitleAndProjectFallBackToTasks() {
        val text = approvedNoticeText(
            format = "Одобрено: %1\$s — %2\$s",
            actionLabel = "полный доступ",
            title = "",
            project = "",
            tasksLabel = "Задачи",
        )

        assertEquals("Одобрено: полный доступ — Задачи", text)
    }

    @Test
    fun processHolderIsClearedAtSessionEnd() {
        val dispatcher = StandardTestDispatcher()
        Dispatchers.setMain(dispatcher)
        try {
            runTest(dispatcher) {
                ApprovedNoticeState.show("Одобрено: рабочий процесс — Сборка")
                runCurrent()
                assertEquals("держатель показывает строку", "Одобрено: рабочий процесс — Сборка", ApprovedNoticeState.text.value)
                SessionTeardown.holders()
                assertNull("конец сессии снимает строку", ApprovedNoticeState.text.value)
            }
        } finally {
            ApprovedNoticeState.reset()
            Dispatchers.resetMain()
        }
    }
}