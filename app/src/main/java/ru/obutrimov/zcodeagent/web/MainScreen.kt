package ru.obutrimov.zcodeagent.web

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import ru.obutrimov.zcodeagent.R
import ru.obutrimov.zcodeagent.chat.ChatHeader
import ru.obutrimov.zcodeagent.chat.ActiveChat
import ru.obutrimov.zcodeagent.chat.ChatOrder
import ru.obutrimov.zcodeagent.chat.ChatRef
import ru.obutrimov.zcodeagent.chat.ChatState
import ru.obutrimov.zcodeagent.chat.PageProject
import ru.obutrimov.zcodeagent.contract.ZcodeContract
import ru.obutrimov.zcodeagent.diag.maskSid
import ru.obutrimov.zcodeagent.icons.PageAssets
import ru.obutrimov.zcodeagent.link.LinkError
import ru.obutrimov.zcodeagent.settings.AppSettings

/**
 * Оболочка экрана: TopAppBar с меню, содержимое по [state], инсеты через Scaffold.
 * Настройки показываются диалогом из меню, каждое изменение сразу уходит в [onSettingsChange].
 * На принятой странице перед «Ещё» стоят кнопки чатов по [chat]: активные чаты, предыдущий чат, звезда
 * избранного, список избранного — какие из них стоят, решают настройки показа кнопок шапки ([chatButtons]).
 * Значки для строк списков — из [assets]: активному чату телефон, состоянию —
 * его значок. Цвета и размеры текста списков — из стиля страницы [page], когда она его прислала; до того — тема
 * приложения.
 * Сканер QR-кода ссылки — наложение по [scanner]; годная ссылка уходит в [onScanned].
 * На экране неудачи устаревшей ссылки снизу стоит плашка с кнопкой сканирования ([pageFailure]).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    state: ScreenState,
    onDraftChange: (String) -> Unit,
    onOpen: () -> Unit,
    onOpenSaved: () -> Unit,
    onRetry: () -> Unit,
    onChangeLink: () -> Unit,
    onReload: () -> Unit,
    onDisconnect: () -> Unit,
    settings: AppSettings = AppSettings(),
    onSettingsChange: (AppSettings) -> Unit = {},
    background: BackgroundStatus = BackgroundStatus(),
    onOpenBackgroundAction: (BackgroundAction) -> Unit = {},
    modifier: Modifier = Modifier,
    dialogs: ChatDialogs = remember { ChatDialogs() },
    chat: ChatHeader = ChatHeader(),
    onPreviousChat: () -> Unit = {},
    onToggleFavorite: () -> Unit = {},
    onPickFavorite: (ChatRef) -> Unit = {},
    onRemoveFavorite: (ChatRef) -> Unit = {},
    active: List<ActiveChat> = emptyList(),
    onPickActiveChat: (ChatRef) -> Unit = {},
    onPickReference: (ChatRef) -> Unit = {},
    projects: List<PageProject> = emptyList(),
    assets: PageAssets = PageAssets(),
    page: PageStyle? = null,
    scanner: ScannerState = ScannerState.CLOSED,
    pageFailure: String? = null,
    onScanQr: () -> Unit = {},
    onScanned: (String) -> Unit = {},
    onScanRejected: () -> Unit = {},
    onScannerUnavailable: () -> Unit = {},
    onCloseScanner: () -> Unit = {},
    onOpenAppSettings: () -> Unit = {},
) {
    var menuExpanded by remember { mutableStateOf(false) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    // Диалог компонуется только на принятой странице: эффект закрывает его с уходом страницы, но позже композиции.
    val shown by dialogs.shown.collectAsState()
    // Ранги порядка страницы — из сообщения order шима; список активных уже упорядочен сообщением status.
    val orders by ChatOrder.state.collectAsState()
    // Кандидаты отсылки при нескольких совпадениях: непустой список открывает диалог выбора.
    val references by ChatState.references.collectAsState()
    val dialog = if (state is ScreenState.Content) shown else null
    // Строка автоодобрения — поверх страницы, без перехвата касаний: «Назад» и работа со страницей прежние.
    val approvedNotice by ApprovedNoticeState.text.collectAsState()
    LaunchedEffect(state) { dialogs.onPage(state) }
    LaunchedEffect(references) {
        if (references.isNotEmpty()) dialogs.show(ChatDialog.REFS)
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                expandedHeight = 40.dp,
                actions = {
                    // Кнопки чатов имеют смысл только на принятой странице с шимом; какие из них стоят — решают
                    // настройки показа кнопок шапки.
                    if (state is ScreenState.Content) {
                        // Пока показан сканер, кнопки чатов выключены — как меню шапки.
                        ChatActions(
                            buttons = chatButtons(settings),
                            chat = chat,
                            enabled = scanner == ScannerState.CLOSED,
                            onOpenActive = { dialogs.show(ChatDialog.ACTIVE) },
                            onPreviousChat = onPreviousChat,
                            onToggleFavorite = onToggleFavorite,
                            onOpenFavorites = { dialogs.show(ChatDialog.FAVORITES) },
                        )
                    }
                    // Сканер — наложение под шапкой: пока он показан, меню шапки закрыто.
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier.size(40.dp),
                        enabled = scanner == ScannerState.CLOSED,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_menu_more),
                            contentDescription = stringResource(R.string.menu_more),
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.menu_settings)) },
                            onClick = {
                                menuExpanded = false
                                showSettings = true
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.menu_reload)) },
                            enabled = state !is ScreenState.LinkInput,
                            onClick = {
                                menuExpanded = false
                                onReload()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.menu_disconnect)) },
                            onClick = {
                                menuExpanded = false
                                onDisconnect()
                            },
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            // WebView живёт в композиции постоянно: пересоздание узла AndroidView
            // выкидывало бы единственный инстанс из иерархии View.
            WebViewContainer(Modifier.fillMaxSize())
            val approved = approvedNotice
            if (state is ScreenState.Content && approved != null) {
                Text(
                    text = approved,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 16.dp, vertical = 24.dp)
                        .background(MaterialTheme.colorScheme.inverseSurface, MaterialTheme.shapes.small)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    color = MaterialTheme.colorScheme.inverseOnSurface,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            when (state) {
                is ScreenState.LinkInput -> Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    LinkInputScreen(
                        state = state,
                        onDraftChange = onDraftChange,
                        onOpen = onOpen,
                        onOpenSaved = onOpenSaved,
                        onScanQr = onScanQr,
                    )
                }
                ScreenState.Loading -> LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter),
                )
                is ScreenState.Error -> ErrorScreen(
                    state = state,
                    onRetry = onRetry,
                    onChangeLink = onChangeLink,
                )
                ScreenState.Content -> Unit
            }
            val failure = pageFailure
            if (state is ScreenState.Content && linkExpired(failure)) {
                LinkExpiredBanner(onScanQr = onScanQr, modifier = Modifier.align(Alignment.BottomCenter))
            }
            when (scanner) {
                ScannerState.CLOSED -> Unit
                ScannerState.OPEN -> QrScanner(
                    onScanned = onScanned,
                    onRejected = onScanRejected,
                    onUnavailable = onScannerUnavailable,
                    onClose = onCloseScanner,
                )
                ScannerState.DENIED -> ScannerDenied(onOpenSettings = onOpenAppSettings, onClose = onCloseScanner)
                ScannerState.UNAVAILABLE -> ScannerUnavailable(onClose = onCloseScanner)
            }
            if (showSettings) {
                SettingsDialog(
                    settings = settings,
                    onChange = onSettingsChange,
                    onClose = { showSettings = false },
                    background = background,
                    onOpenBackgroundAction = onOpenBackgroundAction,
                    projects = projects,
                )
            }
            when (dialog) {
                ChatDialog.FAVORITES -> FavoritesDialog(
                    favorites = chat.favorites,
                    active = chat.current,
                    assets = assets,
                    statuses = active,
                    page = page,
                    autoScrollTitles = settings.autoScrollTitles,
                    titleScrollSpeed = settings.titleScrollSpeed,
                    backgroundIcon = settings.backgroundIcon,
                    showStatusMiniature = settings.showStatusMiniature,
                    favoritesTree = settings.favoritesTree,
                    pinnedGlobal = settings.pinnedChatsGlobal,
                    orders = orders,
                    onPick = { ref ->
                        dialogs.hide()
                        onPickFavorite(ref)
                    },
                    onRemove = onRemoveFavorite,
                    onClose = { dialogs.hide() },
                )
                ChatDialog.ACTIVE -> ActiveChatsDialog(
                    items = active,
                    current = chat.current,
                    assets = assets,
                    page = page,
                    autoScrollTitles = settings.autoScrollTitles,
                    titleScrollSpeed = settings.titleScrollSpeed,
                    backgroundIcon = settings.backgroundIcon,
                    showStatusMiniature = settings.showStatusMiniature,
                    pinnedGlobal = settings.pinnedChatsGlobal,
                    orders = orders,
                    onPick = { ref ->
                        dialogs.hide()
                        onPickActiveChat(ref)
                    },
                    onClose = { dialogs.hide() },
                )
                ChatDialog.REFS -> RefPickerDialog(
                    refs = references,
                    current = chat.current,
                    active = active,
                    assets = assets,
                    page = page,
                    autoScrollTitles = settings.autoScrollTitles,
                    titleScrollSpeed = settings.titleScrollSpeed,
                    backgroundIcon = settings.backgroundIcon,
                    showStatusMiniature = settings.showStatusMiniature,
                    onPick = { ref ->
                        ChatState.clearRefs()
                        dialogs.hide()
                        onPickReference(ref)
                    },
                    onClose = {
                        ChatState.clearRefs()
                        dialogs.hide()
                    },
                )
                null -> Unit
            }
        }
    }
}

@Composable
private fun LinkInputScreen(
    state: ScreenState.LinkInput,
    onDraftChange: (String) -> Unit,
    onOpen: () -> Unit,
    onOpenSaved: () -> Unit,
    onScanQr: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Ссылку с компьютера читают QR-кодом: сканирование — первое действие, ввод остаётся запасным.
        Button(onClick = onScanQr, modifier = Modifier.fillMaxWidth()) {
            Icon(
                painter = painterResource(R.drawable.ic_qr_scan),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.action_scan_qr))
        }

        OutlinedTextField(
            value = state.draft,
            onValueChange = onDraftChange,
            label = { Text(stringResource(R.string.link_field_label)) },
            isError = state.error != null,
            singleLine = false,
            modifier = Modifier.fillMaxWidth(),
        )

        val error = state.error
        if (error != null) {
            Text(
                text = linkErrorText(error),
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Button(onClick = onOpen) {
            Text(stringResource(R.string.action_open))
        }

        val saved = state.savedLink
        if (saved != null) {
            Text(
                text = stringResource(
                    R.string.saved_link_line,
                    savedLinkHost(saved),
                    savedLinkSid(saved),
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedButton(onClick = onOpenSaved) {
                Text(stringResource(R.string.action_open_saved))
            }
        }
    }
}

@Composable
private fun ErrorScreen(
    state: ScreenState.Error,
    onRetry: () -> Unit,
    onChangeLink: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = loadErrorText(state.kind, state.httpStatus),
                textAlign = TextAlign.Center,
            )
            Button(onClick = onRetry) {
                Text(stringResource(R.string.action_retry))
            }
            if (state.kind in kindsWithChangeLink) {
                OutlinedButton(onClick = onChangeLink) {
                    Text(stringResource(R.string.action_change_link))
                }
            }
        }
    }
}

// «Изменить ссылку» спецификация предлагает только для этих причин.
private val kindsWithChangeLink = setOf(
    LoadErrorKind.DESKTOP_UNREACHABLE,
    LoadErrorKind.HTTP_ERROR,
)

@Composable
internal fun linkErrorText(error: LinkError): String = when (error) {
    LinkError.BLANK -> stringResource(R.string.error_blank)
    LinkError.MALFORMED -> stringResource(R.string.error_malformed)
    LinkError.SCHEME_NOT_HTTPS -> stringResource(R.string.error_scheme_not_https)
    LinkError.HOST_NOT_ALLOWED ->
        stringResource(R.string.error_host_not_allowed, ZcodeContract.HOST)
    LinkError.PORT_NOT_DEFAULT -> stringResource(R.string.error_port_not_default)
    LinkError.SID_MISSING -> stringResource(R.string.error_sid_missing)
}

@Composable
private fun loadErrorText(kind: LoadErrorKind, httpStatus: Int?): String = when (kind) {
    LoadErrorKind.NO_NETWORK -> stringResource(R.string.error_no_network)
    LoadErrorKind.DESKTOP_UNREACHABLE -> stringResource(R.string.error_desktop_unreachable)
    LoadErrorKind.HTTP_ERROR -> if (httpStatus != null) {
        stringResource(R.string.error_http, httpStatus)
    } else {
        stringResource(R.string.error_unknown)
    }
    LoadErrorKind.SSL_ERROR -> stringResource(R.string.error_ssl)
    LoadErrorKind.RENDERER_CRASH -> stringResource(R.string.error_renderer_crash)
    LoadErrorKind.UNKNOWN -> stringResource(R.string.error_unknown)
}

// Для показа сохранённой ссылки нужен только хост и замаскированный sid.
private fun savedLinkHost(link: String): String =
    link.toUri().host ?: ZcodeContract.HOST

private fun savedLinkSid(link: String): String =
    maskSid(link.toUri().getQueryParameter(ZcodeContract.SID_QUERY_PARAM))
