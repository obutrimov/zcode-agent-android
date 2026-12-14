package ru.obutrimov.zcodeagent.web

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import ru.obutrimov.zcodeagent.R
import ru.obutrimov.zcodeagent.chat.ActiveChat
import ru.obutrimov.zcodeagent.chat.ChatRef
import ru.obutrimov.zcodeagent.chat.rowStatusOf
import ru.obutrimov.zcodeagent.icons.PageAssets

/**
 * Активные чаты — в работе и требующие внимания, в порядке важности: та же строка, что в избранном, без звезды.
 * Нажатие на строку закрывает диалог и открывает чат; открытому сейчас чату шим ставит состояние на общих
 * основаниях, а строка показывает ему телефон. Цвета и размеры текста — из стиля страницы [page], когда она его
 * прислала; до того — тема приложения.
 */
@Composable
fun ActiveChatsDialog(
    items: List<ActiveChat>,
    current: ChatRef?,
    assets: PageAssets,
    onPick: (ChatRef) -> Unit,
    onClose: () -> Unit,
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
        title = { Text(stringResource(R.string.chats_active_title), style = listTitleStyle(page)) },
        text = {
            if (items.isEmpty()) {
                Text(stringResource(R.string.chats_active_empty))
            } else {
                Column(
                    modifier = Modifier
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    items.forEach { item ->
                        val ref = item.toRef()
                        ChatRow(
                            title = item.title,
                            project = ref.project,
                            page = page,
                            status = rowStatusOf(ref, current, items),
                            assets = assets,
                            onClick = { onPick(ref) },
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
