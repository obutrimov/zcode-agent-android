package ru.obutrimov.zcodeagent.web

import android.net.Uri
import android.webkit.ValueCallback

/**
 * Держатель колбэка выбора файлов уровня процесса.
 *
 * Колбэк принадлежит WebView, а не Activity (инвариант 17): Activity может быть
 * уничтожена, пока открыт системный выбор, а результат придёт в пересозданную.
 */
object FileChooser {

    private var pending: ValueCallback<Array<Uri>>? = null
    private var inFlight = false

    /** Новый запрос заменяет ждущий до запуска выбора: прежний закрывается отменой. */
    fun offer(callback: ValueCallback<Array<Uri>>) {
        if (inFlight) return
        pending?.onReceiveValue(null)
        pending = callback
    }

    /**
     * Занять держатель под запуск системного выбора.
     *
     * false — прежний системный экран ещё не вернул результат: один лаунчер
     * не различает результаты двух запусков, поэтому новый выбор не открывается.
     */
    fun tryOffer(callback: ValueCallback<Array<Uri>>): Boolean {
        if (inFlight) return false
        offer(callback)
        inFlight = true
        return true
    }

    /** Activity забирает колбэк, чтобы отдать ему результат выбора. */
    fun take(): ValueCallback<Array<Uri>>? {
        inFlight = false
        return pending.also { pending = null }
    }

    /**
     * Экземпляр WebView уничтожен: колбэк не вызывается. Открытый системный выбор
     * остаётся запущенным до своего результата, чтобы не перепутать его с новым.
     */
    fun drop() {
        pending = null
    }
}

const val CONTENT_SCHEME = "content"

/** Результат стороннего выбора недоверенный: остаётся только content://. */
fun trustedSchemes(schemes: List<String?>): List<String> =
    schemes.filterNotNull().filter { it == CONTENT_SCHEME }.distinct()

enum class ChooserResult { PICKED, CANCELLED }

/** picked — выбран хотя бы один доверенный адрес, иначе cancelled. */
fun chooserResult(trustedCount: Int): ChooserResult =
    if (trustedCount > 0) ChooserResult.PICKED else ChooserResult.CANCELLED