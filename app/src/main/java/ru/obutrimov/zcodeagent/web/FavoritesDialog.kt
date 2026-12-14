package ru.obutrimov.zcodeagent.web

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import ru.obutrimov.zcodeagent.R
import ru.obutrimov.zcodeagent.chat.ActiveChat
import ru.obutrimov.zcodeagent.chat.ChatRef
import ru.obutrimov.zcodeagent.chat.RowStatus
import ru.obutrimov.zcodeagent.chat.rowStatusOf
import ru.obutrimov.zcodeagent.icons.PageAssets

/**
 * Избранные чаты: строка «значок состояния, имя проекта, название и звезда в конце». Активному чату — открытому
 * странице — предшествует зелёный телефон, прочим на его месте стоит состояние из [statuses], если оно известно;
 * названия начинаются на одной линии. Нажатие на строку закрывает диалог и переключает чат, нажатие на звезду
 * убирает чат из избранного, диалог остаётся открытым. Цвета и размеры текста — из стиля страницы [page], когда
 * она его прислала; до того — тема приложения.
 */
@Composable
fun FavoritesDialog(
    favorites: List<ChatRef>,
    onPick: (ChatRef) -> Unit,
    onRemove: (ChatRef) -> Unit,
    onClose: () -> Unit,
    active: ChatRef? = null,
    assets: PageAssets = PageAssets(),
    statuses: List<ActiveChat> = emptyList(),
    page: PageStyle? = null,
) {
    // Цвета диалога — из стиля страницы; без него — стандартный диалог Material, как прежде.
    val colors = listColors(
        page,
        ListColors(AlertDialogDefaults.containerColor, AlertDialogDefaults.titleContentColor, AlertDialogDefaults.textContentColor),
    )
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = colors.container,
        titleContentColor = colors.title,
        textContentColor = colors.text,
        title = { Text(stringResource(R.string.favorites_title), style = listTitleStyle(page)) },
        text = {
            if (favorites.isEmpty()) {
                Text(stringResource(R.string.favorites_empty))
            } else {
                Column(
                    modifier = Modifier
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    favorites.forEach { ref ->
                        ChatRow(
                            title = ref.title,
                            project = ref.project,
                            page = page,
                            status = rowStatusOf(ref, active, statuses),
                            assets = assets,
                            onClick = { onPick(ref) },
                            trailing = {
                                IconButton(onClick = { onRemove(ref) }, modifier = Modifier.size(40.dp)) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_star_filled),
                                        contentDescription = stringResource(R.string.favorites_remove),
                                        // Звезда — приглушённый цвет страницы; без её стиля — цвет текста темы, как прежде.
                                        tint = page.mutedColor(MaterialTheme.colorScheme.onSurface),
                                    )
                                }
                            },
                        )
                    }
                }
            }
        },
        confirmButton = {
            // Со стилем страницы кнопка — цветом её текста; без стиля — как прежде.
            TextButton(onClick = onClose, colors = listButtonColors(page)) {
                Text(stringResource(R.string.action_close))
            }
        },
    )
}
