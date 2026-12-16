package ru.obutrimov.zcodeagent.web

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Структурный инвариант клетки состояния: переход спиннера держится под ключом периода.
 * Поведение InfiniteTransition в JVM не проверить — Compose runtime в юнит-тестах нет, а смена одной
 * длительности у идущей анимации не применяется. Поэтому ключ фиксируется по исходнику: снятый key
 * оставляет чат, перешедший из работы в фон при открытом списке, со прежней скоростью.
 */
class ChatRowStructureTest {

    @Test
    fun spinnerTransitionIsKeyedByPeriod() {
        val source = chatRowSource()

        assertTrue(
            "переход спиннера должен пересоздаваться при смене периода: key(spinMillis)",
            source.contains("key(spinMillis) {"),
        )
    }

    @Test
    fun miniatureUsesItsOwnSize() {
        assertTrue(
            "миниатюра должна рисоваться полем MINI_SIZE, а не размером крупного значка",
            chatRowSource().contains("size = MINI_SIZE"),
        )
    }

    @Test
    fun miniatureUsesItsOwnStroke() {
        assertTrue(
            "штрих миниатюры должен быть MINI_STROKE, а не штрихом крупного значка",
            chatRowSource().contains("strokeWidth = MINI_STROKE"),
        )
    }

    @Test
    fun unreadMiniatureIsADot() {
        assertTrue(
            "непросмотренное завершение в миниатюре рисуется точкой, а не контурным значком",
            chatRowSource().contains("if (state.kind == StatusKind.UNREAD) {"),
        )
    }

    @Test
    fun cutoutIsFilledWithRowSurface() {
        assertTrue(
            "круг выреза закрашивается фоном строки, а не прозрачным цветом",
            chatRowSource().contains("background(surface, CircleShape)"),
        )
    }

    @Test
    fun cutoutSurfaceComesFromPageStyle() {
        assertTrue(
            "фон выреза берётся из стиля страницы через rowSurface",
            chatRowSource().contains("surface = page.rowSurface(AlertDialogDefaults.containerColor)"),
        )
    }

    @Test
    fun treeRowHasOneLineMode() {
        assertTrue(
            "у строки списка должен быть режим одной линии без имени проекта",
            chatRowSource().contains("oneLine: Boolean = false"),
        )
    }

    @Test
    fun treeRowHeightIs32dp() {
        assertTrue(
            "высота строки дерева должна быть 32 dp",
            chatRowSource().contains("TREE_ROW_HEIGHT = 32.dp"),
        )
    }

    @Test
    fun treeRowOmitsProjectLine() {
        assertTrue(
            "в режиме одной линии строка имени проекта не рисуется",
            chatRowSource().contains("if (!oneLine)"),
        )
    }

    /** Исходник ChatRow.kt: каталог тестов — app/, но user.dir бывает и корнем репозитория. */
    private fun chatRowSource(): String {
        val relative = "src/main/java/ru/obutrimov/zcodeagent/web/ChatRow.kt"
        var dir = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (true) {
            for (candidate in listOf(File(dir, relative), File(dir, "app/$relative"))) {
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile ?: error("ChatRow.kt не найден от ${System.getProperty("user.dir")}")
        }
    }
}