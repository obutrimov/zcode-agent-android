package ru.obutrimov.zcodeagent.notify

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Приложение активно: единственная Activity прошла onStart и ещё не дошла до onStop. */
object AppVisibility {

    private val _active = MutableStateFlow(false)

    /** То же состояние потоком: его читает слежение за соединением страницы. */
    val active: StateFlow<Boolean> = _active.asStateFlow()

    var isActive: Boolean
        get() = _active.value
        set(value) {
            _active.value = value
        }
}
