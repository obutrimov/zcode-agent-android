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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.unit.dp
import ru.obutrimov.zcodeagent.R
import ru.obutrimov.zcodeagent.chat.RowStatus
import ru.obutrimov.zcodeagent.chat.StatusKind
import ru.obutrimov.zcodeagent.icons.PageAssets
import ru.obutrimov.zcodeagent.icons.PageIcon

// Клетка значка одна во всех строках списков чатов: в строке активного чата и состояния в ней стоит значок 14 dp.
internal val ICON_SLOT = 16.dp
internal val ICON_SIZE = 14.dp
internal val ICON_GAP = 8.dp

// Точка непросмотренного завершения — как в списке страницы: 7 px, цвет фона bg-icon-blue.
private val DOT_SIZE = 7.dp
private val SPIN_MILLIS = 1000

/**
 * Строка списка чатов — избранного и активных: клетка состояния, две строки текста и содержимое [trailing] в конце.
 * Первая строка — [project], имя проекта приглушённым текстом меньшего размера, вторая — название. Клетка одной
 * ширины во всех строках, строка имени — одной высоты: названия начинаются на одной линии. Цвета и размеры текста —
 * из стиля страницы [page], когда она его прислала; до того строка остаётся в теме приложения.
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
    trailing: @Composable (() -> Unit)? = null,
) {
    val dark = isSystemInDarkTheme()
    val text = rowText(page)
    // Приглушённый цвет: страницы — со стилем, иначе темы приложения. Так крашены имя проекта и значки без роли цвета.
    val muted = page.mutedColor(MaterialTheme.colorScheme.onSurfaceVariant)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatusCell(status, assets, dark, muted)
        Spacer(modifier = Modifier.width(ICON_GAP))
        Column(modifier = Modifier.weight(1f)) {
            val projectStyle = rowStyle(MaterialTheme.typography.bodyMedium, text.project, text.projectLine, page)
            ProjectLine(project, projectStyle, muted)
            Text(
                text = title,
                style = rowStyle(MaterialTheme.typography.bodyLarge, text.title, text.titleLine, page),
                color = page.textColor(),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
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
 * Клетка состояния одной ширины в каждой строке — и пустая: названия начинаются на одной линии. Телефон —
 * активному чату; значок — ошибке, ожиданию, отложенному вопросу и работе; точка — непросмотренному завершению.
 * Для TalkBack точка названа, как значок: состояния различаются и без зрения.
 */
@Composable
private fun StatusCell(status: RowStatus?, assets: PageAssets, dark: Boolean, muted: Color) {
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
            RowStatus.Active -> Glyph(
                paths = assets.paths(PageAssets.ACTIVE_CHAT),
                tint = assets.tintArgb(PageAssets.SUCCESS, dark),
                label = R.string.chat_active_icon,
                spinning = false,
            )
            null -> Unit
            is RowStatus.Status -> if (unread) {
                // Цвета роли нет — точки нет: пустая клетка лучше точки чужого цвета, клетка остаётся на месте.
                if (dotTint != null) Dot(dotTint)
            } else {
                Glyph(
                    paths = assets.paths(status.kind.icon),
                    // Спиннер и знак вопроса страница рисует приглушённым цветом: его даёт стиль страницы,
                    // без него — тема приложения.
                    tint = status.kind.role?.let { assets.tintArgb(it, dark) } ?: muted.toArgb(),
                    label = status.label,
                    spinning = status.kind == StatusKind.RUNNING && !status.background,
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

/** Значок состояния по контурам страницы; вращающийся — спиннер работы, оборот в секунду, как на странице. */
@Composable
private fun Glyph(paths: List<String>, tint: Int?, label: Int, spinning: Boolean) {
    if (tint == null) return
    val description = stringResource(label)
    val modifier = Modifier.size(ICON_SIZE)
    if (!spinning) {
        PageIcon(paths = paths, tint = Color(tint), modifier = modifier, contentDescription = description)
        return
    }
    // Слой вращается без рекомпозиции; анимация живёт, только пока строка в композиции — пока открыт диалог.
    val turn = rememberInfiniteTransition(label = "status-spinner")
    val angle by turn.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(SPIN_MILLIS, easing = LinearEasing)),
        label = "angle",
    )
    PageIcon(
        paths = paths,
        tint = Color(tint),
        modifier = modifier.graphicsLayer { rotationZ = angle },
        contentDescription = description,
    )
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

// Цвета страницы: ошибка — destructive, предупреждение (подтверждение, отложено) — warning; остальным роль не нужна.
private val StatusKind.role: String?
    get() = when (this) {
        StatusKind.ERROR -> PageAssets.DESTRUCTIVE
        StatusKind.PERMISSION, StatusKind.SNOOZED -> PageAssets.WARNING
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

/** Подпись значка: чат «в фоне» — тот же спиннер без вращения, но зовётся иначе. */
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
