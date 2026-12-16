package ru.obutrimov.zcodeagent.web

import android.view.WindowManager

/**
 * Флаг защищённого окна: при включённой настройке система не даёт снять содержимое окна и показывает его
 * в недавних пустым. Применение вынесено из Activity, чтобы правило проверялось без Android-фреймворка.
 */
class SecureWindow(private val setFlags: (Int, Int) -> Unit) {

    fun apply(enabled: Boolean) {
        setFlags(if (enabled) WindowManager.LayoutParams.FLAG_SECURE else 0, WindowManager.LayoutParams.FLAG_SECURE)
    }
}