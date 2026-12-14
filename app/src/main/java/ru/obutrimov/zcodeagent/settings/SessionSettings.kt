package ru.obutrimov.zcodeagent.settings

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Настройки уровня процесса: DataStore читается один раз независимо от того, жива ли Activity.
 * Значение отсутствует, пока хранилище не прочитано: шим нельзя настраивать значениями по умолчанию.
 */
object SessionSettings {

    private val _state = MutableStateFlow<AppSettings?>(null)
    private var started = false

    val state: StateFlow<AppSettings?> = _state.asStateFlow()

    val current: AppSettings?
        get() = _state.value

    fun start(context: Context) {
        if (started) return
        started = true
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
            DataStoreSettingsStore(context.applicationContext).settings.collect { _state.value = it }
        }
    }
}
