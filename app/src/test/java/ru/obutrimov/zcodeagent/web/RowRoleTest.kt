package ru.obutrimov.zcodeagent.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ru.obutrimov.zcodeagent.chat.StatusKind
import ru.obutrimov.zcodeagent.icons.PageAssets

class RowRoleTest {

    @Test
    fun errorIsDestructive() {
        assertEquals(PageAssets.DESTRUCTIVE, StatusKind.ERROR.role)
    }

    @Test
    fun permissionIsWarning() {
        assertEquals(PageAssets.WARNING, StatusKind.PERMISSION.role)
    }

    @Test
    fun inputIsQuestion() {
        assertEquals(PageAssets.QUESTION, StatusKind.INPUT.role)
    }

    @Test
    fun otherKindsHaveNoRole() {
        assertNull("отложенное рисуется приглушённым", StatusKind.SNOOZED.role)
        assertNull("чат в работе рисуется приглушённым", StatusKind.RUNNING.role)
        assertNull("точка непросмотренного цвета роли не имеет", StatusKind.UNREAD.role)
    }
}