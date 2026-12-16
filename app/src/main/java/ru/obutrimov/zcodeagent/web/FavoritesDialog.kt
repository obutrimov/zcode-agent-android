package ru.obutrimov.zcodeagent.web

import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import ru.obutrimov.zcodeagent.R
import ru.obutrimov.zcodeagent.chat.ActiveChat
import ru.obutrimov.zcodeagent.chat.ChatOrderEntry
import ru.obutrimov.zcodeagent.chat.ChatRef
import ru.obutrimov.zcodeagent.chat.RowStatus
import ru.obutrimov.zcodeagent.chat.activeChatFor
import ru.obutrimov.zcodeagent.chat.chatTree
import ru.obutrimov.zcodeagent.chat.rowStatusOf
import ru.obutrimov.zcodeagent.chat.toChatTreeItem
import ru.obutrimov.zcodeagent.icons.PageAssets
import ru.obutrimov.zcodeagent.settings.BackgroundIcon
import ru.obutrimov.zcodeagent.settings.TitleScrollSpeed

/**
 * Избранные чаты: строка «значок состояния, имя проекта, название и звезда в конце». Активному чату — открытому
 * странице — предшествует зелёный телефон; по умолчанию на нём в правом нижнем углу стоит миниатюра его состояния
 * из [statuses] ([showStatusMiniature]), при выключенной настройке остаётся только телефон. Прочим чатам на месте
 * телефона стоит состояние из [statuses], если оно известно; названия начинаются на одной линии. Нажатие на
 * строку закрывает диалог и переключает чат, нажатие на звезду убирает чат из избранного, диалог остаётся открытым.
 * Цвета и размеры текста — из стиля страницы [page], когда она его прислала; до того — тема приложения.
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
    autoScrollTitles: Boolean = false,
    titleScrollSpeed: TitleScrollSpeed = TitleScrollSpeed.DEFAULT,
    backgroundIcon: BackgroundIcon = BackgroundIcon.STATIC,
    showStatusMiniature: Boolean = true,
    favoritesTree: Boolean = true,
    pinnedGlobal: Boolean = false,
    orders: Map<String, ChatOrderEntry> = emptyMap(),
) {
    // Цвета диалога — из стиля страницы; без него — стандартный диалог Material, как прежде.
    val colors = listColors(
        page,
        ListColors(AlertDialogDefaults.containerColor, AlertDialogDefaults.titleContentColor, AlertDialogDefaults.textContentColor),
    )
    val tree = remember(favorites, statuses, orders, pinnedGlobal) {
        val known = favorites.map { ref ->
            val active = activeChatFor(ref, statuses)
            ref.toChatTreeItem(
                kind = active?.kind,
                background = active?.background == true,
                pinned = active?.pinned == true,
            )
        }
        chatTree(known, orders, pinnedGlobal)
    }
    val star: @Composable (ChatRef) -> Unit = { ref ->
        IconButton(onClick = { onRemove(ref) }, modifier = Modifier.size(40.dp)) {
            Icon(
                painter = painterResource(R.drawable.ic_star_filled),
                contentDescription = stringResource(R.string.favorites_remove),
                // Звезда — приглушённый цвет страницы; без её стиля — цвет текста темы, как прежде.
                tint = page.mutedColor(MaterialTheme.colorScheme.onSurface),
            )
        }
    }
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = colors.container,
        titleContentColor = colors.title,
        textContentColor = colors.text,
        title = { Text(stringResource(R.string.favorites_title), style = listTitleStyle(page)) },
        text = {
            if (favorites.isEmpty()) {
                Text(stringResource(R.string.favorites_empty))
            } else if (favoritesTree) {
                // Дерево по проектам в порядке страницы; звезда остаётся в конце строки.
                ChatTreeRows(rows = tree, page = page) { row ->
                    val ref = row.chat.toRef()
                    ChatRow(
                        title = row.chat.title,
                        status = rowStatusOf(ref, active, statuses),
                        page = page,
                        titleScroll = if (autoScrollTitles) titleScrollSpeed else null,
                        backgroundIcon = backgroundIcon,
                        showStatusMiniature = showStatusMiniature,
                        oneLine = true,
                        pinned = row.pinned,
                        assets = assets,
                        onClick = { onPick(ref) },
                        trailing = { star(ref) },
                    )
                }
            } else {
                // Прежний плоский вид: две строки, имя проекта в каждой, без pin.
                LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                    items(favorites) { ref ->
                        ChatRow(
                            title = ref.title,
                            project = ref.project,
                            page = page,
                            titleScroll = if (autoScrollTitles) titleScrollSpeed else null,
                            backgroundIcon = backgroundIcon,
                            showStatusMiniature = showStatusMiniature,
                            status = rowStatusOf(ref, active, statuses),
                            assets = assets,
                            onClick = { onPick(ref) },
                            trailing = { star(ref) },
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
