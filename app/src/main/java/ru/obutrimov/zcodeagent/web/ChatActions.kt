package ru.obutrimov.zcodeagent.web

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import ru.obutrimov.zcodeagent.R
import ru.obutrimov.zcodeagent.chat.ChatHeader
import ru.obutrimov.zcodeagent.settings.AppSettings

/**
 * Кнопки шапки перед «Ещё» по [buttons], слева направо: активные чаты, предыдущий чат, звезда избранного
 * текущего чата, список избранного. Выключенная настройка убирает свою кнопку целиком: «Активные чаты»,
 * «Предыдущий чат» или обе кнопки избранного — звезду и список вместе. Звезда и список избранного стоят рядом;
 * без чата выключена только звезда — списки пусты, когда чатов в них нет. Пока показано наложение сканера QR
 * ([enabled] — false), кнопки выключены — как меню шапки.
 */
@Composable
fun ChatActions(
    buttons: ChatButtons,
    chat: ChatHeader,
    onOpenActive: () -> Unit,
    onPreviousChat: () -> Unit,
    onToggleFavorite: () -> Unit,
    onOpenFavorites: () -> Unit,
    enabled: Boolean = true,
) {
    if (buttons.active) {
        HeaderIcon(
            icon = R.drawable.ic_list_active,
            label = stringResource(R.string.chats_active_open),
            enabled = enabled,
            onClick = onOpenActive,
        )
    }
    if (buttons.previous) {
        HeaderIcon(
            icon = R.drawable.ic_swap_chats,
            label = stringResource(R.string.chat_previous),
            enabled = enabled && chat.previous != null,
            onClick = onPreviousChat,
        )
    }
    if (buttons.favorites) {
        val favorite = chat.currentFavorite
        HeaderIcon(
            icon = if (favorite) R.drawable.ic_star_filled else R.drawable.ic_star,
            label = stringResource(if (favorite) R.string.chat_favorite_remove else R.string.chat_favorite_add),
            enabled = enabled && chat.current != null,
            onClick = onToggleFavorite,
        )
        HeaderIcon(
            icon = R.drawable.ic_list_favorites,
            label = stringResource(R.string.chat_favorites_open),
            enabled = enabled,
            onClick = onOpenFavorites,
        )
    }
}

/** Какие кнопки шапки стоят перед «Ещё». */
data class ChatButtons(
    val active: Boolean,
    val previous: Boolean,
    val favorites: Boolean,
)

/** Кнопки шапки по настройкам: звезда и список избранного скрываются одной настройкой. */
fun chatButtons(settings: AppSettings): ChatButtons = ChatButtons(
    active = settings.showActiveChatsButton,
    previous = settings.showPreviousChatButton,
    favorites = settings.showFavoritesButtons,
)

@Composable
private fun HeaderIcon(icon: Int, label: String, enabled: Boolean, onClick: () -> Unit) {
    // Краска задана явно, как у кнопки меню; IconButton с явной краской не приглушает выключенную кнопку.
    val tint = MaterialTheme.colorScheme.onSurface
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(40.dp)) {
        Icon(
            painter = painterResource(icon),
            contentDescription = label,
            tint = if (enabled) tint else tint.copy(alpha = DISABLED_ALPHA),
        )
    }
}

private const val DISABLED_ALPHA = 0.38f
