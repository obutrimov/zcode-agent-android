package ru.obutrimov.zcodeagent.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class BackgroundIconTest {

    @Test
    fun storedNameGivesItsValue() {
        assertEquals(BackgroundIcon.STATIC, BackgroundIcon.of("static"))
        assertEquals(BackgroundIcon.SLOW, BackgroundIcon.of("slow"))
        assertEquals(BackgroundIcon.MEDIUM, BackgroundIcon.of("medium"))
        assertEquals(BackgroundIcon.FAST, BackgroundIcon.of("fast"))
        assertEquals(BackgroundIcon.HOURGLASS, BackgroundIcon.of("hourglass"))
    }

    @Test
    fun blankAndUnknownNamesGiveStatic() {
        assertEquals(BackgroundIcon.STATIC, BackgroundIcon.of(null))
        assertEquals(BackgroundIcon.STATIC, BackgroundIcon.of(""))
        assertEquals(BackgroundIcon.STATIC, BackgroundIcon.of("spinner"))
    }

    @Test
    fun everyValueReadsBackItsOwnName() {
        for (icon in BackgroundIcon.entries) {
            assertEquals("имя в хранилище читается обратно", icon, BackgroundIcon.of(icon.storageName))
        }
    }

    @Test
    fun storageNamesAreDistinct() {
        val names = BackgroundIcon.entries.map { it.storageName }
        assertEquals("у значений разные имена хранилища", names.size, names.toSet().size)
    }

    @Test
    fun staticIsFirst() {
        assertEquals("по умолчанию — прежний неподвижный кружок", BackgroundIcon.STATIC, BackgroundIcon.entries.first())
    }
}