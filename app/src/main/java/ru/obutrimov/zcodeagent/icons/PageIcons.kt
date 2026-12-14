package ru.obutrimov.zcodeagent.icons

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import ru.obutrimov.zcodeagent.bridge.BridgeMessage.IconNode

/**
 * Значки, присланные страницей, — один держатель на процесс. Значение переживает уничтожение Activity;
 * конец сессии его сбрасывает: присланное относится к странице прежнего подключения, запасной набор остаётся.
 * Названий и ключей чатов не держит.
 */
object PageIcons {

    private val _state = MutableStateFlow(PageAssets())

    val state: StateFlow<PageAssets> = _state.asStateFlow()

    /** Контуры значка. Значок без единого контура не запоминается: рисуется запасной. */
    fun onIcon(name: String, nodes: List<IconNode>) {
        if (name !in PageAssets.ICONS) return
        val paths = LucidePaths.of(nodes)
        if (paths.isEmpty()) return
        _state.update { it.copy(icons = it.icons + (name to paths)) }
    }

    fun onColor(name: String, argb: Int) {
        if (name !in PageAssets.ROLES) return
        _state.update { it.copy(colors = it.colors + (name to argb)) }
    }

    fun reset() {
        _state.value = PageAssets()
    }
}
