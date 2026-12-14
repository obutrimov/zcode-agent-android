package ru.obutrimov.zcodeagent.icons

import java.util.Locale
import ru.obutrimov.zcodeagent.bridge.BridgeMessage.IconNode

/**
 * Переводит узлы lucide-значка (тег SVG-элемента и его атрибуты) в данные контуров SVG — как `d` у `path`,
 * в поле 24×24. Штрих и его концы задаёт рисующий. Узел без обязательных атрибутов контура не даёт.
 */
object LucidePaths {

    fun of(nodes: List<IconNode>): List<String> = nodes.mapNotNull { node ->
        when (node.tag) {
            "path" -> node.attrs["d"]?.takeIf { it.isNotBlank() }
            "rect" -> rectPath(node.attrs)
            "circle" -> ovalPath(node.attrs["cx"], node.attrs["cy"], node.attrs["r"], node.attrs["r"])
            "ellipse" -> ovalPath(node.attrs["cx"], node.attrs["cy"], node.attrs["rx"], node.attrs["ry"])
            "line" -> linePath(node.attrs)
            "polyline" -> pointsPath(node.attrs["points"], close = false)
            "polygon" -> pointsPath(node.attrs["points"], close = true)
            else -> null
        }
    }

    /** Прямоугольник: со скруглением — дуги, без него — прямые стороны; радиус свыше половины стороны обрезается. */
    private fun rectPath(attrs: Map<String, String>): String? {
        val width = attrs["width"]?.number()
        val height = attrs["height"]?.number()
        if (width == null || height == null || width <= 0f || height <= 0f) return null
        val x = attrs["x"]?.number() ?: 0f
        val y = attrs["y"]?.number() ?: 0f
        // Радиус без rx равен ry — как ry без своего значения равен rx (SVG).
        val radius = attrs["rx"]?.number() ?: attrs["ry"]?.number() ?: 0f
        val rx = radius.coerceIn(0f, width / 2)
        // Радиус по вертикали по умолчанию равен радиусу по горизонтали.
        val ry = (attrs["ry"]?.number() ?: radius).coerceIn(0f, height / 2)
        val right = x + width
        val bottom = y + height
        if (rx <= 0f || ry <= 0f) return "M${fmt(x)} ${fmt(y)}H${fmt(right)}V${fmt(bottom)}H${fmt(x)}Z"
        val arc = "A${fmt(rx)} ${fmt(ry)} 0 0 1"
        return "M${fmt(x + rx)} ${fmt(y)}H${fmt(right - rx)}$arc ${fmt(right)} ${fmt(y + ry)}" +
            "V${fmt(bottom - ry)}$arc ${fmt(right - rx)} ${fmt(bottom)}H${fmt(x + rx)}" +
            "$arc ${fmt(x)} ${fmt(bottom - ry)}V${fmt(y + ry)}$arc ${fmt(x + rx)} ${fmt(y)}Z"
    }

    /** Круг или эллипс двумя дугами; без положительных радиусов контура нет. */
    private fun ovalPath(cx: String?, cy: String?, rx: String?, ry: String?): String? {
        val radiusX = rx?.number() ?: return null
        val radiusY = ry?.number() ?: return null
        if (radiusX <= 0f || radiusY <= 0f) return null
        val centerX = cx?.number() ?: 0f
        val centerY = cy?.number() ?: 0f
        val left = fmt(centerX - radiusX)
        val middle = fmt(centerY)
        val arc = "A${fmt(radiusX)} ${fmt(radiusY)} 0 1 0"
        return "M$left $middle$arc ${fmt(centerX + radiusX)} $middle$arc $left ${middle}Z"
    }

    private fun linePath(attrs: Map<String, String>): String? {
        val x1 = attrs["x1"]?.number() ?: return null
        val y1 = attrs["y1"]?.number() ?: return null
        val x2 = attrs["x2"]?.number() ?: return null
        val y2 = attrs["y2"]?.number() ?: return null
        return "M${fmt(x1)} ${fmt(y1)}L${fmt(x2)} ${fmt(y2)}"
    }

    /** Ломаная по парам чисел атрибута points; меньше двух пар или нечётное число координат контура не даёт. */
    private fun pointsPath(points: String?, close: Boolean): String? {
        val numbers = points
            ?.split(Regex("[\\s,]+"))
            ?.filter { it.isNotEmpty() }
            ?.map { it.number() ?: return null }
            ?: return null
        if (numbers.size < 4 || numbers.size % 2 != 0) return null
        val vertices = numbers.chunked(2) { (x, y) -> "${fmt(x)} ${fmt(y)}" }
        return "M${vertices.joinToString("L")}" + if (close) "Z" else ""
    }

    private fun String.number(): Float? = toFloatOrNull()

    /** До трёх знаков после точки без хвоста нулей — как в данных контура страницы. */
    private fun fmt(value: Float): String {
        val text = String.format(Locale.US, "%.3f", value).trimEnd('0').trimEnd('.')
        return if (text == "-0") "0" else text
    }
}
