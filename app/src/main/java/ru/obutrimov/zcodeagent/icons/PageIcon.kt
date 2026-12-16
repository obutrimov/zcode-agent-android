package ru.obutrimov.zcodeagent.icons

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

private const val VIEW_BOX = 24f
internal const val STROKE_WIDTH = 2f

/**
 * Значок страницы по данным контуров поля 24×24: штрих [strokeWidth] со скруглёнными концами и углами, цвет — [tint].
 * Как lucide-значки страницы. Пустые контуры ничего не рисуют.
 */
@Composable
fun PageIcon(
    paths: List<String>,
    tint: Color,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    strokeWidth: Float = STROKE_WIDTH,
) {
    // Контур, который не разобрался, не рисуется: значок не должен падать на данных страницы.
    val outline = remember(paths) {
        paths.mapNotNull { runCatching { PathParser().parsePathString(it).toPath() }.getOrNull() }
    }
    Canvas(
        modifier = modifier.semantics { contentDescription?.let { this.contentDescription = it } },
    ) {
        val scale = size.minDimension / VIEW_BOX
        withTransform({ scale(scale, scale, pivot = Offset.Zero) }) {
            outline.forEach {
                drawPath(it, color = tint, style = Stroke(strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }
}
