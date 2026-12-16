package ru.obutrimov.zcodeagent.web

import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import ru.obutrimov.zcodeagent.bridge.BridgeMessage

/**
 * Стиль страницы для списков чатов: цвета — ARGB, [base] и [small] — размеры текста в sp (пиксель шрифта страницы
 * равен sp). [muted] — цвет приглушённого текста; null — страница его не дала. Цвета — числа, чтобы держатель
 * читался в JVM-тестах без Compose; в [Color] их превращают функции этого файла.
 */
data class PageStyle(val text: Long, val surface: Long, val base: Int, val small: Int, val muted: Long? = null)

/**
 * Стиль страницы — один держатель на процесс: его присылает шим, списки берут из него цвета и размеры текста.
 * Значение переживает уничтожение Activity; конец сессии сбрасывает (SessionTeardown.holders).
 */
object PageStyleState {

    private val _state = MutableStateFlow<PageStyle?>(null)

    val style: StateFlow<PageStyle?> = _state.asStateFlow()

    fun onStyle(message: BridgeMessage.Style) {
        _state.value = PageStyle(message.text, message.surface, message.base, message.small, message.muted)
    }

    /** Конец сессии: стиль прежней страницы не должен красить списки новой до её первого отчёта. */
    fun reset() {
        _state.value = null
    }
}

/** Размеры текста строки: из страницы, когда она ответила, иначе прежние значения Material. Числа — в sp. */
data class RowText(val title: Float, val titleLine: Float, val project: Float, val projectLine: Float)

/**
 * Размеры строк списков: со стилем страницы название — размером её текста с межстрочным в полтора раза больше,
 * имя проекта — малым размером с межстрочным на 4 sp больше; без стиля — прежние значения Material.
 */
fun rowText(page: PageStyle?): RowText = if (page == null) {
    RowText(title = 16f, titleLine = 24f, project = 12f, projectLine = 16f)
} else {
    RowText(title = page.base.toFloat(), titleLine = page.base * 1.5f, project = page.small.toFloat(), projectLine = page.small + 4f)
}

// Шрифт текста списков, пока взят стиль страницы: системный гротеск — родовое семейство sans-serif, как у
// страницы. FontFamily.Default на прошивках, где стандартный шрифт задан отдельно от семейства sans-serif,
// с ним расходится.
private val PAGE_FONT = FontFamily.SansSerif

/** Цвет названия чата: из стиля страницы; без стиля — [Color.Unspecified], строка наследует цвет текста диалога. */
internal fun PageStyle?.textColor(): Color = this?.let { Color(it.text) } ?: Color.Unspecified

/**
 * Приглушённый цвет страницы — имя проекта, звезда и значки без роли цвета; без стиля — [fallback] темы
 * приложения. Страница без приглушённого цвета к теме приложения не возвращает: на её фоне остаётся цвет её
 * текста.
 */
internal fun PageStyle?.mutedColor(fallback: Color): Color = this?.let { Color(it.muted ?: it.text) } ?: fallback

/** Цвета диалога списков: [container] — фон, [title] — заголовок, [text] — текст. */
data class ListColors(val container: Color, val title: Color, val text: Color)

/**
 * Цвета диалога из стиля страницы; без стиля — [fallback], то есть стандартный диалог Material. Названия чатов
 * строка красит сама ([textColor]).
 */
fun listColors(page: PageStyle?, fallback: ListColors): ListColors = ListColors(
    container = page?.let { Color(it.surface) } ?: fallback.container,
    title = page?.let { Color(it.text) } ?: fallback.title,
    text = page?.let { Color(it.text) } ?: fallback.text,
)

/**
 * Фон строки списков — тот же расчёт, что контейнер диалога ([listColors]): со стилем страницы её [surface],
 * без стиля — [fallback]. Вырез миниатюры закрашивается этим цветом и на фоне диалога не виден.
 */
internal fun PageStyle?.rowSurface(fallback: Color): Color = this?.let { Color(it.surface) } ?: fallback

/**
 * Стиль заголовка диалога списков: со стилем страницы — её размер текста с межстрочным в полтора раза больше,
 * начертание medium и шрифт строк, как у заголовков страницы; без стиля — [LocalTextStyle]: заголовок наследует
 * стиль слота диалога, как прежде. Явно переданный иной стиль заменил бы стиль слота целиком.
 */
@Composable
@ReadOnlyComposable
internal fun listTitleStyle(page: PageStyle?): TextStyle = if (page == null) {
    LocalTextStyle.current
} else {
    TextStyle(
        fontSize = page.base.sp,
        lineHeight = (page.base * 1.5f).sp,
        fontWeight = FontWeight.Medium,
        fontFamily = PAGE_FONT,
    )
}

/**
 * Стиль текста строки: размер [size] и межстрочный [line] — из [rowText]; со стилем страницы — её шрифт, без стиля —
 * [fallback] темы приложения.
 */
internal fun rowStyle(fallback: TextStyle, size: Float, line: Float, page: PageStyle?): TextStyle {
    val style = fallback.copy(fontSize = size.sp, lineHeight = line.sp)
    return if (page == null) style else style.copy(fontFamily = PAGE_FONT)
}

/**
 * Цвета кнопки диалога списков: со стилем страницы — цвет её текста (цвет темы приложения на фоне страницы
 * противоположной темы не читается); без стиля — кнопка текста Material, как прежде.
 */
@Composable
internal fun listButtonColors(page: PageStyle?): ButtonColors =
    if (page == null) {
        ButtonDefaults.textButtonColors()
    } else {
        ButtonDefaults.textButtonColors(contentColor = Color(page.text))
    }
