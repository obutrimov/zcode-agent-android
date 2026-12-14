package ru.obutrimov.zcodeagent.web

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import ru.obutrimov.zcodeagent.R

/**
 * Окно авторизации поверх чата: основной WebView остаётся живым и продолжает
 * поллинг, пока пользователь проходит вход в popup.
 */
@Composable
fun OAuthDialog(window: OAuthPopupWindow, onClose: () -> Unit) {
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .systemBarsPadding(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.oauth_title))
                    TextButton(onClick = onClose) {
                        Text(stringResource(R.string.oauth_close))
                    }
                }
                // Ключ по окну: новое окно авторизации получает свой AndroidView,
                // а не уничтоженный контейнер предыдущего.
                key(window) {
                    AndroidView(
                        factory = { window.frame },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
}
