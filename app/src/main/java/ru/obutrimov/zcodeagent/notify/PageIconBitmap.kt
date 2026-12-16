package ru.obutrimov.zcodeagent.notify

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.util.LruCache
import androidx.core.graphics.PathParser
import ru.obutrimov.zcodeagent.icons.PageAssets

/**
 * Статичные значки уведомления сессии: контуры [PageAssets] рисуются в [Bitmap] тем же штрихом 2, что в списках,
 * анимации в шторке нет. Кэш — по имени, цвету, размеру и density; контуры входят в ключ, потому что страница
 * может прислать их позже запасного набора.
 */
object PageIconBitmap {

    private const val VIEW_BOX = 24f
    private const val STROKE_WIDTH = 2f
    private const val CACHE_SIZE = 64

    private data class Key(
        val name: String,
        val color: Int,
        val sizePx: Int,
        val density: Float,
        val paths: List<String>,
    )

    private val cache = LruCache<Key, Bitmap>(CACHE_SIZE)

    /**
     * Значок [name] контурами [assets], цвет [color] (ARGB), поле [sizeDp] dp при плотности [density].
     * Контур, который не разбирается, пропускается: уведомление не должно падать на данных страницы.
     */
    fun icon(
        assets: PageAssets,
        name: String,
        color: Int,
        sizeDp: Float,
        density: Float,
    ): Bitmap {
        val paths = assets.paths(name)
        val sizePx = sizePx(sizeDp, density)
        val key = Key(name, color, sizePx, density, paths)
        cache.get(key)?.let { return it }
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val scale = sizePx / VIEW_BOX
        canvas.scale(scale, scale)
        val paint = strokePaint(color)
        for (data in paths) {
            val path = runCatching { PathParser.createPathFromPathData(data) }.getOrNull()
            if (path != null) canvas.drawPath(path, paint)
        }
        cache.put(key, bitmap)
        return bitmap
    }

    /** Точка непросмотренного завершения: единственный знак без контуров страницы. */
    fun dot(color: Int, sizeDp: Float, density: Float): Bitmap {
        val sizePx = sizePx(sizeDp, density)
        val key = Key(DOT_NAME, color, sizePx, density, emptyList())
        cache.get(key)?.let { return it }
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        canvas.drawCircle(sizePx / 2f, sizePx / 2f, sizePx / 2f, paint)
        cache.put(key, bitmap)
        return bitmap
    }

    /** Сброс кэша: кончилась сессия — значки страницы прежнего подключения не нужны. */
    fun clear() {
        cache.evictAll()
    }

    private fun sizePx(sizeDp: Float, density: Float): Int =
        (sizeDp * density).toInt().coerceAtLeast(1)

    private fun strokePaint(color: Int): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.STROKE
        strokeWidth = STROKE_WIDTH
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private const val DOT_NAME = "dot"
}