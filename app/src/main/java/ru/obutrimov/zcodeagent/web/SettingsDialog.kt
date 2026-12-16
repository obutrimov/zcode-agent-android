package ru.obutrimov.zcodeagent.web

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.IntentCompat
import ru.obutrimov.zcodeagent.BuildConfig
import ru.obutrimov.zcodeagent.R
import ru.obutrimov.zcodeagent.chat.PageProject
import ru.obutrimov.zcodeagent.settings.AppLanguage
import ru.obutrimov.zcodeagent.settings.AppSettings
import ru.obutrimov.zcodeagent.settings.BackgroundIcon
import ru.obutrimov.zcodeagent.settings.SessionNotice
import ru.obutrimov.zcodeagent.settings.TitleScrollSpeed
import ru.obutrimov.zcodeagent.settings.normalizeDedupWindowSeconds

/**
 * Настройки показа уведомлений, фоновой работы и производительности страницы на весь экран. Кнопки
 * «Сохранить» нет: каждое изменение сразу уходит в [onChange].
 */
@Composable
fun SettingsDialog(
    settings: AppSettings,
    onChange: (AppSettings) -> Unit,
    onClose: () -> Unit,
    background: BackgroundStatus = BackgroundStatus(),
    onOpenBackgroundAction: (BackgroundAction) -> Unit = {},
    projects: List<PageProject> = emptyList(),
) {
    // Текст поля держится отдельно от настройки. Ввод очищает поле или оказывается
    // нечислом — настройка сразу получает значение по умолчанию, но поле не должно
    // перебивать ввод: иначе стереть число будет нельзя.
    var windowText by rememberSaveable { mutableStateOf(settings.dedupWindowSeconds.toString()) }
    var showAutoProjects by rememberSaveable { mutableStateOf(false) }

    // Правки копируются из локального снимка, а не из параметра прошлой композиции:
    // пока родитель перечитывает DataStore, вторая правка не должна затирать первую.
    var local by remember { mutableStateOf(settings) }

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .systemBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.settings_title),
                    style = MaterialTheme.typography.headlineSmall,
                )
                Text(
                    text = stringResource(R.string.settings_language_header),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // Три радиокнопки — одна группа: экранный диктор объявляет их набором и водит по ним вместе.
                Column(modifier = Modifier.selectableGroup()) {
                    AppLanguage.entries.forEach { language ->
                        SettingsRadio(
                            label = stringResource(languageLabel(language)),
                            hint = stringResource(languageHint(language)),
                            selected = local.appLanguage == language,
                            onClick = {
                                local = local.copy(appLanguage = language)
                                onChange(local)
                            },
                        )
                    }
                }
                OutlinedTextField(
                    value = windowText,
                    onValueChange = { text ->
                        windowText = text
                        local = local.copy(dedupWindowSeconds = normalizeDedupWindowSeconds(text))
                        onChange(local)
                    },
                    label = { Text(stringResource(R.string.settings_dedup_window_label)) },
                    supportingText = { Text(stringResource(R.string.settings_dedup_window_hint)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                SettingsSwitch(
                    label = stringResource(R.string.settings_suppress_when_active),
                    checked = local.suppressWhenActive,
                    onCheckedChange = {
                        local = local.copy(suppressWhenActive = it)
                        onChange(local)
                    },
                )
                Text(
                    text = stringResource(R.string.settings_open_chat_header),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // Три флага ниже имеют смысл только без общего подавления.
                val openChatEnabled = !local.suppressWhenActive
                SettingsSwitch(
                    label = stringResource(R.string.settings_skip_task_done),
                    checked = local.skipOpenChatDone,
                    onCheckedChange = {
                        local = local.copy(skipOpenChatDone = it)
                        onChange(local)
                    },
                    enabled = openChatEnabled,
                )
                SettingsSwitch(
                    label = stringResource(R.string.settings_skip_task_failed),
                    checked = local.skipOpenChatFailed,
                    onCheckedChange = {
                        local = local.copy(skipOpenChatFailed = it)
                        onChange(local)
                    },
                    enabled = openChatEnabled,
                )
                SettingsSwitch(
                    label = stringResource(R.string.settings_skip_needs_input),
                    checked = local.skipOpenChatInput,
                    onCheckedChange = {
                        local = local.copy(skipOpenChatInput = it)
                        onChange(local)
                    },
                    enabled = openChatEnabled,
                )
                // Связь уведомления с чатом (пункты 7.30 и 7.36): от общего подавления не зависит — уведомления
                // приходят из фона и тоже снимаются и объединяются.
                SettingsSwitch(
                    label = stringResource(R.string.settings_clear_notices),
                    checked = local.clearNoticesOnOpen,
                    onCheckedChange = {
                        local = local.copy(clearNoticesOnOpen = it)
                        onChange(local)
                    },
                    hint = stringResource(R.string.settings_clear_notices_hint),
                )
                SettingsSwitch(
                    label = stringResource(R.string.settings_merge_notices),
                    checked = local.mergeChatNotices,
                    onCheckedChange = {
                        local = local.copy(mergeChatNotices = it)
                        onChange(local)
                    },
                    hint = stringResource(R.string.settings_merge_notices_hint),
                )
                SettingsSwitch(
                    label = stringResource(R.string.settings_notify_all_chats),
                    checked = local.notifyAllChats,
                    onCheckedChange = {
                        local = local.copy(notifyAllChats = it)
                        onChange(local)
                    },
                    hint = stringResource(R.string.settings_notify_all_chats_hint),
                )
                Text(
                    text = stringResource(R.string.settings_session_notice_header),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // Три радиокнопки — одна группа: экранный диктор объявляет их набором и водит по ним вместе.
                Column(modifier = Modifier.selectableGroup()) {
                    SessionNotice.entries.forEach { notice ->
                        SettingsRadio(
                            label = stringResource(noticeLabel(notice)),
                            hint = stringResource(noticeHint(notice)),
                            selected = local.sessionNotice == notice,
                            onClick = {
                                local = local.copy(sessionNotice = notice)
                                onChange(local)
                            },
                        )
                    }
                }
                SettingsSwitch(
                    label = stringResource(R.string.settings_restore_session_notice),
                    checked = local.restoreSessionNotice,
                    onCheckedChange = {
                        local = local.copy(restoreSessionNotice = it)
                        onChange(local)
                    },
                    hint = stringResource(R.string.settings_restore_session_notice_hint),
                )
                SettingsSound(
                    sound = local.notificationSoundUri,
                    onSoundChange = { sound ->
                        local = local.copy(notificationSoundUri = sound)
                        onChange(local)
                    },
                )
                Text(
                    text = stringResource(R.string.settings_auto_header),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                SettingsSwitch(
                    label = stringResource(R.string.settings_auto_full_access),
                    checked = local.autoApproveFullAccess,
                    onCheckedChange = {
                        local = local.copy(autoApproveFullAccess = it)
                        onChange(local)
                    },
                    hint = stringResource(R.string.settings_auto_full_access_hint),
                )
                SettingsSwitch(
                    label = stringResource(R.string.settings_auto_full_access_confirm),
                    checked = local.autoApproveFullAccessConfirm,
                    onCheckedChange = {
                        local = local.copy(autoApproveFullAccessConfirm = it)
                        onChange(local)
                    },
                    hint = stringResource(R.string.settings_auto_full_access_confirm_hint),
                )
                SettingsSwitch(
                    label = stringResource(R.string.settings_auto_workflow),
                    checked = local.autoApproveWorkflow,
                    onCheckedChange = {
                        local = local.copy(autoApproveWorkflow = it)
                        onChange(local)
                    },
                    hint = stringResource(R.string.settings_auto_workflow_hint),
                )
                SettingsSwitch(
                    label = stringResource(R.string.settings_auto_subagents),
                    checked = local.autoApproveSubagents,
                    onCheckedChange = {
                        local = local.copy(autoApproveSubagents = it)
                        onChange(local)
                    },
                    hint = stringResource(R.string.settings_auto_subagents_hint),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showAutoProjects = true }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.settings_auto_projects),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Text(
                            text = stringResource(R.string.settings_auto_projects_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (showAutoProjects) {
                    AutoApproveProjectsDialog(
                        selected = local.autoApproveProjects,
                        projects = projects,
                        onToggle = { key ->
                            val current = local.autoApproveProjects
                            val next = if (key in current) current - key else current + key
                            local = local.copy(autoApproveProjects = next)
                            onChange(local)
                        },
                        onClose = { showAutoProjects = false },
                    )
                }
                SettingsSwitch(
                    label = stringResource(R.string.settings_open_last_chat),
                    checked = local.openLastChatOnStart,
                    onCheckedChange = {
                        local = local.copy(openLastChatOnStart = it)
                        onChange(local)
                    },
                    hint = stringResource(R.string.settings_open_last_chat_hint),
                )
                SettingsSwitch(
                    label = stringResource(R.string.settings_show_splash),
                    checked = local.showSplash,
                    onCheckedChange = {
                        local = local.copy(showSplash = it)
                        onChange(local)
                    },
                    hint = stringResource(R.string.settings_show_splash_hint),
                )
                SettingsSwitch(
                    label = stringResource(R.string.settings_use_last_working_link),
                    checked = local.useLastWorkingLink,
                    onCheckedChange = {
                        local = local.copy(useLastWorkingLink = it)
                        onChange(local)
                    },
                    hint = stringResource(R.string.settings_use_last_working_link_hint),
                )
                SettingsSwitch(
                    label = stringResource(R.string.settings_keep_awake),
                    checked = local.keepConnectionAwake,
                    onCheckedChange = {
                        local = local.copy(keepConnectionAwake = it)
                        onChange(local)
                    },
                    hint = stringResource(R.string.settings_keep_awake_hint),
                )
                SettingsSwitch(
                    label = stringResource(R.string.settings_retake_wake_lock),
                    checked = local.retakeWakeLock,
                    onCheckedChange = {
                        local = local.copy(retakeWakeLock = it)
                        onChange(local)
                    },
                    hint = stringResource(R.string.settings_retake_wake_lock_hint),
                )
                SettingsSwitch(
                    label = stringResource(R.string.settings_page_active_in_background),
                    checked = local.pageActiveInBackground,
                    onCheckedChange = {
                        local = local.copy(pageActiveInBackground = it)
                        onChange(local)
                    },
                    hint = stringResource(R.string.settings_page_active_in_background_hint),
                )
                SettingsSwitch(
                    label = stringResource(R.string.settings_pinch_zoom),
                    checked = local.pinchZoom,
                    onCheckedChange = {
                        local = local.copy(pinchZoom = it)
                        onChange(local)
                    },
                    hint = stringResource(R.string.settings_pinch_zoom_hint),
                )
                SettingsSwitch(
                    label = stringResource(R.string.settings_open_artifacts),
                    checked = local.openArtifacts,
                    onCheckedChange = {
                        local = local.copy(openArtifacts = it)
                        onChange(local)
                    },
                    hint = stringResource(R.string.settings_open_artifacts_hint),
                )
                Text(
                    text = stringResource(R.string.settings_perf_header),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                SettingsSwitch(
                    label = stringResource(R.string.settings_static_status_indicator),
                    checked = local.staticStatusIndicator,
                    onCheckedChange = {
                        local = local.copy(staticStatusIndicator = it)
                        onChange(local)
                    },
                    hint = stringResource(R.string.settings_static_status_indicator_hint),
                )
                SettingsSwitch(
                    label = stringResource(R.string.settings_static_status_text),
                    checked = local.staticStatusText,
                    onCheckedChange = {
                        local = local.copy(staticStatusText = it)
                        onChange(local)
                    },
                    hint = stringResource(R.string.settings_static_status_text_hint),
                )
                SettingsSwitch(
                    label = stringResource(R.string.settings_no_blur),
                    checked = local.noBackdropBlur,
                    onCheckedChange = {
                        local = local.copy(noBackdropBlur = it)
                        onChange(local)
                    },
                    hint = stringResource(R.string.settings_no_blur_hint),
                )
                SettingsSwitch(
                    label = stringResource(R.string.settings_block_telemetry),
                    checked = local.blockTelemetry,
                    onCheckedChange = {
                        local = local.copy(blockTelemetry = it)
                        onChange(local)
                    },
                    hint = stringResource(R.string.settings_block_telemetry_hint),
                )
                Text(
                    text = stringResource(R.string.settings_buttons_header),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // Скрытая настройкой кнопка не компонуется: не занимает места в шапке и недоступна экранному диктору.
                SettingsSwitch(
                    label = stringResource(R.string.settings_show_active_chats_button),
                    checked = local.showActiveChatsButton,
                    onCheckedChange = {
                        local = local.copy(showActiveChatsButton = it)
                        onChange(local)
                    },
                    hint = stringResource(R.string.settings_show_active_chats_button_hint),
                )
                SettingsSwitch(
                    label = stringResource(R.string.settings_show_previous_chat_button),
                    checked = local.showPreviousChatButton,
                    onCheckedChange = {
                        local = local.copy(showPreviousChatButton = it)
                        onChange(local)
                    },
                    hint = stringResource(R.string.settings_show_previous_chat_button_hint),
                )
                SettingsSwitch(
                    label = stringResource(R.string.settings_show_favorites_button),
                    checked = local.showFavoritesButtons,
                    onCheckedChange = {
                        local = local.copy(showFavoritesButtons = it)
                        onChange(local)
                    },
                    hint = stringResource(R.string.settings_show_favorites_button_hint),
                )
                Text(
                    text = stringResource(R.string.settings_list_header),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                SettingsSwitch(
                    label = stringResource(R.string.settings_auto_scroll_titles),
                    checked = local.autoScrollTitles,
                    onCheckedChange = {
                        local = local.copy(autoScrollTitles = it)
                        onChange(local)
                    },
                    hint = stringResource(R.string.settings_auto_scroll_titles_hint),
                )
                // Заголовок раздела служит подписью группы скорости; положение недоступно без автопрокрутки.
                Column(modifier = Modifier.selectableGroup()) {
                    TitleScrollSpeed.entries.forEach { speed ->
                        SettingsRadio(
                            label = stringResource(speed.titleRes),
                            hint = stringResource(speed.hintRes),
                            selected = local.titleScrollSpeed == speed,
                            enabled = local.autoScrollTitles,
                            onClick = {
                                local = local.copy(titleScrollSpeed = speed)
                                onChange(local)
                            },
                        )
                    }
                }
                BackgroundIconSetting(
                    selected = local.backgroundIcon,
                    onSelect = { icon ->
                        local = local.copy(backgroundIcon = icon)
                        onChange(local)
                    },
                )
                SettingsSwitch(
                    label = stringResource(R.string.settings_show_status_miniature),
                    checked = local.showStatusMiniature,
                    onCheckedChange = {
                        local = local.copy(showStatusMiniature = it)
                        onChange(local)
                    },
                    hint = stringResource(R.string.settings_show_status_miniature_hint),
                )
                SettingsSwitch(
                    label = stringResource(R.string.settings_favorites_tree),
                    checked = local.favoritesTree,
                    onCheckedChange = {
                        local = local.copy(favoritesTree = it)
                        onChange(local)
                    },
                    hint = stringResource(R.string.settings_favorites_tree_hint),
                )
                SettingsSwitch(
                    label = stringResource(R.string.settings_pinned_chats_global),
                    checked = local.pinnedChatsGlobal,
                    onCheckedChange = {
                        local = local.copy(pinnedChatsGlobal = it)
                        onChange(local)
                    },
                    hint = stringResource(R.string.settings_pinned_chats_global_hint),
                )
                Text(
                    text = stringResource(R.string.settings_chats_header),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                SettingsSwitch(
                    label = stringResource(R.string.settings_chat_refs),
                    checked = local.chatRefs,
                    onCheckedChange = {
                        local = local.copy(chatRefs = it)
                        onChange(local)
                    },
                    hint = stringResource(R.string.settings_chat_refs_hint),
                )
                BackgroundSection(status = background, settings = local, onOpen = onOpenBackgroundAction)
                Text(
                    text = stringResource(R.string.settings_security_header),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                SettingsSwitch(
                    label = stringResource(R.string.settings_hide_on_screenshots),
                    checked = local.hideOnScreenshots,
                    onCheckedChange = {
                        local = local.copy(hideOnScreenshots = it)
                        onChange(local)
                    },
                    hint = stringResource(R.string.settings_hide_on_screenshots_hint),
                )
                Text(
                    text = stringResource(R.string.settings_about_header),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = stringResource(
                        R.string.settings_about_version,
                        BuildConfig.VERSION_NAME,
                        BuildConfig.VERSION_CODE,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(
                    onClick = onClose,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.settings_close))
                }
            }
        }
    }
}

/**
 * Проекты автоодобрения: первой строкой чаты без проекта («Задачи»), затем живые проекты страницы по имени.
 * Пустая строка — ключ «Задач»; выбор сразу уходит в настройку.
 */
@Composable
private fun AutoApproveProjectsDialog(
    selected: List<String>,
    projects: List<PageProject>,
    onToggle: (String) -> Unit,
    onClose: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.settings_auto_projects_title)) },
        text = {
            Column {
                Text(
                    text = stringResource(R.string.settings_auto_projects_warning),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                LazyColumn(modifier = Modifier.heightIn(max = 360.dp).padding(top = 8.dp)) {
                    item {
                        ProjectCheckRow(
                            name = stringResource(R.string.chat_project_tasks),
                            checked = "" in selected,
                            onToggle = { onToggle("") },
                        )
                    }
                    items(projects.sortedBy { it.name }) { project ->
                        ProjectCheckRow(
                            name = project.name,
                            checked = project.key in selected,
                            onToggle = { onToggle(project.key) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onClose) {
                Text(stringResource(R.string.action_close))
            }
        },
    )
}

/** Строка проекта с флажком; переключается целиком. */
@Composable
private fun ProjectCheckRow(name: String, checked: Boolean, onToggle: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = { onToggle() })
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Text(
            text = name,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(start = 8.dp),
        )
    }
}

/**
 * Строка «подпись + Switch», переключается целиком. Switch передаёт состояние
 * строки: так тап по подписи работает, а узел доступности остаётся один.
 */
@Composable
private fun SettingsSwitch(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    hint: String? = null,
) {
    val labelColor = if (enabled) {
        MaterialTheme.colorScheme.onSurface
    } else {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
    }
    val hintColor = if (enabled) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        labelColor
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = labelColor,
            )
            if (hint != null) {
                Text(
                    text = hint,
                    style = MaterialTheme.typography.bodyMedium,
                    color = hintColor,
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
        )
    }
}

/** Строка «подпись + RadioButton» с пояснением; переключается целиком. Недоступное положение приглушено. */
@Composable
private fun SettingsRadio(
    label: String,
    hint: String,
    selected: Boolean,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = hint,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        RadioButton(selected = selected, onClick = null, enabled = enabled)
    }
}

/**
 * Выпадающий список «Значок чата в фоне»: поле только для чтения с названием положения и пояснением;
 * пункты меню несут название и пояснение. Выбор сразу уходит в настройку.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BackgroundIconSetting(selected: BackgroundIcon, onSelect: (BackgroundIcon) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val settingHint = stringResource(R.string.settings_background_icon_hint)
    val positionHint = stringResource(selected.hintRes)
    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = it },
        modifier = Modifier.fillMaxWidth(),
    ) {
        OutlinedTextField(
            value = stringResource(selected.labelRes),
            onValueChange = {},
            readOnly = true,
            label = { Text(stringResource(R.string.settings_background_icon_label)) },
            supportingText = { Text("$settingHint\n$positionHint") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            BackgroundIcon.entries.forEach { icon ->
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(
                                text = stringResource(icon.labelRes),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            Text(
                                text = stringResource(icon.hintRes),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    onClick = {
                        onSelect(icon)
                        expanded = false
                    },
                )
            }
        }
    }
}

private fun languageLabel(language: AppLanguage): Int = when (language) {
    AppLanguage.SYSTEM -> R.string.settings_language_system
    AppLanguage.RU -> R.string.settings_language_ru
    AppLanguage.EN -> R.string.settings_language_en
}

private fun languageHint(language: AppLanguage): Int = when (language) {
    AppLanguage.SYSTEM -> R.string.settings_language_system_hint
    AppLanguage.RU -> R.string.settings_language_ru_hint
    AppLanguage.EN -> R.string.settings_language_en_hint
}

private fun noticeLabel(notice: SessionNotice): Int = when (notice) {
    SessionNotice.QUIET -> R.string.settings_session_notice_quiet
    SessionNotice.REGULAR -> R.string.settings_session_notice_regular
    SessionNotice.NONE -> R.string.settings_session_notice_none
}

private fun noticeHint(notice: SessionNotice): Int = when (notice) {
    SessionNotice.QUIET -> R.string.settings_session_notice_quiet_hint
    SessionNotice.REGULAR -> R.string.settings_session_notice_regular_hint
    SessionNotice.NONE -> R.string.settings_session_notice_none_hint
}

/**
 * Строка «Звук уведомлений»: название текущего звука, выбор в системном выборщике и сброс на системный.
 * «По умолчанию» в выборщике даёт пустую настройку; без выборщика в системе остаётся сброс на системный звук.
 */
@Composable
private fun SettingsSound(sound: String, onSoundChange: (String) -> Unit) {
    val context = LocalContext.current
    val defaultLabel = stringResource(R.string.settings_sound_default)
    val missingLabel = stringResource(R.string.settings_sound_missing)
    val title = remember(sound, defaultLabel, missingLabel) { soundTitle(context, sound, defaultLabel, missingLabel) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val uri = result.data?.let {
                IntentCompat.getParcelableExtra(it, RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
            }
            onSoundChange(uri?.toString() ?: "")
        }
    }
    // Без выборщика в системе строка остаётся: сброс на системный звук работает и без него.
    val canPick = remember { ringtonePicker(sound).resolveActivity(context.packageManager) != null }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.settings_sound_label),
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                text = stringResource(R.string.settings_sound_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(
            onClick = { picker.launch(ringtonePicker(sound)) },
            enabled = canPick,
        ) {
            Text(stringResource(R.string.settings_sound_pick))
        }
        TextButton(
            onClick = { onSoundChange("") },
            enabled = sound.isNotEmpty(),
        ) {
            Text(stringResource(R.string.settings_sound_default))
        }
    }
}

private fun ringtonePicker(sound: String): Intent =
    Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
        putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_NOTIFICATION)
        putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
        putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
        putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, if (sound.isEmpty()) null else Uri.parse(sound))
    }

/** Название выбранного звука по данным системы; недоступный звук отмечается отдельной подписью. */
private fun soundTitle(context: Context, sound: String, defaultLabel: String, missingLabel: String): String {
    if (sound.isEmpty()) return defaultLabel
    return runCatching {
        @Suppress("DEPRECATION")
        RingtoneManager.getRingtone(context, Uri.parse(sound))?.getTitle(context)
    }.getOrNull() ?: missingLabel
}
