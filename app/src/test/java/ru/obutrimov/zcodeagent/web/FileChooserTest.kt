package ru.obutrimov.zcodeagent.web

import android.net.Uri
import android.webkit.ValueCallback
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.obutrimov.zcodeagent.session.SessionTeardown

class FileChooserTest {

    private class FakeCallback : ValueCallback<Array<Uri>> {
        val values = mutableListOf<Array<Uri>?>()

        override fun onReceiveValue(value: Array<Uri>?) {
            values += value
        }
    }

    @After
    fun resetHolder() {
        FileChooser.drop()
        FileChooser.take()
    }

    @Test
    fun trustedSchemesKeepsOnlyContentAndRemovesDuplicateSchemes() {
        assertEquals(
            "остаются только схемы content без повторов",
            listOf("content"),
            trustedSchemes(listOf("content", "file", null, "content", "https")),
        )
    }

    @Test
    fun chooserResultIsPickedForPositiveCount() {
        assertEquals(ChooserResult.PICKED, chooserResult(1))
        assertEquals(ChooserResult.PICKED, chooserResult(3))
    }

    @Test
    fun chooserResultIsCancelledForZero() {
        assertEquals(ChooserResult.CANCELLED, chooserResult(0))
    }

    @Test
    fun offerReplacesWaitingCallback() {
        val first = FakeCallback()
        val second = FakeCallback()
        FileChooser.offer(first)
        FileChooser.offer(second)

        assertEquals(
            "прежний колбэк закрывается отменой",
            listOf<Array<Uri>?>(null),
            first.values,
        )
        assertEquals("take возвращает новый колбэк", second, FileChooser.take())
        assertNull("take очищает держатель", FileChooser.take())
    }

    @Test
    fun tryOfferRejectsSecondCallbackWhileFirstChooserIsOpen() {
        val first = FakeCallback()
        val second = FakeCallback()

        assertTrue("первый запуск принят", FileChooser.tryOffer(first))
        assertFalse("второй запуск отклонён", FileChooser.tryOffer(second))

        assertTrue("первый колбэк не отменён", first.values.isEmpty())
        assertTrue("держатель не вызывает отклонённый колбэк", second.values.isEmpty())
        assertEquals("результат принадлежит первому запуску", first, FileChooser.take())
        assertNull("take очищает держатель", FileChooser.take())
    }

    @Test
    fun offerDuringOpenChooserKeepsFirstCallback() {
        val first = FakeCallback()
        val second = FakeCallback()
        assertTrue(FileChooser.tryOffer(first))

        FileChooser.offer(second)

        assertTrue("открытый выбор не отменяет первый колбэк", first.values.isEmpty())
        assertTrue("отклонённый колбэк не вызывается", second.values.isEmpty())
        assertEquals("результат остаётся за первым запуском", first, FileChooser.take())
    }

    @Test
    fun dropKeepsLaunchGuardUntilOldResultArrives() {
        val first = FakeCallback()
        val second = FakeCallback()
        assertTrue(FileChooser.tryOffer(first))

        FileChooser.drop()

        assertTrue("drop не вызывает колбэк открытого выбора", first.values.isEmpty())
        assertFalse("результат старого экрана не уйдёт новому запросу", FileChooser.tryOffer(second))
        assertNull("колбэк после drop отсутствует", FileChooser.take())
        assertTrue("после результата старого экрана запуск снова доступен", FileChooser.tryOffer(second))
        assertEquals(second, FileChooser.take())
    }

    @Test
    fun dropClearsWithoutCallingCallback() {
        val callback = FakeCallback()
        FileChooser.offer(callback)
        FileChooser.drop()

        assertTrue("drop не вызывает колбэк", callback.values.isEmpty())
        assertNull("drop очищает держатель", FileChooser.take())
    }

    @Test
    fun sessionEndDropsPendingCallback() {
        val callback = FakeCallback()
        FileChooser.offer(callback)
        SessionTeardown.holders()

        assertTrue("конец сессии не вызывает колбэк", callback.values.isEmpty())
        assertNull("конец сессии очищает держатель", FileChooser.take())
    }
}