package ru.obutrimov.zcodeagent.web

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import ru.obutrimov.zcodeagent.R

/**
 * Плашка поверх принятой страницы: ссылка устарела. Веб-клиент сам объясняет причину и предлагает перезагрузку,
 * но открыть сканер QR-кода из его экрана нельзя — кнопку даёт приложение. Уходит, когда страница меняется.
 */
@Composable
fun LinkExpiredBanner(onScanQr: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(
                text = stringResource(R.string.link_expired_text),
                style = MaterialTheme.typography.bodyMedium,
            )
            Button(onClick = onScanQr, modifier = Modifier.padding(top = 8.dp)) {
                Text(stringResource(R.string.action_scan_new_qr))
            }
        }
    }
}
