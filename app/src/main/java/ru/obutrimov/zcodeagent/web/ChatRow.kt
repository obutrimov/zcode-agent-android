package ru.obutrimov.zcodeagent.web

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ru.obutrimov.zcodeagent.R
import ru.obutrimov.zcodeagent.chat.ChatTreeRow
import ru.obutrimov.zcodeagent.chat.RowStatus
import ru.obutrimov.zcodeagent.chat.StatusKind
import ru.obutrimov.zcodeagent.icons.PageAssets
import ru.obutrimov.zcodeagent.icons.PageIcon
import ru.obutrimov.zcodeagent.icons.STROKE_WIDTH
import ru.obutrimov.zcodeagent.settings.BackgroundIcon
import ru.obutrimov.zcodeagent.settings.TitleScrollSpeed

// Клетка значка одна во всех строках списков чатов: в строке активного чата и состояния в ней стоит значок 14 dp.
internal val ICON_SLOT = 16.dp
internal val ICON_SIZE = 14.dp
internal val ICON_GAP = 8.dp

// Дерево списков чатов: строка одной линии и заголовок проекта; pin — приглушённый значок в конце строки.
internal val TREE_ROW_HEIGHT = 32.dp
internal val TREE_HEADER_HEIGHT = 28.dp
private val TREE_HEADER_TEXT = 12.5f
private val TREE_HEADER_LINE = 16f
private val TREE_PIN_SIZE = 14.dp
private val TREE_PIN_GAP = 6.dp

// Миниатюра состояния в углу телефона: поле 9 dp, штрих 2.5 (у крупных значков 2), вырез под ней — 11.2 dp.
internal val MINI_SIZE = 9.dp
internal val MINI_CUT = 11.2.dp
internal val MINI_OVERHANG = 2.dp
private const val MINI_STROKE = 2.5f

/** Миниатюра активного чата — решение значка прочей строки того же состояния; настройка выключена или состояния нет — null. */
internal fun RowStatus.Active.miniature(shown: Boolean, background: BackgroundIcon): RowGlyph? =
    if (shown) status?.glyph(background) else null

// Точка непросмотренного завершения — как в списке страницы: 7 px, цвет фона bg-icon-blue.
private val DOT_SIZE = 7.dp
private val SPIN_MILLIS = 1000L
private val SLOW_SPIN_MILLIS = 3000L
private val MEDIUM_SPIN_MILLIS = 2000L

/**
 * Строка списка чатов — избранного и активных: клетка состояния, текст и содержимое [trailing] в конце. Обычно
 * текст — две строки: [project] приглушённым текстом меньшего размера и название. В режиме [oneLine] (дерево) имя
 * проекта не рисуется, строка имеет высоту [TREE_ROW_HEIGHT], а [pinned] помечается приглушённым значком pin.
 * Клетка состояния одной ширины во всех строках, поэтому названия начинаются на одной линии. Цвета и размеры
 * текста — из стиля страницы [page], когда она его прислала; до того строка остаётся в теме приложения.
 */
@Composable
internal fun ChatRow(
    title: String,
    status: RowStatus?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    assets: PageAssets = PageAssets(),
    project: String? = null,
    page: PageStyle? = null,
    titleScroll: TitleScrollSpeed? = null,
    backgroundIcon: BackgroundIcon = BackgroundIcon.STATIC,
    showStatusMiniature: Boolean = true,
    oneLine: Boolean = false,
    pinned: Boolean = false,
    trailing: @Composable (() -> Unit)? = null,
) {
    val dark = isSystemInDarkTheme()
    val text = rowText(page)
    // Приглушённый цвет: страницы — со стилем, иначе темы приложения. Так крашены имя проекта и значки без роли цвета.
    val muted = page.mutedColor(MaterialTheme.colorScheme.onSurfaceVariant)
    val rowSize = if (oneLine) modifier.fillMaxWidth().height(TREE_ROW_HEIGHT) else modifier.fillMaxWidth()
    Row(
        modifier = rowSize
            .clickable(onClick = onClick)
            .padding(start = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatusCell(
            status = status,
            assets = assets,
            dark = dark,
            muted = muted,
            backgroundIcon = backgroundIcon,
            showStatusMiniature = showStatusMiniature,
            surface = page.rowSurface(AlertDialogDefaults.containerColor),
        )
        Spacer(modifier = Modifier.width(ICON_GAP))
        Column(modifier = Modifier.weight(1f)) {
            if (!oneLine) {
                val projectStyle = rowStyle(MaterialTheme.typography.bodyMedium, text.project, text.projectLine, page)
                ProjectLine(project, projectStyle, muted)
            }
            Text(
                text = title,
                style = rowStyle(MaterialTheme.typography.bodyLarge, text.title, text.titleLine, page),
                color = page.textColor(),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                // Бегущая строка меряет название без ограничения ширины (basicMarquee снимает предел с
                // содержимого сам, сверено байт-кодом), многоточие ей не применяется; имя проекта — с ним.
                modifier = if (titleScroll != null) Modifier.titleMarquee(titleScroll) else Modifier,
            )
        }
        if (oneLine && pinned) {
            PageIcon(
                paths = assets.paths(PageAssets.PIN),
                tint = muted,
                modifier = Modifier.size(TREE_PIN_SIZE),
                contentDescription = stringResource(R.string.chat_pinned),
            )
            Spacer(modifier = Modifier.width(TREE_PIN_GAP))
        }
        trailing?.invoke()
    }
}

/**
 * Строка имени проекта: без имени — пустая строка того же стиля и высоты, названия строк стоят на одной линии.
 * Цвет — приглушённый: страницы, когда она его дала, иначе темы приложения.
 */
@Composable
private fun ProjectLine(project: String?, style: TextStyle, color: Color) {
    Text(
        text = projectLabel(project, stringResource(R.string.chat_project_tasks)),
        style = style,
        color = color,
        minLines = 1,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/**
 * Заголовок группы дерева чатов — проекта или общего раздела закреплённых: приглушённый текст 12,5 sp и высота
 * 28 dp. Пустое имя проекта подписывается «Задачи» тем же [projectLabel], что строка.
 */
@Composable
internal fun ChatTreeHeader(text: String, page: PageStyle?) {
    val muted = page.mutedColor(MaterialTheme.colorScheme.onSurfaceVariant)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(TREE_HEADER_HEIGHT)
            .padding(start = 4.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            text = text,
            style = rowStyle(MaterialTheme.typography.bodyMedium, TREE_HEADER_TEXT, TREE_HEADER_LINE, page),
            color = muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Строки дерева чатов: заголовок проекта, общий раздел закреплённых и строки чатов. Один список для активных чатов и
 * избранного; вид строки задаёт [itemContent], дерево — чистая [chatTree].
 */
@Composable
internal fun ChatTreeRows(
    rows: List<ChatTreeRow>,
    page: PageStyle?,
    itemContent: @Composable (ChatTreeRow.Item) -> Unit,
) {
    val tasksLabel = stringResource(R.string.chat_project_tasks)
    val pinnedLabel = stringResource(R.string.chats_pinned)
    LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
        items(rows) { row ->
            when (row) {
                is ChatTreeRow.Project -> ChatTreeHeader(projectLabel(row.name, tasksLabel), page)
                ChatTreeRow.Pinned -> ChatTreeHeader(pinnedLabel, page)
                is ChatTreeRow.Item -> itemContent(row)
            }
        }
    }
}

/**
 * Клетка состояния одной ширины в каждой строке — и пустая: названия начинаются на одной линии. Телефон —
 * активному чату, с настройкой и известным состоянием — миниатюра в его правом нижнем углу; значок — ошибке,
 * ожиданию, отложенному вопросу и работе; точка — непросмотренному завершению. Для TalkBack точка названа, как
 * значок: состояния различаются и без зрения.
 */
@Composable
private fun StatusCell(
    status: RowStatus?,
    assets: PageAssets,
    dark: Boolean,
    muted: Color,
    backgroundIcon: BackgroundIcon,
    showStatusMiniature: Boolean,
    surface: Color,
) {
    val unread = status is RowStatus.Status && status.kind == StatusKind.UNREAD
    // Точка — единственное состояние без контуров: её описание клетка несёт сама.
    val dotTint = if (unread) assets.tintArgb(PageAssets.UNREAD, dark) else null
    // Описание — только когда точка нарисована: без цвета роли клетка пустая.
    val dotLabel = if (dotTint != null) stringResource(R.string.status_unread) else null
    Box(
        modifier = Modifier
            .size(ICON_SLOT)
            .then(if (dotLabel != null) Modifier.semantics { contentDescription = dotLabel } else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        when (status) {
            is RowStatus.Active -> {
                Glyph(
                    paths = assets.paths(PageAssets.ACTIVE_CHAT),
                    tint = assets.tintArgb(PageAssets.SUCCESS, dark),
                    label = R.string.chat_active_icon,
                    spinMillis = null,
                )
                val state = status.status
                val miniature = status.miniature(showStatusMiniature, backgroundIcon)
                val miniTint = when {
                    state == null -> null
                    state.kind == StatusKind.UNREAD -> assets.tintArgb(PageAssets.UNREAD, dark)
                    // Цвет — как у значка прочей строки того же состояния; без роли — приглушённый.
                    else -> state.kind.role?.let { assets.tintArgb(it, dark) } ?: muted.toArgb()
                }
                if (miniature != null && state != null && miniTint != null) {
                    // Группа у правого нижнего угла клетки со сдвигом наружу: клетка не режет, вырез выходит в зазор.
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .offset(x = MINI_OVERHANG, y = MINI_OVERHANG)
                            .size(MINI_CUT),
                        contentAlignment = Alignment.Center,
                    ) {
                        // Порядок: телефон, круг цвета фона строки, миниатюра — контур телефона вокруг неё вырезан.
                        Box(modifier = Modifier.size(MINI_CUT).background(surface, CircleShape))
                        if (state.kind == StatusKind.UNREAD) {
                            val description = stringResource(R.string.status_unread)
                            Box(modifier = Modifier.semantics { contentDescription = description }) {
                                Dot(miniTint)
                            }
                        } else {
                            Glyph(
                                paths = assets.paths(miniature.icon),
                                tint = miniTint,
                                label = state.label,
                                spinMillis = miniature.spinMillis,
                                size = MINI_SIZE,
                                strokeWidth = MINI_STROKE,
                            )
                        }
                    }
                }
            }
            null -> Unit
            is RowStatus.Status -> if (unread) {
                // Цвета роли нет — точки нет: пустая клетка лучше точки чужого цвета, клетка остаётся на месте.
                if (dotTint != null) Dot(dotTint)
            } else {
                val glyph = status.glyph(backgroundIcon)
                Glyph(
                    paths = assets.paths(glyph.icon),
                    // Цвет даёт роль состояния; без роли — приглушённый цвет стиля страницы, без него тема:
                    // спиннер, отложенное и песочные часы.
                    tint = status.kind.role?.let { assets.tintArgb(it, dark) } ?: muted.toArgb(),
                    label = status.label,
                    spinMillis = glyph.spinMillis,
                )
            }
        }
    }
}

/** Точка непросмотренного завершения — как в списке страницы: 7 px. */
@Composable
private fun Dot(tint: Int) {
    Box(
        modifier = Modifier
            .size(DOT_SIZE)
            .background(Color(tint), CircleShape),
    )
}

/**
 * Значок состояния по контурам страницы. [spinMillis] — период оборота; null — неподвижный значок.
 * [size] — поле значка, [strokeWidth] — штрих контуров: миниатюра рисуется той же функцией, что крупный значок.
 * Переход держится под ключом периода: у идущей InfiniteTransition смена одной длительности не применяется,
 * а чат, перешедший из работы в фон при открытом списке, должен сменить скорость без переоткрытия.
 */
@Composable
private fun Glyph(
    paths: List<String>,
    tint: Int?,
    label: Int,
    spinMillis: Long?,
    size: Dp = ICON_SIZE,
    strokeWidth: Float = STROKE_WIDTH,
) {
    if (tint == null) return
    val description = stringResource(label)
    val modifier = Modifier.size(size)
    if (spinMillis == null) {
        PageIcon(
            paths = paths,
            tint = Color(tint),
            modifier = modifier,
            contentDescription = description,
            strokeWidth = strokeWidth,
        )
        return
    }
    key(spinMillis) {
        // Слой вращается без рекомпозиции; анимация живёт, только пока строка в композиции — пока открыт диалог.
        val turn = rememberInfiniteTransition(label = "status-spinner")
        val angle by turn.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(spinMillis.toInt(), easing = LinearEasing)),
            label = "angle",
        )
        PageIcon(
            paths = paths,
            tint = Color(tint),
            modifier = modifier.graphicsLayer { rotationZ = angle },
            contentDescription = description,
            strokeWidth = strokeWidth,
        )
    }
}

/** Значок состояния строки: имя контуров и период оборота; null — значок неподвижен. */
internal data class RowGlyph(val icon: String, val spinMillis: Long?)

/**
 * Вид значка состояния в строке списка. Чат в работе вращается за секунду при любом положении настройки;
 * чат «в фоне» — по [background]; прочие состояния держат свой значок без вращения.
 */
internal fun RowStatus.Status.glyph(background: BackgroundIcon): RowGlyph {
    if (kind != StatusKind.RUNNING) return RowGlyph(kind.icon, null)
    if (!this.background) return RowGlyph(PageAssets.RUNNING, SPIN_MILLIS)
    return when (background) {
        BackgroundIcon.STATIC -> RowGlyph(PageAssets.RUNNING, null)
        BackgroundIcon.SLOW -> RowGlyph(PageAssets.RUNNING, SLOW_SPIN_MILLIS)
        BackgroundIcon.MEDIUM -> RowGlyph(PageAssets.RUNNING, MEDIUM_SPIN_MILLIS)
        BackgroundIcon.FAST -> RowGlyph(PageAssets.RUNNING, SPIN_MILLIS)
        BackgroundIcon.HOURGLASS -> RowGlyph(PageAssets.BACKGROUND, null)
    }
}

private val StatusKind.icon: String
    get() = when (this) {
        StatusKind.ERROR -> PageAssets.ERROR
        StatusKind.PERMISSION -> PageAssets.PERMISSION
        StatusKind.INPUT -> PageAssets.INPUT
        StatusKind.SNOOZED -> PageAssets.SNOOZED
        StatusKind.RUNNING -> PageAssets.RUNNING
        StatusKind.UNREAD -> PageAssets.UNREAD
    }

// Цвета страницы: ошибка — destructive, подтверждение — warning, вопрос — question; остальным роль не нужна.
internal val StatusKind.role: String?
    get() = when (this) {
        StatusKind.ERROR -> PageAssets.DESTRUCTIVE
        StatusKind.PERMISSION -> PageAssets.WARNING
        StatusKind.INPUT -> PageAssets.QUESTION
        else -> null
    }

private val StatusKind.label: Int
    get() = when (this) {
        StatusKind.ERROR -> R.string.status_error
        StatusKind.PERMISSION -> R.string.status_permission
        StatusKind.INPUT -> R.string.status_input
        StatusKind.SNOOZED -> R.string.status_snoozed
        StatusKind.RUNNING -> R.string.status_running
        StatusKind.UNREAD -> R.string.status_unread
    }

/** Подпись значка: чат «в фоне» при любом положении настройки зовётся иначе. */
private val RowStatus.Status.label: Int
    get() = if (background) R.string.status_background else kind.label

/**
 * Текст строки имени проекта: имя проекта; пустое имя — чат вне проектов, подпись [outsideLabel] даёт приложение
 * (тексты интерфейса через мост не ходят); неизвестный проект — пустая строка, строка держит высоту.
 */
internal fun projectLabel(project: String?, outsideLabel: String): String = when {
    project == null -> ""
    project.isEmpty() -> outsideLabel
    project.isBlank() -> ""
    else -> project
}
