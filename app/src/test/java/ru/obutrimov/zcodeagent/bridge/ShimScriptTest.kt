package ru.obutrimov.zcodeagent.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import ru.obutrimov.zcodeagent.chat.MAX_PROJECT_LENGTH
import ru.obutrimov.zcodeagent.chat.STATUS_TITLE_POINTS
import ru.obutrimov.zcodeagent.contract.ZcodeShim
import ru.obutrimov.zcodeagent.notify.NotificationTitles
import ru.obutrimov.zcodeagent.notify.VendorNotificationResources

class ShimScriptTest {

    @Before
    fun installVendorTables() {
        VendorNotificationResources.install()
    }

    @Test
    fun tablesComeFromResourcesNotFromScript() {
        // Заголовки и префиксы страницы шим берёт из window.ZcodeShimTables: их ставит нативная сторона из ресурсов.
        val tables = VendorNotificationResources.tables()
        for (title in tables.taskDone + tables.taskFailed + tables.needsInput) {
            assertFalse("в шиме остался заголовок «$title»", ZcodeShim.SCRIPT.contains(title))
            assertTrue("в TITLE_KINDS нет заголовка «$title»", NotificationTitles.TITLE_KINDS.containsKey(title))
        }
        for (prefix in tables.bodyPrefixes) {
            assertFalse("в шиме остался префикс «$prefix»", ZcodeShim.SCRIPT.contains(prefix))
            assertTrue("в BODY_PREFIXES нет префикса «$prefix»", NotificationTitles.BODY_PREFIXES.contains(prefix))
        }
        assertTrue("шим не читает таблицы из window.ZcodeShimTables", ZcodeShim.SCRIPT.contains("window.ZcodeShimTables"))
    }

    @Test
    fun scriptIsIdempotent() {
        assertTrue(ZcodeShim.SCRIPT.contains("if (window.ZcodeShim) return;"))
    }

    @Test
    fun scriptKeepsWebSocketStatics() {
        for (state in listOf("CONNECTING", "OPEN", "CLOSING", "CLOSED")) {
            assertTrue("в шиме нет состояния $state", ZcodeShim.SCRIPT.contains("WrappedWebSocket.$state"))
        }
        assertTrue(ZcodeShim.SCRIPT.contains("WrappedWebSocket.prototype = NativeWebSocket.prototype"))
    }

    @Test
    fun scriptBlocksPageTelemetry() {
        val script = ZcodeShim.SCRIPT
        assertTrue("в cfg нет blockTelemetry", script.contains("blockTelemetry: false"))
        assertTrue(
            "configure не читает blockTelemetry",
            script.contains("typeof next.blockTelemetry === 'boolean') cfg.blockTelemetry = next.blockTelemetry;"),
        )
        for (anchor in listOf(
            "var TELEMETRY_MARK = '\"telemetry-report\"';",
            "function blockedTelemetry(data) {",
            "cfg.blockTelemetry !== true",
            "typeof data !== 'string'",
            "data.indexOf(TELEMETRY_MARK) === -1",
            "JSON.parse(data)",
            "frame.payload.zcode_type === 'telemetry-report'",
            "function hookSend(socket) {",
            "var nativeSend = socket.send.bind(socket);",
            "socket.send = function (data) {",
            "if (blockedTelemetry(data)) {",
            "send({ m: 'diag', k: 'telemetry_blocked' });",
            "return nativeSend(data);",
        )) {
            assertTrue("в шиме нет «$anchor»", script.contains(anchor))
        }
        // Перехват — у экземпляра, который отдаёт обёртка: прототип нативного WebSocket остаётся прежним.
        val wrapper = script.substringAfter("var WrappedWebSocket = function").substringBefore("WrappedWebSocket.prototype")
        assertTrue("WrappedWebSocket не ставит перехват send", wrapper.contains("hookSend(socket);"))
        assertFalse(
            "перехват поставлен на прототип",
            Regex("""\.prototype\.send\s*=""").containsMatchIn(script),
        );
    }

    @Test
    fun scriptNamesFocusGuardCaller() {
        assertEquals("showTaskNotification", ZcodeShim.FOCUS_GUARD_CALLER)
        assertTrue(ZcodeShim.SCRIPT.contains("var GUARD_CALLER = 'showTaskNotification';"))
        assertTrue(ZcodeShim.SCRIPT.contains("indexOf(GUARD_CALLER)"))
    }

    @Test
    fun scriptRestoresLastChatAfterListLoads() {
        val script = ZcodeShim.SCRIPT
        assertTrue("в шиме нет ключа последнего чата", script.contains("var LAST_KEY = 'zcodeAgent:lastChat:v1';"))
        assertTrue("в шиме нет интервала ожидания списка 500 мс", script.contains("}, 500);"))
        assertTrue("в шиме нет предела попыток 180", script.contains("attempts < 180"))
        assertTrue(
            "нажатие не отменяет ожидание списка",
            script.contains("window.addEventListener('pointerdown', cancelRestore, true);"),
        )
        assertTrue(
            "нажатие клавиши не отменяет ожидание списка",
            script.contains("window.addEventListener('keydown', cancelRestore, true);"),
        )
        assertTrue("в шиме нет счётчика restore_found", script.contains("'restore_found'"))
        assertTrue("в шиме нет счётчика restore_cancelled", script.contains("'restore_cancelled'"))
        assertTrue("в шиме нет счётчика restore_missing", script.contains("'restore_missing'"))
        assertTrue("в шиме нет счётчика restore_same", script.contains("'restore_same'"))
        assertTrue("в шиме нет ключа открытого чата", script.contains("var OPEN_KEY = 'zcodeAgent:openChat:v1';"))
    }

    // Возврат ищем до следующего Object.defineProperty: иначе геттер найдётся в чужом вызове.
    private fun documentGetter(property: String, value: String): Regex = Regex(
        """Object\.defineProperty\(\s*document\s*,\s*'$property'\s*,\s*\{(?:(?!Object\.defineProperty)[\s\S])*?return\s+$value"""
    )

    @Test
    fun scriptKeepsPageVisible() {
        val script = ZcodeShim.SCRIPT
        assertTrue(
            "в шиме нет Object.defineProperty(document, 'visibilityState') с возвратом 'visible'",
            documentGetter("visibilityState", "'visible'").containsMatchIn(script),
        )
        assertTrue(
            "в шиме нет Object.defineProperty(document, 'hidden') с возвратом false",
            documentGetter("hidden", "false").containsMatchIn(script),
        )
        assertTrue("в шиме нет имени page_hidden", script.contains("page_hidden"))
        assertTrue("в шиме нет имени page_visible", script.contains("page_visible"))
    }

    @Test
    fun openAndRestoreAreCoordinated() {
        val script = ZcodeShim.SCRIPT
        assertTrue("в шиме нет признака незавершённого запроса openPending", script.contains("openPending"))
        assertTrue(
            "восстановление запускается при незавершённом запросе на открытие",
            script.contains("!openPending && next && next.reopen === true"),
        )
        val remember = script.substringAfter("function remember(").substringBefore("\n  function ")
        val guardAt = remember.indexOf("if (!restore.decided) return;")
        assertTrue(
            "до решения о восстановлении чат записывается в localStorage",
            guardAt >= 0 && guardAt < remember.indexOf("saveLastChat("),
        )
        val saved = script.substringAfter("function saveLastChat(key, title, project) {").substringBefore("\n  function ")
        assertTrue(
            "запись последнего чата не хранит ключ, название и имя проекта",
            saved.contains("{ key: key, title: title, project: project }") && saved.contains("localStorage.setItem(LAST_KEY,"),
        )
        val open = script.substringAfter("open: function")
        assertTrue("в шиме нет функции open", open.length < script.length)
        // Ожидание списка — прежний путь открытия, функция openByRows: в неё open переходит без прямого переключения.
        val rows = script.substringAfter("function openByRows(request) {").substringBefore("\n  function ")
        assertTrue("прежний путь открытия ждёт список меньше 180 попыток", rows.contains("attempts < 180"))
        for (name in listOf("open_found", "open_missing", "open_cancelled")) {
            assertTrue("в шиме нет счётчика $name", script.contains("'$name'"))
        }
    }

    @Test
    fun scriptKeepsWebSocketIdentity() {
        val script = ZcodeShim.SCRIPT
        assertTrue(
            "у обёртки WrappedWebSocket нет имени 'WebSocket'",
            Regex(
                """Object\.defineProperty\(\s*WrappedWebSocket\s*,\s*'name'\s*,\s*\{(?:(?!\}\s*\))[\s\S])*?value:\s*'WebSocket'"""
            ).containsMatchIn(script),
        )
        assertTrue(
            "у обёртки WrappedWebSocket нет Symbol.hasInstance",
            Regex(
                """(Object\.defineProperty\(\s*WrappedWebSocket\s*,\s*Symbol\.hasInstance\s*,\s*\{(?:(?!\}\s*\))[\s\S])*?value:\s*function""" +
                    """|WrappedWebSocket\[Symbol\.hasInstance\]\s*=\s*function)"""
            ).containsMatchIn(script),
        )
    }

    @Test
    fun scriptRaisesStackTraceLimitForGuard() {
        val script = ZcodeShim.SCRIPT
        val raise = script.indexOf("Error.stackTraceLimit = 50;")
        assertTrue("в шиме нет подъёма предела стека «Error.stackTraceLimit = 50;»", raise >= 0)
        val read = script.indexOf("new Error().stack")
        assertTrue("в шиме нет чтения стека new Error().stack", read >= 0)
        assertTrue("предел стека поднимается после чтения стека", raise < read)
        val restore = script.indexOf("Error.stackTraceLimit = ", raise + 1)
        assertTrue("предел стека не восстанавливается после чтения", restore > read)
    }

    @Test
    fun scriptCarriesPerformanceHooks() {
        val script = ZcodeShim.SCRIPT
        assertTrue("в шиме нет обёртки window.matchMedia", script.contains("window.matchMedia = function (query) {"))
        assertTrue("в шиме нет признака запроса индикатора", script.contains("if (selectors === 'circle') {"))
        assertTrue(
            "в шиме нет правила против анимации текста статуса",
            script.contains(".animated-gradient-text *::after{animation:none!important}"),
        )
        assertTrue("в шиме нет правила против размытия", script.contains("backdrop-filter:none!important}"))
        assertTrue("в шиме нет идентификатора элемента style", script.contains("var STYLE_ID = 'zcode-agent-perf';"))
        assertTrue("стиль не ждёт готовности head", script.contains("document.head || document.documentElement"))
    }

    @Test
    fun scriptGoesHomeFromChat() {
        val script = ZcodeShim.SCRIPT
        assertTrue("в шиме нет функции backHome", script.contains("backHome: function () {"))
        assertTrue("в шиме нет признака страницы чата", script.contains("var MOBILE_CHAT = '[data-mobile-page=\"chat\"]';"))
        assertTrue("в шиме нет иконки кнопки домой", script.contains("var HOME_ICON = '.lucide-arrow-left';"))
        assertTrue("в шиме нет счётчика back_home", script.contains("'back_home'"))
        // «Назад» — первое действие пользователя: ждущий запрос (ожидание строки или окно слежения) отменяется, как
        // от касания. Нажатие кнопки синтетическое: событий pointerdown и keydown страница не получает.
        val back = script.substringAfter("backHome: function () {").substringBefore("\n    // Список слежения")
        assertTrue(
            "системное «Назад» не отменяет ждущий запрос",
            back.contains("if (openPending || directTimer !== null) cancelOpen();") &&
                script.contains("function pressHome() {"),
        )
    }

    @Test
    fun scriptScansSessionIndex() {
        val script = ZcodeShim.SCRIPT
        assertTrue("в шиме нет периода опроса индекса", script.contains("var INDEX_POLL_MS = 1000;"))
        assertTrue("в шиме нет ключа присланных взаимодействий", script.contains("var SEEN_KEY = 'zcodeAgent:seenInteractions:v1';"))
        assertTrue("в шиме нет селектора панели чата", script.contains("var PANE = '[data-session-pane-root]';"))
        assertTrue("в шиме нет счётчика index_found", script.contains("'index_found'"))
        // Заголовок, текст и тег уведомления для обоих источников строит одна функция: счётчик зовёт источник.
        assertTrue("в шиме нет счётчика index_notify", script.contains("k: source + '_notify'"))
        // Второй источник вопросов — дерево задач: чат вне открытого рабочего пространства (пункт 7.34, шаг 3).
        assertTrue(
            "в шиме нет прохода по дереву после цикла по индексу",
            script.contains("try { trackPending(page.tree, state); } catch (e) {}"),
        )
        assertTrue(
            "в шиме нет ключа показанных вопросов по дереву",
            script.contains("var PENDING_KEY = 'zcodeAgent:seenPending:v1';"),
        )
        // Граница «вне открытого пространства»: задачи живого индекса — за индексом; вне его — задача с иным ключом
        // пространства (без мобильной оболочки ключ неизвестен — остаётся индекс). Якорь проверяет смысл границы,
        // а не текст функции: имя параметра и отступ могут измениться без изменения поведения.
        assertTrue("в шиме нет функции outsideOpen", script.contains("function outsideOpen("))
        val outside = script.substringAfter("function outsideOpen(").substringBefore("\n  }")
        assertTrue(
            "граница «вне открытого пространства» идёт не по живому индексу и ключу сайдбара",
            outside.contains("if (indexSession(task.taskId, state)) return false;") &&
                outside.contains("return !key || workspaceKey(task) !== key;"),
        )
        // Один вопрос показывает один источник: индекс, впервые узнав задачу с записью дерева, тот же вопрос не
        // повторяет; запись с пометкой показанной деревом не считается.
        assertTrue(
            "в шиме нет сверки индекса с записью дерева",
            script.contains("var shown = index.seen[id] === undefined && treeShown(id);") &&
                script.contains("var handed = shown && sameQuestion(pendingRecords().records[id]);"),
        )
        assertTrue(
            "в шиме нет погашения показа дерева запросом открытия чата",
            script.contains("try { acknowledgeOpen(request); } catch (e) {}"),
        )
        assertTrue(
            "в шиме нет пометки записи, которую ведёт индекс",
            script.contains("return record !== undefined && record.charAt(0) !== KEPT;"),
        )
    }

    @Test
    fun openLeavesChatBeforeList() {
        // Прежний путь открытия — функция openByRows: к ней open переходит, когда прямого переключения нет.
        val rows = ZcodeShim.SCRIPT.substringAfter("function openByRows(request) {").substringBefore("\n  function ")
        assertTrue("в шиме нет прежнего пути открытия", rows.length < ZcodeShim.SCRIPT.length)
        assertTrue(
            "прежний путь не возвращает страницу чата к списку",
            rows.contains("if (pressHome()) send({ m: 'diag', k: 'back_home' });"),
        )
        // Той же кнопкой, что системное «Назад», но без отмены: иначе запасный путь отменял бы собственный запрос.
        assertTrue("запасный путь отменяет сам себя", !rows.contains("ZcodeShim.backHome()"))
        assertTrue(
            "возврат к списку не однократный",
            rows.contains("if (!leaving && document.querySelector(MOBILE_CHAT)) {"),
        )
    }

    @Test
    fun scriptReportsCurrentChat() {
        val script = ZcodeShim.SCRIPT
        assertTrue("в шиме нет функции reportChat", script.contains("function reportChat() {"))
        assertTrue("в шиме нет поиска строки по ключу", script.contains("function rowByKey(key) {"))
        assertTrue("в шиме нет сообщения chat", script.contains("var message = { m: 'chat', open: 1,"))
        assertTrue("в шиме нет повтора текущего чата без действий", script.contains("current.key === request.key"))
        for (name in listOf("chat_active", "chat_home")) {
            assertTrue("в шиме нет счётчика $name", script.contains("'$name'"))
        }
    }

    @Test
    fun scriptChecksOpenChatByPane() {
        val script = ZcodeShim.SCRIPT
        for (anchor in listOf("chat.session === openChatId()", "remembered.key === chat.last.key")) {
            assertTrue("в шиме нет проверки «$anchor»", script.contains(anchor))
        }
    }

    @Test
    fun scriptReportsSessionStats() {
        val script = ZcodeShim.SCRIPT
        assertTrue("в шиме нет сообщения stats", script.contains("send({ m: 'stats', active: active, attention: attention })"))
        assertTrue("опрос индекса не идёт после любой настройки", script.contains("try { startIndexPoll(); } catch (e) {}"))
        assertTrue("в шиме нет условия настройки уведомлений по всем чатам", script.contains("if (!cfg.allChats) return;"))
        // Числа читаются из дерева задач — все проекты и «Задачи» вне проектов, не из индекса открытого проекта
        // (пункт 7.34, шаг 2): тем же читателем состояний и тем же фильтром, что список активных чатов.
        for (anchor in listOf(
            "function trackStats(tree, state) {",
            "try { trackStats(page.tree, state); } catch (e) {}",
            "if (!treeReady(tree)) return;",
            "var live = liveProjects(tree);",
            "if (!taskCounted(task, live)) continue;",
            "var kind = treeKind(task, state);",
            // Ошибка требует внимания, пока отметку приложения не снимут открытием чата на телефоне: шим помнит
            // открытые ошибки по идентификатору сессии, без имён.
            "var ERROR_KEY = 'zcodeAgent:errorRead:v1';",
            "function loadErrors() {",
            "rememberError(track.errors, open);",
        )) {
            assertTrue("в шиме нет «$anchor»", script.contains(anchor))
        }
        val stats = script.substringAfter("function trackStats(tree, state) {").substringBefore("\n  function ")
        // Числа считаются отправленными после отправки: сбой моста повторит сообщение на следующем шаге.
        assertTrue(
            "числа помечаются отправленными до отправки",
            stats.indexOf("send({ m: 'stats', active: active, attention: attention })") > 0 &&
                stats.indexOf("track.sent = numbers;") > stats.indexOf("send({ m: 'stats', active: active, attention: attention })"),
        )
        // Код прежнего подсчёта по индексу ушёл: пометки непросмотренных и их запись, условие активности сеанса.
        val gone = Regex("(?i)unseen(?!Done)|isSessionActive|isDone\\(|isRunning\\(|track\\.running")
        assertTrue("в шиме остался код прежнего подсчёта чисел", gone.findAll(script).toList().map { it.value }.isEmpty())
        // Прежняя запись непросмотренных больше не читается и удаляется: непросмотренное — отметка компьютера.
        assertTrue("прежняя запись непросмотренных не удаляется", script.contains("localStorage.removeItem('zcodeAgent:unseenDone:v1');"))
    }
    @Test
    fun scriptKeepsRecordUntilConfigured() {
        val script = ZcodeShim.SCRIPT
        assertTrue(
            "запись открытого чата не защищена от проходов до configure",
            script.contains("function trackOpenChat() {\n    if (!restore.decided) return;"),
        )
        assertTrue(
            "запись открытого чата не хранит сессию и имя проекта",
            script.contains("chatRecord(ref.key, ref.title, session, ref.project)"),
        )
        assertTrue(
            "чат из черновика не назван по индексу",
            script.contains("if (chat.fresh) return { key: '', title: indexTitleOf(openChatId()) };"),
        )
    }


    @Test
    fun scriptTracksPageLink() {
        val script = ZcodeShim.SCRIPT
        assertTrue("в шиме нет сообщения link", script.contains("send({ m: 'link', on: on ? 1 : 0, state: state });"))
        assertTrue(
            "в шиме нет списка состояний транспорта страницы",
            script.contains(
                "var TRANSPORT_STATES = ['idle', 'connecting', 'authenticating', 'paired', 'waiting', 'reconnecting',",
            ),
        )
        assertTrue(
            "в шиме нет правила связи по состоянию транспорта",
            script.contains("var on = state ? state === 'paired' || state === 'suspended'"),
        )
        assertTrue("в шиме нет признака оболочки страницы", script.contains("var SHELL_PAGE = '[data-mobile-page]';"))
        assertTrue(
            "в шиме нет плашки переподключения",
            script.contains("var RECONNECT_NOTICE = '[data-web-remote-control-reconnect-notice]';"),
        )
        assertTrue(
            "в шиме нет границы мобильной раскладки вендора",
            script.contains("var MOBILE_QUERY = '(max-width: 767px)';"),
        )
        assertTrue(
            "в шиме широкий экран без оболочки считается потерей",
            script.contains("!(shellExpected() && !document.querySelector(SHELL_PAGE))"),
        )
        assertTrue("в шиме нет слежения за соединением", script.contains("try { trackLink(); } catch (e) {}"))
    }

    @Test
    fun scriptSwitchesChatsDirectly() {
        val script = ZcodeShim.SCRIPT
        assertTrue(
            "в шиме нет поиска пропсов оболочки",
            script.contains("return p && typeof p.renderTaskHome === 'function' ? p : null;"),
        )
        assertTrue(
            "в шиме нет чтения задач найденного дерева",
            script.contains("var tree = findTree();\n    return tree && Array.isArray(tree.tasks) ? tree.tasks : null;"),
        )
        assertTrue(
            "в шиме нет пустого перехода к списку",
            script.contains("props.renderTaskHome({ navigateToChat: function () {}, setSwitching: function () {} })"),
        )
        assertTrue("в шиме нет счётчика open_direct", script.contains("k: 'open_direct'"))
        // Прямой путь идёт после проверки текущего чата и до ожидания списка.
        val open = script.substringAfter("open: function (request) {").substringBefore("backHome: function")
        val same = open.indexOf("k: 'open_same'")
        val direct = open.indexOf("if (openDirect(request)) {")
        assertTrue("прямой путь не в open или стоит раньше проверки текущего чата", same >= 0 && direct > same)
        // Запрос текущего чата снимает и окно слежения прежнего запроса: иначе по истечении окна открылся бы другой чат.
        val sameStops = open.indexOf("stopOpen();\n        send({ m: 'diag', k: 'open_same' });")
        assertTrue("запрос текущего чата не снимает ждущий запрос", sameStops >= 0 && sameStops < same)
        // Прямому пути сопутствуют слушатели отмены: окно слежения отменяет первое действие пользователя.
        assertTrue(
            "прямому пути не сопутствуют слушатели отмены",
            open.contains("window.addEventListener('pointerdown', cancelOpen, true);") &&
                open.contains("window.addEventListener('keydown', cancelOpen, true);"),
        )
        // Ожидание списка вынесено из open: прежний путь идёт и после тихого отказа вендора.
        assertTrue(
            "после прямого пути нет прежнего пути с отменой чужого окна слежения",
            open.indexOf("stopOpen();\n      return openByRows(request);") > direct,
        )
        assertTrue(
            "ожидание списка осталось в open",
            !open.contains("openPending = true;") && !open.contains("openTimer = setInterval"),
        )
        val switch = script.substringAfter("function openDirect(request) {").substringBefore("\n  function ")
        assertTrue("прямой путь не проверяет страницу", switch.contains("!document.querySelector(MOBILE_CHAT)"))
        // Задачу выбирает onSelectTask вендора — теми же аргументами, что клик по строке: путь, задача и пространство.
        assertTrue(
            "задачу выбирает не onSelectTask вендора",
            switch.contains("quiet(handles.onSelectTask(task.workspacePath, task.taskId, task.workspaceIdentity));"),
        )
        // onWebRemoteTaskOpen — уведомление вендора: с одним флагом, без задачи; флаг верен и для другого пространства.
        assertTrue(
            "уведомление вендора ушло с задачей",
            switch.contains("onWebRemoteTaskOpen({ crossWorkspace: cross })") && !switch.contains("onWebRemoteTaskOpen(task)"),
        )
        // Другое рабочее пространство — ветка вендора: переключателю уходят ключ пространства задачи, задача, хост
        // задачи, намерение навигации «чат» и отметка непрочитанного; без переключателя у элемента — прежний путь.
        assertTrue(
            "другому пространству передан не тот ключ или без переключателя нет прежнего пути",
            switch.contains("var cross = !!workspace && workspace !== active;") &&
                switch.contains("(cross && (!switcher || typeof switcher.switchWorkspace !== 'function'))") &&
                switch.contains("openOtherWorkspace(switcher, handles, task, workspace);"),
        )
        val other = script.substringAfter("function openOtherWorkspace(").substringBefore("\n  function ")
        assertTrue(
            "переключатель вызван не так, как ветка вендора",
            other.contains("var options = { taskId: task.taskId };") &&
                other.contains("if (task.hostId) options.taskHostId = task.hostId;") &&
                other.contains("options.mobileNavigationIntent = 'chat';") &&
                other.contains("if (typeof task.unreadAt === 'number') options.markTaskReadExpectedUnreadAt = task.unreadAt;") &&
                other.contains("switcher.switchWorkspace(workspace, options)") &&
                other.contains("onWebRemoteTaskSwitchingChange(true)"),
        )
        assertTrue(
            "ответ переключателя не разобран",
            other.contains("pending = Promise.reject(e);") &&
                other.contains("workspaceSwitched(true, flight, handles)") &&
                other.contains("workspaceSwitched(false, flight, handles)"),
        )
        // Отказ снимает состояние переключения; ответ сверяется с запросом: снятый или заменённый запрос не оживает.
        val switched = script.substringAfter("function workspaceSwitched(ok, flight, handles) {").substringBefore("\n  function ")
        assertTrue(
            "отказ не снимает состояние или ответ не сверяется с запросом",
            switched.contains("if (crossing !== flight) return;") &&
                switched.contains("onWebRemoteTaskSwitchingChange(false)") &&
                switched.contains("if (chat.direct !== flight.direct) return;"),
        )
        // Чат называется не в прямом пути, а когда страница покажет задачу: неоткрытый чат приложению не назван.
        assertTrue("прямой путь называет чат до переключения", !switch.contains("saveLastChat("))
        assertTrue("задача без названия открыта напрямую", switch.contains("!task || !normTitle(task.title)"))
        assertTrue("шим не следит за панелью после прямого вызова", switch.contains("watchDirect();"))
        val watch = script.substringAfter("function watchDirect() {").substringBefore("\n  function ")
        // Вендор принял вызов и тихо не переключил: по истечении окна слежения — прежний путь с тем же запросом.
        assertTrue("тихий отказ вендора не ведёт к прежнему пути", watch.contains("openByRows(directRequest);"))
        // Пока переключается другое пространство, окно не считается: иначе запасный путь нажал бы «домой» посреди
        // переключения.
        assertTrue(
            "окно слежения считается посреди переключения пространства",
            watch.contains("if (!(crossing && crossing.direct === chat.direct)) attempts++;"),
        )
        // Запрос прямого переключения окончен одним путём — finishDirect: слежение, слушатели отмены и запрет чата
        // другого пространства на возврат к списку. Его зовёт и шаг слежения, и название чата не шагом.
        val finish = script.substringAfter("function finishDirect() {").substringBefore("\n  function ")
        assertTrue(
            "после переключения слушатели отмены не сняты",
            watch.contains("if (!chat.direct) {") &&
                watch.contains("finishDirect();") &&
                watch.contains("if (directTimer === null || attempts < 10) return;") &&
                finish.contains("clearInterval(directTimer);") &&
                finish.contains("if (chat.direct && chat.direct.cross) chat.direct = null;") &&
                finish.contains("window.removeEventListener('pointerdown', cancelOpen, true);"),
        )
        val stop = script.substringAfter("function stopOpen() {").substringBefore("\n  function ")
        assertTrue(
            "окно слежения не снимается вместе с ожиданием списка",
            stop.contains("clearInterval(directTimer);") && stop.contains("directRequest = null;"),
        )
        // Снятый запрос другого пространства запрет на возврат к списку не держит.
        assertTrue(
            "снятый запрос другого пространства держит запрет на возврат к списку",
            stop.contains("if (chat.direct && chat.direct.cross) chat.direct = null;"),
        )
        val track = script.substringAfter("function trackOpenChat() {").substringBefore("\n  function ")
        assertTrue(
            "чат не называется по сессии панели после прямого переключения",
            track.contains("session === chat.direct.id") && track.contains("saveLastChat(chat.direct.key, chat.direct.title)"),
        )
        // Приложение пересоздано для другого пространства, а запрос к тому времени снят или заменён: чат называет
        // ожидание; названный свой чат снимает лишь своё ожидание.
        assertTrue(
            "чат не называется ожиданием после пересоздания приложения",
            track.contains("session && expectedNames(session)") &&
                track.contains("saveLastChat(chat.expected.key, chat.expected.title)") &&
                track.contains("if (expectedNames(session)) chat.expected = null;"),
        )
        // Нажатая строка — ожидание: активная строка списка не назовёт пересозданный чат прежним.
        val listener = script.substringAfter("document.addEventListener('click', function (event) {").substringBefore("}, true);")
        assertTrue(
            "нажатая строка не стала ожиданием",
            listener.contains("remember(row);") && listener.contains("expectRow(row);"),
        )
        // Пока запрос другого пространства под слежением, исчезновение страницы чата — не возврат к списку.
        val report = script.substringAfter("function reportChat() {").substringBefore("\n  function ")
        assertTrue(
            "пересоздание приложения сообщено возвратом к списку",
            report.contains("if (chat.direct && chat.direct.cross) return;"),
        )
        // Пересозданное приложение меняет DOM, и наблюдатель мутаций называет чат раньше шага слежения: названный не
        // шагом чат кончает запрос — иначе действие пользователя до следующего шага отменило бы исполненный запрос.
        assertTrue(
            "чат, названный не шагом слежения, не кончает запрос",
            track.contains("if (session && chat.direct && session === chat.direct.id) finishDirect();"),
        )
        // После пересоздания черновиком запасный путь открывает чат нажатием строки: сессия появилась на странице,
        // где перед тем был черновик, — чат не «новый», у шима есть его имя (последняя нажатая строка).
        assertTrue(
            "чат, открытый запасным путём после черновика, назван индексом",
            track.contains("!(chat.direct && session === chat.direct.id) && !lastNamesSession(session)") &&
                script.contains("function lastNamesSession(session) {"),
        )
        assertTrue("название задачи не нормализуется при поиске", script.contains("normTitle(tasks[j].title) === normTitle(title)"))
        assertTrue("ключ по названию не следует виду списка", script.contains("known.key.indexOf('%00') >= 0 ? keys[1] : keys[0]"))
    }

    @Test
    fun scriptLoadsPageIcons() {
        val script = ZcodeShim.SCRIPT
        assertTrue(
            "в шиме нет списка значков страницы",
            script.contains("var ICON_NAMES = ['smartphone', 'message-circle-question-mark', 'shield-question-mark', 'clock-alert', 'hourglass', 'pin'];"),
        )
        assertTrue(
            "в шиме нет ролей цвета значков",
            script.contains("var COLOR_ROLES = { success: 'text-success', destructive: 'text-destructive', warning: 'text-warning', unread: 'bg-icon-blue', question: 'text-yellow-500' };"),
        )
        assertTrue("в шиме нет отбора главного модуля страницы", script.contains("if (isMainModule(src) && sameOrigin(src)) return src;"))
        assertTrue("в шиме нет поиска компонента по displayName", script.contains("if (!component || component.displayName !== wanted) continue;"))
        assertTrue("в шиме нет сообщения icon с контурами", script.contains("sendIcon({ m: 'icon', name: name, nodes: nodes });"))
        assertTrue("в шиме нет сообщения icon с цветом", script.contains("send({ m: 'icon', name: role, color: hex });"))
        for (name in listOf("icons_ready", "icons_missing")) {
            assertTrue("в шиме нет счётчика $name", script.contains("'$name'"))
        }
        assertTrue("настройка шима не загружает значки", script.contains("try { loadIcons(); } catch (e) {}"))
        assertTrue("счётчик отсутствия значков уходит без защиты", script.contains("sendIcon({ m: 'diag', k: 'icons_missing' });"))
        assertTrue("пробы цвета снимаются не по одной", script.contains("try { document.body.removeChild(plain); } catch (e) {}"))
    }

    @Test
    fun scriptReportsPageStyle() {
        val script = ZcodeShim.SCRIPT
        for (anchor in listOf(
            "var STYLE_COLORS = { text: '--color-foreground', muted: '--color-foreground-subtle', surface: '--color-popover' };",
            "var STYLE_SIZES = { base: '--text-ui-base', small: '--text-ui-sm' };",
            "function readStyle() {",
            "function reportStyle() {",
            "function watchStyle() {",
            "style.observer.observe(document.documentElement, { attributes: true, attributeFilter: ['class', 'style'] });",
            "try { watchStyle(); } catch (e) {}",
            "try { reportStyle(); } catch (e) {}",
        )) {
            assertTrue("в шиме нет «$anchor»", script.contains(anchor))
        }
        for (name in listOf("style_ready", "style_missing")) {
            assertTrue("в шиме нет счётчика $name", script.contains("'$name'"))
        }
    }

    @Test
    fun scriptLoadsChunkIcons() {
        val script = ZcodeShim.SCRIPT
        for (anchor in listOf(
            "var CHUNK_ICONS = ['loader-circle', 'triangle-alert'];",
            "function chunkUrl(mark) {",
            "return chunkUrl(CHUNK_MARK);",
            "url = chunkUrl('/assets/' + name + '-');",
            "var property = className.indexOf('bg-') === 0 ? 'backgroundColor' : 'color';",
            "if (--icons.left > 0) return;",
            "sendIcon({ m: 'diag', k: 'icons_ready' });",
        )) {
            assertTrue("в шиме нет «$anchor»", script.contains(anchor))
        }
    }

    @Test
    fun scriptTracksActiveChats() {
        val script = ZcodeShim.SCRIPT
        // Список активных чатов и числа уведомления сессии читает один читатель состояний (treeKind) с одним
        // фильтром задач (taskCounted): все проекты и «Задачи» вне проектов, не индекс открытого проекта (7.34).
        for (anchor in listOf(
            "function statusOf(session) {",
            "if (pending.kind === 'permission' || pending.kind === 'pluginInstall') return 'permission';",
            "return auto && auto.state === 'snoozed' ? 'snoozed' : 'input';",
            "function trackStatuses(tree, state, ranks) {",
            "try { page.tree = findTree(); } catch (e) {}",
            "try { trackStatuses(page.tree, state, ranks); } catch (e) {}",
            "try { trackStats(page.tree, state); } catch (e) {}",
            "send({ m: 'status', items: items });",
            "'device-not-owned', 'unexpected-error', 'unsupported-action'];",
            "if (value && value.factTree && value.tree && Array.isArray(value.tree.tasks)) return value.tree;",
            "var tree = findTree();",
            "function treeKind(task, state) {",
            "function treeReady(tree) {",
            "function liveProjects(tree) {",
            "function taskCounted(task, live) {",
        )) {
            assertTrue("в шиме нет «$anchor»", script.contains(anchor))
        }
    }

    @Test
    fun scriptGuardsStatusList() {
        val script = ZcodeShim.SCRIPT
        // Идентификатор шим проверяет тем же шаблоном, каким мост принимает сообщение: иначе одна задача дерева бьёт список.
        assertTrue(
            "в шиме нет шаблона идентификатора моста",
            script.contains("var STATUS_ID = /^" + BridgeProtocol.SESSION_ID.pattern + "$/;") &&
                script.contains("!STATUS_ID.test(id) || !kind || !title"),
        )
        // Предел названия в шиме тот же, что в обрезке приложения: иначе сравнение по названию разъедется.
        assertTrue(
            "предел названия расходится с обрезкой приложения",
            script.contains("var MAX_STATUS_TITLE = " + STATUS_TITLE_POINTS + ";"),
        )
        // Предел имени проекта в шиме тот же, что у приложения: иначе сверка названий начнёт гонять отчёты.
        assertTrue(
            "предел имени проекта расходится с обрезкой приложения",
            script.contains("var MAX_PROJECT_TITLE = " + MAX_PROJECT_LENGTH + ";"),
        )
        // Срез читает константу, а не своё число: иначе сверка одного объявления пропустит разъезд пределов.
        assertTrue(
            "срез имени проекта не читает предел шима",
            script.contains("Array.from(name).slice(0, MAX_PROJECT_TITLE)"),
        )
        // Список считается отправленным после отправки: сбой моста повторит сообщение на следующем шаге.
        val statuses = script.substringAfter("function trackStatuses(tree, state, ranks) {").substringBefore("\n  function")
        assertTrue(
            "список помечается отправленным до отправки",
            statuses.indexOf("send({ m: 'status', items: items });") > 0 &&
                statuses.indexOf("track.statusSent = text;") > statuses.indexOf("send({ m: 'status', items: items });"),
        )
        // Список читается из дерева задач — все проекты и «Задачи» вне проектов, не из индекса открытого проекта
        // (пункт 7.34): непросмотренное завершение — отметка компьютера у задачи (строка состояния — в treeKind),
        // открытый чат непросмотренным не считается, задача удалённого проекта уходит вместе с проектом.
        val kinds = script.substringAfter("function treeKind(task, state) {").substringBefore("\n  function ")
        assertTrue(
            "непросмотренное завершение читается не из отметки компьютера",
            kinds.contains(
                "return typeof task.unreadAt === 'number' && task.taskId !== openChatId() ? 'unread' : '';",
            ),
        )
        // Задача удалённого проекта уходит вместе с проектом, архивная — тоже: фильтр один для списка и чисел.
        assertTrue(
            "задача архивная или удалённого проекта не отбрасывается",
            script.contains(
                "return !!task && !task.archived && (task.projectId == null || !!live[task.hostId + '::' + task.projectId]);",
            ),
        )
        assertTrue("список идёт мимо общего фильтра задач", statuses.contains("if (!taskCounted(task, live)) continue;"))
        // Диагностика источника — один раз на страницу, следом за доставленным списком, и не мешает ему: уходит
        // после отправки списка и под защитой, помечается отправленной после отправки.
        assertTrue(
            "диагностика дерева идёт без защиты и мешала бы списку",
            statuses.contains("try { countTree(total, spaces); } catch (e) {}"),
        )
        assertTrue(
            "диагностика дерева уходит раньше отправки списка",
            statuses.indexOf("try { countTree(total, spaces); } catch (e) {}") >
                statuses.indexOf("track.statusSent = text;"),
        )
        // Первое число счётчика — задачи после фильтров: архив и удалённые проекты не входят.
        assertTrue(
            "в число задач дерева входят архив и задачи удалённых проектов",
            statuses.contains(
                "continue;\n      total++;\n      var kind = treeKind(task, state);",
            ),
        )
        val counted = script.substringAfter("function countTree(total, spaces) {").substringBefore("\n  function ")
        assertTrue(
            "диагностика дерева помечается отправленной до отправки",
            counted.indexOf("send({ m: 'diag', k: 'status_tree_'") > 0 &&
                counted.indexOf("track.treeSent = true;") > counted.indexOf("send({ m: 'diag', k: 'status_tree_'"),
        )
        // Предел имени счётчика у моста — 40 знаков: каждое число не длиннее шести.
        assertTrue("числа счётчика дерева не ограничены", counted.contains("treeCount(total) + '_' + treeCount(spaces.length) + '_' + treeCount(other)"))
        // Любое ожидание, кроме проверки хуков, — вопрос, как в числах уведомления.
        val status = script.substringAfter("function statusOf(session) {").substringBefore("\n  }")
        assertTrue("неизвестный вид ожидания не даёт состояния", status.contains("if (hasPending(session)) {"))
        assertTrue("состояние выбирает вид ожидания", !status.contains("pending.kind === 'userInput'"))
        // У statusOf остаётся одна ветка ожидания — для сверки отложенного вопроса с индексом: работу и
        // непросмотренное чата считает дерево (treeKind), сеанс индекса их не подсказывает (пункт 7.34, шаг 2).
        assertTrue(
            "состояние сеанса индекса читает не только ожидание",
            status.contains("return '';") && !status.contains("'error'") && !status.contains("'running'") && !status.contains("'unread'"),
        )
        // Чат с фоновой работой — активный (пункт 7.28, раздел 4.5): активность задачи дерева — treeActive
        // (ход или hasBackgroundWork); признак фона несёт только чат с оконченным ходом (treeRunning).
        assertTrue(
            "признак фона не ставится",
            statuses.contains("if (kind === 'running' && !treeRunning(task)) item.bg = 1;"),
        )
        assertTrue(
            "в шиме нет активности задачи дерева",
            script.contains("function treeActive(task) {") &&
            script.contains(
                "return treeRunning(task) || (!!a && a.hasBackgroundWork === true && a.phase !== 'error');",
            ),
        )
        // Предел названия применяется в элементе списка тем же именем, каким объявлен.
        assertTrue(
            "предел названия не применяется к элементу списка",
            statuses.contains("Array.from(title).slice(0, MAX_STATUS_TITLE).join('')"),
        )
        // Потеря главного модуля не оставляет без чанковых значков: к чанкам идут и без адреса, и при сбое импорта.
        val icons = script.substringAfter("function loadIcons() {").substringBefore("\n  function ")
        assertEquals(2, Regex("loadChunkIcon\\(0\\);").findAll(icons).count())
    }

    @Test
    fun scriptWatchesChatTitles() {
        val script = ZcodeShim.SCRIPT
        // Названия читает дерево задач (все проекты), запасно — индекс открытого пространства (пункт 7.34, шаг 4).
        for (anchor in listOf(
            "function syncTitles(tree, state) {",
            "function taskOf(entry, tree) {",
            "var report = { m: 'title', key: entry.key || null, from: entry.title, id: id, title: title };",
            "try { syncTitles(page.tree, state); } catch (e) {}",
            "try { syncTitles(findTree(), findIndex()); } catch (e) {}",
            "watchChats: function (list) {",
        )) {
            assertTrue("в шиме нет «$anchor»", script.contains(anchor))
        }
        assertTrue("сообщение чата не несёт идентификатор сессии", script.contains("title: ref ? cutTask(ref.title) : '', id: chat.session || null };"))
    }

    @Test
    fun scriptResetsReportsOnNewWatchList() {
        val script = ZcodeShim.SCRIPT
        val body = script.substring(script.indexOf("watchChats: function (list) {"))
        assertTrue(
            "новый список слежения не запускает сверку заново",
            body.indexOf("titleSent = Object.create(null);") >= 0,
        )
    }


    @Test
    fun scriptOpensChatBySessionId() {
        val script = ZcodeShim.SCRIPT
        for (anchor in listOf(
            "function rowById(id) {",
            "if (!row && request.id) row = rowById(String(request.id));",
            "if (request.id) return chat.session === String(request.id);",
            "if (request.id) {\n      var id = String(request.id);",
            "var MAX_REVEAL = 40;",
            "try { revealMore(); } catch (e) {}",
            "send({ m: 'diag', k: 'open_reveal' });",
        )) {
            assertTrue("в шиме нет «$anchor»", script.contains(anchor))
        }
    }

    @Test
    fun scriptReportsPageFailure() {
        val script = ZcodeShim.SCRIPT
        for (anchor in listOf(
            "function pageFailure() {",
            "var pageFail = { sent: undefined };",
            "function trackFailure() {",
            "if (reason === pageFail.sent) return;",
            "send({ m: 'fail', reason: reason });",
            "try { trackFailure(); } catch (e) {}",
            "return FAILURES.indexOf(reason) >= 0 ? reason : 'other';",
        )) {
            assertTrue("в шиме нет «$anchor»", script.contains(anchor))
        }
    }


    @Test
    fun notifyCarriesSessionId() {
        val script = ZcodeShim.SCRIPT
        for (anchor in listOf(
            "function sessionByTitle(title) {",
            "function showQuestion(name, titleKey, tag, source, sid) {",
            "try { sid = (needsInput ? openChatId() : '') || sessionByTitle(taskTitle); } catch (e) { sid = ''; }",
            "task: taskTitle, open: open, sid: sid",
            "new Notification(title, { body: typeof body === 'string' ? body : '', tag: tag, sid: sid });",
        )) {
            assertTrue("в шиме нет «$anchor»", script.contains(anchor))
        }
        // Оба источника вопроса передают сессию; отступов в якоре нет — переформатирование шима тест не ломает.
        for (pattern in listOf(Regex(""",\s*'index',\s*id\s*\)"""), Regex(""",\s*'tree',\s*id\s*\)"""))) {
            assertTrue("в шиме нет вызова showQuestion с сессией: $pattern", pattern.containsMatchIn(script))
        }
    }

    @Test
    fun questionNotificationNamesTheChat() {
        // Уведомление страницы о вопросе: первой строкой текста — название открытого чата, второй — запрос; на
        // странице чата признак «чат открыт» считается по панели с сессией, тело режется до предела моста,
        // чтение индекса за сессией ограждено. Отступов в якорях нет.
        val script = ZcodeShim.SCRIPT
        for (anchor in listOf(
            "function originOpen(sid) {",
            "return pane && sid === pane ? 1 : 0;",
            "var open = questionOpen !== null ? questionOpen : originOpen(sid);",
            "var MSG_TARGET = 4000;",
            "if (text.length > MSG_TARGET && message.m === 'notify' && typeof message.body === 'string') {",
            "try { sid = (needsInput ? openChatId() : '') || sessionByTitle(taskTitle); } catch (e) { sid = ''; }",
            "function openChatTitle() {",
            "function questionBody(body, named, chat) {",
            "var chat = needsInput && !ownNote ? openChatTitle() : '';",
            "var shown = needsInput ? questionBody(body, taskTitle, chat) : body;",
            "body: shown, tag: tag, task: taskTitle, open: open, sid: sid",
            "if (needsInput && !ownNote && !taskTitle && !chat) send({ m: 'diag', k: 'question_unnamed' });",
            "ownNote = true;",
            "ownNote = false;",
            "if (!title) title = normTitle(indexTitleOf(id));",
        )) {
            assertTrue("в шиме нет «$anchor»", script.contains(anchor))
        }
    }

    @Test
    fun notifyMarksBackgroundCompletion() {
        // «Задача завершена» при фоновой работе — новое сообщение в чате: сеанс ищется в живом индексе
        // по названию (как sid), признак уходит только уведомлению о завершении. Отступов в якорях нет.
        val script = ZcodeShim.SCRIPT
        for (anchor in listOf(
            "function busyOfCompletion(taskTitle) {",
            "if (!isIndex(state) || state.status !== 'live') return undefined;",
            "if (found) return null;",
            "return found.phase === 'error' ? null : found.hasBackgroundWork === true;",
            "try { busy = id === 'notification.completed' ? busyOfCompletion(taskTitle) : undefined; } catch (e) { busy = undefined; }",
            "if (busy === true) send({ m: 'diag', k: 'done_busy' });",
            "if (busy === null) send({ m: 'diag', k: 'done_unmatched' });",
            "if (busy === true) message.bg = 1;",
        )) {
            assertTrue("в шиме нет «$anchor»", script.contains(anchor))
        }
    }

    @Test
    fun scrollAnchorsPresent() {
        // Автопрокрутка имён (7.29): синтетические события строкам на экране, обёртка animate с
        // playbackRate, срок повтора больше задержки вендора, счётчики diag. Отступов в якорях нет.
        val script = ZcodeShim.SCRIPT
        for (anchor in listOf(
            "var SCROLL_GRACE_MS = 2200;",
            "function scrollWanted() { return scroll.on && scroll.foreground && !scrollReduced() && !pageHidden(); }",
            "function scrollEnter(row) { row.dispatchEvent(new MouseEvent('mouseenter')); }",
            "function trackScroll() {",
            "function applyScrollRate() {",
            "function installScroll() {",
            "if (scroll.on && scroll.rate !== 1 && animation && isScrollTarget(this)) animation.playbackRate = scroll.rate;",
            "try { applyScroll(next); } catch (e) {}",
            "send({ m: 'diag', k: scroll.on ? 'scroll_on' : 'scroll_off' });",
        )) {
            assertTrue("в шиме нет «$anchor»", script.contains(anchor))
        }
        // applyScroll стоит между applyPerformance и startIndexPoll; trackScroll — в scanIndex после trackFailure.
        val perfAt = script.indexOf("try { applyPerformance(next); } catch (e) {}")
        val scrollAt = script.indexOf("try { applyScroll(next); } catch (e) {}")
        val pollAt = script.indexOf("try { startIndexPoll(); } catch (e) {}")
        assertTrue("applyScroll не между applyPerformance и startIndexPoll", perfAt >= 0 && scrollAt > perfAt && pollAt > scrollAt)
        val trackFailureAt = script.indexOf("try { trackFailure(); } catch (e) {}")
        val trackScrollAt = script.indexOf("try { trackScroll(); } catch (e) {}", trackFailureAt)
        assertTrue("trackScroll не в scanIndex после trackFailure", trackScrollAt > trackFailureAt)
    }

    @Test
    fun scriptOpensArtifacts() {
        val script = ZcodeShim.SCRIPT
        for (anchor in listOf(
            "data-workflow-artifact-id",
            "workflow-artifact-image",
            "workflow-artifact-html-card",
            "[data-testid=\"workflow-artifact-version\"]",
            "workflowRunArtifactRead",
            "chat.toolCall.workflow.run.artifacts.open",
            "chat.toolCall.workflow.run.artifacts.loading",
            "var ARTIFACT_MAX_BYTES = 52428800;",
            "'artifact_fetch'",
            "'artifact_sent'",
            "'artifact_fail'",
        )) {
            assertTrue("в шиме нет «$anchor»", script.contains(anchor))
        }
        // Выключенная настройка не ставит кнопку и не шлёт сообщения: признак проверяется до работы с вкладкой.
        assertTrue("в шиме нет признака openArtifacts", script.contains("cfg.openArtifacts"))
        // В бандлах 4.0.0/4.2.0 у контейнера нет data-workflow-artifact-version: версия читается из подписи.
        assertFalse(
            "в шиме остался мёртвый атрибут версии артефакта",
            script.contains("data-workflow-artifact-version"),
        )
    }

    @Test
    fun scriptBuildsPageOrder() {
        // Порядок страницы считает шим: раздел закреплённых, разделы страницы, закреплённые проекты, компаратор
        // вендора с активностью и добивкой. Маркеры — привязка к бандлам 4.0.0 и 4.2.0.
        val script = ZcodeShim.SCRIPT
        for (anchor in listOf(
            "function pageOrder(tree, state) {",
            "zcode-sidebar-purpose-section-preferences",
            "hasBackgroundWork",
            "lastActivityAt",
            "prewarming",
            "createdAt",
            "pinned",
            "position",
            "hostId",
            "taskId",
        )) {
            assertTrue("в шиме нет «$anchor»", script.contains(anchor))
        }
        // Прежняя сортировка по важности состояния и свежести ушла.
        assertFalse("STATUS_RANK остался в шиме", script.contains("STATUS_RANK"))
        assertTrue("status не упорядочен по рангу", script.contains("a.rank - b.rank"))
        assertTrue("status не несёт pin", script.contains("item.pin = 1"))
    }

    @Test
    fun scriptSendsOrderForWatchList() {
        val script = ZcodeShim.SCRIPT
        assertTrue("в шиме нет рассылки порядка", script.contains("function trackOrder("))
        assertTrue(
            "в шиме нет сообщения order",
            script.contains("send(message);\n    track.orderSent = text;"),
        )
        // Мост отбрасывает сообщение длиннее 4096 целиком: order режется по длине готового JSON, как projects.
        assertTrue("в шиме нет предела длины order", script.contains("var MAX_ORDER_LENGTH = 4000;"))
        assertTrue(
            "order не режется по длине",
            script.contains("while (items.length && text.length > MAX_ORDER_LENGTH)"),
        )
        // Ранги считаются один раз за шаг опроса — тем же снимком, что и список активных чатов.
        assertTrue(
            "порядок не считается на шаге опроса",
            script.contains("pageOrder(page.tree, state)"),
        )
    }

    @Test
    fun refsLimitsMatchBridge() {
        val script = ZcodeShim.SCRIPT
        // Предел кандидатов шима — предел моста: разъезд вернул бы молчаливый отброс сообщения.
        assertTrue(
            "предел кандидатов refs разошёлся с мостом",
            script.contains("var REF_MAX_CANDIDATES = " + BridgeProtocol.MAX_REFS + ";"),
        )
        assertTrue("в шиме нет предела длины refs", script.contains("var MAX_REFS_LENGTH = 4000;"))
        assertTrue(
            "refs не режется по длине готового JSON",
            script.contains("while (items.length > 1 && text.length > MAX_REFS_LENGTH)"),
        )
    }

    @Test
    fun scriptTracksCompletions() {
        // Завершения и ошибки чатов других рабочих пространств (пункт 7.54): третий читатель дерева.
        // Вызов — после живого индекса и готовности таблицы, но до возврата по настройке вопросов.
        val script = ZcodeShim.SCRIPT
        assertTrue("в шиме нет trackCompletions", script.contains("function trackCompletions(tree, state)"))
        assertTrue(
            "в шиме нет ключа показанных завершений",
            script.contains("zcodeAgent:seenDone:v1"),
        )
        val callAt = script.indexOf("try { trackCompletions(page.tree, state); } catch (e) {}")
        val allChatsAt = script.indexOf("if (!cfg.allChats) return;")
        assertTrue(
            "trackCompletions не вызван до возврата по настройке вопросов",
            callAt >= 0 && allChatsAt > callAt,
        )
        // Собственное завершение не ищет признак фона в индексе: его даёт активность дерева.
        assertTrue("в шиме нет признака ownCompletion", script.contains("ownCompletion"))
        val constructor = script.substringAfter("function Notification(title, options) {")
            .substringBefore("Notification.prototype.close")
        assertTrue(
            "конструктор не обходит busyOfCompletion для ownCompletion",
            constructor.contains("ownCompletion") && constructor.contains("busyOfCompletion(taskTitle)"),
        )
        for (counter in listOf("tree_done", "tree_error", "tree_done_no_text")) {
            assertTrue("в шиме нет счётчика $counter", script.contains("'$counter'"))
        }
        val completions = script.substringAfter("function trackCompletions(tree, state)")
            .substringBefore("function trackPending(tree, state)")
        // Уже записанная отметка не зовёт вендорский renderTaskHome: проверка стоит до ключа пространства.
        val markAt = completions.indexOf("if (done.records[id] === mark) continue;")
        val openKeyAt = completions.indexOf("if (openKey === null) openKey = openWorkspaceKey();")
        assertTrue("проверка отметки стоит после ключа пространства", markAt in 0 until openKeyAt)
        // Открытый чат фиксирует текущую отметку: после ухода из него завершение не уведомляет.
        assertTrue(
            "открытый чат не фиксирует отметку",
            completions.contains("var openMark = baselineDoneMark(task);") &&
                completions.contains("if (openMark && done.records[id] !== openMark)"),
        )
        // Текста нет — отметка в хранилище не пишется: событие ждёт перезагрузки с полной таблицей.
        assertTrue("в шиме нет памяти непостроенного текста", script.contains("var doneNoText = Object.create(null);"))
        assertTrue(
            "безымянная задача не исключена",
            script.contains("typeof body !== 'string' || !body || !name"),
        )
        assertTrue(
            "notifyCompletion не сообщает о показе",
            completions.contains("shown = notifyCompletion(task, kind)") &&
                completions.contains("doneNoText[textKey] = true;"),
        )
    }

    @Test
    fun scriptMarksChatRefs() {
        // Настройка отсылок (7.41): флаг cfg, приём только boolean в configure, включение/выключение — applyRefs.
        val script = ZcodeShim.SCRIPT
        assertTrue("в cfg нет chatRefs", script.contains("chatRefs: false"))
        assertTrue(
            "configure не принимает chatRefs",
            script.contains("typeof next.chatRefs === 'boolean') cfg.chatRefs = next.chatRefs;"),
        )
        assertTrue("в шиме нет applyRefs", script.contains("applyRefs("))
        assertTrue(
            "в шиме нет слоя сообщений таймлайна",
            script.contains("[data-v4-timeline-message-layer]"),
        )
        assertTrue("в шиме нет слоя плашек", script.contains("zcode-agent-refs"))
        assertTrue("в шиме нет сообщения refs", script.contains("m: 'refs'"))
    }

    @Test
    fun scriptHasChatRefLimitsAndCounters() {
        // Пороги прототипа: название от 16 знаков, идентификатор от 4, реестр 40; счётчики без полей.
        val script = ZcodeShim.SCRIPT
        assertTrue("в шиме нет порога названия 16", script.contains("MIN_TITLE = 16"))
        assertTrue("в шиме нет порога идентификатора 4", script.contains("MIN_ID = 4"))
        assertTrue("в шиме нет предела 40", script.contains("MAX_ENTRIES = 40"))
        for (name in listOf("ref_click", "ref_pick", "ref_unavailable")) {
            assertTrue("в шиме нет счётчика $name", script.contains("k: '$name'"))
        }
    }
}
