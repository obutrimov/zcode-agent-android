package ru.obutrimov.zcodeagent.web

import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import ru.obutrimov.zcodeagent.settings.BackgroundIcon
import ru.obutrimov.zcodeagent.settings.TitleScrollSpeed

/**
 * Выбор чата по отсылке, когда совпадений несколько: строки того же вида, что в списке активных чатов, — клетка
 * состояния, имя проекта и название. Пустого состояния нет: список приходит только непустым, а клетка состояния
 * остаётся на месте и без известного состояния. Нажатие на строку закрывает диалог и открывает чат.
 */
@Composable
fun RefPickerDialog(
    refs: List<ChatRef>,
    current: ChatRef?,
    active: List<ActiveChat>,
    assets: PageAssets,
    onPick: (ChatRef) -> Unit,
    onClose: () -> Unit,
    page: PageStyle? = null,
    autoScrollTitles: Boolean = false,
    titleScrollSpeed: TitleScrollSpeed = TitleScrollSpeed.DEFAULT,
    backgroundIcon: BackgroundIcon = BackgroundIcon.STATIC,
    showStatusMiniature: Boolean = true,
) {
    // Цвета диалога — из стиля страницы; без него — стандартный диалог Material, как в прочих списках чатов.
    val colors = listColors(
        page,
        ListColors(AlertDialogDefaults.containerColor, AlertDialogDefaults.titleContentColor, AlertDialogDefaults.textContentColor),
    )
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = colors.container,
        titleContentColor = colors.title,
        textContentColor = colors.text,
        title = { Text(stringResource(R.string.chat_refs_title), style = listTitleStyle(page)) },
        text = {
            LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                items(refs) { ref ->
                    ChatRow(
                        title = ref.title,
                        status = rowStatusOf(ref, current, active),
                        project = ref.project,
                        page = page,
                        titleScroll = if (autoScrollTitles) titleScrollSpeed else null,
                        backgroundIcon = backgroundIcon,
                        showStatusMiniature = showStatusMiniature,
                        oneLine = false,
                        assets = assets,
                        onClick = { onPick(ref) },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onClose, colors = listButtonColors(page)) {
                Text(stringResource(R.string.action_close))
            }
        },
    )
}