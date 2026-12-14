package ru.obutrimov.zcodeagent.icons

import ru.obutrimov.zcodeagent.bridge.BridgeMessage.IconNode

/**
 * Значки, которые страница отдала приложению: контуры по имени (`smartphone` и пять состояний чата) и цвета
 * по роли (`success` и три цвета состояний).
 * Присланное страницей важнее запасного; запасное нужно, когда страница значков не дала — в другой сборке вендора.
 */
data class PageAssets(
    val icons: Map<String, List<String>> = emptyMap(),
    val colors: Map<String, Int> = emptyMap(),
) {

    /** Контуры значка: присланные страницей, иначе запасные, иначе пусто. */
    fun paths(name: String): List<String> = icons[name] ?: BUILTIN.icons[name] ?: emptyList()

    /** Цвет роли в ARGB для темы ([dark] — тёмная): присланный страницей, иначе запасной; null — цвета нет. */
    fun tintArgb(name: String, dark: Boolean): Int? {
        colors[name]?.let { return it }
        // Запасные — системная палитра страницы. Спиннер и знак вопроса цвета роли не имеют: их даёт тема приложения.
        return when (name) {
            SUCCESS -> if (dark) SUCCESS_DARK else SUCCESS_LIGHT
            DESTRUCTIVE -> if (dark) DESTRUCTIVE_DARK else DESTRUCTIVE_LIGHT
            WARNING -> if (dark) WARNING_DARK else WARNING_LIGHT
            UNREAD -> if (dark) UNREAD_DARK else UNREAD_LIGHT
            else -> null
        }
    }

    companion object {

        /** Значок активного чата — пометка задачи, открытой с телефона, в рабочем списке страницы. */
        const val ACTIVE_CHAT = "smartphone"

        /** Цвет пометки — success: тот же, что у страницы под классом text-success. */
        const val SUCCESS = "success"

        /** Значки состояний чата — те же, что страница ставит своим элементам. */
        const val RUNNING = "loader-circle"
        const val INPUT = "message-circle-question-mark"
        const val PERMISSION = "shield-question-mark"
        const val ERROR = "triangle-alert"
        const val SNOOZED = "clock-alert"

        /** Цвета состояний: ошибки и предупреждения — классы текста, точка непрочитанного — класс фона страницы. */
        const val DESTRUCTIVE = "destructive"
        const val WARNING = "warning"
        const val UNREAD = "unread"

        /** Имена, которые держатель принимает от страницы: прочие не запоминаются. */
        val ICONS: Set<String> = setOf(ACTIVE_CHAT, RUNNING, INPUT, PERMISSION, ERROR, SNOOZED)
        val ROLES: Set<String> = setOf(SUCCESS, DESTRUCTIVE, WARNING, UNREAD)

        // Запасной набор — узлы значка smartphone из бандлов вендора 4.0.0 и 4.2.0, переведённые тем же LucidePaths.
        private val PHONE_NODES = listOf(
            IconNode("rect", mapOf("width" to "14", "height" to "20", "x" to "5", "y" to "2", "rx" to "2", "ry" to "2")),
            IconNode("path", mapOf("d" to "M12 18h.01")),
        )

        // Цвета green-600 светлой темы страницы и green-500 тёмной: её oklch, как его показывает браузер в sRGB.
        private val SUCCESS_LIGHT = 0xFF16A34A.toInt()
        private val SUCCESS_DARK = 0xFF22C55E.toInt()
        private val DESTRUCTIVE_LIGHT = 0xFFE7000B.toInt()
        private val DESTRUCTIVE_DARK = 0xFFFB2C36.toInt()
        private val WARNING_LIGHT = 0xFFD08700.toInt()
        private val WARNING_DARK = 0xFFF0B100.toInt()
        private val UNREAD_LIGHT = 0xFF00A6F4.toInt()
        private val UNREAD_DARK = 0xFF0084D1.toInt()

        // Контуры состояний — узлы из бандлов вендора 4.0.0 и 4.2.0: совпадают, как у smartphone.
        private val STATUS_ICONS = mapOf(
            RUNNING to listOf(IconNode("path", mapOf("d" to "M21 12a9 9 0 1 1-6.219-8.56"))),
            INPUT to listOf(
                IconNode(
                    "path",
                    mapOf(
                        "d" to
                            "M2.992 16.342a2 2 0 0 1 .094 1.167l-1.065 3.29a1 1 0 0 0 1.236 1.168l3.413-.998a2 2 0 0 1 1.099.092 10 10 0 1 0-4.777-4.719",
                    ),
                ),
                IconNode("path", mapOf("d" to "M9.09 9a3 3 0 0 1 5.83 1c0 2-3 3-3 3")),
                IconNode("path", mapOf("d" to "M12 17h.01")),
            ),
            PERMISSION to listOf(
                IconNode(
                    "path",
                    mapOf(
                        "d" to
                            "M20 13c0 5-3.5 7.5-7.66 8.95a1 1 0 0 1-.67-.01C7.5 20.5 4 18 4 13V6a1 1 0 0 1 1-1c2 0 4.5-1.2 6.24-2.72a1.17 1.17 0 0 1 1.52 0C14.51 3.81 17 5 19 5a1 1 0 0 1 1 1z",
                    ),
                ),
                IconNode("path", mapOf("d" to "M9.1 9a3 3 0 0 1 5.82 1c0 2-3 3-3 3")),
                IconNode("path", mapOf("d" to "M12 17h.01")),
            ),
            ERROR to listOf(
                IconNode(
                    "path",
                    mapOf(
                        "d" to
                            "m21.73 18-8-14a2 2 0 0 0-3.48 0l-8 14A2 2 0 0 0 4 21h16a2 2 0 0 0 1.73-3",
                    ),
                ),
                IconNode("path", mapOf("d" to "M12 9v4")),
                IconNode("path", mapOf("d" to "M12 17h.01")),
            ),
            SNOOZED to listOf(
                IconNode("path", mapOf("d" to "M12 6v6l4 2")),
                IconNode("path", mapOf("d" to "M20 12v5")),
                IconNode("path", mapOf("d" to "M20 21h.01")),
                IconNode("path", mapOf("d" to "M21.25 8.2A10 10 0 1 0 16 21.16")),
            ),
        )

        /**
         * Узлы значков в том виде, в каком их присылает шим: из них строится запасной набор, тест сверяет их с образцом. */
        internal val NODES: Map<String, List<IconNode>> = mapOf(ACTIVE_CHAT to PHONE_NODES) + STATUS_ICONS

        val BUILTIN = PageAssets(
            icons = NODES.mapValues { LucidePaths.of(it.value) },
        )
    }
}
