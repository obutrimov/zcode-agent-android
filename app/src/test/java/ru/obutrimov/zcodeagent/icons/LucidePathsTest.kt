package ru.obutrimov.zcodeagent.icons

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.obutrimov.zcodeagent.bridge.BridgeMessage.IconNode

class LucidePathsTest {

    private fun node(tag: String, vararg attrs: Pair<String, String>) = IconNode(tag, attrs.toMap())

    @Test
    fun pathGoesAsIs() {
        assertEquals(listOf("M12 18h.01"), LucidePaths.of(listOf(node("path", "d" to "M12 18h.01"))))
    }

    @Test
    fun roundedRectIsContourWithArcs() {
        // Значок smartphone: rect 14×20 в точке (5, 2) со скруглением 2.
        val rect = node("rect", "width" to "14", "height" to "20", "x" to "5", "y" to "2", "rx" to "2", "ry" to "2")
        assertEquals(
            listOf("M7 2H17A2 2 0 0 1 19 4V20A2 2 0 0 1 17 22H7A2 2 0 0 1 5 20V4A2 2 0 0 1 7 2Z"),
            LucidePaths.of(listOf(rect)),
        )
    }

    @Test
    fun rectWithoutRadiusHasStraightSides() {
        val rect = node("rect", "x" to "2", "y" to "4", "width" to "20", "height" to "16")
        assertEquals(listOf("M2 4H22V20H2Z"), LucidePaths.of(listOf(rect)))
    }

    @Test
    fun verticalRadiusFollowsHorizontal() {
        // ry задан только через rx: вертикальный радиус равен горизонтальному.
        val rect = node("rect", "width" to "14", "height" to "20", "x" to "5", "y" to "2", "rx" to "2")
        assertEquals(
            listOf("M7 2H17A2 2 0 0 1 19 4V20A2 2 0 0 1 17 22H7A2 2 0 0 1 5 20V4A2 2 0 0 1 7 2Z"),
            LucidePaths.of(listOf(rect)),
        )
    }

    @Test
    fun horizontalRadiusFollowsVertical() {
        // rx не задан, ry задан: по SVG горизонтальный радиус равен вертикальному.
        val rect = node("rect", "width" to "14", "height" to "20", "x" to "5", "y" to "2", "ry" to "2")
        assertEquals(
            listOf("M7 2H17A2 2 0 0 1 19 4V20A2 2 0 0 1 17 22H7A2 2 0 0 1 5 20V4A2 2 0 0 1 7 2Z"),
            LucidePaths.of(listOf(rect)),
        )
    }

    @Test
    fun radiusIsCappedByHalfSide() {
        // Радиус 12 у прямоугольника 20×16 больше половины обеих сторон: обрезается до 10 и до 8.
        val rect = node("rect", "x" to "2", "y" to "4", "width" to "20", "height" to "16", "rx" to "12")
        assertEquals(
            listOf("M12 4H12A10 8 0 0 1 22 12V12A10 8 0 0 1 12 20H12A10 8 0 0 1 2 12V12A10 8 0 0 1 12 4Z"),
            LucidePaths.of(listOf(rect)),
        )
    }

    @Test
    fun circleAndEllipseAreTwoArcs() {
        assertEquals(
            listOf("M4 13A8 8 0 1 0 20 13A8 8 0 1 0 4 13Z"),
            LucidePaths.of(listOf(node("circle", "cx" to "12", "cy" to "13", "r" to "8"))),
        )
        assertEquals(
            listOf("M2 12A10 5 0 1 0 22 12A10 5 0 1 0 2 12Z"),
            LucidePaths.of(listOf(node("ellipse", "cx" to "12", "cy" to "12", "rx" to "10", "ry" to "5"))),
        )
    }

    @Test
    fun lineAndPolylines() {
        assertEquals(
            listOf("M5 3L2 6"),
            LucidePaths.of(listOf(node("line", "x1" to "5", "y1" to "3", "x2" to "2", "y2" to "6"))),
        )
        assertEquals(
            listOf("M4 4L20 12L4 20"),
            LucidePaths.of(listOf(node("polyline", "points" to "4 4 20 12 4 20"))),
        )
        assertEquals(
            listOf("M5 3L19 12L5 21Z"),
            LucidePaths.of(listOf(node("polygon", "points" to "5,3 19,12 5,21"))),
        )
    }

    @Test
    fun numbersKeepThreeDecimalsAtMost() {
        assertEquals(
            listOf("M0.5 -0.48L1.5 2L-3 0"),
            LucidePaths.of(listOf(node("polyline", "points" to ".5 -.48 1.500 2.  -3 -0.0004"))),
        )
    }

    @Test
    fun orderOfNodesIsKept() {
        val nodes = listOf(
            node("path", "d" to "M2 2h2"),
            node("rect", "width" to "4", "height" to "4", "x" to "10", "y" to "10"),
            node("circle", "cx" to "18", "cy" to "6", "r" to "2"),
        )
        assertEquals(
            listOf("M2 2h2", "M10 10H14V14H10Z", "M16 6A2 2 0 1 0 20 6A2 2 0 1 0 16 6Z"),
            LucidePaths.of(nodes),
        )
    }

    @Test
    fun nodesWithoutGeometryGiveNothing() {
        val nodes = listOf(
            node("path", "d" to "M2 2h2"),
            node("rect", "height" to "4"),
            node("circle", "cx" to "12", "cy" to "12"),
            node("path"),
            node("path", "d" to "  "),
            node("polyline", "points" to "1 2 3"),
            node("polyline", "points" to "1 x"),
            node("script", "d" to "M1 1"),
        )
        assertEquals(listOf("M2 2h2"), LucidePaths.of(nodes))
        assertTrue(LucidePaths.of(emptyList()).isEmpty())
    }
}
