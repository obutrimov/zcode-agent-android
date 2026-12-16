package ru.obutrimov.zcodeagent.web

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ru.obutrimov.zcodeagent.R
import ru.obutrimov.zcodeagent.bridge.BridgeMessage

/** Текст заставки: действие появляется после чтения карточки; до него — общий вид запроса. */
@Composable
fun approvingSplashText(message: BridgeMessage.Approving): String {
    val chat = message.title?.takeIf { it.isNotBlank() }
        ?: message.project?.takeIf { it.isNotBlank() }
        ?: stringResource(R.string.chat_project_tasks)
    val action = when (message.action) {
        "full_access" -> stringResource(R.string.approved_notice_full_access)
        "workflow" -> stringResource(R.string.approved_notice_workflow)
        "subagent" -> stringResource(R.string.approved_notice_subagent)
        else -> null
    }
    return if (action == null) {
        stringResource(R.string.approving_splash_generic, chat)
    } else {
        stringResource(R.string.approving_splash_format, action, chat)
    }
}

/**
 * Заставка автоодобрения: закрывает весь экран и гасит касания, пока шим открывает чат, одобряет запрос
 * и возвращается. Системное «Назад» гасит таблица [backAction].
 */
@Composable
fun ApprovingSplash(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 32.dp),
        )
    }
}