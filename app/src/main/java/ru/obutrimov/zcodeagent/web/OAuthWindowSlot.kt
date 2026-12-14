package ru.obutrimov.zcodeagent.web

/**
 * Единственный слот окна авторизации. Новое окно закрывает предыдущее: иначе первый
 * popup остаётся без владельца, а его колбэки закрывали бы уже чужое окно.
 */
class OAuthWindowSlot<T>(private val close: (T) -> Unit) {

    var window: T? = null
        private set

    fun show(window: T) {
        if (this.window === window) return
        val previous = this.window
        this.window = window
        previous?.let(close)
    }

    fun close() {
        val previous = window
        window = null
        previous?.let(close)
    }
}
