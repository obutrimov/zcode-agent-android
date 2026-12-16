package ru.obutrimov.zcodeagent.web

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import ru.obutrimov.zcodeagent.R
import ru.obutrimov.zcodeagent.chat.ActiveChat
import ru.obutrimov.zcodeagent.chat.ChatOrderEntry
import ru.obutrimov.zcodeagent.chat.ChatRef
import ru.obutrimov.zcodeagent.chat.chatTree
import ru.obutrimov.zcodeagent.chat.rowStatusOf
import ru.obutrimov.zcodeagent.chat.toChatTreeItem
import ru.obutrimov.zcodeagent.icons.PageAssets
import ru.obutrimov.zcodeagent.settings.BackgroundIcon
import ru.obutrimov.zcodeagent.settings.TitleScrollSpeed

/**
 * Активные чаты — в работе и требующие внимания, деревом по проектам в порядке страницы: заголовок проекта и
 * строки одной линии; закреплённый чат помечен приглушённым значком pin, общий раздел закреплённых — по
 * [pinnedGlobal]. Нажатие на строку закрывает диалог и открывает чат; открытому сейчас чату шим ставит состояние
 * на общих основаниях, а строка показывает ему телефон — по умолчанию с миниатюрой этого состояния в правом
 * нижнем углу ([showStatusMiniature]); при выключенной настройке остаётся только телефон. Цвета и размеры текста —
 * из стиля страницы [page], когда она его прислала; до того — тема приложения.
 */
@Composable
fun ActiveChatsDialog(
    items: List<ActiveChat>,
    current: ChatRef?,
    assets: PageAssets,
    onPick: (ChatRef) -> Unit,
    onClose: () -> Unit,
    page: PageStyle? = null,
    autoScrollTitles: Boolean = false,
    titleScrollSpeed: TitleScrollSpeed = TitleScrollSpeed.DEFAULT,
    backgroundIcon: BackgroundIcon = BackgroundIcon.STATIC,
    showStatusMiniature: Boolean = true,
    orders: Map<String, ChatOrderEntry> = emptyMap(),
    pinnedGlobal: Boolean = false,
) {
    // Цвета диалога — из стиля страницы; без него — стандартный диалог Material, как прежде.
    val colors = listColors(
        page,
        ListColors(AlertDialogDefaults.containerColor, AlertDialogDefaults.titleContentColor, AlertDialogDefaults.textContentColor),
    )
    val tree = remember(items, orders, pinnedGlobal) {
        chatTree(items.map { it.toChatTreeItem() }, orders, pinnedGlobal)
    }
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = colors.container,
        titleContentColor = colors.title,
        textContentColor = colors.text,
        title = { Text(stringResource(R.string.chats_active_title), style = listTitleStyle(page)) },
        text = {
            if (items.isEmpty()) {
                Text(stringResource(R.string.chats_active_empty))
            } else {
                // Список ленивый: бегущая строка анимируется у составленных строк — только видимые.
                ChatTreeRows(rows = tree, page = page) { row ->
                    val ref = row.chat.toRef()
                    ChatRow(
                        title = row.chat.title,
                        status = rowStatusOf(ref, current, items),
                        page = page,
                        titleScroll = if (autoScrollTitles) titleScrollSpeed else null,
                        backgroundIcon = backgroundIcon,
                        showStatusMiniature = showStatusMiniature,
                        oneLine = true,
                        pinned = row.pinned,
                        assets = assets,
                        onClick = { onPick(ref) },
                    )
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
