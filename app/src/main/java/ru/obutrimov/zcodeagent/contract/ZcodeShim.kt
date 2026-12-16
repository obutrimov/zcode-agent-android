package ru.obutrimov.zcodeagent.contract

import org.json.JSONArray
import org.json.JSONObject

/**
 * JS-шим страницы вендора (бандлы 4.0.0 и 4.2.0): подменяет window.Notification, обходит проверку фокуса,
 * оборачивает WebSocket, помнит и восстанавливает последний активный чат.
 *
 * Тип уведомления шим узнаёт по таблице переводов самой страницы — экспорту чанка IntlProvider-*.js:
 * заголовок сообщения даёт id, по нему нативная сторона выбирает тип на любой локали. Запасной путь, пока
 * таблица не загружена или не нашлась, — списки заголовков и префиксов из ресурсов приложения (десять локалей):
 * нативная сторона ставит их в window.ZcodeShimTables тем же скриптом перед шимом, в тексте шима переводов нет.
 *
 * Производительность страницы: настройка индикатора статуса подменяет prefers-reduced-motion только тому
 * запросу, что идёт следом за выборкой кружков SVG индикатора; правила против анимации текста статуса
 * и размытия живут в одном элементе style.
 *
 * «Назад» без истории WebView: ZcodeShim.backHome() уводит открытый чат в список чатов той же кнопкой, что и
 * в шапке мобильной оболочки страницы.
 *
 * Уведомления о вопросах во всех чатах (настройка allChats): шим раз в секунду читает индекс сессий из состояния
 * React страницы и о новом ожидании в неоткрытом чате строит уведомление тем же конструктором Notification, что
 * страница. Опрос идёт всегда: по тому же индексу шим считает числа уведомления сессии (сообщение stats) —
 * активные задачи и чаты, требующие внимания: ждущие ответа или завершённые непросмотренными.
 *
 * Открытие чата по уведомлению со страницы другого чата: open сначала возвращает страницу к списку кнопкой «домой»
 * (backHome) и лишь затем ищет строку — на странице чата списка в DOM нет.
 *
 * Избранное и предыдущий чат: шим сообщает приложению страницу (список, черновик или чат с ключом строки и
 * названием), а open({key, title}) ищет строку по ключу и лишь затем по названию.
 *
 * Статус соединения для уведомления сессии: на каждом шаге опроса шим читает состояние транспорта страницы — из
 * хука магазина на волокне мобильной оболочки, на широком окне обходом от корня, — и сообщает приложению об
 * изменении (сообщение link с состоянием). Связь есть только в paired и suspended; без точного состояния действует
 * запасное правило по оболочке и плашке переподключения.
 *
 * Прямое переключение: со страницы чата и черновика open открывает чат сразу — обработчиком открытия задачи
 * вендора, взятым из волокон React, без показа списка; список остаётся запасным путём.
 *
 * Значки для интерфейса приложения шим берёт из страницы: контуры — у lucide-компонента главного модуля (экспорт
 * узнаётся по displayName), цвет роли — у класса страницы. Оба уходят сообщением icon; без него приложение рисует
 * запасной значок.
 */
object ZcodeShim {

    /** Имя функции в стеке, по которому шим отличает проверку фокуса страницы. */
    const val FOCUS_GUARD_CALLER = "showTaskNotification"

    /**
     * Скрипт шима; вставляется на старте документа в origin вендора — вместе с таблицами ([withTables]). Текст
     * дословный, без отступов.
     */
    val SCRIPT: String = """
(function () {
  'use strict';
  if (window.ZcodeShim) return;
  var cfg = {
    bypass: false,
    staticStatusText: false,
    noBlur: false,
    blockTelemetry: false,
    allChats: false,
    openArtifacts: false,
    chatRefs: false,
    autoApprove: { fullAccess: false, confirm: false, workflow: false, subagents: false, projects: [] }
  };
  var AUTO_APPROVED_KEY = 'zcodeAgent:autoApproved:v1';
  var AUTO_APPROVE_MAX_IDS = 100;
  var AUTO_APPROVE_WAIT_MS = 2000;
  var AUTO_APPROVE_RETRY_MS = 2000;
  var AUTO_APPROVE_MAX_RETRIES = 3;
  var AUTO_APPROVE_SCAN_MS = 200;
  var AUTO_PEEK_TIMEOUT_MS = 5000;
  var AUTO_PEEK_WINDOW_MS = 60000;
  var AUTO_PEEK_MAX_PER_WINDOW = 2;
  var AUTO_WORKFLOW_KINDS = ['CreateWorkflow', 'AmendWorkflow', 'FillWorkflowHole'];
  // Сообщение projects: не больше записей, чем принимает мост, и не длиннее предела моста. Предел записей
  // сам по себе длину не держит: ключ — до 256 знаков, имя — до 128.
  var PROJECTS_MAX_ITEMS = 64;
  var PROJECTS_MAX_LENGTH = 4000;
  var auto = {
    requests: Object.create(null),
    approved: null,
    // Порядок появления идентификаторов: Object.keys целочисленно-подобные ключи переставляет по возрастанию.
    approvedOrder: null,
    current: null,
    cardRoot: null,
    userTarget: null,
    dialogEl: null,
    dialogCaptured: false,
    confirmSeen: new WeakSet(),
    scanTimer: null,
    projectsSent: null,
    listening: false
  };
  // Автоодобрение неоткрытых чатов: одно заглядывание за раз, удержанные уведомления и память попыток.
  var elsewhere = {
    current: null,
    holds: Object.create(null),
    // Удержание уведомлений на время заставки и до исчезновения одобренного запроса из индекса/дерева.
    approvalHolds: Object.create(null),
    done: Object.create(null),
    peeks: Object.create(null)
  };
  // Путь с заставкой (пункт 7.47): одно окно, экран-источник, действие и память попыток по запросу.
  var approveWindow = null;
  var approveAttempts = Object.create(null);
  var ROW = '[data-task-item-key]';
  var TITLE = '[data-task-title-copy="original"]';
  var BADGE = '[data-task-interaction-badge]';
  var ACTIVE = 'data-mobile-active-task';
  var MOBILE_CHAT = '[data-mobile-page="chat"]';
  var HOME_ICON = '.lucide-arrow-left';
  var INDEX_POLL_MS = 1000;
  var MSG_TARGET = 4000;
  // Артефакты side view: кнопка на вкладке, чтение байтов и потолок 50 МБ (пункты 7.51–7.52).
  var ARTIFACT_TAB = '[data-workflow-artifact-id]';
  var ARTIFACT_BUTTON = 'data-zcode-artifact-open';
  var ARTIFACT_KIND = 'data-zcode-artifact-kind';
  var ARTIFACT_MAX_BYTES = 52428800;
  var ARTIFACT_CHUNK_BYTES = 393216;
  var ARTIFACT_OPEN_KEY = 'chat.toolCall.workflow.run.artifacts.open';
  var ARTIFACT_LOADING_KEY = 'chat.toolCall.workflow.run.artifacts.loading';
  var SHELL_PAGE = '[data-mobile-page]';
  var RECONNECT_NOTICE = '[data-web-remote-control-reconnect-notice]';
  var MOBILE_QUERY = '(max-width: 767px)';
  var LINK_SKIP_SCANS = 5;
  var SEEN_KEY = 'zcodeAgent:seenInteractions:v1';
  var PANE = '[data-session-pane-root]';
  var GUARD_CALLER = 'showTaskNotification';
  // Заголовки и префиксы страницы — из ресурсов приложения: нативная сторона ставит их в window.ZcodeShimTables
  // тем же скриптом, перед шимом. В тексте шима переводов страницы нет.
  var TABLES = stringLists((typeof window !== 'undefined' && window.ZcodeShimTables) || {});
  var PREFIXES = TABLES.prefixes;
  var INPUT_TITLES = TABLES.input;
  function stringLists(tables) {
    var keep = function (list) {
      return Array.isArray(list) ? list.filter(function (text) { return typeof text === 'string' && text.length > 0; }) : [];
    };
    return { prefixes: keep(tables.prefixes), input: keep(tables.input) };
  }
  var TITLE_KEYS = ['notification.completed', 'notification.error', 'notification.inputRequired', 'notification.permissionRequired', 'notification.planApprovalRequired', 'plugin.discovery.confirmTitle', 'offPeak.notify.completed.title', 'offPeak.notify.failed.title'];
  var INPUT_KEYS = ['notification.inputRequired', 'notification.permissionRequired', 'notification.planApprovalRequired'];
  var CHUNK_MARK = '/IntlProvider-';
  var strings = { state: 'idle', keyByTitle: null, table: null, prefixes: PREFIXES.slice(), missing: false };
  function send(message) {
    var bridge = window.ZcodeNative;
    if (!bridge || typeof bridge.postMessage !== 'function') return;
    var text = JSON.stringify(message);
    // Текст вопроса страницы не ограничен, а мост не берёт сообщений длиннее предела: тело режется на размер
    // переполнения. Экранирование только удлиняет — отрезанное от конца укорачивает сообщение не меньше
    // самого себя, одного прохода достаточно.
    if (text.length > MSG_TARGET && message.m === 'notify' && typeof message.body === 'string') {
      message.body = message.body.slice(0, Math.max(0, message.body.length - (text.length - MSG_TARGET)));
      text = JSON.stringify(message);
    }
    bridge.postMessage(text);
  }
  // Название — свёрнутое по пробелам: так читается текст строки списка и так же название задачи в дереве.
  function normTitle(text) {
    return String(text || '').replace(/\s+/g, ' ').trim();
  }
  function textOf(node) {
    return node ? normTitle(node.textContent) : '';
  }
  function rowByTitle(title) {
    var rows = document.querySelectorAll(ROW);
    for (var i = 0; i < rows.length; i++) {
      var copy = rows[i].querySelector(TITLE);
      if (copy && textOf(copy) === title) return rows[i];
    }
    return null;
  }
  // Ключ строки кодирован и содержит процент: селектор по значению не строится, строки перебираются.
  function rowByKey(key) {
    var rows = document.querySelectorAll(ROW);
    for (var i = 0; i < rows.length; i++) {
      if (rows[i].getAttribute('data-task-item-key') === key) return rows[i];
    }
    return null;
  }
  // Строка по идентификатору сессии: ключ строки обоих видов кончается им — так находится и запись без ключа,
  // и запись с ключом другого вида.
  function rowById(id) {
    if (!id) return null;
    var rows = document.querySelectorAll(ROW);
    for (var i = 0; i < rows.length; i++) {
      var key = rows[i].getAttribute('data-task-item-key');
      var decoded = key;
      try { decoded = decodeURIComponent(key); } catch (e) {}
      if (key && keyNamesSession({ decoded: decoded }, id)) return rows[i];
    }
    return null;
  }
  function taskTitleOf(body) {
    for (var i = 0; i < strings.prefixes.length; i++) {
      if (body.indexOf(strings.prefixes[i]) === 0) return body.slice(strings.prefixes[i].length).trim();
    }
    return '';
  }
  // id сообщения: текст заголовка в таблице переводов; заголовок, равный самому ключу, — тоже id.
  function idOf(title) {
    if (!strings.keyByTitle) return '';
    var key = strings.keyByTitle[title];
    if (typeof key === 'string' && key) return key;
    return TITLE_KEYS.indexOf(title) >= 0 ? title : '';
  }
  // Нативная сторона обрезает название так же: длинный текст уведомления не должен раздуть сообщение за предел моста.
  function cutTask(text) {
    if (text.length <= 256) return text;
    var cut = text.slice(0, 256);
    var last = cut.charCodeAt(cut.length - 1);
    return last >= 0xD800 && last <= 0xDBFF ? cut.slice(0, 255) : cut;
  }
  // 1 — чат, вызвавший событие, открыт; 0 — не открыт. Открыт только чат на странице чата: сессия панели
  // равна сессии уведомления. Список и черновик чатом не считаются: активная строка списка — лишь
  // последний чат, гасить ею события прочих чатов нельзя (замечание пользователя 2026-12-14: подавление —
  // только открытый чат). Совпадения нет — событие показывается: потерять уведомление дороже, чем показать
  // чату, который и так на экране.
  function originOpen(sid) {
    var pane = openChatId();
    return pane && sid === pane ? 1 : 0;
  }
  // Чанк узнают по метке в адресе и хешу после неё: имя без хеша или с запросом — не чанк.
  function isChunk(url, mark) {
    var cut = url.lastIndexOf(mark);
    if (cut < 0) return false;
    var tail = url.slice(cut + mark.length);
    if (tail.length < 4 || tail.slice(-3) !== '.js') return false;
    for (var i = 0; i < tail.length - 3; i++) {
      var c = tail.charAt(i);
      var allowed = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c === '_' || c === '-';
      if (!allowed) return false;
    }
    return true;
  }
  function sameOrigin(url) {
    var base = (window.location && window.location.href) || document.baseURI || '';
    // Адреса страницы нет (заглушка DOM): чанк узнаётся только по имени.
    if (!base) return true;
    try { return new URL(url, base).origin === new URL(base).origin; } catch (e) { return false; }
  }
  function chunkUrl(mark) {
    var links = document.querySelectorAll('link[rel="modulepreload"]');
    for (var i = 0; i < links.length; i++) {
      var href = String(links[i].href || links[i].getAttribute('href') || '');
      if (isChunk(href, mark) && sameOrigin(href)) return href;
    }
    // Чанк мог быть подгружен страницей без modulepreload: его адрес остаётся в ресурсах страницы.
    var entries = typeof performance !== 'undefined' && performance.getEntriesByType ? performance.getEntriesByType('resource') : [];
    for (var j = 0; j < entries.length; j++) {
      var name = String(entries[j].name);
      if (isChunk(name, mark) && sameOrigin(name)) return name;
    }
    return '';
  }
  function stringsUrl() {
    return chunkUrl(CHUNK_MARK);
  }
  function findTable(namespace) {
    // Экспорт ищут по форме, а не по имени: имена экспортов минифицированы и меняются между сборками.
    var names = Object.keys(namespace);
    for (var n = 0; n < names.length; n++) {
      var value = namespace[names[n]];
      if (!value || typeof value !== 'object' || Array.isArray(value)) continue;
      var locales = Object.keys(value);
      var hits = 0;
      for (var i = 0; i < locales.length; i++) {
        var messages = value[locales[i]];
        if (messages && typeof messages['notification.inputRequired'] === 'string' &&
            typeof messages['notification.taskWithTitle'] === 'string') hits++;
      }
      if (hits >= 2) return value;
    }
    return null;
  }
  function applyTable(table) {
    var byTitle = Object.create(null);
    var merged = Object.create(null);
    for (var i = 0; i < PREFIXES.length; i++) merged[PREFIXES[i]] = true;
    var locales = Object.keys(table);
    for (var j = 0; j < locales.length; j++) {
      var messages = table[locales[j]];
      if (!messages) continue;
      for (var k = 0; k < TITLE_KEYS.length; k++) {
        var text = messages[TITLE_KEYS[k]];
        if (typeof text !== 'string' || !text) continue;
        // Один текст у двух ключей не называет ни один из них.
        if (byTitle[text] === undefined) byTitle[text] = TITLE_KEYS[k];
        else if (byTitle[text] !== TITLE_KEYS[k]) byTitle[text] = '';
      }
      var pattern = messages['notification.taskWithTitle'];
      var mark = typeof pattern === 'string' ? pattern.indexOf('{title}') : -1;
      if (mark > 0) merged[pattern.slice(0, mark)] = true;
    }
    strings.keyByTitle = byTitle;
    strings.table = table;
    // Длинный префикс первым: короткий не перехватит текст, начинающийся с длинного.
    strings.prefixes = Object.keys(merged).sort(function (a, b) { return b.length - a.length; });
    strings.state = 'ready';
    strings.missing = false;
    send({ m: 'diag', k: 'strings_ready' });
    // Подписи кнопок артефактов берутся из таблицы: они могли быть поставлены до её загрузки.
    try { syncArtifacts(); } catch (e) {}
  }
  function reportStringsMissing() {
    // Одна строка на период без таблицы: счётчик не повторяется на каждом уведомлении.
    if (strings.missing) return;
    strings.missing = true;
    send({ m: 'diag', k: 'strings_missing' });
  }
  function failStrings() {
    // Повтор того же адреса ничего не изменит: уведомления разбираются встроенными списками.
    strings.state = 'failed';
    reportStringsMissing();
  }
  function loadStrings() {
    if (strings.state !== 'idle') return;
    var url = stringsUrl();
    if (!url) {
      reportStringsMissing();
      return;
    }
    strings.state = 'loading';
    // Импорт асинхронный: уведомление до его конца уходит без id, следующее уже узнаёт тип.
    import(url).then(function (namespace) {
      var table = findTable(namespace);
      if (table) applyTable(table); else failStrings();
    }, failStrings);
  }
  // Значки для интерфейса приложения шим берёт из страницы: контуры — экспорт главного модуля, цвет — класс страницы.
  // Пятый значок главного модуля — песочные часы чата «в фоне» (пункт 7.37): страница их экспортирует, интерфейс не ставит.
  var ICON_NAMES = ['smartphone', 'message-circle-question-mark', 'shield-question-mark', 'clock-alert', 'hourglass', 'pin'];
  // Значки отдельных чанков: страницу собирают с ними в ссылках modulepreload — как с чанком таблицы переводов.
  var CHUNK_ICONS = ['loader-circle', 'triangle-alert'];
  // Пятая роль — жёлтый вопроса: класс yellow-500 страницы (пункт 7.40); порядок прежних ролей не меняется.
  var COLOR_ROLES = { success: 'text-success', destructive: 'text-destructive', warning: 'text-warning', unread: 'bg-icon-blue', question: 'text-yellow-500' };
  var icons = { state: 'idle', reported: false, left: 0, bad: false };
  function camel(name) {
    return name.replace(/(^|-)([a-z0-9])/g, function (all, dash, letter) { return letter.toUpperCase(); });
  }
  // Главный модуль — тот, что подключён тегом страницы: адрес вида /assets/index-<хеш>.js без запроса и фрагмента.
  function isMainModule(url) {
    try {
      var parsed = new URL(url);
      return !parsed.search && !parsed.hash && /\/assets\/index-[\w-]+\.js$/.test(parsed.pathname);
    } catch (e) {
      return false;
    }
  }
  function mainModuleUrl() {
    var scripts = document.querySelectorAll('script[type="module"][src]');
    for (var i = 0; i < scripts.length; i++) {
      var src = String(scripts[i].src || '');
      if (isMainModule(src) && sameOrigin(src)) return src;
    }
    return '';
  }
  function isIconNode(node) {
    return Array.isArray(node) && node.length === 2 && typeof node[0] === 'string' && node[0] !== '' &&
        node[1] !== null && typeof node[1] === 'object' && !Array.isArray(node[1]);
  }
  // Компонент ищут по displayName: имена экспортов минифицированы и меняются между сборками.
  function iconNodes(namespace, name) {
    var wanted = camel(name);
    var names = Object.keys(namespace);
    for (var i = 0; i < names.length; i++) {
      var component = namespace[names[i]];
      if (!component || component.displayName !== wanted) continue;
      // Вызов render только строит элемент значка: контуры лежат в его пропсах.
      var element = typeof component.render === 'function' ? component.render({}, null) : component({});
      var nodes = element && element.props && element.props.iconNode;
      if (Array.isArray(nodes) && nodes.length && nodes.every(isIconNode)) return nodes;
      return null;
    }
    return null;
  }
  // Цвет роли — вычисленный цвет элемента с классом страницы; совпадает с элементом без класса — своего цвета нет.
  // Класс фона (bg-…) читается цветом фона: точку непрочитанного страница красит именно им.
  function probeColor(className) {
    var withClass = document.createElement('span');
    withClass.className = className;
    var plain = document.createElement('span');
    document.body.appendChild(withClass);
    try {
      document.body.appendChild(plain);
      var property = className.indexOf('bg-') === 0 ? 'backgroundColor' : 'color';
      var own = window.getComputedStyle(withClass)[property];
      var base = window.getComputedStyle(plain)[property];
      return own && own !== base ? own : '';
    } finally {
      // Каждая проба снимается отдельно: сбой на второй не оставляет первую на странице.
      try { document.body.removeChild(plain); } catch (e) {}
      try { document.body.removeChild(withClass); } catch (e) {}
    }
  }
  // Любой CSS-цвет (oklch, var) — в #rrggbb: канвас отдаёт sRGB, каким его показывает браузер. Недействительный
  // и прозрачный цвет не принимаются.
  function hexColor(css) {
    var canvas = document.createElement('canvas');
    canvas.width = 1;
    canvas.height = 1;
    var context = canvas.getContext('2d');
    if (!context) return '';
    context.fillStyle = '#000';
    var black = context.fillStyle;
    context.fillStyle = css;
    if (context.fillStyle === black) {
      // Цвет мог быть самим чёрным: та же проба от белого различает их.
      context.fillStyle = '#fff';
      var white = context.fillStyle;
      context.fillStyle = css;
      if (context.fillStyle === white) return '';
    }
    context.clearRect(0, 0, 1, 1);
    context.fillRect(0, 0, 1, 1);
    var rgba = context.getImageData(0, 0, 1, 1).data;
    if (rgba[3] !== 255) return '';
    return '#' + [rgba[0], rgba[1], rgba[2]].map(function (channel) {
      return channel.toString(16).padStart(2, '0');
    }).join('');
  }
  // Стиль страницы — для списков приложения: вычисленные значения переменных текущей темы, а не таблица тем.
  // Тема меняет классы корневого элемента, размер шрифта — его inline-стиль: оба видит один наблюдатель.
  var STYLE_COLORS = { text: '--color-foreground', muted: '--color-foreground-subtle', surface: '--color-popover' };
  var STYLE_SIZES = { base: '--text-ui-base', small: '--text-ui-sm' };
  var style = { sent: '', ready: false, missing: false, timer: null, observer: null };
  function argbOf(color) {
    try {
      var canvas = document.createElement('canvas');
      canvas.width = canvas.height = 1;
      var context = canvas.getContext('2d');
      if (!context) return null;
      // Недействительная запись оставляет прежний цвет; чёрный и белый различают её от настоящего чёрного.
      context.fillStyle = '#000';
      var dark = context.fillStyle;
      context.fillStyle = color;
      if (context.fillStyle === dark) {
        context.fillStyle = '#fff';
        var light = context.fillStyle;
        context.fillStyle = color;
        if (context.fillStyle === light) return null;
      }
      context.fillRect(0, 0, 1, 1);
      var d = context.getImageData(0, 0, 1, 1).data;
      // Порядок байтов getImageData — RGBA, приложению нужен ARGB.
      var argb = [d[3], d[0], d[1], d[2]];
      var hex = '';
      for (var i = 0; i < 4; i++) hex += ('0' + argb[i].toString(16)).slice(-2);
      return '#' + hex.toUpperCase();
    } catch (e) {
      return null;
    }
  }
  // Не читается (нет getComputedStyle, canvas, другое имя переменной) — null: списки остаются в теме приложения.
  function readStyle() {
    try {
      if (typeof window.getComputedStyle !== 'function' || !document.documentElement) return null;
      var probe = document.createElement('span');
      probe.style.display = 'none';
      document.documentElement.appendChild(probe);
      try {
        var view = window.getComputedStyle(probe);
        var message = { m: 'style' };
        // Размер --text-ui-sm — это calc: вычисленным он бывает только у настоящего свойства.
        for (var name in STYLE_SIZES) {
          probe.style.fontSize = 'var(' + STYLE_SIZES[name] + ')';
          var px = parseFloat(view.fontSize);
          if (!(px >= 8 && px <= 40)) return null;
          message[name] = Math.round(px);
        }
        for (var name in STYLE_COLORS) {
          probe.style.color = 'var(' + STYLE_COLORS[name] + ')';
          message[name] = argbOf(view.color);
          if (!message[name]) return null;
        }
        return message;
      } finally {
        document.documentElement.removeChild(probe);
      }
    } catch (e) {
      return null;
    }
  }
  // Отчёт уходит только по изменению; счётчики — по одному за страницу. Готовость считается и тогда, когда
  // первый отчёт не удался: тема страницы может появиться позже настройки шима.
  function reportStyle() {
    style.timer = null;
    var message = readStyle();
    if (!message) {
      if (!style.missing) {
        style.missing = true;
        send({ m: 'diag', k: 'style_missing' });
      }
      return;
    }
    var value = JSON.stringify(message);
    if (value !== style.sent) {
      style.sent = value;
      send(message);
    }
    if (!style.ready) {
      style.ready = true;
      send({ m: 'diag', k: 'style_ready' });
    }
  }
  function watchStyle() {
    if (style.observer || typeof MutationObserver !== 'function' || !document.documentElement) return;
    try {
      style.observer = new MutationObserver(function () {
        if (style.timer === null) style.timer = setTimeout(reportStyle, 0);
      });
      style.observer.observe(document.documentElement, { attributes: true, attributeFilter: ['class', 'style'] });
    } catch (e) {
      style.observer = null;
    }
  }
  function sendColor(role) {
    try {
      var hex = hexColor(probeColor(COLOR_ROLES[role]));
      if (hex) send({ m: 'icon', name: role, color: hex });
    } catch (e) {}
  }
  // Отправка значка не рвёт страницу: колбэк импорта и обработчик его отказа — не обработчики события,
  // исключение из них некому поймать.
  function sendIcon(message) {
    try {
      send(message);
    } catch (e) {}
  }
  function iconsMissing() {
    // Одна строка на страницу: счётчик не повторяется на каждой настройке.
    if (icons.reported) return;
    icons.reported = true;
    sendIcon({ m: 'diag', k: 'icons_missing' });
  }
  // Один итог на страницу: все значки найдены — icons_ready, иначе один icons_missing; найденные уже ушли.
  function iconSettled(missing) {
    if (missing) icons.bad = true;
    if (--icons.left > 0) return;
    if (icons.bad) iconsMissing();
    else sendIcon({ m: 'diag', k: 'icons_ready' });
  }
  function sendPageIcon(name, namespace) {
    var nodes = null;
    try { nodes = iconNodes(namespace, name); } catch (e) {}
    if (!nodes) {
      iconSettled(true);
      return;
    }
    sendIcon({ m: 'icon', name: name, nodes: nodes });
    iconSettled(false);
  }
  // Значок отдельного чанка: адрес даёт ссылка modulepreload с его именем; модуль чанка экспортирует компонент.
  function loadChunkIcon(index) {
    var name = CHUNK_ICONS[index];
    var loaded = null;
    try {
      var url = chunkUrl('/assets/' + name + '-');
      if (url) loaded = import(url);
    } catch (e) {}
    var next = index + 1 < CHUNK_ICONS.length ? function () { loadChunkIcon(index + 1); } : null;
    if (!loaded) {
      iconSettled(true);
      if (next) next();
      return;
    }
    // Чанки идут по очереди: значки уходят приложению в постоянном порядке.
    loaded.then(function (namespace) {
      sendPageIcon(name, namespace);
      if (next) next();
    }, function () {
      iconSettled(true);
      if (next) next();
    });
  }
  function loadIcons() {
    if (icons.state !== 'idle') return;
    icons.state = 'loading';
    Object.keys(COLOR_ROLES).forEach(sendColor);
    var url = mainModuleUrl();
    icons.left = ICON_NAMES.length + CHUNK_ICONS.length;
    // Главного модуля нет или он не импортировался: его значки пропали, чанковые загружаются всё равно — итог один.
    var noMain = function () {
      icons.left = CHUNK_ICONS.length + 1;
      iconSettled(true);
      loadChunkIcon(0);
    };
    if (!url) {
      noMain();
      return;
    }
    // Модуль уже вычислен страницей: импорт отдаёт его экспорты без сети и повторного выполнения.
    import(url).then(function (namespace) {
      try {
        for (var i = 0; i < ICON_NAMES.length; i++) sendPageIcon(ICON_NAMES[i], namespace);
      } catch (e) {
        // Сбой после части значков: оставшиеся считаются пропавшими — итог всё равно уйдёт.
        icons.left = CHUNK_ICONS.length + 1;
        iconSettled(true);
      }
      loadChunkIcon(0);
    }, noMain);
  }
  // Признак «чат открыт» уведомления, которое строит шим, а не страница: известен точно и не ищется по названию
  // в строках списка; null — признак считает страница.
  var questionOpen = null;
  // Признак «уведомление строит шим» на время вызова конструктора из showQuestion: его чат закрыт, название
  // открытого чата к нему не относится.
  var ownNote = false;
  // Признак «уведомление строит шим о завершении/ошибке по дереву» на время вызова конструктора: признак фоновой
  // работы даёт активность дерева, а не одноимённый сеанс живого индекса.
  var ownCompletion = false;
  var ownCompletionBusy;
  // Название открытого чата для уведомления страницы о вопросе: страница кладёт в текст запрос, а не название.
  // По сессии панели: задача дерева (все пространства), затем индекс, затем запись открытого чата. Каждое
  // название — с пробелами, сведёнными к одному, как текст страницы; пустое (и из одних пробелов) не считается,
  // ищется следующее — иначе уведомление ушло бы без названия, а название из текста не совпало бы с найденным.
  function openChatTitle() {
    var id = openChatId();
    if (!id) return '';
    var tasks = page.tree && Array.isArray(page.tree.tasks) ? page.tree.tasks : [];
    var title = '';
    for (var i = 0; i < tasks.length; i++) {
      if (tasks[i] && tasks[i].taskId === id && tasks[i].title) {
        title = normTitle(tasks[i].title);
        break;
      }
    }
    if (!title) title = normTitle(indexTitleOf(id));
    if (!title) {
      var ref = openChatRef();
      title = ref ? normTitle(ref.title) : '';
    }
    return cutTask(title);
  }
  // Текст уведомления о вопросе: название чата, затем запрос страницы. «Задача:название» — страница
  // подставила название вместо запроса или шим пишет о неоткрытом чате: остаётся название без префикса. Запрос
  // без названия — первой строкой становится название открытого чата. Названия нет — текст как есть.
  function questionBody(body, named, chat) {
    if (named && (!chat || cutTask(normTitle(named)) === chat)) return named;
    return chat ? (body ? chat + '\n' + body : chat) : body;
  }
  function Notification(title, options) {
    var opts = options || {};
    var text = title === undefined ? '' : String(title);
    var body = opts.body === undefined ? '' : String(opts.body);
    var tag = opts.tag === undefined ? '' : String(opts.tag);
    var id = idOf(text);
    var taskTitle = cutTask(taskTitleOf(body));
    var needsInput = INPUT_TITLES.indexOf(text) >= 0 || INPUT_KEYS.indexOf(id) >= 0;
    // Идентификатор сессии — связь уведомления с чатом (снять уведомления по открытому чату и объединить
    // непрочитанные — дело приложения, настроек шима здесь нет): уведомлению шима о вопросе сессия известна в
    // точке показа, уведомлению страницы о вопросе — панель открытого чата (страница строит их только для
    // открытого чата), уведомлению страницы о завершении и ошибке — единственная сессия живого индекса с
    // названием из текста. Нет сессии — поле пустое.
    // Вопрос страницы узнаёт панель раньше индекса по названию: у открытого чата другого рабочего пространства
    // бывает тёзка в живом индексе — поиск по названию связал бы уведомление с тёзкой, и признак «чат открыт»
    // по идентификатору сказал бы «не открыт». Без панели с сессией (список, черновик) ищет индекс.
    var sid = opts.sid || '';
    if (!sid) {
      // Обход волокон React за сессией падает на неожиданном состоянии страницы, и вендор глотает исключение:
      // событие терялось без следа. Чтение ограждено — сессии нет, поле пустое.
      try { sid = (needsInput ? openChatId() : '') || sessionByTitle(taskTitle); } catch (e) { sid = ''; }
    }
    // Признак «чат открыт» считается только по панели открытого чата; уведомлению шима он известен точно.
    var open = questionOpen !== null ? questionOpen : originOpen(sid);
    // Страница спросила о чате: первой строкой текста — название открытого чата, второй — запрос.
    var chat = needsInput && !ownNote ? openChatTitle() : '';
    var shown = needsInput ? questionBody(body, taskTitle, chat) : body;
    // Фоновая работа завершившегося сеанса: признак уходит только уведомлению о завершении; счётчики —
    // уведомление перестроено в новое сообщение и название не опознано (безымянный чат и неживой индекс
    // счётчиков не дают). Чтение индекса за признаком ограждено на вызове, как за sid: сбой обхода не
    // глотает уведомление, признака нет.
    var busy;
    if (ownCompletion) {
      // Собственное завершение: признак фона даёт активность дерева, индекс не читается.
      busy = id === 'notification.completed' ? ownCompletionBusy : undefined;
    } else {
      try { busy = id === 'notification.completed' ? busyOfCompletion(taskTitle) : undefined; } catch (e) { busy = undefined; }
    }
    if (busy === true) send({ m: 'diag', k: 'done_busy' });
    if (busy === null) send({ m: 'diag', k: 'done_unmatched' });
    this.title = text;
    this.body = body;
    this.tag = tag;
    this.onclick = null;
    // Путь с заставкой сам одобряет запрос: уведомление цели в это время не показывается.
    if (approvalSuppresses(sid, tag)) return;
    // Мост вызывается последним: сначала объект уведомления приводится к виду настоящего.
    var message = { m: 'notify', id: id, title: text, body: shown, tag: tag, task: taskTitle, open: open, sid: sid };
    if (busy === true) message.bg = 1;
    send(message);
    // Страница спросила о чате, названия которого шим не нашёл: уведомление ушло без него.
    if (needsInput && !ownNote && !taskTitle && !chat) send({ m: 'diag', k: 'question_unnamed' });
    // Таблица могла появиться в документе позже настройки шима: следующее уведомление узнает тип по id.
    try { loadStrings(); } catch (e) {}
  }
  Notification.prototype.close = function () {};
  Notification.prototype.addEventListener = function () {};
  Notification.prototype.removeEventListener = function () {};
  Notification.permission = 'granted';
  Notification.requestPermission = function (callback) {
    // Браузер отвечает асинхронно: синхронный вызов callback сработал бы раньше подписок самой страницы.
    var request = Promise.resolve('granted');
    if (typeof callback === 'function') {
      Promise.resolve().then(function () { callback('granted'); });
    }
    return request;
  };
  window.Notification = Notification;
  var realHasFocus = document.hasFocus ? document.hasFocus.bind(document) : null;
  if (realHasFocus) {
    // Неперечислимое свойство, как у настоящего document.hasFocus: страница не увидит подмену перебором.
    Object.defineProperty(document, 'hasFocus', {
      writable: true,
      configurable: true,
      value: function () {
        // Страница не уведомляет при фокусе: для её проверки притворяемся свёрнутыми.
        if (cfg.bypass) {
          // V8 держит в стеке десять кадров, а проверка фокуса лежит глубже: на время чтения предел поднимаем.
          var stackLimit = Error.stackTraceLimit;
          Error.stackTraceLimit = 50;
          var stack = String(new Error().stack || '');
          Error.stackTraceLimit = stackLimit;
          if (stack.indexOf(GUARD_CALLER) >= 0) {
            send({ m: 'diag', k: 'guard' });
            return false;
          }
        }
        return realHasFocus();
      }
    });
  }
  // Страница сворачивает соединение, когда её не видно, и пересоединяется при возврате: для неё мы всегда видимы.
  var realVisibility = null;
  function pageHidden() {
    return realVisibility && realVisibility.get ? realVisibility.get.call(document) === 'hidden' : document.hidden;
  }
  try {
    realVisibility = Object.getOwnPropertyDescriptor(Document.prototype, 'visibilityState');
    Object.defineProperty(document, 'hidden', { get: function () { return false; }, configurable: true });
    Object.defineProperty(document, 'visibilityState', { get: function () { return 'visible'; }, configurable: true });
    document.addEventListener('visibilitychange', function () { send({ m: 'diag', k: pageHidden() ? 'page_hidden' : 'page_visible' }); });
  } catch (e) {}
  // Телеметрия страницы (пункт 7.35): кадр с событием вендора; битый JSON и прочие кадры уходят как есть.
  var TELEMETRY_MARK = '"telemetry-report"';
  function blockedTelemetry(data) {
    if (cfg.blockTelemetry !== true || typeof data !== 'string' || data.indexOf(TELEMETRY_MARK) === -1) return false;
    try {
      var frame = JSON.parse(data);
      return !!frame.payload && frame.payload.zcode_type === 'telemetry-report';
    } catch (e) {
      return false;
    }
  }
  // Перехват на экземпляре: страница зовёт this.socket.send(json); прототип нативного сокета не меняется.
  function hookSend(socket) {
    var nativeSend = socket.send.bind(socket);
    socket.send = function (data) {
      if (blockedTelemetry(data)) {
        send({ m: 'diag', k: 'telemetry_blocked' });
        return;
      }
      return nativeSend(data);
    };
  }
  var NativeWebSocket = window.WebSocket;
  if (NativeWebSocket) {
    var WrappedWebSocket = function (url, protocols) {
      var socket = protocols === undefined ? new NativeWebSocket(url) : new NativeWebSocket(url, protocols);
      try {
        socket.addEventListener('open', function () { send({ m: 'ws', state: 'open' }); });
        socket.addEventListener('close', function () { send({ m: 'ws', state: 'close' }); });
        hookSend(socket);
      } catch (e) {}
      return socket;
    };
    WrappedWebSocket.prototype = NativeWebSocket.prototype;
    WrappedWebSocket.CONNECTING = NativeWebSocket.CONNECTING;
    WrappedWebSocket.OPEN = NativeWebSocket.OPEN;
    WrappedWebSocket.CLOSING = NativeWebSocket.CLOSING;
    WrappedWebSocket.CLOSED = NativeWebSocket.CLOSED;
    // Страница узнаёт класс по имени и через instanceof: обёртка представляется нативным WebSocket.
    Object.defineProperty(WrappedWebSocket, 'name', { value: 'WebSocket', configurable: true });
    Object.defineProperty(WrappedWebSocket, Symbol.hasInstance, {
      value: function (instance) { return instance instanceof NativeWebSocket; },
      configurable: true
    });
    window.WebSocket = WrappedWebSocket;
  }
  // Производительность страницы. Индикатор статуса вендора — 105 кружков SVG, по четыре записи атрибутов
  // в каждый кадр из JS; при prefers-reduced-motion он статичен. Индикатор берёт кружки выборкой circle
  // и тут же спрашивает reduce, поэтому запрос следом за такой выборкой считается его. Прочие запросы
  // страницы к prefers-reduced-motion получают родные списки.
  var NativeMatchMedia = typeof window.matchMedia === 'function' ? window.matchMedia : null;
  var NativeQueryAll = typeof Element !== 'undefined' ? Element.prototype.querySelectorAll : null;
  var NativeAnimate = typeof Element !== 'undefined' ? Element.prototype.animate : null;
  var motion = { force: false, probe: false, lists: [] };
  var STYLE_ID = 'zcode-agent-perf';
  var STATIC_TEXT_RULE = '.animated-gradient-text,.animated-gradient-text *,.animated-gradient-text *::before,.animated-gradient-text *::after{animation:none!important}';
  var NO_BLUR_RULE = '*,*::before,*::after{-webkit-backdrop-filter:none!important;backdrop-filter:none!important}';
  // undefined — запрос не о движении; null — как в системе; иначе значение настройки.
  function forcedMotion(query) {
    if (!/prefers-reduced-motion/.test(query)) return undefined;
    return motion.force ? (/no-preference/.test(query) ? false : true) : null;
  }
  function fireMotion(entry) {
    var event = {
      type: 'change', target: entry.wrapper, currentTarget: entry.wrapper, media: entry.query, matches: entry.wrapper.matches
    };
    entry.handlers.slice().forEach(function (handler) { callListener(entry, handler, event); });
    if (entry.onChange) callListener(entry, entry.onChange, event);
  }
  // Браузер изолирует исключение слушателя: сообщает о нём и вызывает остальных.
  function callListener(entry, handler, event) {
    try {
      if (typeof handler === 'function') handler.call(entry.wrapper, event);
      else handler.handleEvent(event);
    } catch (e) {
      setTimeout(function () { throw e; });
    }
  }
  // Список остаётся у шима, пока на нём есть слушатель — change или onchange; с ними же живёт слушатель системы,
  // иначе родной список удерживается до конца жизни страницы.
  function trackMotion(entry) {
    var live = entry.handlers.length > 0 || entry.onChange !== null;
    var tracked = motion.lists.indexOf(entry) >= 0;
    if (live && !tracked) motion.lists.push(entry);
    if (!live && tracked) motion.lists = motion.lists.filter(function (other) { return other !== entry; });
    if (live === entry.listening) return;
    entry.listening = live;
    if (live) entry.native.addEventListener('change', entry.forward);
    else entry.native.removeEventListener('change', entry.forward);
  }
  // Список индикатора: значение как в системе, пока настройка выключена, и настроенное после включения.
  function ownMotionList(native, query) {
    var entry = { native: native, query: query, handlers: [], listening: false, onChange: null, forward: null, wrapper: null };
    entry.forward = function () { if (forcedMotion(query) === null) fireMotion(entry); };
    // Прототип родного списка: страница не отличит обёртку проверкой instanceof MediaQueryList.
    var wrapper = Object.create(Object.getPrototypeOf(native));
    entry.wrapper = wrapper;
    // media на прототипе — аксессор только для чтения: собственное свойство задаётся определением.
    Object.defineProperty(wrapper, 'media', { value: String(query), enumerable: true, configurable: true });
    Object.defineProperty(wrapper, 'matches', {
      get: function () {
        var forced = forcedMotion(query);
        return forced === null ? native.matches : forced;
      },
    });
    Object.defineProperty(wrapper, 'onchange', {
      get: function () { return entry.onChange; },
      set: function (handler) {
        entry.onChange = typeof handler === 'function' ? handler : null;
        trackMotion(entry);
      },
    });
    wrapper.addEventListener = function (type, handler) {
      if (type !== 'change') return native.addEventListener(type, handler);
      // Нулевой слушатель браузер пропускает молча.
      if (!handler) return;
      // Один и тот же слушатель, как в браузере, вызывается один раз.
      if (entry.handlers.indexOf(handler) < 0) entry.handlers.push(handler);
      trackMotion(entry);
    };
    wrapper.removeEventListener = function (type, handler) {
      if (type !== 'change') return native.removeEventListener(type, handler);
      entry.handlers = entry.handlers.filter(function (other) { return other !== handler; });
      trackMotion(entry);
    };
    wrapper.addListener = function (handler) { wrapper.addEventListener('change', handler); };
    wrapper.removeListener = function (handler) { wrapper.removeEventListener('change', handler); };
    wrapper.dispatchEvent = function () { return true; };
    return wrapper;
  }
  function setMotion(force) {
    if (motion.force === force) return;
    // Событие уходит только тем спискам, чьё значение сменилось, — как в браузере.
    var lists = motion.lists.slice();
    var before = lists.map(function (entry) { return entry.wrapper.matches; });
    motion.force = force;
    var changed = lists.filter(function (entry, index) { return entry.wrapper.matches !== before[index]; });
    changed.forEach(fireMotion);
  }
  function applyPerformance(next) {
    if (next) {
      if (typeof next.staticStatusText === 'boolean') cfg.staticStatusText = next.staticStatusText;
      if (typeof next.noBlur === 'boolean') cfg.noBlur = next.noBlur;
    }
    applyPerfStyles();
    if (next && typeof next.staticIndicator === 'boolean') setMotion(next.staticIndicator);
  }
  function applyPerfStyles() {
    var rules = [];
    if (cfg.staticStatusText) rules.push(STATIC_TEXT_RULE);
    if (cfg.noBlur) rules.push(NO_BLUR_RULE);
    var style = document.getElementById ? document.getElementById(STYLE_ID) : null;
    if (!rules.length) {
      if (style && style.parentNode) style.parentNode.removeChild(style);
      return;
    }
    // Головы может не быть на старте документа: тогда правило уходит в корневой элемент, как у скриптов расширений.
    var root = document.head || document.documentElement;
    if (!root || typeof document.createElement !== 'function') return;
    if (!style) {
      style = document.createElement('style');
      style.id = STYLE_ID;
      root.appendChild(style);
    }
    var css = rules.join('\n');
    if (style.textContent !== css) style.textContent = css;
  }
  function installPerformance() {
    if (NativeQueryAll) {
      Element.prototype.querySelectorAll = function (selectors) {
        if (selectors === 'circle') {
          motion.probe = true;
          // Признак живёт до конца текущей задачи: выборка без запроса следом не задаёт чужой запрос как запрос индикатора.
          Promise.resolve().then(function () { motion.probe = false; });
        }
        return NativeQueryAll.apply(this, arguments);
      };
    }
    if (NativeMatchMedia) {
      window.matchMedia = function (query) {
        var native = NativeMatchMedia.call(window, query);
        var own = motion.probe;
        motion.probe = false;
        if (forcedMotion(query) === undefined || !own) return native;
        // Сбой обёртки не должен уходить в код страницы: страница получает родной список.
        try { return ownMotionList(native, query); } catch (e) { return native; }
      };
    }
  }
  try { installPerformance(); } catch (e) {}
  // Автоматическая прокрутка длинных названий в списке страницы. Страница ведёт её сама — кодом вендора — по
  // mouseenter на строке (на телефоне это долгое нажатие) с задержкой в 1 с и останавливает по mouseleave.
  // Шим не рисует своей анимации: строкам на экране он посылает те же события, а скоростью идущих анимаций
  // вендора управляет playbackRate — маска, копия названия и паузы остаются как у страницы. Едет только то,
  // что на экране, и только при приложении на переднем плане: анимация идёт на главном потоке.
  var SCROLL_ROW = '[data-task-item-key], [data-grouped-task-key]';
  var SCROLL_BOX = '.task-title-marquee';
  var SCROLL_TRACK = 'data-task-title-marquee-track';
  var REDUCE_QUERY = '(prefers-reduced-motion: reduce)';
  // Больше задержки вендора (1 с): ранний повтор mouseenter сбрасывал бы её, и прокрутка не началась бы.
  var SCROLL_GRACE_MS = 2200;
  var MIN_SCROLL_RATE = 0.1;
  var MAX_SCROLL_RATE = 10;
  var scroll = { on: false, rate: 1, foreground: true, rows: new WeakMap() };
  function scrollReduced() {
    // Родной список минуя обёртку производительности: настройка индикатора статуса подменяет только своё значение.
    try {
      return !!NativeMatchMedia && NativeMatchMedia.call(window, REDUCE_QUERY).matches;
    } catch (e) {
      return false;
    }
  }
  function scrollWanted() { return scroll.on && scroll.foreground && !scrollReduced() && !pageHidden(); }
  function scrollAnimations(box) {
    try {
      return box && typeof box.getAnimations === 'function' ? box.getAnimations({ subtree: true }) : [];
    } catch (e) {
      return [];
    }
  }
  function scrollRunning(animations) {
    for (var i = 0; i < animations.length; i++) if (animations[i].playState === 'running') return true;
    return false;
  }
  function scrollEnter(row) { row.dispatchEvent(new MouseEvent('mouseenter')); }
  function scrollLeave(row) { row.dispatchEvent(new MouseEvent('mouseleave')); }
  // Сначала чтение геометрии всех строк, затем события: отменённая анимация не перекладывает макет между строками.
  function trackScroll() {
    var boxes = [];
    try { boxes = document.querySelectorAll(SCROLL_BOX); } catch (e) {}
    var wanted = scrollWanted();
    var now = Date.now();
    var enter = [];
    var leave = [];
    for (var i = 0; i < boxes.length; i++) {
      var box = boxes[i];
      var row = null;
      try { row = box.closest(SCROLL_ROW); } catch (e) {}
      if (!row) continue;
      var state = scroll.rows.get(row);
      if (!state) { state = { engaged: false, since: 0 }; scroll.rows.set(row, state); }
      var fits = false;
      if (wanted) {
        try {
          var rect = box.getBoundingClientRect();
          fits = rect.bottom > 0 && rect.top < window.innerHeight;
        } catch (e) {}
      }
      if (fits) {
        if (!state.engaged) { state.engaged = true; state.since = now; enter.push(row); }
        // Вендор мог остановить строку и без mouseleave — после смены названия или ширины; сама она не запустится.
        else if (now - state.since > SCROLL_GRACE_MS && !scrollRunning(scrollAnimations(box))) { state.since = now; enter.push(row); }
      } else if (state.engaged) { state.engaged = false; leave.push(row); }
    }
    for (var j = 0; j < leave.length; j++) { try { scrollLeave(leave[j]); } catch (e) {} }
    for (var k = 0; k < enter.length; k++) { try { scrollEnter(enter[k]); } catch (e) {} }
  }
  function applyScrollRate() {
    var boxes = [];
    try { boxes = document.querySelectorAll(SCROLL_BOX); } catch (e) {}
    // Вне настройки — скорость страницы.
    var rate = scroll.on ? scroll.rate : 1;
    for (var i = 0; i < boxes.length; i++) {
      var animations = scrollAnimations(boxes[i]);
      for (var j = 0; j < animations.length; j++) {
        if (animations[j].playbackRate !== rate) animations[j].playbackRate = rate;
      }
    }
  }
  function applyScroll(next) {
    var wasOn = scroll.on;
    var rate = next ? next.scrollRate : undefined;
    if (next && typeof next.autoScroll === 'boolean') scroll.on = next.autoScroll;
    if (next && typeof next.foreground === 'boolean') scroll.foreground = next.foreground;
    scroll.rate = typeof rate === 'number' && isFinite(rate) && rate >= MIN_SCROLL_RATE && rate <= MAX_SCROLL_RATE ? rate : 1;
    applyScrollRate();
    trackScroll();
    if (scroll.on !== wasOn) send({ m: 'diag', k: scroll.on ? 'scroll_on' : 'scroll_off' });
  }
  function isScrollTarget(element) {
    if (!element || typeof element.hasAttribute !== 'function') return false;
    if (element.hasAttribute(SCROLL_TRACK)) return true;
    var first = element.firstElementChild;
    return !!(first && typeof first.hasAttribute === 'function' && first.hasAttribute(SCROLL_TRACK));
  }
  function installScroll() {
    if (!NativeAnimate) return;
    Element.prototype.animate = function () {
      var animation = NativeAnimate.apply(this, arguments);
      try {
        if (scroll.on && scroll.rate !== 1 && animation && isScrollTarget(this)) animation.playbackRate = scroll.rate;
      } catch (e) {}
      return animation;
    };
    // Слушатель вендора стоит на самой строке: события её детей страница не видит, шим — тоже.
    document.addEventListener('mouseenter', function (event) {
      var target = event.target;
      var state = target && typeof target.matches === 'function' && target.matches(SCROLL_ROW) ? scroll.rows.get(target) : null;
      // Настоящий mouseenter строку перезапустит сам вендор через свою задержку — шим в неё не вмешивается.
      if (state) state.since = Date.now();
    }, true);
    document.addEventListener('mouseleave', function (event) {
      var target = event.target;
      var state = target && typeof target.matches === 'function' && target.matches(SCROLL_ROW) ? scroll.rows.get(target) : null;
      // Вендор остановил строку: следующий шаг опроса запустит её снова.
      if (state) state.engaged = false;
    }, true);
    document.addEventListener('visibilitychange', function () { try { trackScroll(); } catch (e) {} });
  }
  try { installScroll(); } catch (e) {}
  // Уведомления о вопросах во всех чатах. Страница строит их только для чата, открытого на экране; остальные
  // шим находит в индексе сессий — состоянии React-компонента проекта. Индекс ищут по форме, а не по месту в дереве.
  var index = { timer: null, scans: 0, found: false, ever: false, seen: null, titles: {} };
  // Состояние транспорта — внешний магазин страницы; компонент мобильной оболочки читает его хуком
  // useSyncExternalStore: у хука queue = { value, getSnapshot }, getSnapshot возвращает живое значение магазина.
  var TRANSPORT_STATES = ['idle', 'connecting', 'authenticating', 'paired', 'waiting', 'reconnecting',
    'suspended', 'error', 'kicked'];
  var link = { sent: undefined, state: undefined, get: null };
  // Причины экрана неудачи подключения, которые страница знает сама; прочие уходят как other.
  var FAILURES = ['session-not-found', 'session-expired', 'session-conflict', 'workspace-closed',
    'desktop-disconnected', 'invalid-mobile-connection', 'relay-unavailable', 'desktop-bootstrap-timeout',
    'connection-recovery-timeout', 'device-not-owned', 'unexpected-error', 'unsupported-action'];
  var pageFail = { sent: undefined };
  function fiberKey(node) {
    if (!node) return '';
    var keys = Object.keys(node);
    for (var i = 0; i < keys.length; i++) if (keys[i].indexOf('__reactFiber$') === 0) return keys[i];
    return '';
  }
  // Двойная буферизация React: узел DOM хранит волокно момента создания, актуальное — оно само или его alternate.
  function currentFiber(fiber) {
    if (!fiber || !fiber.alternate) return fiber;
    var top = fiber;
    var steps = 0;
    while (top.return && steps++ < 500) top = top.return;
    return top.stateNode && top.stateNode.current === top ? fiber : fiber.alternate;
  }
  // Первый предок узла (в актуальной версии), для которого test вернул значение.
  function ancestorWhere(node, test) {
    if (!node) return null;
    var key = fiberKey(node);
    var fiber = key ? node[key] : null;
    for (var steps = 0; fiber && steps < 500; steps++, fiber = currentFiber(fiber.return)) {
      var hit = test(fiber);
      if (hit) return hit;
    }
    return null;
  }
  // Контейнер #root несёт только __reactContainer$: ссылка на фибер лежит на его дочернем элементе.
  function hostNode() {
    var el = document.querySelector('#root');
    if (!el) return null;
    if (fiberKey(el)) return el;
    return el.firstElementChild && fiberKey(el.firstElementChild) ? el.firstElementChild : null;
  }
  function isHook(node) {
    return !!node && typeof node === 'object' && 'baseState' in node && 'queue' in node;
  }
  function isIndex(state) {
    return !!state && typeof state === 'object' && Array.isArray(state.sessions) &&
      typeof state.status === 'string' && typeof state.signature === 'string';
  }
  function findIndex() {
    var el = hostNode();
    if (!el) return null;
    var top = el[fiberKey(el)];
    var steps = 0;
    while (top && top.return && steps++ < 500) top = top.return;
    var root = top && top.stateNode && top.stateNode.current ? top.stateNode.current : top;
    var stack = [root];
    var visited = 0;
    // Живой индекс важнее индекса в другом состоянии, встретившегося раньше.
    var idle = null;
    while (stack.length) {
      var node = stack.pop();
      if (!node) continue;
      if (++visited > 200000) break;
      var hook = node.memoizedState;
      for (var n = 0; isHook(hook) && n < 300; n++, hook = hook.next) {
        var state = hook.memoizedState;
        if (!isIndex(state)) continue;
        if (state.status === 'live') return state;
        if (!idle) idle = state;
      }
      if (node.sibling) stack.push(node.sibling);
      if (node.child) stack.push(node.child);
    }
    return idle;
  }
  // Дерево задач — значение провайдера контекста, ищут по форме по всему дереву волокон, как индекс. Возводить
  // к нему от страницы мобильной оболочки нельзя: на широком окне (альбомная ориентация, планшет) оболочки нет.
  // Признак — tree с задачами и factTree рядом: у остальных провайдеров такого значения нет.
  function findTree() {
    var el = hostNode();
    if (!el) return null;
    var top = el[fiberKey(el)];
    var steps = 0;
    while (top && top.return && steps++ < 500) top = top.return;
    var root = top && top.stateNode && top.stateNode.current ? top.stateNode.current : top;
    var stack = [root];
    var visited = 0;
    while (stack.length) {
      var node = stack.pop();
      if (!node) continue;
      if (++visited > 200000) break;
      var value = node.memoizedProps && node.memoizedProps.value;
      if (value && value.factTree && value.tree && Array.isArray(value.tree.tasks)) return value.tree;
      if (node.sibling) stack.push(node.sibling);
      if (node.child) stack.push(node.child);
    }
    return null;
  }
  // Идентификатор панели как есть: «draft» отличает черновик от открытого чата.
  function paneSessionId() {
    var pane = document.querySelector(PANE);
    return pane ? String(pane.getAttribute('data-session-id') || '') : '';
  }
  // Открытый чат — панель с идентификатором сессии; черновик нового чата сессией индекса не является.
  function openChatId() {
    var id = paneSessionId();
    return id === 'draft' ? '' : id;
  }
  // Сессия живого индекса по названию — для уведомления страницы о завершении или ошибке: страница знает
  // сессию, но в текст кладёт только название. Годится только единственное совпадение: одноимённые чаты ключ
  // по названию не различает. Запасной индекс не читается — устаревшее название связало бы чужой чат.
  function sessionByTitle(title) {
    var state = findIndex();
    if (!title || !isIndex(state) || state.status !== 'live') return '';
    var found = '';
    var sessions = state.sessions;
    for (var i = 0; i < sessions.length; i++) {
      var session = sessions[i];
      if (!session || typeof session.sessionId !== 'string') continue;
      if (normTitle(cutTask(String(session.title || ''))) === normTitle(title)) {
        if (found) return '';
        found = session.sessionId;
      }
    }
    return found;
  }
  // Фоновая работа завершившегося сеанса — для «Новое сообщение в чате» (пункт 7.28): сеанс ищется в живом
  // индексе по названию, как sid (sessionByTitle); true/false — признак найденного, null — не найден или
  // одноимённые, undefined — не проверяется (без названия, неживой индекс).
  function busyOfCompletion(taskTitle) {
    if (!taskTitle) return undefined;
    var state = findIndex();
    if (!isIndex(state) || state.status !== 'live') return undefined;
    var found = null;
    var sessions = state.sessions;
    for (var i = 0; i < sessions.length; i++) {
      var session = sessions[i];
      if (!session || typeof session.sessionId !== 'string') continue;
      if (normTitle(cutTask(String(session.title || ''))) === normTitle(taskTitle)) {
        if (found) return null;
        found = session;
      }
    }
    if (!found) return null;
    // Упавший сеанс к завершению не относится: у ошибки своё уведомление.
    return found.phase === 'error' ? null : found.hasBackgroundWork === true;
  }
  function loadSeen() {
    var seen = Object.create(null);
    try {
      var saved = JSON.parse(localStorage.getItem(SEEN_KEY) || '{}');
      for (var id in saved) {
        if (Object.prototype.hasOwnProperty.call(saved, id) && typeof saved[id] === 'string') seen[id] = saved[id];
      }
    } catch (e) {}
    return seen;
  }
  function saveSeen(seen) {
    try { localStorage.setItem(SEEN_KEY, JSON.stringify(seen)); } catch (e) {}
  }
  // Вид взаимодействия даёт ключ заголовка; незнакомый вид — вопрос пользователю.
  function interactionKey(pending) {
    if (pending.kind === 'permission') return 'notification.permissionRequired';
    if (pending.kind === 'pluginInstall') return 'plugin.discovery.confirmTitle';
    if (pending.kind === 'userInput' && pending.toolName === 'ExitPlanMode') return 'notification.planApprovalRequired';
    return 'notification.inputRequired';
  }
  // Сообщения локали документа: точное совпадение, затем часть языка, затем en-US, затем первая локаль таблицы.
  function activeMessages() {
    var table = strings.table;
    if (!table) return null;
    var lang = String((document.documentElement && document.documentElement.lang) || '').toLowerCase();
    var locales = Object.keys(table);
    var language = lang.split('-')[0];
    var exact = null;
    var partial = null;
    for (var i = 0; i < locales.length; i++) {
      var locale = locales[i].toLowerCase();
      if (!exact && locale === lang) exact = table[locales[i]];
      // Без языка документа часть языка не сравнивается: иначе совпала бы первая локаль без дефиса.
      if (!partial && language && locale.split('-')[0] === language) partial = table[locales[i]];
    }
    return exact || partial || table['en-US'] || table[locales[0]] || null;
  }
  function withTitle(pattern, title) {
    var mark = typeof pattern === 'string' ? pattern.indexOf('{title}') : -1;
    return mark < 0 ? '' : pattern.slice(0, mark) + title + pattern.slice(mark + 7);
  }
  // Уведомление о вопросе в неоткрытом чате — тем же конструктором, что уведомления страницы: один путь в мост.
  // Заголовок, текст и тег для обоих источников строит одна функция. source — 'index' (цикл по индексу открытого
  // пространства) или 'tree' (дерево задач): зовёт счётчики <source>_notify и <source>_no_text. sid — идентификатор
  // сессии чата: уходит уведомлению связью с чатом (задача другого пространства есть только в дереве).
  function showQuestion(name, titleKey, tag, source, sid) {
    var messages = activeMessages();
    var title = messages ? messages[titleKey] : '';
    if (typeof title !== 'string' || !title) {
      send({ m: 'diag', k: source + '_no_text' });
      return;
    }
    // План называют всегда одинаково, как страница: название с текстом вопроса несут только вопрос и разрешение.
    var plan = titleKey === 'notification.planApprovalRequired';
    var chat = plan ? '' : name;
    var body = plan ? messages['notification.planApprovalBody'] : (chat ? withTitle(messages['notification.taskWithTitle'], chat) : messages[titleKey + 'Body']);
    send({ m: 'diag', k: source + '_notify' });
    // tag — чат и вопрос: разные чаты с одинаковыми названиями и разные вопросы одного чата не попадают в одно окно
    // дедупликации приложения.
    // Уведомление по дереву строит шим, а не страница: его чат закрыт (открытый дерево не уведомляет), и признак
    // известен точно — строки другого пространства в списке нет, поиск по названию дал бы признак чата-тёзки.
    questionOpen = source === 'tree' ? 0 : null;
    // Уведомление строит шим: название открытого чата к его тексту не подставляется.
    ownNote = true;
    try {
      new Notification(title, { body: typeof body === 'string' ? body : '', tag: tag, sid: sid });
    } finally {
      ownNote = false;
      questionOpen = null;
    }
  }
  function notifyChat(session, pending) {
    var id = String(session.sessionId);
    showQuestion(
      cutTask(String(session.title || '')),
      interactionKey(pending),
      id + ':' + pending.interactionId,
      'index',
      id
    );
  }
  // Числа уведомления сессии — по дереву задач страницы: в нём чаты всех проектов и «Задачи» вне проектов, какое бы
  // рабочее пространство ни открыто. Активные — чаты в работе и в фоне без вопроса; требует внимания — ждущие
  // ответа, упавшие и непросмотренные завершения. Состояние чата считает тот же читатель, что список активных
  // чатов (treeKind), с теми же фильтрами (taskCounted): чат в двух состояниях считается один раз. Непросмотренное
  // завершение — отметка компьютера (unreadAt) у задачи дерева, своей записи приложение не держит.
  // Ошибка требует внимания, пока отметку приложения не снимут открытием чата на телефоне или новым запуском чата:
  // чтение чата на компьютере её не снимает, как значок ошибки в списке компьютера. Открытые ошибки шим помнит
  // в localStorage по идентификатору сессии — переживают перезагрузку страницы.
  var track = { errors: null, pending: null, sent: '', statusSent: undefined, orderSent: undefined, treeSent: false };
  // Проверка хуков — не вопрос пользователю, как и в уведомлениях.
  function hasPending(session) {
    var pending = session ? session.pendingInteraction : null;
    return !!pending && typeof pending.interactionId === 'string' && pending.kind !== 'workspaceHookReview';
  }
  // Запись открытых ошибок по идентификаторам сессии, без имён. Отметки удалённых чатов иначе копились бы без
  // предела: сверх лимита теряется самая старая.
  var ERROR_KEY = 'zcodeAgent:errorRead:v1';
  var MAX_ERRORS = 100;
  function loadErrors() {
    var errors = Object.create(null);
    try {
      // Запись непросмотренных завершений прежнего подсчёта не читается: непросмотренное — отметка компьютера.
      localStorage.removeItem('zcodeAgent:unseenDone:v1');
      var saved = JSON.parse(localStorage.getItem(ERROR_KEY) || '{}');
      for (var id in saved) {
        if (Object.prototype.hasOwnProperty.call(saved, id) && saved[id] === true) errors[id] = true;
      }
    } catch (e) {}
    return errors;
  }
  function rememberError(errors, id) {
    errors[id] = true;
    var ids = Object.keys(errors);
    if (ids.length > MAX_ERRORS) delete errors[ids[0]];
  }
  function saveErrors(errors) {
    try { localStorage.setItem(ERROR_KEY, JSON.stringify(errors)); } catch (e) {}
  }
  // Дерева нет (страница грузится, провайдер не найден, дерево потеряно) либо оно пусто — числа неизвестны:
  // уведомление остаётся с последними числами, что бы ни говорил индекс открытого проекта.
  function trackStats(tree, state) {
    if (track.errors === null) track.errors = loadErrors();
    if (!treeReady(tree)) return;
    var open = openChatId();
    var live = liveProjects(tree);
    var tasks = tree.tasks;
    var changed = false;
    // Ошибку открытого на телефоне чата видели: отметка приложения снята. Запись идёт до подсчёта — вытесненная
    // из неё старая ошибка в том же шаге возвращается в числа.
    if (open && !track.errors[open]) {
      for (var j = 0; j < tasks.length; j++) {
        var own = tasks[j];
        if (own && own.taskId === open && taskCounted(own, live) && treeKind(own, state) === 'error') {
          rememberError(track.errors, open);
          changed = true;
          break;
        }
      }
    }
    var active = 0;
    var attention = 0;
    for (var i = 0; i < tasks.length; i++) {
      var task = tasks[i];
      if (!taskCounted(task, live)) continue;
      var id = typeof task.taskId === 'string' ? task.taskId : '';
      var kind = treeKind(task, state);
      if (kind === 'running') {
        active++;
      } else if (kind === 'error') {
        // Открытая на телефоне ошибка внимания не требует, пока чат не запустят снова.
        if (!id || !track.errors[id]) attention++;
      } else if (kind) {
        attention++;
      }
      // Новый запуск чата снимает запись открытой ошибки: новое падение снова требует внимания. Без активности
      // состояние чата неизвестно (хост офлайн) — запись держится: иначе вернувшаяся ошибка снова требовала бы
      // внимания без действия пользователя.
      var activity = task[ACTIVITY];
      if (id && activity && activity.phase !== 'error' && track.errors[id]) {
        delete track.errors[id];
        changed = true;
      }
    }
    if (changed) saveErrors(track.errors);
    var numbers = active + '/' + attention;
    if (numbers === track.sent) return;
    send({ m: 'stats', active: active, attention: attention });
    // Числа считаются отправленными только после отправки: сбой моста повторит сообщение на следующем шаге.
    track.sent = numbers;
  }
  // Разделы сайдбара «Проекты» и «Задачи» — порядок пользователь переставляет; хранение вендора 4.2.0.
  var SECTION_ORDER_KEY = 'zcode-sidebar-purpose-section-preferences';
  // Мост принимает сообщение до 4096 символов: список с длинными названиями обрезается с конца.
  var MAX_STATUS_ITEMS = 24;
  var MAX_STATUS_TITLE = 80;
  var MAX_STATUS_LENGTH = 3600;
  // Сообщение order — тот же предел моста: 64 записи с длинными идентификаторами в 4096 не укладываются.
  var MAX_ORDER_LENGTH = 4000;
  // Идентификатор сессии — в шаблоне моста: иначе мост бьёт весь список.
  var STATUS_ID = /^[A-Za-z0-9_.-]{1,128}$/;
  // Ожидание сеанса индекса — вид вопроса к пользователю: его сверяет с деревом treeKind, когда отложенный
  // вопрос узнаёт только индекс. Работу и непросмотренное чата считает дерево, сеанс индекса их не подсказывает.
  function statusOf(session) {
    var pending = session.pendingInteraction;
    // Ожидание — любое, кроме проверки хуков, как в числах уведомления: незнакомый странице вид тоже вопрос.
    if (hasPending(session)) {
      if (pending.kind === 'permission' || pending.kind === 'pluginInstall') return 'permission';
      var auto = pending.autoResolution;
      return auto && auto.state === 'snoozed' ? 'snoozed' : 'input';
    }
    return '';
  }
  // Список активных чатов — по дереву задач страницы: в нём чаты всех проектов и «Задачи» вне проектов, какое
  // рабочее пространство ни открыто; активность к задачам приклеил вендор. Индекс открытого проекта нужен лишь
  // для отложенного вопроса: его признак (autoResolution) есть только у сессии индекса.
  var ACTIVITY = '__zcodeSessionActivity';
  function treeRunning(task) {
    var a = task[ACTIVITY];
    return !!a && (a.phase === 'running' || a.phase === 'prewarming');
  }
  function treeActive(task) {
    var a = task[ACTIVITY];
    return treeRunning(task) || (!!a && a.hasBackgroundWork === true && a.phase !== 'error');
  }
  function indexSession(id, state) {
    var sessions = state && state.status === 'live' && Array.isArray(state.sessions) ? state.sessions : [];
    for (var i = 0; i < sessions.length; i++) {
      if (sessions[i] && sessions[i].sessionId === id) return sessions[i];
    }
    return null;
  }
  function treeKind(task, state) {
    var a = task[ACTIVITY];
    var counts = a && a.pendingInteractions;
    if (a && a.phase === 'error') return 'error';
    if (counts && (counts.permissionCount > 0 || counts.userInputCount > 0)) {
      var own = indexSession(task.taskId, state);
      if (own && statusOf(own) === 'snoozed') return 'snoozed';
      return counts.permissionCount > 0 ? 'permission' : 'input';
    }
    if (treeActive(task)) return 'running';
    // Непросмотренное завершение — отметка компьютера (unreadAt): она не зависит от того, видела ли страница чат
    // выполняющимся, и переживает перезагрузку. Открытый чат непросмотренным не считается.
    return typeof task.unreadAt === 'number' && task.taskId !== openChatId() ? 'unread' : '';
  }
  // Порядок страницы — полный ранг задач по правилам бандла 4.2.0 (пункт 7.49): общий раздел закреплённых,
  // затем разделы sectionOrder из localStorage; проекты — закреплённые и прочие по position; внутри списков —
  // компаратор vj с активностью и добивкой. Ранг — целое с нуля, карта taskId -> ранг.
  function pageSectionOrder() {
    var fallback = ['projects', 'conversations'];
    try {
      var saved = JSON.parse(localStorage.getItem(SECTION_ORDER_KEY) || '{}');
      var order = saved && Array.isArray(saved.sectionOrder) ? saved.sectionOrder : null;
      if (!order || order.length !== 2 || order[0] === order[1]) return fallback;
      for (var i = 0; i < order.length; i++) {
        if (order[i] !== 'projects' && order[i] !== 'conversations') return fallback;
      }
      return order;
    } catch (e) {
      return fallback;
    }
  }
  // Активность компаратора vj: фаза running/prewarming либо живая фоновая работа.
  function pageTaskActive(task) {
    var activity = task[ACTIVITY];
    return !!activity && (activity.phase === 'running' || activity.phase === 'prewarming' ||
      activity.hasBackgroundWork === true);
  }
  // Время прочих задач: activity.lastActivityAt важнее updatedAt; отсутствующие поля — 0.
  function pageTaskUpdatedAt(task) {
    var activity = task[ACTIVITY];
    var at = activity && typeof activity.lastActivityAt === 'number' ? activity.lastActivityAt : task.updatedAt;
    return typeof at === 'number' ? at : 0;
  }
  function pageTaskCreatedAt(task) {
    return typeof task.createdAt === 'number' ? task.createdAt : 0;
  }
  function pageTaskId(task) {
    return typeof task.taskId === 'string' ? task.taskId : '';
  }
  // Добивка вендора: hostId, ключ пространства и идентификатор задачи — по убыванию.
  function pageTaskTie(task) {
    return String(task.hostId == null ? '' : task.hostId) + '::' + workspaceKey(task) + '::' + pageTaskId(task);
  }
  function pageTextDown(a, b) {
    return a < b ? 1 : a > b ? -1 : 0;
  }
  // Компаратор vj: активные раньше; активные — createdAt убыв., затем taskId; прочие — updatedAt
  // (activity.lastActivityAt важнее) убыв., затем createdAt, taskId; добивка hostId::workspaceKey::taskId убыв.
  function pageCompare(a, b) {
    var activeA = pageTaskActive(a);
    var activeB = pageTaskActive(b);
    if (activeA !== activeB) return activeA ? -1 : 1;
    if (activeA) {
      return pageTaskCreatedAt(b) - pageTaskCreatedAt(a) || pageTextDown(pageTaskId(a), pageTaskId(b)) ||
        pageTextDown(pageTaskTie(a), pageTaskTie(b));
    }
    return pageTaskUpdatedAt(b) - pageTaskUpdatedAt(a) ||
      pageTaskCreatedAt(b) - pageTaskCreatedAt(a) ||
      pageTextDown(pageTaskId(a), pageTaskId(b)) ||
      pageTextDown(pageTaskTie(a), pageTaskTie(b));
  }
  function pageSortTasks(tasks) {
    return tasks.slice().sort(pageCompare);
  }
  function pageOrder(tree, state) {
    if (!treeReady(tree)) return null;
    var live = liveProjects(tree);
    var tasks = Array.isArray(tree.tasks) ? tree.tasks : [];
    var projects = Array.isArray(tree.projects) ? tree.projects : [];
    var ordered = [];
    var i;
    // Общий раздел закреплённых задач — над проектами.
    var pinned = [];
    for (i = 0; i < tasks.length; i++) {
      if (tasks[i] && tasks[i].pinned === true && taskCounted(tasks[i], live)) pinned.push(tasks[i]);
    }
    pinned = pageSortTasks(pinned);
    for (i = 0; i < pinned.length; i++) ordered.push(pinned[i]);
    var sections = pageSectionOrder();
    for (var s = 0; s < sections.length; s++) {
      if (sections[s] === 'projects') {
        // Закреплённые проекты раньше, внутри групп — position; отсутствующий position — порядок массива.
        var sortedProjects = [];
        for (i = 0; i < projects.length; i++) {
          if (projects[i] && !projects[i].deleted) sortedProjects.push({ project: projects[i], at: i });
        }
        sortedProjects.sort(function (a, b) {
          var ap = a.project.pinned === true;
          var bp = b.project.pinned === true;
          if (ap !== bp) return ap ? -1 : 1;
          var aPos = typeof a.project.position === 'number' ? a.project.position : a.at;
          var bPos = typeof b.project.position === 'number' ? b.project.position : b.at;
          return aPos - bPos || a.at - b.at;
        });
        for (i = 0; i < sortedProjects.length; i++) {
          var project = sortedProjects[i].project;
          var own = [];
          for (var t = 0; t < tasks.length; t++) {
            var task = tasks[t];
            if (!task || task.pinned === true || !taskCounted(task, live)) continue;
            if (task.projectId === project.id && task.hostId === project.hostId) own.push(task);
          }
          own = pageSortTasks(own);
          for (var o = 0; o < own.length; o++) ordered.push(own[o]);
        }
      } else {
        // «Задачи» — чаты вне проектов, тоже без уже показанных закреплённых.
        var free = [];
        for (i = 0; i < tasks.length; i++) {
          var conversation = tasks[i];
          if (!conversation || conversation.pinned === true || !taskCounted(conversation, live)) continue;
          if (conversation.projectId == null) free.push(conversation);
        }
        free = pageSortTasks(free);
        for (i = 0; i < free.length; i++) ordered.push(free[i]);
      }
    }
    var ranks = Object.create(null);
    for (i = 0; i < ordered.length; i++) {
      var id = pageTaskId(ordered[i]);
      // Задача без идентификатора место занимает, но в карту не попадает: сообщениям status/order она не нужна.
      if (id) ranks[id] = i;
    }
    return ranks;
  }
  // Ключ рабочего пространства — тот, каким его различает вендор: identity без краевых пробелов, иначе путь.
  function workspaceKey(owner) {
    return String((owner && owner.workspaceIdentity || '').trim() || (owner && owner.workspacePath) || '');
  }

  // Проект чата — по дереву задач страницы: у задачи projectId и hostId, у проекта id, hostId и name. Имя —
  // строка: пустая означает чат вне проектов (подпись подставляет приложение из своего ресурса), null — страница
  // проекта не знает, и сохранённое имя не затирается. Дерево читается один раз на шаг опроса.
  var page = { tree: null };
  var MAX_PROJECT_TITLE = 128;
  var PROJECT_BLOCK = '[data-project-name]';
  function projectText(value) {
    var name = typeof value === 'string' ? normTitle(value) : '';
    return name ? Array.from(name).slice(0, MAX_PROJECT_TITLE).join('') : null;
  }
  // Проект из записи приложения (список слежения): пустая строка — чат вне проектов, прочее — как у страницы.
  function storedProject(value) {
    return value === '' ? '' : projectText(value);
  }
  function projectName(tree, task) {
    if (!task) return null;
    if (task.projectId == null) return '';
    var projects = Array.isArray(tree.projects) ? tree.projects : [];
    for (var p = 0; p < projects.length; p++) {
      var project = projects[p];
      if (project && project.id === task.projectId && project.hostId === task.hostId) return projectText(project.name);
    }
    return null;
  }
  // Дерево можно передать: сверка названий читает проект из того же снимка, что и задачу, — и пустой снимок
  // значит «проекта сейчас нет», а не «взять прошлый». Без аргумента — прочитанное шагом опроса (page.tree).
  function projectOf(sessionId, tree) {
    if (tree === undefined) tree = page.tree;
    var tasks = tree && Array.isArray(tree.tasks) ? tree.tasks : [];
    if (!sessionId) return null;
    for (var i = 0; i < tasks.length; i++) {
      if (tasks[i] && tasks[i].taskId === sessionId) return projectName(tree, tasks[i]);
    }
    return null;
  }
  // Открытое на телефоне рабочее пространство — у элемента сайдбара, как в прямом переключении (openDirect); без
  // мобильной оболочки (широкое окно) ключ неизвестен.
  function openWorkspaceKey() {
    var props = shellProps();
    var sidebar = props && props.renderTaskHome({ navigateToChat: function () {}, setSwitching: function () {} });
    var handles = sidebar && sidebar.props;
    return handles ? workspaceKey(handles) : '';
  }
  // Дерева нет (страница грузится, провайдер не найден) либо оно пусто — данных нет: приложение держит прежние
  // список и числа.
  function treeReady(tree) {
    var has = tree && Array.isArray(tree.tasks) && Array.isArray(tree.projects);
    return !!has && (tree.tasks.length > 0 || tree.projects.length > 0);
  }
  // Живые проекты дерева — ключ «hostId::id»: задача удалённого проекта уходит вместе с проектом, как в списке
  // страницы.
  function liveProjects(tree) {
    var live = Object.create(null);
    var projects = tree.projects;
    for (var p = 0; p < projects.length; p++) {
      if (projects[p] && !projects[p].deleted) live[projects[p].hostId + '::' + projects[p].id] = true;
    }
    return live;
  }
  // Задача входит в список активных чатов и в числа уведомления сессии, если она не архивная и её проект не удалён.
  function taskCounted(task, live) {
    return !!task && !task.archived && (task.projectId == null || !!live[task.hostId + '::' + task.projectId]);
  }
  // Отсылки к другим чатам (пункт 7.41): в тексте открытого чата ищутся идентификаторы и названия задач дерева.
  // Показ — прозрачный слой с плашками внутри слоя сообщений: текстовые узлы принадлежат React, оборачивать их
  // нельзя. Слой едет вместе с прокруткой, сверка плашек — по мутациям, без мутаций работы нет.
  var REF_LAYER = '[data-v4-timeline-message-layer]';
  var REF_SCOPE = '[data-session-pane-root]';
  var REF_ROW = '[data-row-id]';
  var REF_UNIT = '[data-v4-turn-unit]';
  var REF_STYLE_ID = 'zcode-agent-refs';
  var REF_OVERLAY_ID = 'zcode-agent-refs-layer';
  var MIN_TITLE = 16;
  var MIN_ID = 4;
  var MAX_ENTRIES = 40;
  var REF_MAX_CANDIDATES = 24;
  // Сообщение refs: мост отбрасывает длиннее 4096 целиком, поэтому список режется до длины готового JSON 4000.
  var MAX_REFS_LENGTH = 4000;
  var MIN_SYNC_MS = 100;
  var REF_DELAY_MS = 250;
  var REF_SLICE_MS = 6;
  var REF_SYNC_MS = 500;
  var REF_FRAME_MS = 120;
  var REF_TOKEN = /(?:sess|session)_[A-Za-z0-9][A-Za-z0-9._-]*(?:…|\.{3})?/g;
  // Тот же алфавит, что у моста: задача с иным идентификатором не открывается — её не индексируем вовсе.
  var REF_ID = /^[A-Za-z0-9_.-]{1,128}$/;
  var refs = {
    enabled: false,
    index: null,
    tree: null,
    observer: null,
    style: null,
    overlay: null,
    owner: new WeakMap(),
    entries: [],
    byNode: new Map(),
    dirty: new Set(),
    gone: [],
    hotRows: new Set(),
    moved: [],
    shift: false,
    syncedAll: 0,
    timer: null,
    shiftTimer: null,
    changed: false,
    syncFrame: null,
    syncTimer: null,
    lastSync: 0,
    placeDue: false,
    forceAll: false,
    resize: null,
    resizeHost: null,
    resizeScroller: null,
    watched: new WeakSet(),
    // Счётчик отсутствия слоя — один раз на страницу, даже если настройку включают повторно.
    unavailableSent: false,
  };
  function refHash(text, seed) {
    var h = seed | 0;
    for (var i = 0; i < text.length; i++) h = (Math.imul(h, 31) + text.charCodeAt(i)) | 0;
    return h;
  }
  // Часы свёрки — монотонные: Date страницы может стоять на месте (и его двигают сценарии).
  function refNow() {
    return typeof performance !== 'undefined' && typeof performance.now === 'function' ? performance.now() : Date.now();
  }
  function refNormId(value) {
    return String(value || '').toLowerCase().replace(/^(?:sess|session)_/, '').replace(/[^0-9a-z]/g, '');
  }
  function refEdge(text, at) {
    var c = text.charAt(at);
    return c !== '' && /[\p{L}\p{N}_]/u.test(c);
  }
  function refEscapeRe(text) {
    return text.replace(/[.*+?^{}()$|[\]\\]/g, '\\$&');
  }
  // Индекс по задачам дерева: идентификаторы и названия, открытый чат — часть подписи. Подпись не сортируется:
  // порядок задач страницы значим, а лишняя сборка регулярного выражения не нужна, пока подпись прежняя.
  function refIndexData(tree, currentId) {
    var ids = [];
    var titles = [];
    var sig = 7;
    var tasks = tree && Array.isArray(tree.tasks) ? tree.tasks : [];
    var live = tree && Array.isArray(tree.projects) ? liveProjects(tree) : Object.create(null);
    for (var i = 0; i < tasks.length; i++) {
      var task = tasks[i];
      if (!taskCounted(task, live)) continue;
      var rawId = String(task.taskId || '');
      if (!REF_ID.test(rawId)) continue;
      var id = refNormId(rawId);
      if (id.length >= MIN_ID) {
        ids.push([id, task]);
        sig = refHash(id + '\n', sig);
      }
      var title = normTitle(task.title);
      if (title.length >= MIN_TITLE) {
        titles.push({ title: title, task: task });
        sig = refHash(title + '\n', sig);
      }
    }
    var current = refNormId(currentId);
    sig = refHash('current:' + current + '\n', sig);
    return { ids: ids, titles: titles, sig: sig, current: current };
  }
  function refResolve(index, token) {
    var prefix = refNormId(token);
    var out = [];
    for (var i = 0; i < index.ids.length; i++) {
      if (index.ids[i][0].indexOf(prefix) === 0) out.push(index.ids[i][1]);
    }
    return out;
  }
  // Открытый чат — не отсылка; больше 24 кандидатов — тоже не отсылка.
  function refDropCurrent(out, index) {
    var kept = [];
    for (var i = 0; i < out.length; i++) {
      var others = [];
      for (var k = 0; k < out[i].tasks.length; k++) {
        var task = out[i].tasks[k];
        if (index.current && refNormId(task.taskId) === index.current) continue;
        others.push(task);
      }
      if (others.length && others.length <= REF_MAX_CANDIDATES) {
        kept.push({ start: out[i].start, end: out[i].end, tasks: others });
      }
    }
    return kept;
  }
  function refDropOverlaps(out) {
    out.sort(function (a, b) { return a.start - b.start || b.end - a.end; });
    var kept = [];
    var last = -1;
    for (var i = 0; i < out.length; i++) {
      if (out[i].start < last) continue;
      kept.push(out[i]);
      last = out[i].end;
    }
    return kept;
  }
  // Поиск в одном текстовом узле: идентификатор — TOKEN, названия — одно регулярное выражение (вариант A
  // прототипа). Пересечения остаются за более ранним и длинным отрезком.
  function refFind(text, index) {
    var out = [];
    REF_TOKEN.lastIndex = 0;
    var m;
    while ((m = REF_TOKEN.exec(text))) {
      if (refEdge(text, m.index - 1)) continue;
      var end = m.index + m[0].replace(/[._-]+$/, '').length;
      var token = text.slice(m.index, end);
      var byId = refNormId(token).length >= MIN_ID ? refResolve(index, token) : [];
      if (byId.length) out.push({ start: m.index, end: end, tasks: byId });
    }
    if (index.all) {
      index.all.lastIndex = 0;
      while ((m = index.all.exec(text))) {
        if (refEdge(text, m.index - 1) || refEdge(text, m.index + m[0].length)) continue;
        var hit = { start: m.index, end: m.index + m[0].length, tasks: [] };
        for (var k = 0; k < index.titles.length; k++) {
          if (index.titles[k].title === m[0]) hit.tasks.push(index.titles[k].task);
        }
        out.push(hit);
      }
    }
    return refDropOverlaps(refDropCurrent(out, index));
  }
  function refHostElement() {
    return document.querySelector(REF_LAYER) || document.querySelector(REF_SCOPE);
  }
  function refUnavailable() {
    if (refs.unavailableSent) return;
    refs.unavailableSent = true;
    send({ m: 'diag', k: 'ref_unavailable' });
  }
  // Слой сообщений есть и позиционирован: у static-слоя координаты плашек считались бы от другой рамки.
  function refUsableHost() {
    var host = refHostElement();
    if (!host) {
      refUnavailable();
      return null;
    }
    var position = '';
    try { position = window.getComputedStyle(host).position; } catch (e) {}
    if (position === 'static') {
      refUnavailable();
      return null;
    }
    return host;
  }
  function refInScope(node) {
    var parent = node.parentNode;
    return !!(parent && typeof parent.closest === 'function' &&
      (parent.closest(REF_LAYER) || parent.closest(REF_SCOPE)));
  }
  function refSkipTag(tag) {
    return tag === 'SCRIPT' || tag === 'STYLE' || tag === 'NOSCRIPT' || tag === 'TEXTAREA' || tag === 'svg';
  }
  function refSkippedNode(node) {
    var parent = node.parentNode;
    while (parent && parent.nodeType === 1) {
      if (refSkipTag(parent.nodeName)) return true;
      parent = parent.parentNode;
    }
    return false;
  }
  // Текстовые узлы под корнем (и сам текстовый корень), кроме служебных элементов: их текст не виден странице.
  function refCollect(root, sink) {
    if (!root) return;
    if (root.nodeType === 3) {
      if (root.data && !refSkippedNode(root)) sink.add(root);
      return;
    }
    if (root.nodeType !== 1 || refSkipTag(root.nodeName)) return;
    var showText = typeof NodeFilter !== 'undefined' ? NodeFilter.SHOW_TEXT : 4;
    var walker = document.createTreeWalker(root, showText, null);
    var node;
    while ((node = walker.nextNode())) {
      if (node.data && !refSkippedNode(node)) sink.add(node);
    }
  }
  function refRowOf(node) {
    var el = node.nodeType === 1 ? node : node.parentNode;
    return el && typeof el.closest === 'function' ? el.closest(REF_ROW) : null;
  }
  function refUnwatchRow(entry) {
    if (!entry.row || !refs.resize || !refs.watched.has(entry.row)) return;
    for (var i = 0; i < refs.entries.length; i++) {
      if (refs.entries[i] !== entry && refs.entries[i].row === entry.row) return;
    }
    refs.resize.unobserve(entry.row);
    refs.watched.delete(entry.row);
  }
  function refRemoveItems(entry) {
    if (!entry.items) return;
    for (var i = 0; i < entry.items.length; i++) entry.items[i].remove();
    entry.items = null;
  }
  function refDrop(node, entry) {
    entry.dead = true;
    refRemoveItems(entry);
    refUnwatchRow(entry);
    var list = refs.byNode.get(node);
    if (list) {
      var at = list.indexOf(entry);
      if (at >= 0) list.splice(at, 1);
      if (!list.length) refs.byNode.delete(node);
    }
    var k = refs.entries.indexOf(entry);
    if (k >= 0) refs.entries.splice(k, 1);
    refs.changed = true;
  }
  function refForget(node) {
    var list = refs.byNode.get(node);
    if (!list) return;
    while (list.length) refDrop(node, list[0]);
  }
  // Реестр полон: уходит старейшая отсылка, стоящая в документе раньше новой; новой раньше всех места нет.
  function refEvictBefore(node) {
    var victim = null;
    for (var i = 0; i < refs.entries.length; i++) {
      var other = refs.entries[i];
      if (other.dead || other.range.startContainer === node) continue;
      var otherNode = other.range.startContainer;
      if (!(otherNode.compareDocumentPosition(node) & 4)) continue;
      if (!victim || (otherNode.compareDocumentPosition(victim.range.startContainer) & 4)) victim = other;
    }
    if (!victim) return false;
    refDrop(victim.range.startContainer, victim);
    return true;
  }
  function refScan(node) {
    refForget(node);
    if (refSkippedNode(node)) return;
    if (!node.isConnected || !refInScope(node) || !refs.index) return;
    var found = refFind(node.data, refs.index);
    var parent = node.parentElement;
    var row = parent && typeof parent.closest === 'function' ? parent.closest(REF_ROW) : null;
    for (var i = 0; i < found.length; i++) {
      while (refs.entries.length >= MAX_ENTRIES && refEvictBefore(node)) { /* вытеснена старейшая */ }
      if (refs.entries.length >= MAX_ENTRIES) break;
      var range = document.createRange();
      range.setStart(node, found[i].start);
      range.setEnd(node, found[i].end);
      var entry = { range: range, tasks: found[i].tasks, dead: false, items: null, rel: null, row: row };
      refs.entries.push(entry);
      if (row && refs.resize && !refs.watched.has(row)) {
        refs.resize.observe(row);
        refs.watched.add(row);
      }
      if (!refs.byNode.has(node)) refs.byNode.set(node, []);
      refs.byNode.get(node).push(entry);
      refs.changed = true;
    }
  }
  function refSchedule(delay) {
    if (refs.timer !== null) return;
    refs.timer = setTimeout(refProcess, delay);
  }
  // Один срез: узлы, ушедшие из DOM, забываются; грязные узлы разбираются в пределах 6 мс.
  function refProcess() {
    refs.timer = null;
    if (!refs.enabled) return;
    var started = refNow();
    for (var g = 0; g < refs.gone.length; g++) {
      var dead = new Set();
      refCollect(refs.gone[g], dead);
      dead.forEach(refForget);
    }
    refs.gone.length = 0;
    if (refs.index) {
      var list = Array.from(refs.dirty);
      for (var i = 0; i < list.length; i++) {
        if (refNow() - started > REF_SLICE_MS) break;
        refs.dirty.delete(list[i]);
        refScan(list[i]);
      }
    } else {
      refs.dirty.clear();
    }
    if (refs.changed) {
      refs.placeDue = true;
      refs.changed = false;
    }
    refScheduleSync();
    if (refs.dirty.size) refSchedule(0);
  }
  function refResetEntries() {
    for (var i = 0; i < refs.entries.length; i++) {
      refs.entries[i].dead = true;
      refRemoveItems(refs.entries[i]);
    }
    refs.entries = [];
    refs.byNode = new Map();
    refs.dirty = new Set();
    refs.gone = [];
    refs.hotRows = new Set();
    refs.moved = [];
    refs.shift = false;
    refs.placeDue = false;
    refs.changed = false;
  }
  // Полный проход по области: ушедшие узлы забываются, остальные разбираются заново.
  function refRescanAll() {
    if (!refs.enabled || !refs.observer) return;
    var host = refUsableHost();
    if (!host) {
      refResetEntries();
      return;
    }
    var all = new Set();
    refCollect(host, all);
    refs.byNode.forEach(function (list, node) { if (!all.has(node)) refForget(node); });
    all.forEach(function (node) { refs.dirty.add(node); });
    refs.hotRows.clear();
    refs.moved = [];
    refs.shift = false;
    refSchedule(REF_DELAY_MS);
  }
  function refOnMutate(records) {
    if (!refs.enabled) return;
    var seen = false;
    var hostTouched = false;
    var host = refHostElement();
    for (var i = 0; i < records.length; i++) {
      var record = records[i];
      var target = record.target;
      var own = target.nodeType === 1 && target !== host &&
        typeof target.closest === 'function' && !!target.closest('#' + REF_OVERLAY_ID);
      if (target === refs.overlay || own) continue;
      var element = target.nodeType === 1 && typeof target.closest === 'function';
      var inArea = element && (target.closest(REF_LAYER) || target.closest(REF_SCOPE) || target.querySelector(REF_LAYER));
      if (record.type === 'attributes') {
        if (!refs.index || !inArea) continue;
        if (element && (target.closest(REF_LAYER) === target || target.closest(REF_SCOPE) === target)) hostTouched = true;
        if (target.hasAttribute('data-v4-turn-unit')) refs.moved.push(target);
        else if (target.closest(REF_ROW)) refs.hotRows.add(target.closest(REF_ROW));
        else if (target.closest(REF_UNIT)) refs.moved.push(target.closest(REF_UNIT));
        else refs.shift = true;
        continue;
      }
      if (record.type === 'characterData') {
        // Текст мог быть стёрт на месте: узел остаётся в разборе, чтобы refScan снял его устаревшие отрезки.
        if (!refs.index || refSkippedNode(record.target)) continue;
        refs.dirty.add(record.target);
        var ownRow = refRowOf(record.target);
        if (ownRow) refs.hotRows.add(ownRow); else refs.shift = true;
        seen = true;
        continue;
      }
      for (var a = 0; a < record.addedNodes.length; a++) {
        var node = record.addedNodes[a];
        if (node.nodeType === 1 && node.id === REF_OVERLAY_ID) continue;
        if (node.nodeType === 1) {
          if (node.hasAttribute('data-v4-timeline-message-layer') || node.hasAttribute('data-session-pane-root') ||
              (typeof node.querySelector === 'function' && node.querySelector(REF_LAYER))) hostTouched = true;
          if (!host || !(node === host || node.contains(host) || host.contains(node))) continue;
          refCollect(node, refs.dirty);
          if (!node.hasAttribute('data-row-id') && !refRowOf(node)) refs.moved.push(node);
        } else if (node.nodeType === 3 && node.data && !refSkippedNode(node) && refInScope(node)) {
          refs.dirty.add(node);
          var addedRow = refRowOf(node);
          if (addedRow) refs.hotRows.add(addedRow);
        } else continue;
        seen = true;
      }
      for (var r = 0; r < record.removedNodes.length; r++) {
        var removed = record.removedNodes[r];
        if (removed.nodeType === 1 && removed.id === REF_OVERLAY_ID) continue;
        if (removed.nodeType === 1 && (removed.hasAttribute('data-v4-timeline-message-layer') ||
            removed.hasAttribute('data-session-pane-root'))) hostTouched = true;
        refs.gone.push(removed);
        seen = true;
        if (!refRowOf(removed)) refs.shift = true;
      }
    }
    if (hostTouched) refRescanAll();
    if (seen) refSchedule(REF_DELAY_MS);
    if (refs.index && (refs.hotRows.size || refs.moved.length || refs.shift)) refScheduleSync();
  }
  function refNextFrame(callback) {
    var handle = { frame: 0, timer: 0 };
    var run = function () {
      if (handle.frame) cancelAnimationFrame(handle.frame);
      if (handle.timer) clearTimeout(handle.timer);
      handle.frame = 0;
      handle.timer = 0;
      callback();
    };
    if (typeof requestAnimationFrame === 'function') handle.frame = requestAnimationFrame(run);
    handle.timer = setTimeout(run, REF_FRAME_MS);
    return handle;
  }
  function refCancelNext(handle) {
    if (!handle) return;
    if (handle.frame) cancelAnimationFrame(handle.frame);
    if (handle.timer) clearTimeout(handle.timer);
    handle.frame = 0;
    handle.timer = 0;
  }
  function refEnsureOverlay() {
    var host = refUsableHost();
    if (!host) {
      for (var i = 0; i < refs.entries.length; i++) {
        refRemoveItems(refs.entries[i]);
        refs.entries[i].rel = null;
      }
      if (refs.overlay) {
        refs.overlay.remove();
        refs.overlay = null;
      }
      return null;
    }
    if (refs.overlay && (refs.overlay.parentNode !== host || !refs.overlay.isConnected)) {
      for (var j = 0; j < refs.entries.length; j++) {
        refRemoveItems(refs.entries[j]);
        refs.entries[j].rel = null;
      }
      refs.overlay.remove();
      refs.overlay = null;
    }
    if (!refs.overlay) {
      var overlay = document.createElement('div');
      overlay.id = REF_OVERLAY_ID;
      overlay.setAttribute('aria-hidden', 'true');
      overlay.addEventListener('click', refOnClick, true);
      host.appendChild(overlay);
      refs.overlay = overlay;
    }
    if (refs.resize && refs.resizeHost !== host) {
      if (refs.resizeHost) refs.resize.unobserve(refs.resizeHost);
      if (refs.resizeScroller) refs.resize.unobserve(refs.resizeScroller);
      refs.resize.observe(host);
      refs.resizeHost = host;
      refs.resizeScroller = host.parentElement;
      if (refs.resizeScroller) refs.resize.observe(refs.resizeScroller);
    }
    return refs.overlay;
  }
  function refMeasure(entry) {
    var rects = entry.range.getClientRects();
    var out = [];
    for (var i = 0; i < rects.length; i++) out.push([rects[i].left, rects[i].top, rects[i].width, rects[i].height]);
    return out;
  }
  // Стили одной строкой и только при изменившихся прямоугольниках: каждая запись стиля — работа в кадре.
  function refApply(entry, rects, hostRect, border) {
    var rel = [];
    for (var r = 0; r < rects.length; r++) {
      rel.push([
        Math.round((rects[r][0] - hostRect.left + border) * 2) / 2,
        Math.round((rects[r][1] - hostRect.top + border) * 2) / 2,
        Math.round(rects[r][2] * 2) / 2,
        Math.round(rects[r][3] * 2) / 2,
      ]);
    }
    if (entry.rel && entry.rel.length === rel.length) {
      var same = true;
      for (var k = 0; k < rel.length && same; k++) {
        same = rel[k][0] === entry.rel[k][0] && rel[k][1] === entry.rel[k][1] &&
          rel[k][2] === entry.rel[k][2] && rel[k][3] === entry.rel[k][3];
      }
      if (same) return;
    }
    entry.rel = rel;
    var items = entry.items || (entry.items = []);
    while (items.length < rel.length) {
      var item = document.createElement('span');
      item.setAttribute('data-zcode-ref', '');
      refs.overlay.appendChild(item);
      refs.owner.set(item, entry);
      items.push(item);
    }
    while (items.length > rel.length) items.pop().remove();
    for (var i = 0; i < rel.length; i++) {
      items[i].style.cssText = 'transform:translate(' + rel[i][0] + 'px,' + rel[i][1] + 'px);width:' +
        rel[i][2] + 'px;height:' + rel[i][3] + 'px;';
    }
  }
  function refNeeds(entry, all) {
    if (all || !entry.rel || !entry.row || refs.hotRows.has(entry.row)) return true;
    for (var i = 0; i < refs.moved.length; i++) {
      var el = refs.moved[i];
      if (el === entry.row || el.contains(entry.row) || (el.compareDocumentPosition(entry.row) & 4)) return true;
    }
    return false;
  }
  function refSyncOverlay(all) {
    if (!refEnsureOverlay()) return;
    var live = [];
    for (var i = 0; i < refs.entries.length; i++) {
      if (!refs.entries[i].dead && refNeeds(refs.entries[i], all)) live.push(refs.entries[i]);
    }
    if (!live.length) return;
    var host = refs.overlay.parentNode;
    var hostRect = host.getBoundingClientRect();
    var measured = live.map(refMeasure);
    for (var k = 0; k < live.length; k++) refApply(live[k], measured[k], hostRect, host.clientLeft);
  }
  function refScheduleSync(force) {
    if (force) refs.forceAll = true;
    if (refs.syncFrame || refs.syncTimer !== null || !refs.index || !refs.enabled || !refs.entries.length) return;
    var wait = MIN_SYNC_MS - (refNow() - refs.lastSync);
    if (wait > 0) {
      refs.syncTimer = setTimeout(function () {
        refs.syncTimer = null;
        refScheduleSync();
      }, wait);
      return;
    }
    refs.syncFrame = refNextFrame(refRunSync);
  }
  function refRunSync() {
    refs.syncFrame = null;
    refs.lastSync = refNow();
    if (!refs.observer) return;
    var now = refNow();
    var all = refs.forceAll || (refs.shift && now - refs.syncedAll >= REF_SYNC_MS);
    if (refs.shift && !all && refs.shiftTimer === null) {
      refs.shiftTimer = setTimeout(function () {
        refs.shiftTimer = null;
        refScheduleSync();
      }, REF_SYNC_MS - (now - refs.syncedAll) + 20);
    }
    if (!all && !refs.placeDue && !refs.moved.length && !refs.hotRows.size) return;
    refs.placeDue = false;
    refs.forceAll = false;
    if (all) {
      refs.shift = false;
      refs.syncedAll = now;
    }
    refSyncOverlay(all);
    refs.hotRows.clear();
    refs.moved = [];
  }
  function refOnScroll() {
    refScheduleSync();
  }
  function refOnResize() {
    refScheduleSync(true);
  }
  function refFire(entry) {
    var request = [];
    for (var i = 0; i < entry.tasks.length; i++) {
      var task = entry.tasks[i];
      var id = String(task.taskId || '');
      // Безымянный чат — тоже кандидат: открытие уйдёт прежним путём «домой → строка» (openDirect без
      // названия отказывает). Отбрасывать его здесь нельзя: плашка осталась бы мёртвой.
      if (!REF_ID.test(id)) continue;
      request.push({ id: id, title: normTitle(task.title), task: task });
    }
    if (!request.length || request.length > REF_MAX_CANDIDATES) return;
    if (request.length === 1) {
      send({ m: 'diag', k: 'ref_click' });
      try { window.ZcodeShim.open({ id: request[0].id, title: request[0].title }); } catch (e) {}
      return;
    }
    var tree = refs.tree || page.tree;
    var items = [];
    for (var k = 0; k < request.length; k++) {
      // Мост требует непустого названия: безымянный чат в диалог не помещается, но и названного кандидата
      // нельзя открывать напрямую — диалог остаётся выбором.
      if (!request[k].title) continue;
      var shortTitle = Array.from(request[k].title).slice(0, 80).join('');
      var project = projectName(tree, request[k].task);
      items.push({ id: request[k].id, title: shortTitle, project: project });
    }
    // Все кандидаты безымянные: диалог показать нечем — открываем первый прежним путём.
    if (!items.length) {
      send({ m: 'diag', k: 'ref_click' });
      try { window.ZcodeShim.open({ id: request[0].id, title: '' }); } catch (e) {}
      return;
    }
    // Мост отбрасывает сообщение длиннее 4096 символов целиком: режем список с конца, как order и projects.
    var message = { m: 'refs', items: items };
    var text = JSON.stringify(message);
    while (items.length > 1 && text.length > MAX_REFS_LENGTH) {
      items.pop();
      text = JSON.stringify(message);
    }
    send(message);
    send({ m: 'diag', k: 'ref_pick' });
  }
  function refOnClick(event) {
    var entry = event.target && event.target.parentNode === refs.overlay ? refs.owner.get(event.target) : null;
    if (!entry || entry.dead) return;
    event.stopPropagation();
    refFire(entry);
  }
  function refInstallStyle() {
    if (refs.style) return;
    var style = document.createElement('style');
    style.id = REF_STYLE_ID;
    style.textContent = '#' + REF_OVERLAY_ID +
      ' { position: absolute; left: 0; top: 0; width: 100%; height: 0; pointer-events: none; }\n' +
      '#' + REF_OVERLAY_ID +
      ' > span { position: absolute; left: 0; top: 0; box-sizing: border-box; margin: -1px 0 0 -2px; padding: 1px 2px; ' +
      'border-radius: 4px; pointer-events: auto; cursor: pointer; transition: none; ' +
      'background-color: color-mix(in srgb, var(--color-icon-blue, #60a5fa) 18%, transparent); ' +
      'box-shadow: inset 0 -1.5px 0 0 var(--color-icon-blue, #60a5fa); }';
    (document.head || document.documentElement).appendChild(style);
    refs.style = style;
  }
  function startRefs() {
    if (refs.enabled || typeof MutationObserver !== 'function' || !document.documentElement) return;
    refs.enabled = true;
    refInstallStyle();
    refs.observer = new MutationObserver(refOnMutate);
    refs.observer.observe(document.documentElement, {
      subtree: true,
      childList: true,
      characterData: true,
      attributes: true,
      attributeFilter: ['style', 'class'],
    });
    document.addEventListener('scroll', refOnScroll, true);
    window.addEventListener('resize', refOnResize);
    if (typeof ResizeObserver === 'function') refs.resize = new ResizeObserver(refOnResize);
    // Слой мог отсутствовать или быть static — счётчик уходит один раз, даже до первого индекса.
    refUsableHost();
    try { trackRefs(page.tree); } catch (e) {}
    refRescanAll();
  }
  function stopRefs() {
    if (!refs.enabled) return;
    refs.enabled = false;
    if (refs.timer !== null) {
      clearTimeout(refs.timer);
      refs.timer = null;
    }
    if (refs.shiftTimer !== null) {
      clearTimeout(refs.shiftTimer);
      refs.shiftTimer = null;
    }
    refCancelNext(refs.syncFrame);
    refs.syncFrame = null;
    if (refs.syncTimer !== null) {
      clearTimeout(refs.syncTimer);
      refs.syncTimer = null;
    }
    if (refs.observer) {
      refs.observer.disconnect();
      refs.observer = null;
    }
    document.removeEventListener('scroll', refOnScroll, true);
    window.removeEventListener('resize', refOnResize);
    if (refs.resize) {
      refs.resize.disconnect();
      refs.resize = null;
    }
    refs.resizeHost = null;
    refs.resizeScroller = null;
    refs.watched = new WeakSet();
    refResetEntries();
    if (refs.overlay) {
      refs.overlay.remove();
      refs.overlay = null;
    }
    if (refs.style) {
      refs.style.remove();
      refs.style = null;
    }
    refs.index = null;
    refs.tree = null;
    refs.lastSync = 0;
    refs.syncedAll = 0;
    refs.forceAll = false;
  }
  function applyRefs() {
    if (cfg.chatRefs) {
      if (!refs.enabled) startRefs();
    } else if (refs.enabled) {
      stopRefs();
    }
  }
  // Индекс перестраивается в шаге опроса по изменению подписи: идентификаторы, названия и открытый чат.
  function trackRefs(tree) {
    var current = '';
    try { current = openChatId(); } catch (e) {}
    var data = refIndexData(tree, current);
    refs.tree = tree;
    if (refs.index && refs.index.sig === data.sig) return;
    // Длинные названия — раньше коротких: иначе префикс короткого перехватил бы совпадение.
    var patterns = data.titles.map(function (entry) { return refEscapeRe(entry.title); });
    patterns.sort(function (a, b) { return b.length - a.length; });
    data.all = patterns.length ? new RegExp(patterns.join('|'), 'g') : null;
    refs.index = data;
    if (refs.enabled) refRescanAll();
  }
  // Вопрос в чате вне открытого рабочего пространства индекс не знает: шим читает дерево задач — в нём чаты всех
  // проектов компьютера и «Задачи» вне проектов. Дерево различает лишь вид ожидания (разрешение или ответ) и
  // счётчики вопросов: уведомление строится по появлению или росту счётчика — тем же конструктором, что уведомления
  // страницы. Одобрение плана и проверку хуков вне открытого пространства отличить нельзя — приходят как «нужен
  // ответ». О показанном шим помнит по идентификатору задачи, без имён: в памяти — всё показанное за жизнь
  // страницы, в localStorage — последние сто записей, они переживают перезагрузку. Из памяти запись не
  // вытесняется: задача, чья запись вытеснена, уведомляла бы снова на каждом шаге. Запись снимается, когда дерево
  // показывает, что ожиданий нет, — новый вопрос после снятого снова уведомляет.
  // Один вопрос показывает один источник — дерево или индекс. Запись показа дерева — «счётчики@момент показа»:
  // дерево показало уведомление при таких счётчиках, индекс показ ещё не принял; с пометкой «=» — после показа чат
  // открывали, вопрос пользователь видит сам. Запись с пометкой «~» — задачу ведёт индекс (она в живом индексе или в
  // открытом пространстве): дерево ничего не показывало либо показанное принято. Цикл по индексу, впервые узнав
  // задачу с записью показа, не повторяет вопрос, пока показ свеж или чат открывали, и принимает запись; давний
  // показ не считается: между шагами опроса вопрос мог смениться незаметно для дерева (счётчики те же), и индекс
  // уведомляет текущий вопрос. Проход по дереву ведёт принятую запись молча, вслед за счётчиками: после ухода
  // задачи из индекса дерево не повторяет показанное индексом.
  var PENDING_KEY = 'zcodeAgent:seenPending:v1';
  var MAX_PENDING = 100;
  var KEPT = '~';
  var OPENED = '=';
  var HANDOVER_MS = 120000;
  // Хранилище — список пар [идентификатор, запись] по порядку появления: объект перечисляет целочисленно-подобные
  // ключи вперёд и по возрастанию, а не по порядку появления, и вытеснение брало бы не самую старую запись.
  function loadPending() {
    var records = Object.create(null);
    var order = [];
    var saved = [];
    try { saved = JSON.parse(localStorage.getItem(PENDING_KEY) || '[]'); } catch (e) {}
    if (!Array.isArray(saved)) saved = [];
    for (var i = 0; i < saved.length; i++) {
      var entry = saved[i];
      if (!entry || typeof entry[0] !== 'string' || typeof entry[1] !== 'string') continue;
      if (records[entry[0]] === undefined) order.push(entry[0]);
      records[entry[0]] = entry[1];
    }
    return { records: records, order: order };
  }
  // Запись читается при первом обращении: цикл по индексу сверяется с ней и до первого прохода по дереву.
  function pendingRecords() {
    if (track.pending === null) track.pending = loadPending();
    return track.pending;
  }
  function setPending(id, record) {
    var pending = pendingRecords();
    if (pending.records[id] === undefined) pending.order.push(id);
    pending.records[id] = record;
  }
  function dropPending(id) {
    var pending = pendingRecords();
    delete pending.records[id];
    var at = pending.order.indexOf(id);
    if (at >= 0) pending.order.splice(at, 1);
  }
  function savePending() {
    var pending = pendingRecords();
    var pairs = [];
    for (var i = 0; i < pending.order.length; i++) {
      if (pending.records[pending.order[i]] !== undefined) pairs.push([pending.order[i], pending.records[pending.order[i]]]);
    }
    try { localStorage.setItem(PENDING_KEY, JSON.stringify(pairs.slice(Math.max(0, pairs.length - MAX_PENDING)))); } catch (e) {}
  }
  // Счётчики записи — без пометки и момента показа; undefined — записи нет.
  function recordMark(record) {
    if (record === undefined) return undefined;
    var mark = record.charAt(0) === KEPT || record.charAt(0) === OPENED ? record.slice(1) : record;
    var at = mark.indexOf('@');
    return at < 0 ? mark : mark.slice(0, at);
  }
  // Момент показа дерева; 0 — записи показа нет либо момента в ней нет.
  function recordAt(record) {
    var at = record ? record.lastIndexOf('@') : -1;
    var ms = at < 0 ? 0 : Number(record.slice(at + 1));
    return ms > 0 ? ms : 0;
  }
  // Запись показа дерева: пометка открытия, если она была у прежней записи; момент показа — прежний, а нового
  // показа не было — текущий.
  function showRecord(was, mark) {
    var opened = was !== undefined && was.charAt(0) === OPENED;
    var at = recordAt(was);
    return (opened ? OPENED : '') + mark + '@' + (at || Date.now());
  }
  // Запись без нового показа — того же вида, что прежняя: с пометкой индекса либо показ с его моментом.
  function sameRecord(was, mark) {
    return was.charAt(0) === KEPT ? KEPT + mark : showRecord(was, mark);
  }
  // Дерево показало уведомление о вопросе задачи, индекс показ ещё не принял: запись без пометки индекса.
  function treeShown(id) {
    var record = pendingRecords().records[id];
    return record !== undefined && record.charAt(0) !== KEPT;
  }
  // Вопрос записи показа тот же, что предъявит индекс: показ свеж либо чат открывали после показа.
  function sameQuestion(record) {
    return record.charAt(0) === OPENED || Date.now() - recordAt(record) < HANDOVER_MS;
  }
  // Задача перешла к индексу: показанное деревом принято, дальше задачу ведёт индекс.
  function handOver(id) {
    setPending(id, KEPT + recordMark(pendingRecords().records[id]));
    savePending();
  }
  // Пользователь открыл чат при показе дерева: вопрос он увидит сам, и индекс не повторит его, каким бы давним ни
  // был показ. Пометка открытия живёт до снятия записи; новый показ отсчитывается заново.
  function acknowledge(id) {
    var record = pendingRecords().records[id];
    if (record === undefined || record.charAt(0) === KEPT || record.charAt(0) === OPENED) return;
    setPending(id, OPENED + record);
    savePending();
  }
  // Запрос открытия называет чат ключом, идентификатором или названием — как прямое переключение.
  function acknowledgeOpen(request) {
    if (!request) return;
    var tasks = page.tree && Array.isArray(page.tree.tasks) ? page.tree.tasks : treeTasks();
    var task = tasks ? findTask(tasks, request) : null;
    if (task && task.taskId) acknowledge(String(task.taskId));
  }
  // Ожидания задачи дерева: null — их нет, иначе счётчики разрешений и ответов и их подпись «разрешения/ответы».
  function treeCounts(task) {
    var counts = task[ACTIVITY] && task[ACTIVITY].pendingInteractions;
    if (!counts || !(counts.permissionCount > 0 || counts.userInputCount > 0)) return null;
    var permission = counts.permissionCount || 0;
    var input = counts.userInputCount || 0;
    return { permission: permission, input: input, mark: permission + '/' + input };
  }
  // Вопрос новый: счётчиков стало больше, чем в записи.
  function countsGrew(before, after) {
    var was = before.split('/');
    var now = after.split('/');
    return Number(now[0]) > Number(was[0]) || Number(now[1]) > Number(was[1]);
  }
  // Задача вне открытого рабочего пространства: её нет в живом индексе, а ключ пространства — когда он известен —
  // не равен ключу элемента сайдбара, как в прямом переключении. Без мобильной оболочки (широкое окно) ключ
  // неизвестен — остаётся индекс. Задача индекса всегда за циклом по индексу: он точный, дубля двух источников нет.
  function outsideOpen(task, state, key) {
    if (indexSession(task.taskId, state)) return false;
    return !key || workspaceKey(task) !== key;
  }
  // Завершения и ошибки чатов вне открытого рабочего пространства: индекс подписан на одно пространство, а дерево
  // держит чаты всех проектов. Отметка завершения — unreadAt, ошибки — активность. Показанное помнится в
  // localStorage; первичная инициализация фиксирует текущие отметки без показа, иначе телефон получил бы все
  // старые непросмотренные чаты.
  var DONE_KEY = 'zcodeAgent:seenDone:v1';
  var MAX_DONE = 1000;
  var doneState = null;
  // Текст завершения не построился (таблица неполная, задача без названия): в памяти страницы повтор глушится,
  // а в хранилище отметка не пишется — после перезагрузки полная таблица покажет событие.
  var doneNoText = Object.create(null);
  function loadDone() {
    var records = Object.create(null);
    var order = [];
    var initialized = false;
    try {
      var saved = JSON.parse(localStorage.getItem(DONE_KEY) || 'null');
      if (saved && saved.init === true && Array.isArray(saved.items)) {
        initialized = true;
        for (var i = 0; i < saved.items.length; i++) {
          var entry = saved.items[i];
          if (!entry || typeof entry[0] !== 'string' || typeof entry[1] !== 'string') continue;
          if (records[entry[0]] === undefined) order.push(entry[0]);
          records[entry[0]] = entry[1];
        }
      }
    } catch (e) {}
    return { initialized: initialized, records: records, order: order };
  }
  function doneRecords() {
    if (doneState === null) doneState = loadDone();
    return doneState;
  }
  function setDone(id, mark) {
    var done = doneRecords();
    if (done.records[id] === undefined || done.order.indexOf(id) < 0) done.order.push(id);
    done.records[id] = mark;
  }
  function saveDone() {
    var done = doneRecords();
    var pairs = [];
    for (var i = 0; i < done.order.length; i++) {
      var id = done.order[i];
      if (done.records[id] !== undefined) pairs.push([id, done.records[id]]);
    }
    // В хранилище — последние MAX_DONE по порядку появления; в памяти остаётся полная карта: вытесненная запись
    // не уведомит снова в той же жизни страницы.
    if (pairs.length > MAX_DONE) {
      pairs = pairs.slice(pairs.length - MAX_DONE);
      done.order = pairs.map(function (pair) { return pair[0]; });
    }
    try { localStorage.setItem(DONE_KEY, JSON.stringify({ init: true, items: pairs })); } catch (e) {}
  }
  function doneErrorMark(task) {
    var activity = task[ACTIVITY];
    var at = activity && typeof activity.lastActivityAt === 'number' ? activity.lastActivityAt : task.updatedAt;
    return 'e:' + (typeof at === 'number' ? at : 0);
  }
  // Состояние завершения для уведомления. treeKind считает чат с живой фоновой работой активным, но ход у него
  // окончен — unreadAt остаётся отметкой завершения, и уведомление нужно («Новое сообщение в чате», пункт 7.28).
  function completionKind(task, state) {
    var kind = treeKind(task, state);
    if (kind === 'error') return 'error';
    if (kind === 'unread') return 'unread';
    if (kind === 'running' && typeof task.unreadAt === 'number') return 'unread';
    return '';
  }
  // Первичный снимок: все текущие завершения и ошибки, включая открытый чат и чаты индекса, — без показа.
  function baselineDoneMark(task) {
    var activity = task[ACTIVITY];
    if (activity && activity.phase === 'error') return doneErrorMark(task);
    return typeof task.unreadAt === 'number' ? 'u:' + task.unreadAt : '';
  }
  function notifyCompletion(task, kind) {
    var messages = activeMessages();
    var titleKey = kind === 'error' ? 'notification.error' : 'notification.completed';
    var title = messages ? messages[titleKey] : '';
    var name = cutTask(normTitle(task.title));
    var body = messages ? withTitle(messages['notification.taskWithTitle'], name) : '';
    // Безымянная задача не уведомляет: тело с префиксом задачи без названия бессмысленно, как и в списке активных чатов.
    if (typeof title !== 'string' || !title || typeof body !== 'string' || !body || !name) {
      send({ m: 'diag', k: 'tree_done_no_text' });
      return false;
    }
    var id = String(task.taskId);
    var activity = task[ACTIVITY];
    var busy = kind === 'unread' && !!activity && activity.hasBackgroundWork === true && activity.phase !== 'error';
    send({ m: 'diag', k: kind === 'error' ? 'tree_error' : 'tree_done' });
    // Уведомление строит шим: чат закрыт, название открытого чата к тексту не относится, а признак фона даёт
    // активность дерева — одноимённый сеанс индекса его не подменяет.
    ownNote = true;
    questionOpen = 0;
    ownCompletion = true;
    ownCompletionBusy = busy;
    try {
      new Notification(title, {
        body: body,
        tag: id + (kind === 'error' ? ':error' : ':done'),
        sid: id,
      });
    } finally {
      ownNote = false;
      questionOpen = null;
      ownCompletion = false;
      ownCompletionBusy = undefined;
    }
    return true;
  }
  function trackCompletions(tree, state) {
    if (!treeReady(tree)) return;
    var done = doneRecords();
    var tasks = tree.tasks;
    var i;
    var task;
    var id;
    if (!done.initialized) {
      for (i = 0; i < tasks.length; i++) {
        task = tasks[i];
        id = task ? task.taskId : '';
        if (typeof id !== 'string' || !id) continue;
        var initial = baselineDoneMark(task);
        if (initial) setDone(id, initial);
      }
      done.initialized = true;
      saveDone();
      return;
    }
    var live = liveProjects(tree);
    var open = openChatId();
    // Ключ открытого пространства считается, только когда есть задача с новой отметкой, дошедшая до границы.
    var openKey = null;
    var changed = false;
    for (i = 0; i < tasks.length; i++) {
      task = tasks[i];
      id = task ? task.taskId : '';
      if (typeof id !== 'string' || !id || !taskCounted(task, live)) continue;
      // Открытый чат виден пользователю: ни завершения, ни ошибки он не уведомляет. Текущая отметка запоминается,
      // чтобы завершение, случившееся при открытом чате, не уведомило после ухода из него.
      if (id === open) {
        var openMark = baselineDoneMark(task);
        if (openMark && done.records[id] !== openMark) {
          setDone(id, openMark);
          changed = true;
        }
        continue;
      }
      var kind = completionKind(task, state);
      if (!kind) continue;
      var mark = kind === 'error' ? doneErrorMark(task) : 'u:' + task.unreadAt;
      // Уже показанная отметка до границы не доходит: ключ открытого пространства на каждом шаге не нужен.
      if (done.records[id] === mark) continue;
      var name = cutTask(normTitle(task.title));
      var textKey = JSON.stringify([id, mark, name]);
      if (doneNoText[textKey]) continue;
      if (openKey === null) openKey = openWorkspaceKey();
      if (!outsideOpen(task, state, openKey)) continue;
      var shown = null;
      try { shown = notifyCompletion(task, kind); } catch (e) {}
      if (shown === true) {
        setDone(id, mark);
        changed = true;
      } else if (shown === false) {
        // Текста нет: отметка в хранилище не пишется — после перезагрузки полная таблица покажет событие. В памяти
        // страницы повтор той же отметки глушится, чтобы счётчик не уходил на каждом шаге.
        doneNoText[textKey] = true;
      }
    }
    if (changed) saveDone();
  }
  function trackPending(tree, state) {
    if (!treeReady(tree)) return;
    var shown = pendingRecords().records;
    var live = liveProjects(tree);
    var tasks = tree.tasks;
    var open = openChatId();
    // Ключ открытого пространства считается, только когда есть задача, дошедшая до границы: на большинстве шагов
    // ждать нечего.
    var openKey = null;
    var changed = false;
    for (var i = 0; i < tasks.length; i++) {
      var task = tasks[i];
      var id = task ? task.taskId : '';
      if (typeof id !== 'string' || !id || !taskCounted(task, live)) continue;
      // Запрос одобряется шимом без переключения или под заставкой: дерево не показывает его уведомлением.
      // Запись показа не меняется — при неудаче удержание снимется, и следующий проход покажет вопрос как раньше.
      if (approvalHolds(id) || elsewhere.holds[id] !== undefined) continue;
      var counts = treeCounts(task);
      if (!counts) {
        // Запись снимается, только когда дерево показывает, что ожиданий нет: о задаче, пропавшей из дерева,
        // ничего не известно.
        if (shown[id] !== undefined) {
          dropPending(id);
          changed = true;
        }
        continue;
      }
      // Открытый чат с показом дерева: вопрос пользователь видит сам — показ погашен и для индекса.
      if (id === open) acknowledge(id);
      var was = shown[id];
      var before = recordMark(was);
      if (before === counts.mark) continue;
      if (openKey === null) openKey = openWorkspaceKey();
      if (!outsideOpen(task, state, openKey)) {
        // Задача индекса и открытого пространства — за циклом по индексу, он точный: узнаёт вид вопроса. Показанное
        // деревом ждёт индекса: запись хранит пометку и момент показа, счётчики — новые. Прочая запись ведётся с
        // пометкой индекса: после ухода задачи из индекса дерево не повторит показанное индексом.
        if (was !== undefined && was.charAt(0) !== KEPT) {
          setPending(id, showRecord(was, counts.mark));
        } else {
          setPending(id, KEPT + counts.mark);
        }
        changed = true;
        continue;
      }
      // Открытый чат не дублируется: для него уведомление строит сама страница. Запись с пометкой индекса: индекс,
      // узнав чат с опозданием, вправе показать вопрос после закрытия чата, как до шага. Показ с пометкой открытия
      // остаётся показом — вопрос пользователь увидел.
      if (id === open) {
        setPending(id, was !== undefined && was.charAt(0) === OPENED ? showRecord(was, counts.mark) : KEPT + counts.mark);
        changed = true;
        continue;
      }
      // Уведомление — по появлению или росту счётчика: об ответе на один из вопросов шим молчит. Новый показ
      // отсчитывается заново: пометка открытия прежнего показа к нему не относится.
      var shownNow = before === undefined || countsGrew(before, counts.mark);
      setPending(id, shownNow ? counts.mark + '@' + Date.now() : sameRecord(was, counts.mark));
      changed = true;
      if (!shownNow) continue;
      // Новое показанное деревом индекс не знает: его память о задаче снимается — вернувшись в индекс, задача
      // считается узнанной впервые и тот же вопрос не повторяет. Без нового показа память индекса живёт: вопрос
      // индекс уже принимал, и после ответа на соседний не повторяет его.
      if (index.seen !== null && index.seen[id] !== undefined) {
        delete index.seen[id];
        saveSeen(index.seen);
      }
      try {
        showQuestion(
          cutTask(String(task.title || '')),
          counts.permission > 0 ? 'notification.permissionRequired' : 'notification.inputRequired',
          // tag — чат, счётчики и момент показа: вопросы с теми же счётчиками различимы для дедупликации приложения.
          id + ':' + counts.mark + ':' + Date.now(),
          'tree',
          id
        );
      } catch (e) {}
    }
    if (changed) savePending();
  }
  function trackStatuses(tree, state, ranks) {
    if (!treeReady(tree)) return;
    var live = liveProjects(tree);
    var tasks = tree.tasks;
    var items = [];
    // Задачи после фильтров и пространства активных из них (в работе или с вопросом) — для диагностики источника.
    var total = 0;
    var spaces = [];
    for (var i = 0; i < tasks.length; i++) {
      var task = tasks[i];
      if (!taskCounted(task, live)) continue;
      total++;
      var kind = treeKind(task, state);
      if (kind && kind !== 'unread') spaces.push(workspaceKey(task));
      var title = cutTask(normTitle(task.title));
      var id = task.taskId;
      // Мост бьёт сообщение целиком, если хоть один идентификатор не прошёл его шаблон: такая задача в список
      // не входит. Чат без названия тоже не входит.
      if (typeof id !== 'string' || !STATUS_ID.test(id) || !kind || !title) continue;
      var item = {
        id: id,
        title: Array.from(title).slice(0, MAX_STATUS_TITLE).join(''),
        code: kind,
        rank: ranks && typeof ranks[id] === 'number' ? ranks[id] : 100000,
      };
      // Имя проекта — когда дерево его знает; чат вне проектов несёт пустое имя.
      var project = projectName(tree, task);
      if (project !== null) item.project = project;
      // Активен только фоновой работой — ход окончен.
      if (kind === 'running' && !treeRunning(task)) item.bg = 1;
      // Задача закреплена на странице: признак — числом 1, как bg.
      if (task.pinned === true) item.pin = 1;
      items.push(item);
    }
    // Порядок страницы: ранг возрастает; сортировка устойчива — равные ранги сохраняют порядок дерева.
    items.sort(function (a, b) {
      return a.rank - b.rank;
    });
    for (var f = 0; f < items.length; f++) delete items[f].rank;
    var text = '';
    for (;;) {
      text = JSON.stringify({ m: 'status', items: items });
      if (items.length <= MAX_STATUS_ITEMS && text.length <= MAX_STATUS_LENGTH) break;
      items.pop();
    }
    var same = text === track.statusSent;
    // Пока диагностика источника не ушла (ждёт ключа открытого пространства), шаг идёт дальше и без нового списка.
    if (same && track.treeSent) return;
    if (!same) {
      // Список считается отправленным только после отправки: сбой моста повторит сообщение на следующем шаге.
      send({ m: 'status', items: items });
      track.statusSent = text;
    }
    // Диагностика источника уходит следом за списком и не должна мешать ему.
    try { countTree(total, spaces); } catch (e) {}
  }
  // Порядок списка слежения — ранги полного порядка страницы: сообщение уходит только при изменении текста.
  // Записи без задачи в дереве, без идентификатора или без ранга пропускаются; негодный id не бьёт сообщение.
  function trackOrder(tree, state, ranks) {
    if (!treeReady(tree) || !ranks) return;
    var items = [];
    for (var i = 0; i < watched.length && items.length < MAX_WATCHED; i++) {
      var found = taskOf(watched[i], tree);
      if (!found || found === AMBIGUOUS) continue;
      var id = pageTaskId(found);
      if (!id || !STATUS_ID.test(id)) continue;
      var rank = ranks[id];
      if (typeof rank !== 'number') continue;
      var item = { id: id, r: rank };
      if (found.pinned === true) item.pin = 1;
      items.push(item);
    }
    // Мост отбрасывает сообщение длиннее 4096 символов целиком: режем список с конца, как у status и projects.
    // Список слежения начинается с избранного — оно остаётся, хвост недавних уходит первым.
    var message = { m: 'order', items: items };
    var text = JSON.stringify(message);
    while (items.length && text.length > MAX_ORDER_LENGTH) {
      items.pop();
      text = JSON.stringify(message);
    }
    if (text === track.orderSent) return;
    // Сообщение считается отправленным после отправки: сбой моста повторит его на следующем шаге.
    send(message);
    track.orderSent = text;
  }
  // Диагностика источника — один раз на страницу, следом за первым доставленным списком: сколько в дереве задач
  // (после фильтров списка), сколько из них с активностью и сколько активных вне открытого рабочего пространства.
  // Числа идут в имени счётчика: сообщение diag моста несёт только имя. Ключ открытого пространства известен
  // лишь при мобильной оболочке — без неё счётчик ждёт.
  function countTree(total, spaces) {
    if (track.treeSent) return;
    var open = openWorkspaceKey();
    if (!open) return;
    var other = 0;
    for (var s = 0; s < spaces.length; s++) {
      if (spaces[s] && spaces[s] !== open) other++;
    }
    send({ m: 'diag', k: 'status_tree_' + treeCount(total) + '_' + treeCount(spaces.length) + '_' + treeCount(other) });
    track.treeSent = true;
  }
  // Предел имени счётчика у моста — 40 знаков: число не длиннее шести.
  function treeCount(n) {
    return n > 999999 ? 999999 : n;
  }
  // Запасное правило для страницы без читаемого состояния транспорта: нарисованы список или чат и нет плашки
  // переподключения.
  function shellConnected() {
    return !document.querySelector(RECONNECT_NOTICE) && !(shellExpected() && !document.querySelector(SHELL_PAGE));
  }
  // Пропсы мобильной оболочки: у её волокна есть renderTaskHome — им страница рисует список чатов.
  function hasTaskHome(f) {
    var p = f.memoizedProps;
    return p && typeof p.renderTaskHome === 'function' ? f : null;
  }
  // Волокно оболочки — предок секции мобильной раскладки. В широкой раскладке секции нет: обход от корня по стеку
  // child/sibling, как findIndex и findTree, с тем же пределом.
  function shellFiber() {
    var byAnchor = ancestorWhere(document.querySelector(SHELL_PAGE), hasTaskHome);
    if (byAnchor) return byAnchor;
    var el = hostNode();
    if (!el) return null;
    var top = el[fiberKey(el)];
    var steps = 0;
    while (top && top.return && steps++ < 500) top = top.return;
    var root = top && top.stateNode && top.stateNode.current ? top.stateNode.current : top;
    var stack = [root];
    var visited = 0;
    while (stack.length) {
      var node = stack.pop();
      if (!node) continue;
      if (++visited > 200000) break;
      if (hasTaskHome(node)) return node;
      if (node.sibling) stack.push(node.sibling);
      if (node.child) stack.push(node.child);
    }
    return null;
  }
  // Функция чтения магазина живёт до конца страницы: магазин — на уровне модуля, переживает размонтирование
  // оболочки. Хук ищут по форме, не по порядку: queue с getSnapshot и снимком отрисовки из списка состояний.
  function findTransportGetter() {
    var shell = shellFiber();
    if (!shell) return null;
    for (var hook = shell.memoizedState, n = 0; isHook(hook) && n < 300; n++, hook = hook.next) {
      var queue = hook.queue;
      if (!queue || typeof queue.getSnapshot !== 'function') continue;
      if (TRANSPORT_STATES.indexOf(queue.value) < 0) continue;
      return queue.getSnapshot;
    }
    return null;
  }
  function transportState() {
    if (!link.get) link.get = findTransportGetter();
    if (!link.get) return null;
    try {
      var state = link.get();
      return TRANSPORT_STATES.indexOf(state) >= 0 ? state : null;
    } catch (e) {
      link.get = null;
      return null;
    }
  }
  // Точное состояние транспорта: связь с компьютером есть только в paired; suspended — страница скрыта и держит
  // сокет, потери нет; остальные состояния — потеря. Первые шаги опроса страница ещё грузится: соединение
  // неизвестно, а не потеряно. Сообщение уходит по изменению флага или состояния — промежуточные состояния видны
  // в diag.
  function trackLink() {
    if (index.scans <= LINK_SKIP_SCANS) return;
    var state = transportState();
    var on = state ? state === 'paired' || state === 'suspended' : shellConnected();
    if (on === link.sent && state === link.state) return;
    link.sent = on;
    link.state = state;
    send({ m: 'link', on: on ? 1 : 0, state: state });
  }

  // Экран неудачи подключения страница рисует вместо приложения корнем React: у компонента экрана свойство
  // failure с причиной. Своих признаков в DOM у экрана нет.
  function pageFailure() {
    var el = hostNode();
    if (!el) return null;
    var key = fiberKey(el);
    var fiber = key ? el[key] : null;
    for (var steps = 0; fiber && steps < 10; steps++, fiber = currentFiber(fiber.return)) {
      var props = fiber.memoizedProps;
      var failure = props ? props.failure : null;
      if (!failure || typeof failure.reason !== 'string') continue;
      // Компонент экрана — прямой ребёнок корня: глубже страница таких свойств не держит.
      var parent = currentFiber(fiber.return);
      if (!parent || !parent.stateNode || !parent.stateNode.current) return null;
      var reason = failure.reason;
      return FAILURES.indexOf(reason) >= 0 ? reason : 'other';
    }
    return null;
  }
  // Причина читается на каждом шаге и уходит только по изменению; null — экрана нет. Первый шаг нового
  // документа сообщает всегда: иначе причина прежней страницы оставалась бы в приложении до конца сессии.
  function trackFailure() {
    var reason = pageFailure();
    if (reason === pageFail.sent) return;
    pageFail.sent = reason;
    send({ m: 'fail', reason: reason });
  }

  // Шире границы мобильной раскладки вендора (альбомная ориентация, планшет) секции оболочки в документе нет:
  // запасное правило по плашке там всегда называет соединение имеющимся — точное состояние читается обходом от
  // корня. Родной matchMedia — минуя обёртку производительности, она не мешает странице.
  function shellExpected() {
    try {
      return !!NativeMatchMedia && NativeMatchMedia.call(window, MOBILE_QUERY).matches;
    } catch (e) {
      return false;
    }
  }
  // Названия сессий индекса: чат, родившийся из черновика, назван только здесь — его строки в списке ещё не нажимали.
  function rememberTitles(state) {
    if (!state || state.status !== 'live' || !Array.isArray(state.sessions)) return;
    var titles = {};
    for (var i = 0; i < state.sessions.length; i++) {
      var session = state.sessions[i];
      if (session && session.sessionId && typeof session.title === 'string') titles[session.sessionId] = session.title;
    }
    index.titles = titles;
  }
  function indexTitleOf(session) {
    return session && index.titles ? String(index.titles[session] || '') : '';
  }
  // Названия известных приложению чатов следуют дереву задач, запасно индексу сессий: шим сверяет список слежения
  // (избранное, недавние и текущий чаты приложения) на каждом шаге опроса и шлёт отчёт об изменившемся названии,
  // имени проекта или новом идентификаторе. В дереве чаты всех проектов, какое бы рабочее пространство ни было
  // открыто; индекс знает только открытое пространство, зато узнаёт черновик раньше дерева.
  var watched = [];
  var titleSent = Object.create(null);
  var MAX_WATCHED = 64;
  // Два одноимённых чата: запись без идентификатора и ключа не узнаётся — ни по дереву, ни по индексу.
  var AMBIGUOUS = {};
  // Ключ строки кончается идентификатором сессии: «:» — в незакодированном ключе, код NUL — в кодированном.
  function keyNamesSession(entry, id) {
    var decoded = entry.decoded;
    var tail = id.length + 1;
    if (decoded.length < tail) return false;
    var mark = decoded.charAt(decoded.length - tail);
    return (mark === ':' || mark === '\u0000') && decoded.slice(decoded.length - id.length) === id;
  }
  function sessionOf(entry, state) {
    var sessions = state.sessions;
    var found = null;
    for (var i = 0; i < sessions.length; i++) {
      var session = sessions[i];
      if (!session || typeof session.sessionId !== 'string' || !session.sessionId) continue;
      // Идентификатор вернее названия: одноимённые чаты различаются только им.
      if (entry.id && session.sessionId === entry.id) return session;
      if (entry.key) {
        if (keyNamesSession(entry, session.sessionId)) return session;
      } else if (!entry.id && normTitle(session.title) === entry.title) {
        // Без ключа и идентификатора чат узнаётся только по названию, и совпадение должно быть единственным.
        if (found) return null;
        found = session;
      }
    }
    return entry.key || entry.id ? null : found;
  }
  // Задача записи слежения в дереве задач — тем же порядком, что сеанс в индексе: идентификатор, затем ключ
  // строки (обоих видов), затем единственное совпадение названия. Архивная задача и задача удалённого проекта
  // не отбрасываются: избранное может указывать на архивный чат.
  function taskOf(entry, tree) {
    var tasks = tree && Array.isArray(tree.tasks) ? tree.tasks : [];
    var found = null;
    for (var i = 0; i < tasks.length; i++) {
      var task = tasks[i];
      if (!task || typeof task.taskId !== 'string' || !task.taskId) continue;
      if (entry.id && task.taskId === entry.id) return task;
      if (entry.key) {
        if (keyNamesSession(entry, task.taskId)) return task;
      } else if (!entry.id && normTitle(task.title) === entry.title) {
        if (found) return AMBIGUOUS;
        found = task;
      }
    }
    return entry.key || entry.id ? null : found;
  }
  function syncTitles(tree, state) {
    var live = state && state.status === 'live' && Array.isArray(state.sessions);
    for (var i = 0; i < watched.length; i++) {
      var entry = watched[i];
      // Задача записи — сначала в дереве (все проекты), затем сеанс в живом индексе. Два одноимённых чата в
      // дереве закрывают запись без идентификатора и ключа и для индекса: он знает лишь открытое пространство.
      var found = taskOf(entry, tree);
      var task = found === AMBIGUOUS ? null : found;
      var session = live && found !== AMBIGUOUS ? sessionOf(entry, state) : null;
      var title = task && typeof task.title === 'string' ? cutTask(normTitle(task.title)) : '';
      var id = task ? task.taskId : '';
      // Пустое название одного источника — не название чата: его даёт другой (индекс узнаёт черновик раньше дерева).
      if (!title && session && typeof session.title === 'string') {
        title = cutTask(normTitle(session.title));
        id = session.sessionId;
      }
      // Пустое название — чат без названия: строка списка показывает подпись «Новая задача».
      if (!title) continue;
      // Имя проекта — из дерева: отчёт уходит и о переименовании проекта, не только чата. Запасной путь читает
      // то же дерево, что и поиск задачи: при сверке списка это свежий снимок, а не прочитанный прошлым шагом
      // опроса.
      var project = task ? projectName(tree, task) : projectOf(id, tree);
      if (entry.id === id && entry.title === title && (project === null || project === entry.project)) continue;
      // Отчёт уходит один раз на изменение: после применения приложение пришлёт новый список.
      var identity = (entry.key || '') + '\n' + entry.title;
      var value = JSON.stringify([id, title, project]);
      if (titleSent[identity] === value) continue;
      titleSent[identity] = value;
      var report = { m: 'title', key: entry.key || null, from: entry.title, id: id, title: title };
      if (project !== null) report.project = project;
      send(report);
      send({ m: 'diag', k: 'title_report' });
    }
  }
  function autoApprovedIds() {
    if (auto.approved) return auto.approved;
    var ids = Object.create(null);
    var order = [];
    try {
      var saved = JSON.parse(localStorage.getItem(AUTO_APPROVED_KEY) || '[]');
      if (Array.isArray(saved)) {
        for (var i = 0; i < saved.length; i++) {
          if (typeof saved[i] !== 'string' || ids[saved[i]]) continue;
          ids[saved[i]] = true;
          order.push(saved[i]);
        }
      }
    } catch (e) {}
    auto.approved = ids;
    auto.approvedOrder = order;
    return ids;
  }
  function autoRemember(id) {
    var ids = autoApprovedIds();
    if (ids[id]) return;
    ids[id] = true;
    // Порядок появления, а не Object.keys: числовые ключи объекта перечисляются по возрастанию, и вытеснялся бы
    // не самый старый идентификатор.
    auto.approvedOrder.push(id);
    while (auto.approvedOrder.length > AUTO_APPROVE_MAX_IDS) {
      delete ids[auto.approvedOrder.shift()];
    }
    try { localStorage.setItem(AUTO_APPROVED_KEY, JSON.stringify(auto.approvedOrder)); } catch (e) {}
  }
  function autoRequest(id) {
    var state = auto.requests[id];
    if (!state) {
      state = {
        seenAt: 0,
        started: false,
        phase: '',
        retries: 0,
        lastAction: 0,
        captured: false,
        gone: false,
        blocked: false,
        persisted: false
      };
      auto.requests[id] = state;
    }
    return state;
  }
  // Ключ проекта открытого чата: «hostId::id»; пустая строка — чат вне проектов; null — чат или задача неизвестны.
  function autoProjectKey(tree) {
    var id = openChatId();
    if (!id) return null;
    var tasks = tree && Array.isArray(tree.tasks) ? tree.tasks : [];
    for (var i = 0; i < tasks.length; i++) {
      var task = tasks[i];
      if (!task || task.taskId !== id) continue;
      if (task.projectId == null) return '';
      return String(task.hostId) + '::' + String(task.projectId);
    }
    return null;
  }
  function autoEnabled() {
    var settings = cfg.autoApprove;
    return !!(
      settings &&
      (settings.fullAccess || settings.confirm || settings.workflow || settings.subagents) &&
      Array.isArray(settings.projects) &&
      settings.projects.length
    );
  }
  // В неоткрытых чатах подтверждение отдельно не участвует: без переключателя действия работы нет.
  function autoElsewhereEnabled() {
    var settings = cfg.autoApprove;
    return !!(
      settings &&
      (settings.fullAccess || settings.workflow || settings.subagents) &&
      Array.isArray(settings.projects) &&
      settings.projects.length
    );
  }
  function autoListen() {
    if (auto.listening) return;
    auto.listening = true;
    document.addEventListener('pointerdown', autoUserEvent, true);
    document.addEventListener('keydown', autoUserEvent, true);
    document.addEventListener('focusin', autoUserEvent, true);
  }
  function autoUnlisten() {
    if (!auto.listening) return;
    auto.listening = false;
    document.removeEventListener('pointerdown', autoUserEvent, true);
    document.removeEventListener('keydown', autoUserEvent, true);
    document.removeEventListener('focusin', autoUserEvent, true);
  }
  function autoAllowed() {
    if (!autoEnabled()) return false;
    var projects = cfg.autoApprove.projects;
    var key = autoProjectKey(page.tree);
    if (key === null) return false;
    return projects.indexOf(key) >= 0;
  }
  function autoHasFullAccess(request) {
    var options = request && Array.isArray(request.options) ? request.options : [];
    for (var i = 0; i < options.length; i++) {
      if (options[i] && options[i].optionId === 'fullAccess') return true;
    }
    return false;
  }
  // Чистое решение по виду запроса; вид применяется только при своём переключателе.
  function autoApproveOf(request, switches) {
    if (!request || !switches) return null;
    var kind = null;
    if (request.origin && request.origin.kind === 'subagent') kind = 'subagent';
    else if (AUTO_WORKFLOW_KINDS.indexOf(request.kind) >= 0) kind = 'workflow';
    else if (typeof request.modeSwitch === 'string' && autoHasFullAccess(request)) kind = 'full_access';
    if (!kind) return null;
    if (kind === 'subagent' && switches.subagents !== true) return null;
    if (kind === 'workflow' && switches.workflow !== true) return null;
    if (kind === 'full_access' && switches.fullAccess !== true) return null;
    return kind;
  }
  function autoFindCard() {
    var option = document.querySelector('[data-permission-option-kind]');
    if (!option) return null;
    var props = ancestorWhere(option, function (fiber) {
      var p = fiber && fiber.memoizedProps;
      if (p && typeof p.onRespond === 'function' && p.request && typeof p.request.requestId === 'string') return p;
      return null;
    });
    if (!props) return null;
    var root = null;
    try { root = option.closest('[role="listbox"]'); } catch (e) {}
    return { option: option, props: props, request: props.request, id: props.request.requestId, root: root };
  }
  function autoFindDialog() {
    return document.querySelector('[data-testid="yolo-confirmation-dialog"]');
  }
  function autoInside(node, root) {
    if (!node || !root || typeof root.contains !== 'function') return false;
    try { return root.contains(node); } catch (e) { return false; }
  }
  // Действие пользователя внутри карточки или окна оставляет запрос ему; синтетические события шима не считаются.
  function autoUserEvent(event) {
    if (!event || event.isTrusted === false) return;
    var target = event.target;
    auto.userTarget = target;
    var dialog = autoFindDialog();
    if (autoInside(target, dialog)) auto.dialogCaptured = true;
    var id = auto.current;
    if (!id) return;
    var state = auto.requests[id];
    if (!state) return;
    if (autoInside(target, auto.cardRoot) || autoInside(target, dialog)) state.captured = true;
  }
  function autoPersist(state, id) {
    if (state.persisted) return;
    state.persisted = true;
    autoRemember(id);
  }
  function autoRetryReady(state, now) {
    if (state.retries >= AUTO_APPROVE_MAX_RETRIES) return false;
    if (now - state.lastAction < AUTO_APPROVE_RETRY_MS) return false;
    state.retries += 1;
    state.lastAction = now;
    return true;
  }
  // Отметка о риске и «Подтвердить» в окне полного доступа; одно окно обрабатывается один раз.
  function autoConfirm(dialog, now, state, elsewhere) {
    if (!dialog || auto.confirmSeen.has(dialog)) return false;
    var risk = document.querySelector('[data-testid="yolo-confirmation-risk"]');
    var confirm = document.querySelector('[data-testid="yolo-confirmation-confirm"]');
    if (risk && risk.getAttribute('aria-checked') !== 'true') {
      try { risk.click(); } catch (e) {}
    }
    var checked = risk && risk.getAttribute('aria-checked') === 'true';
    if (!checked || !confirm || confirm.disabled === true) return false;
    try { confirm.click(); } catch (e) { return false; }
    auto.confirmSeen.add(dialog);
    if (state) {
      state.phase = 'done';
      state.lastAction = now;
    }
    var report = { m: 'diag', k: 'auto_approve', kind: 'full_access_confirm' };
    if (elsewhere) report.elsewhere = 1;
    send(report);
    return true;
  }
  // quiet — действие идёт под заставкой: событие auto_approve отправит её завершение, а не само нажатие.
  function autoAct(card, state, kind, now, quiet) {
    if (kind === 'workflow' || kind === 'subagent') {
      var button = null;
      try {
        button = card.root ? card.root.querySelector('button[data-permission-option-kind="allowOnce"]') : null;
      } catch (e) {}
      if (!button) button = card.option;
      if (!button) return false;
      autoPersist(state, card.id);
      try { button.click(); } catch (e) {}
      state.phase = 'done';
      state.lastAction = now;
      if (!quiet) send({ m: 'diag', k: 'auto_approve', kind: kind });
      return true;
    }
    // Полный доступ: при выборе режима сначала «Полный доступ» в списке, затем опция карточки.
    var picker = document.querySelector('[data-testid="permission-target-picker"]');
    if (picker && picker.getAttribute('data-mode') !== 'yolo') {
      autoPersist(state, card.id);
      try { picker.dispatchEvent(new window.KeyboardEvent('keydown', { key: 'ArrowDown' })); } catch (e) {}
      var yolo = document.querySelector('[data-testid="permission-target-yolo"]');
      if (yolo) {
        try { yolo.click(); } catch (e) {}
      }
      state.phase = 'fullAccess';
      state.lastAction = now;
      return true;
    }
    var allow = document.querySelector('[data-testid="permission-allow-switch"]');
    if (!allow) return false;
    autoPersist(state, card.id);
    try { allow.click(); } catch (e) {}
    state.lastAction = now;
    state.phase = cfg.autoApprove.confirm === true ? 'confirm' : 'blocked';
    if (state.phase === 'blocked') state.blocked = true;
    if (!quiet) send({ m: 'diag', k: 'auto_approve', kind: 'full_access' });
    return true;
  }
  function autoTrack() {
    // Путь с заставкой ведёт карточку сам: общая проверка открытого чата ему не мешает.
    if (approveWindow) return;
    // Выключенные переключатели, пустой список или чужой проект: карточка и окно не ищутся.
    if (!autoAllowed()) {
      auto.current = null;
      auto.cardRoot = null;
      return;
    }
    var now = Date.now();
    var card = null;
    var dialog = null;
    try { card = autoFindCard(); } catch (e) {}
    try { dialog = autoFindDialog(); } catch (e) {}
    if (dialog !== auto.dialogEl) {
      auto.dialogEl = dialog;
      auto.dialogCaptured = false;
    }
    if (card) {
      auto.current = card.id;
      auto.cardRoot = card.root;
    } else {
      auto.current = null;
      auto.cardRoot = null;
      // Карточка ушла после действия: вернувшийся с тем же запросом случай повторно не обрабатывается.
      for (var id in auto.requests) {
        if (auto.requests[id].started) auto.requests[id].gone = true;
      }
    }
    var state = card ? autoRequest(card.id) : null;
    // Окно подтверждения — отдельный переключатель: работает и без выбора полного доступа, в том числе от
    // ручной смены режима на странице. У карточки окно кончает её последовательность — состояние передаётся.
    if (cfg.autoApprove.confirm === true && dialog && !auto.dialogCaptured && !(state && state.captured)) {
      autoConfirm(dialog, now, state);
    }
    if (!card) return;
    if (state.captured || state.blocked || state.gone) return;
    if (auto.userTarget && (autoInside(auto.userTarget, card.root) || autoInside(auto.userTarget, dialog))) {
      state.captured = true;
      return;
    }
    if (card.props.responding === true) return;
    if (autoApprovedIds()[card.id] && !state.started) {
      state.blocked = true;
      return;
    }
    var kind = autoApproveOf(card.request, cfg.autoApprove);
    if (!kind) return;
    if (!state.started) {
      if (!state.seenAt) {
        state.seenAt = now;
        return;
      }
      if (now - state.seenAt < AUTO_APPROVE_WAIT_MS) return;
      state.started = true;
      state.phase = 'start';
    }
    if (kind === 'workflow' || kind === 'subagent') {
      if (state.phase === 'done') {
        if (!autoRetryReady(state, now)) return;
        state.phase = 'start';
      }
      autoAct(card, state, kind, now);
      return;
    }
    // Полный доступ: окно уже обработано выше — ждём его закрытия или подтверждения.
    if (dialog) {
      if (cfg.autoApprove.confirm !== true) {
        state.blocked = true;
        return;
      }
      return;
    }
    if (state.phase === 'done') {
      if (!autoRetryReady(state, now)) return;
      state.phase = 'start';
    }
    // Выбор режима мог не примениться: повтор не чаще раза в 2 секунды и не больше трёх раз, иначе шим
    // дёргал бы список режимов на каждом шаге проверки бессрочно.
    if (state.phase === 'fullAccess') {
      if (state.retries >= AUTO_APPROVE_MAX_RETRIES) {
        state.blocked = true;
        return;
      }
      if (!autoRetryReady(state, now)) return;
      state.phase = 'start';
    }
    autoAct(card, state, kind, now);
  }
  function applyAutoApprove(next) {
    var source = next && next.autoApprove;
    if (!source || typeof source !== 'object') return;
    var target = cfg.autoApprove;
    var before = JSON.stringify(target);
    target.fullAccess = source.fullAccess === true;
    target.confirm = source.confirm === true;
    target.workflow = source.workflow === true;
    target.subagents = source.subagents === true;
    target.projects = [];
    if (Array.isArray(source.projects)) {
      for (var i = 0; i < source.projects.length && target.projects.length < 64; i++) {
        if (typeof source.projects[i] === 'string') target.projects.push(source.projects[i]);
      }
    }
    if (before !== JSON.stringify(target)) {
      abortApproving();
      auto.requests = Object.create(null);
      auto.current = null;
      auto.cardRoot = null;
      auto.userTarget = null;
      auto.dialogCaptured = false;
      auto.confirmSeen = new WeakSet();
      resetElsewhere();
    }
    if (autoEnabled()) autoListen();
    else autoUnlisten();
    try { autoTrack(); } catch (e) {}
  }
  // Проекты страницы — для списка выбора автоодобрения: первый готовый снимок и далее по изменению набора.
  function trackProjects(tree) {
    if (!treeReady(tree)) return;
    var items = [];
    var projects = tree.projects;
    for (var i = 0; i < projects.length && items.length < PROJECTS_MAX_ITEMS; i++) {
      var project = projects[i];
      if (!project || project.deleted) continue;
      if (typeof project.id !== 'string' || typeof project.hostId !== 'string') continue;
      var key = project.hostId + '::' + project.id;
      if (key.length > 256 || !/^[\x21-\x7E]*$/.test(key)) continue;
      var name = projectText(project.name);
      items.push({ key: key, name: name === null ? '' : name });
    }
    // Мост отбрасывает сообщение длиннее 4096 символов целиком: режем список с конца, пока он не уложится.
    var message = { m: 'projects', items: items };
    var text = JSON.stringify(message);
    while (items.length && text.length > PROJECTS_MAX_LENGTH) {
      items.pop();
      text = JSON.stringify(message);
    }
    if (text === auto.projectsSent) return;
    auto.projectsSent = text;
    send(message);
  }
  // Автоодобрение неоткрытых чатов (пункт 7.46): слой данных страницы, заглядывание без смены экрана.
  function autoTaskOf(tree, id) {
    var tasks = tree && Array.isArray(tree.tasks) ? tree.tasks : [];
    for (var i = 0; i < tasks.length; i++) if (tasks[i] && tasks[i].taskId === id) return tasks[i];
    return null;
  }
  function autoTaskProjectKey(task) {
    if (!task) return null;
    if (task.projectId == null) return '';
    return String(task.hostId) + '::' + String(task.projectId);
  }
  function autoProjectAllowed(key) {
    if (key === null) return false;
    var projects = cfg.autoApprove && Array.isArray(cfg.autoApprove.projects) ? cfg.autoApprove.projects : [];
    return projects.indexOf(key) >= 0;
  }
  // Контекст слоя данных — у панели открытого чата или черновика; на списке его нет.
  function autoContext() {
    var pane = document.querySelector(PANE);
    if (!pane) return null;
    return ancestorWhere(pane, function (fiber) {
      var value = fiber && fiber.memoizedProps && fiber.memoizedProps.value;
      if (value && typeof value.sendCommand === 'function' && value.layer && typeof value.layer.acquire === 'function') return value;
      return null;
    });
  }
  function autoCounts(task) {
    var counts = task && task[ACTIVITY] && task[ACTIVITY].pendingInteractions;
    if (!counts || !(counts.permissionCount > 0)) return null;
    return {
      permission: counts.permissionCount || 0,
      input: counts.userInputCount || 0,
      mark: (counts.permissionCount || 0) + '/' + (counts.userInputCount || 0)
    };
  }
  function autoIndexPending(id, state) {
    var sessions = state && state.status === 'live' && Array.isArray(state.sessions) ? state.sessions : [];
    for (var i = 0; i < sessions.length; i++) {
      var session = sessions[i];
      if (session && session.sessionId === id && session.pendingInteraction) return true;
    }
    return false;
  }
  // Кандидаты: сессии индекса с ожидающим разрешением и задачи дерева со счётчиком разрешений; открытый чат
  // исключён, проект каждого кандидата должен быть в списке настройки.
  function autoCandidates(state) {
    var list = [];
    var tree = page.tree;
    if (!treeReady(tree)) return list;
    var live = liveProjects(tree);
    var open = openChatId();
    var tasks = tree.tasks;
    var byId = Object.create(null);
    for (var i = 0; i < tasks.length; i++) {
      var task = tasks[i];
      if (task && typeof task.taskId === 'string') byId[task.taskId] = task;
    }
    var fromIndex = Object.create(null);
    var sessions = state && state.status === 'live' && Array.isArray(state.sessions) ? state.sessions : [];
    for (var s = 0; s < sessions.length; s++) {
      var session = sessions[s];
      var id = session && typeof session.sessionId === 'string' ? session.sessionId : '';
      if (!id || id === open) continue;
      var pending = session.pendingInteraction;
      if (!pending || pending.kind !== 'permission' || typeof pending.interactionId !== 'string') continue;
      fromIndex[id] = true;
      var task = byId[id];
      if (!autoProjectAllowed(autoTaskProjectKey(task))) continue;
      list.push({
        sessionId: id,
        title: typeof session.title === 'string' ? session.title : '',
        interactionId: pending.interactionId,
        source: 'index',
        signature: 'i:' + pending.interactionId,
        task: task || null
      });
    }
    for (var t = 0; t < tasks.length; t++) {
      var task = tasks[t];
      var id = task && typeof task.taskId === 'string' ? task.taskId : '';
      if (!id || id === open || fromIndex[id]) continue;
      if (!taskCounted(task, live)) continue;
      var counts = autoCounts(task);
      if (!counts) continue;
      if (!autoProjectAllowed(autoTaskProjectKey(task))) continue;
      list.push({
        sessionId: id,
        title: typeof task.title === 'string' ? task.title : '',
        interactionId: '',
        source: 'tree',
        signature: 't:' + counts.mark,
        task: task
      });
    }
    return list;
  }
  function autoCleanup(state) {
    // Снимок неполный (индекс или дерево временно недоступны) — удержание не снимаем: иначе уведомление
    // продублировало бы запрос, который шим ещё одобряет.
    var indexKnown = !!state && state.status === 'live' && Array.isArray(state.sessions);
    var treeKnown = treeReady(page.tree);
    for (var id in elsewhere.holds) {
      if (autoIndexPending(id, state) || (treeKnown && autoCounts(autoTaskOf(page.tree, id)))) continue;
      if (indexKnown && treeKnown) delete elsewhere.holds[id];
    }
    for (var id in elsewhere.done) {
      if (autoIndexPending(id, state) || (treeKnown && autoCounts(autoTaskOf(page.tree, id)))) continue;
      if (indexKnown && treeKnown) delete elsewhere.done[id];
    }
  }
  function autoStopCurrent(keepHold) {
    var current = elsewhere.current;
    if (!current) return;
    if (current.timer !== null && current.timer !== undefined) {
      try { clearTimeout(current.timer); } catch (e) {}
    }
    if (typeof current.unsubscribe === 'function') {
      try { current.unsubscribe(); } catch (e) {}
    }
    try {
      if (current.handle && typeof current.handle.release === 'function') current.handle.release();
    } catch (e) {}
    if (!keepHold) delete elsewhere.holds[current.candidate.sessionId];
    elsewhere.current = null;
  }
  function resetElsewhere() {
    autoStopCurrent(false);
    elsewhere.holds = Object.create(null);
    elsewhere.approvalHolds = Object.create(null);
    elsewhere.done = Object.create(null);
    elsewhere.peeks = Object.create(null);
  }
  function autoReplyDone(reply) {
    if (!reply || typeof reply !== 'object') return false;
    if (reply.accepted === true) return true;
    return reply.status === 'accepted' || reply.status === 'duplicate' || reply.status === 'noop';
  }
  function autoApprovedTitle(candidate) {
    return Array.from(normTitle(candidate.title)).slice(0, MAX_STATUS_TITLE).join('');
  }
  function autoApprovedProject(candidate) {
    var name = projectName(page.tree, candidate.task);
    if (name === null) return '';
    return Array.from(name).slice(0, MAX_PROJECT_TITLE).join('');
  }
  function autoCommandId() {
    try {
      if (window.crypto && typeof window.crypto.randomUUID === 'function') return window.crypto.randomUUID();
    } catch (e) {}
    var s = '';
    for (var i = 0; i < 32; i++) {
      if (i === 12) s += '4';
      else if (i === 16) s += ((Math.random() * 4) | 8).toString(16);
      else s += Math.floor(Math.random() * 16).toString(16);
    }
    return s.slice(0, 8) + '-' + s.slice(8, 12) + '-' + s.slice(12, 16) + '-' + s.slice(16, 20) + '-' + s.slice(20);
  }
  function autoClientId() {
    try { return localStorage.getItem('zcode-v4-client-id:v1') || ''; } catch (e) { return ''; }
  }
  function autoFinish(current, kind, interactionId, ok) {
    if (elsewhere.current !== current) return;
    var id = current.candidate.sessionId;
    if (!ok) {
      autoStopCurrent(false);
      return;
    }
    elsewhere.holds[id] = interactionId;
    if (current.candidate.source === 'index') {
      if (index.seen) {
        index.seen[id] = interactionId;
        saveSeen(index.seen);
      }
    } else {
      var counts = autoCounts(current.candidate.task);
      if (counts) {
        setPending(id, KEPT + counts.mark);
        savePending();
      }
    }
    send({ m: 'diag', k: 'auto_approve', kind: kind, elsewhere: 1 });
    send({
      m: 'approved',
      action: kind,
      title: autoApprovedTitle(current.candidate),
      project: autoApprovedProject(current.candidate)
    });
    autoStopCurrent(true);
  }
  function autoPump() {
    var current = elsewhere.current;
    if (!current || current.sent) return;
    var context = autoContext();
    if (!context || context !== current.context) {
      elsewhere.done[current.candidate.sessionId] = current.signature;
      autoStopCurrent(false);
      return;
    }
    var state = null;
    try { state = current.store.getState(); } catch (e) { return; }
    var snapshot = state && state.status === 'live' ? state.snapshot : null;
    if (!snapshot || snapshot.sessionId !== current.candidate.sessionId) {
      if (Date.now() >= current.deadline) {
        elsewhere.done[current.candidate.sessionId] = current.signature;
        autoStopCurrent(false);
      }
      return;
    }
    var records = Array.isArray(snapshot.pendingInteractions) ? snapshot.pendingInteractions : [];
    var record = null;
    for (var i = 0; i < records.length; i++) {
      var payload = records[i] && records[i].payload;
      if (payload && payload.kind === 'permission') { record = records[i]; break; }
    }
    if (!record) {
      elsewhere.done[current.candidate.sessionId] = current.signature;
      autoStopCurrent(false);
      return;
    }
    var payload = record.payload;
    var interactionId = current.candidate.interactionId || (typeof record.interactionId === 'string' ? record.interactionId : '');
    if (!interactionId) {
      elsewhere.done[current.candidate.sessionId] = current.signature;
      autoStopCurrent(false);
      return;
    }
    if (autoApprovedIds()[interactionId]) {
      elsewhere.done[current.candidate.sessionId] = current.signature;
      autoStopCurrent(false);
      return;
    }
    // В снимке слоя опций может не быть: modeSwitch ставится только запросу с полным доступом (бандлы 4.0.0/4.2.0).
    var options = Array.isArray(payload.options) ? payload.options : [];
    if (!options.length && typeof payload.modeSwitch === 'string') options = [{ optionId: 'fullAccess' }];
    var kind = autoApproveOf(
      { kind: payload.toolName, modeSwitch: payload.modeSwitch, origin: payload.origin, options: options },
      cfg.autoApprove
    );
    if (!kind) {
      elsewhere.done[current.candidate.sessionId] = current.signature;
      autoStopCurrent(false);
      return;
    }
    current.sent = true;
    autoRemember(interactionId);
    var optionId = typeof payload.modeSwitch === 'string' ? 'fullAccess' : 'allowOnce';
    var command = {
      commandId: autoCommandId(),
      clientId: autoClientId(),
      sessionId: current.candidate.sessionId,
      type: 'resolveInteraction',
      payload: { interactionId: interactionId, answer: { optionId: optionId } },
      issuedAt: Date.now()
    };
    var replied = false;
    var finish = function (ok) {
      if (replied) return;
      replied = true;
      autoFinish(current, kind, interactionId, ok);
    };
    var result = null;
    try { result = current.context.sendCommand(command); } catch (e) { result = null; }
    try {
      Promise.resolve(result).then(function (reply) { finish(autoReplyDone(reply)); }, function () { finish(false); });
    } catch (e) {
      finish(false);
    }
  }
  function autoStartPeek(candidate, context) {
    var id = candidate.sessionId;
    var now = Date.now();
    var times = (elsewhere.peeks[id] || []).filter(function (at) { return now - at < AUTO_PEEK_WINDOW_MS; });
    if (times.length >= AUTO_PEEK_MAX_PER_WINDOW) return false;
    times.push(now);
    elsewhere.peeks[id] = times;
    var handle = null;
    try { handle = context.layer.acquire(id); } catch (e) { handle = null; }
    if (!handle || !handle.store) {
      elsewhere.done[id] = candidate.signature;
      return false;
    }
    var current = {
      candidate: candidate,
      context: context,
      handle: handle,
      store: handle.store,
      unsubscribe: null,
      timer: null,
      deadline: now + AUTO_PEEK_TIMEOUT_MS,
      signature: candidate.signature,
      sent: false
    };
    elsewhere.current = current;
    elsewhere.holds[id] = candidate.interactionId || '';
    try {
      current.timer = setTimeout(function () {
        if (elsewhere.current !== current) return;
        elsewhere.done[id] = current.signature;
        autoStopCurrent(false);
      }, AUTO_PEEK_TIMEOUT_MS);
    } catch (e) {}
    try { current.unsubscribe = current.store.subscribe(function () { autoPump(); }); } catch (e) {}
    autoPump();
    return true;
  }
  function trackElsewhere(state) {
    if (!autoElsewhereEnabled()) {
      resetElsewhere();
      return;
    }
    var context = autoContext();
    if (!context) {
      if (elsewhere.current) {
        elsewhere.done[elsewhere.current.candidate.sessionId] = elsewhere.current.signature;
        autoStopCurrent(false);
      }
      elsewhere.holds = Object.create(null);
      return;
    }
    autoCleanup(state);
    if (elsewhere.current) {
      if (Date.now() >= elsewhere.current.deadline) {
        elsewhere.done[elsewhere.current.candidate.sessionId] = elsewhere.current.signature;
        autoStopCurrent(false);
      } else {
        autoPump();
        return;
      }
    }
    var candidates = autoCandidates(state);
    for (var i = 0; i < candidates.length; i++) {
      var candidate = candidates[i];
      var id = candidate.sessionId;
      if (elsewhere.holds[id] !== undefined) continue;
      if (elsewhere.done[id] === candidate.signature) continue;
      if (candidate.source === 'index' && autoApprovedIds()[candidate.interactionId]) continue;
      // Чат другого проекта слой этого подключения не читает — его ведёт путь с заставкой.
      if (approvalTakesCandidate(candidate, context)) continue;
      autoStartPeek(candidate, context);
      if (elsewhere.current) break;
    }
  }
  // --- Автоодобрение с заставкой (пункт 7.47): экран-источник, открытие чата и возврат. ---
  function approvalSignature(candidate) {
    return candidate.source + ':' + candidate.sessionId + ':' + candidate.signature;
  }
  function approvalHolds(id) {
    return !!id && elsewhere.approvalHolds[id] !== undefined;
  }
  function approvalSuppresses(sid, tag) {
    var id = approveWindow && approveWindow.candidate ? approveWindow.candidate.sessionId : '';
    if (id && (sid === id || (typeof tag === 'string' && tag.indexOf(id + ':') === 0))) return true;
    return approvalHolds(sid);
  }
  // Чат другого проекта слой открытого подключения не читает — его ведёт путь с заставкой.
  function approvalTakesCandidate(candidate, context) {
    if (!context) return false;
    var openKey = autoProjectKey(page.tree);
    var key = autoTaskProjectKey(candidate.task);
    if (key === null) return false;
    // Проект открытого чата неизвестен (черновик или задача ещё не в дереве): принадлежность слоя не доказана,
    // и заглядывание в чужой проект не тратится — запрос сразу идёт путём с заставкой.
    if (openKey === null) return true;
    return key !== openKey;
  }
  function cleanupApprovalHolds(state) {
    var indexKnown = !!state && state.status === 'live' && Array.isArray(state.sessions);
    var treeKnown = treeReady(page.tree);
    if (!indexKnown || !treeKnown) return;
    for (var id in elsewhere.approvalHolds) {
      if (autoIndexPending(id, state) || autoCounts(autoTaskOf(page.tree, id))) continue;
      delete elsewhere.approvalHolds[id];
    }
  }
  function approvalScreen() {
    // Панель с сессией отличает чат и без мобильной оболочки (широкое окно); пустая панель — список.
    var raw = paneSessionId();
    if (raw === 'draft') return { kind: 'draft' };
    if (raw) return { kind: 'chat', id: raw, title: openChatTitle() };
    return { kind: 'list' };
  }
  function sendApproving(on, action, title, project) {
    var message = { m: 'approving', on: on ? 1 : 0 };
    if (on) {
      if (title) message.title = title;
      if (action) message.action = action;
      if (project !== undefined && project !== null) message.project = project;
    }
    send(message);
    // diag отмечает начало и конец пути, а не уточнение действия внутри него.
    if (!on || !action) send({ m: 'diag', k: 'auto_approve_switch', on: on ? 1 : 0 });
  }
  function clearApproving(notify) {
    if (!approveWindow) return;
    approveWindow = null;
    if (notify !== false) sendApproving(false);
  }
  function returnApprovalScreen(screen) {
    if (!screen) return;
    try {
      if (screen.kind === 'chat' && screen.id) {
        window.ZcodeShim.open({ id: screen.id, title: screen.title || '' });
      } else if (screen.kind === 'draft') {
        window.ZcodeShim.open({ draft: 1 });
      } else if (screen.kind === 'list') {
        window.ZcodeShim.backHome();
      }
    } catch (e) {}
  }
  function succeedApproving() {
    var current = approveWindow;
    if (!current) return;
    approveAttempts[current.signature] = 2;
    elsewhere.approvalHolds[current.candidate.sessionId] = current.candidate.interactionId || '';
    if (current.action) send({ m: 'diag', k: 'auto_approve', kind: current.action, elsewhere: 1 });
    returnApprovalScreen(current.screen);
    clearApproving(true);
  }
  function leaveApproving() {
    var current = approveWindow;
    if (!current) return;
    approveAttempts[current.signature] = 2;
    // Окно осталось пользователю: заставка снята, дальше запрос ведёт обычная страница. Ответ шим не
    // отправлял — события auto_approve нет.
    delete elsewhere.approvalHolds[current.candidate.sessionId];
    clearApproving(true);
  }
  function failApproving() {
    var current = approveWindow;
    if (!current) return;
    // Одна неудача оставляет одну попытку повтора: счётчик ставит startApproving, предел — pickApprovalCandidate.
    delete elsewhere.approvalHolds[current.candidate.sessionId];
    try { stopOpen(); } catch (e) {}
    clearApproving(true);
  }
  function abortApproving() {
    var current = approveWindow;
    if (!current) return;
    approveAttempts[current.signature] = 2;
    delete elsewhere.approvalHolds[current.candidate.sessionId];
    try { stopOpen(); } catch (e) {}
    clearApproving(true);
  }
  function startApproving(candidate) {
    var signature = approvalSignature(candidate);
    var title = autoApprovedTitle(candidate);
    var project = autoApprovedProject(candidate);
    approveAttempts[signature] = (approveAttempts[signature] || 0) + 1;
    approveWindow = {
      candidate: candidate,
      signature: signature,
      screen: approvalScreen(),
      startedAt: Date.now(),
      phase: 'panel',
      title: title,
      project: project,
      action: '',
      acted: false
    };
    elsewhere.approvalHolds[candidate.sessionId] = candidate.interactionId || '';
    sendApproving(true, '', title, project);
    try {
      window.ZcodeShim.open({ id: candidate.sessionId, title: candidate.title || title });
    } catch (e) {
      failApproving();
    }
  }
  function pickApprovalCandidate(state) {
    if (elsewhere.current) return null;
    var context = autoContext();
    // Без контекста слоя часть 2 на странице чата не работает — это прежнее поведение с уведомлением. Путь с
    // заставкой без контекста начинает только экран списка; на чате ему нужен другой проект или неудача части 2.
    var screen = approvalScreen();
    if (!context && screen.kind !== 'list') return null;
    var candidates = autoCandidates(state);
    for (var i = 0; i < candidates.length; i++) {
      var candidate = candidates[i];
      var id = candidate.sessionId;
      if (candidate.interactionId && autoApprovedIds()[candidate.interactionId]) continue;
      if (approvalHolds(id) || elsewhere.holds[id] !== undefined) continue;
      var signature = approvalSignature(candidate);
      if ((approveAttempts[signature] || 0) >= 2) continue;
      if (context) {
        var openKey = autoProjectKey(page.tree);
        var key = autoTaskProjectKey(candidate.task);
        // Тот же проект — путь без переключения: только его неудача передаёт запрос заставке. Неизвестный
        // проект открытого чата заглядыванием не проверяется (approvalTakesCandidate) — заставка сразу.
        if (openKey !== null && key === openKey) {
          if (elsewhere.done[id] !== candidate.signature) continue;
        }
      }
      return candidate;
    }
    return null;
  }
  function trackApproving(state) {
    cleanupApprovalHolds(state);
    if (approveWindow) {
      updateApproving();
      return;
    }
    if (!autoElsewhereEnabled()) return;
    if (openPending || directTimer !== null || crossing) return;
    var candidate = pickApprovalCandidate(state);
    if (candidate) startApproving(candidate);
  }
  function updateApproving() {
    var current = approveWindow;
    if (!current) return;
    var now = Date.now();
    if (now - current.startedAt > 15000) {
      failApproving();
      return;
    }
    if (current.phase === 'panel') {
      if (paneSessionId() !== current.candidate.sessionId) {
        if (now - current.startedAt >= 10000) failApproving();
        return;
      }
      current.phase = 'card';
    }
    var card = null;
    var dialog = null;
    try { card = autoFindCard(); } catch (e) {}
    try { dialog = autoFindDialog(); } catch (e) {}
    // Окно полного доступа без переключателя подтверждения остаётся пользователю в открытом чате.
    if (dialog && current.action === 'full_access' && cfg.autoApprove.confirm !== true) {
      leaveApproving();
      return;
    }
    if (dialog && cfg.autoApprove.confirm === true) {
      autoConfirm(dialog, now, card ? autoRequest(card.id) : null, true);
      try { card = autoFindCard(); } catch (e) {}
      try { dialog = autoFindDialog(); } catch (e) {}
      if (dialog) return;
    }
    if (card) {
      var kind = autoApproveOf(card.request, cfg.autoApprove);
      if (!kind) {
        failApproving();
        return;
      }
      if (!current.action) {
        current.action = kind;
        sendApproving(true, kind, current.title, current.project);
      }
      if (card.props && card.props.responding === true) return;
      var state = autoRequest(card.id);
      state.started = true;
      if (kind === 'full_access') {
        if (!dialog) {
          var acted = autoAct(card, state, kind, now, true);
          // Выбор режима — ещё не ответ: acted ставит только нажатие опции полного доступа (фаза confirm/blocked)
          // или «Разрешить». Иначе исчезнувшая после ArrowDown карточка дала бы ложное одобрение.
          if (acted && state.phase !== 'fullAccess') current.acted = true;
          try { dialog = autoFindDialog(); } catch (e) {}
          if (dialog) {
            if (cfg.autoApprove.confirm !== true) {
              leaveApproving();
              return;
            }
            autoConfirm(dialog, now, state, true);
          }
        }
      } else if (!current.acted && autoAct(card, state, kind, now, true)) {
        current.acted = true;
      }
    }
    try { card = autoFindCard(); } catch (e) {}
    try { dialog = autoFindDialog(); } catch (e) {}
    if (dialog && current.action === 'full_access' && cfg.autoApprove.confirm !== true) {
      leaveApproving();
      return;
    }
    if (current.acted && !card && !dialog) {
      succeedApproving();
      return;
    }
    if (now - current.startedAt > 15000) failApproving();
  }
  function watchAutoApprove() {
    try {
      new MutationObserver(function () {
        if (auto.scanTimer !== null || !autoEnabled()) return;
        auto.scanTimer = setTimeout(function () {
          auto.scanTimer = null;
          try { autoTrack(); } catch (e) {}
        }, AUTO_APPROVE_SCAN_MS);
      }).observe(document.documentElement, { subtree: true, childList: true, attributes: true });
    } catch (e) {}
  }
  function scanIndex() {
    var state = null;
    // Сбой поиска не должен уходить в интервал: следующий шаг пройдёт заново.
    try { state = findIndex(); } catch (e) {}
    // Дерево задач — один поиск на шаг: имя проекта читают список активных, сообщение чата и сверка названий.
    try { page.tree = findTree(); } catch (e) {}
    // Отсылки к чатам: индекс перестраивается по подписи, выключенная настройка работы не даёт.
    if (cfg.chatRefs) {
      try { trackRefs(page.tree); } catch (e) {}
    }
    // Полный порядок страницы — один расчёт на шаг: его читают список активных и сообщение order.
    var ranks = null;
    try { ranks = pageOrder(page.tree, state); } catch (e) {}
    index.scans++;
    try { trackLink(); } catch (e) {}
    try { trackFailure(); } catch (e) {}
    // Автопрокрутка названий — тем же шагом опроса: страница ведёт строки на экране, шим решает, каким быть.
    try { trackScroll(); } catch (e) {}
    // Автоодобрение: карточка разрешения и окно полного доступа; проекты страницы — для настройки.
    try { autoTrack(); } catch (e) {}
    try { trackProjects(page.tree); } catch (e) {}
    // Автоодобрение неоткрытых чатов: кандидаты, заглядывание и удержание уведомлений.
    try { trackElsewhere(state); } catch (e) {}
    // Путь с заставкой: экран списка, чат другого проекта или неудача пути без переключения.
    try { trackApproving(state); } catch (e) {}
    try { rememberTitles(state); } catch (e) {}
    // Чат из черновика получает название с опозданием: индекс узнаёт новую сессию позже страницы.
    if (chat.fresh) {
      try { trackOpenChat(); } catch (e) {}
    }
    // Страницу чата ведут изменения DOM, а имя проекта даёт дерево на шаге опроса: пока оно неизвестно, отчёт
    // повторяется на каждом шаге — задача появится в дереве, и сообщение чата назовёт проект.
    if (chat.fresh || chat.project === null) {
      try { reportChat(); } catch (e) {}
    }
    // Числа уведомления сессии — по дереву задач, как список; не ждут ни таблицы переводов, ни настройки
    // уведомлений по всем чатам.
    try { trackStats(page.tree, state); } catch (e) {}
    // Список активных чатов — по дереву задач, после чисел: отложенный вопрос шим сверяет с индексом.
    try { trackStatuses(page.tree, state, ranks); } catch (e) {}
    // Порядок списка слежения — тем же расчётом рангов, что и список активных.
    try { trackOrder(page.tree, state, ranks); } catch (e) {}
    // Сверка названий — по дереву задач, запасно по живому индексу.
    try { syncTitles(page.tree, state); } catch (e) {}
    if (!state) {
      if (index.found) {
        index.found = false;
        send({ m: 'diag', k: 'index_lost' });
      } else if (!index.ever && index.scans === 10) {
        send({ m: 'diag', k: 'index_missing' });
      }
      return;
    }
    if (!index.found) {
      index.found = true;
      index.ever = true;
      send({ m: 'diag', k: 'index_found' });
    }
    // Ждём живой индекс и таблицу переводов: без них уведомление строить нечем, вопрос не теряется.
    if (state.status !== 'live' || strings.state !== 'ready') return;
    // Завершения и ошибки чатов других рабочих пространств: настройка вопросов их не глушит — это не вопросы.
    try { trackCompletions(page.tree, state); } catch (e) {}
    // Уведомления о вопросах в неоткрытых чатах — только по настройке; числа уведомления сессии идут всегда.
    if (!cfg.allChats) return;
    var changed = false;
    try {
      var open = openChatId();
      var sessions = state.sessions;
      for (var i = 0; i < sessions.length; i++) {
        var session = sessions[i];
        var id = session ? session.sessionId : '';
        if (!id) continue;
        // Запрос, который шим одобряет в неоткрытом чате или под заставкой, уведомлением не дублируется.
        // Запись seen не ставится: при неудаче удержание снимется, и следующий шаг покажет уведомление как раньше.
        if (approvalHolds(id) || elsewhere.holds[id] !== undefined) continue;
        var pending = session.pendingInteraction;
        if (!pending || typeof pending.interactionId !== 'string') {
          // Запись снимается, только когда сессия есть в индексе: в другом проекте она ещё ждёт ответа.
          if (index.seen[id] !== undefined) {
            delete index.seen[id];
            changed = true;
          }
          continue;
        }
        if (index.seen[id] === pending.interactionId) continue;
        // Дерево показало вопрос этой задачи, пока она была вне открытого пространства (широкое окно без ключа,
        // переход телефона в её пространство). Вопрос тот же, пока показ свеж или чат открывали после показа, —
        // индекс его не повторяет; давний показ не считается: между шагами опроса вопрос мог смениться незаметно
        // для дерева (счётчики те же), и индекс уведомляет текущий вопрос. Запись индекс принимает в обоих случаях.
        var shown = index.seen[id] === undefined && treeShown(id);
        var handed = shown && sameQuestion(pendingRecords().records[id]);
        index.seen[id] = pending.interactionId;
        changed = true;
        if (shown) handOver(id);
        // Открытый чат не дублируется: для него уведомление строит сама страница. Проверка хуков — не вопрос пользователю.
        if (id === open || handed || pending.kind === 'workspaceHookReview') continue;
        try { notifyChat(session, pending); } catch (e) {}
      }
    } catch (e) {}
    if (changed) saveSeen(index.seen);
    // Вопрос в чате вне открытого рабочего пространства — по дереву задач, после индекса и при его условиях.
    try { trackPending(page.tree, state); } catch (e) {}
  }
  // Опрос идёт всю жизнь страницы и запускается один раз — после первой настройки.
  function startIndexPoll() {
    if (index.timer !== null) return;
    index.scans = 0;
    if (index.seen === null) index.seen = loadSeen();
    scanIndex();
    index.timer = window.setInterval(scanIndex, INDEX_POLL_MS);
  }
  // Очередность — ключ строки, идентификатор сессии, название: идентификатор закрывает запись без ключа и запись
  // с ключом другого вида, название остаётся запасным путём.
  function findTarget(request) {
    if (!request) return null;
    if (request.draft === 1) {
      try { return document.querySelector('[data-testid="task-new-button"]'); } catch (e) { return null; }
    }
    var row = null;
    if (request.key) row = rowByKey(String(request.key));
    if (!row && request.id) row = rowById(String(request.id));
    if (row) return row;
    if (request.title) return rowByTitle(String(request.title));
    if (request.pending) {
      var badged = document.querySelectorAll(ROW + ' ' + BADGE);
      return badged.length === 1 ? badged[0].closest(ROW) : null;
    }
    return null;
  }
  var LAST_KEY = 'zcodeAgent:lastChat:v1';
  // Чат, открытый сейчас: его открывает настройка запуска, если приложение закрыли в чате.
  var OPEN_KEY = 'zcodeAgent:openChat:v1';
  var openChatSaved = undefined;
  var restore = { decided: false, timer: null, cancelled: false };
  var openPending = false;
  var openTimer = null;
  var remembered = null;
  // Страница чата и последний нажатый чат: на странице чата списка в DOM нет, текущий чат называет последняя строка.
  // session — сессия панели в момент, когда страница чата названа приложению; direct — задача прямого
  // переключения: появившаяся после него на странице черновика сессия — этот чат, а не родившийся из черновика.
  // У direct есть cross — задача другого рабочего пространства: запрос переживает пересоздание приложения.
  // expected — ожидание: нажатая строка или задача другого пространства; называет открытый чат после пересоздания.
  var chat = { page: '', last: null, session: '', fresh: false, sent: '', direct: null, expected: null, project: null };
  function remember(row) {
    // Нажатая строка называет открытый чат: чат из черновика после нажатия уже не «новый».
    if (row) chat.fresh = false;
    // До решения о восстановлении страницей может быть открыта не та строка: запись затёрла бы сохранённый чат.
    if (!restore.decided) return;
    var copy = row ? row.querySelector(TITLE) : null;
    var title = copy ? textOf(copy) : '';
    if (!title) return;
    // Ключ строки хранится вместе с названием: переживает перезагрузку страницы и называет чат избранного.
    // Имя проекта — из блока проекта списка: запасной путь для страницы, чьё дерево шим не нашёл. Задачи вне
    // проектов лежат вне блоков.
    var block = row.closest(PROJECT_BLOCK);
    saveLastChat(row.getAttribute('data-task-item-key') || '', title, block ? projectText(block.getAttribute('data-project-name')) : null);
  }
  // Ожидание — ключ строки, название и идентификатор задачи, которую страница вот-вот покажет. Ключ хранится
  // декодированным: вид списка «по группам» кодирует его.
  function expectRef(key, title, id) {
    var decoded = key;
    try { decoded = decodeURIComponent(key); } catch (e) {}
    chat.expected = { id: id, key: key, title: title, decoded: decoded };
    return chat.expected;
  }
  // Нажатая строка — ожидание. Строка другого рабочего пространства пересоздаёт приложение, и за время ожидания
  // моста активная строка списка (прежний чат) переписала бы последний чат прежним: новый чат назывался бы им.
  function expectRow(row) {
    var copy = row ? row.querySelector(TITLE) : null;
    var key = row ? String(row.getAttribute('data-task-item-key') || '') : '';
    var title = copy ? textOf(copy) : '';
    if (key && title) expectRef(key, title, '');
  }
  // Ожидание называет задачу панели: по идентификатору сессии, без него — по ключу строки, кончающемуся им.
  function expectedNames(session) {
    var expected = chat.expected;
    return !!expected && !!session && (session === expected.id || keyNamesSession(expected, session));
  }
  // Последняя нажатая строка называет сессию: хвост её ключа за «:» или NUL — идентификатор сессии.
  function lastNamesSession(session) {
    var decoded = chat.last ? String(chat.last.key || '') : '';
    try { decoded = decodeURIComponent(decoded); } catch (e) {}
    return keyNamesSession({ decoded: decoded }, session);
  }
  // Последний чат — в памяти страницы и в её записи. Его пишет и нажатие строки, и прямое переключение.
  function saveLastChat(key, title, project) {
    if (!key && !title) return;
    // Неизвестный проект не затирает сохранённый: у того же чата остаётся имя из записи — чат узнаётся по ключу,
    // без ключа — по названию.
    if (project === null || project === undefined) {
      project =
        remembered && typeof remembered.project === 'string' && (key ? remembered.key === key : remembered.title === title)
          ? remembered.project
          : null;
    }
    chat.last = project === null ? { key: key, title: title } : { key: key, title: title, project: project };
    // Запись обновляется и при смене ключа: два чата с одним названием различаются только ключом.
    if (remembered && remembered.key === chat.last.key && remembered.title === title && remembered.project === chat.last.project) return;
    try { localStorage.setItem(LAST_KEY, JSON.stringify(chat.last)); } catch (e) { return; }
    remembered = chat.last;
  }
  // Запись чата из хранилища и в памяти: ключ и название — строки, прочее — пусто; сессию и имя проекта запись
  // несёт, только когда они известны.
  function chatRecord(key, title, session, project) {
    var record = { key: typeof key === 'string' ? key : '', title: typeof title === 'string' ? title : '' };
    if (typeof session === 'string' && session) record.session = session;
    if (typeof project === 'string') record.project = project;
    return record;
  }
  function loadChatRef() {
    try {
      var saved = JSON.parse(localStorage.getItem(LAST_KEY) || 'null');
      if (!saved || typeof saved !== 'object') return null;
      return chatRecord(saved.key, saved.title, '', saved.project);
    } catch (e) {
      return null;
    }
  }
  function loadOpenChat() {
    try {
      var saved = JSON.parse(localStorage.getItem(OPEN_KEY) || 'null');
    if (!saved || typeof saved !== 'object') return null;
    return chatRecord(saved.key, saved.title, saved.session, saved.project);
  } catch (e) {
      return null;
    }
  }
  // Сообщает приложению страницу: список, черновик или открытый чат. Сообщение уходит по изменению: чат из черновика
  // получает название, когда индекс узнаёт новую сессию.
  function reportChat() {
    if (!restore.decided) return;
    if (!document.querySelector(MOBILE_CHAT)) {
      // Приложение пересоздаётся для другого рабочего пространства: пока грузится новое, страницы чата нет — это
      // не возврат к списку. Запрос другого пространства переживает пересоздание, его ведёт слежение (watchDirect).
      if (chat.direct && chat.direct.cross) return;
      if (chat.page === 'chat') {
        chat.page = 'home';
        chat.session = '';
        chat.sent = '';
        // Возврат к списку заканчивает прямое переключение: задача названа или не открылась.
        chat.direct = null;
        send({ m: 'chat' });
        send({ m: 'diag', k: 'chat_home' });
      }
      return;
    }
    // Панель чата рисуется позже страницы: без неё черновик не отличить от чата.
    if (!document.querySelector(PANE)) return;
    // Черновик нового чата — не сессия: добавлять в избранное нечего. Чат без названия и ключа странице не назван.
    chat.session = openChatId();
    var ref = chat.session ? openChatRef() : null;
    // Проект — из дерева по сессии панели; без дерева — из записи того же чата: нажатая строка, запись открытого
    // или последнего чата.
    var project = projectOf(chat.session);
    if (project === null && ref) project = typeof ref.project === 'string' ? ref.project : null;
    // Сессия входит в свёртку и без названия: переход с безымянного чата на черновик меняет страницу, хотя ключ
    // и название пусты в обоих состояниях.
    var value = JSON.stringify([
      chat.session || '',
      ref && ref.key ? ref.key : '',
      ref && ref.title ? cutTask(ref.title) : '',
      project === undefined ? null : project
    ]);
    if (chat.page === 'chat' && value === chat.sent) return;
    if (chat.page !== 'chat') send({ m: 'diag', k: 'chat_active' });
    chat.page = 'chat';
    chat.sent = value;
    chat.project = project;
    var message = { m: 'chat', open: 1, key: ref && ref.key ? ref.key : null, title: ref ? cutTask(ref.title) : '', id: chat.session || null };
    if (project !== null) message.project = project;
    send(message);
  }
  // Чат открытой страницы: нажатая строка, после перезагрузки — запись открытого чата, а родившийся из черновика —
  // по индексу сессий: его строку не нажимали, последняя нажатая строка — другой чат.
  function openChatRef() {
    if (chat.fresh) return { key: '', title: indexTitleOf(openChatId()) };
    return chat.last || loadOpenChat() || loadChatRef();
  }
  // Запись открытого чата — функция состояния страницы: страница чата с панелью сессии — запись есть, список или
  // черновик — записи нет. Запись хранит сессию: после перезагрузки открытый чат узнаётся по ней. До configure
  // хранилище не трогается: восстановление читает запись после приёма страницы, а первый проход был бы раньше.
  function trackOpenChat() {
    if (!restore.decided) return;
    var session = document.querySelector(MOBILE_CHAT) && document.querySelector(PANE) ? openChatId() : '';
    // Страница в самом деле показала задачу прямого переключения: теперь чат называется — как по нажатию строки.
    // Пока сессия на панели другая, записи и сообщения чата прежние: обработчик вендора мог не переключить.
    if (session && chat.direct && session === chat.direct.id) {
      saveLastChat(chat.direct.key, chat.direct.title);
      chat.fresh = false;
      // Ожидание этого же чата исполнено; чужое — держится: его переключение ещё в полёте.
      if (expectedNames(session)) chat.expected = null;
    } else if (session && expectedNames(session)) {
      // Приложение пересоздано для другого пространства, а нажатая строка или запрос к тому времени сменились:
      // чат называет ожидание.
      saveLastChat(chat.expected.key, chat.expected.title);
      chat.fresh = false;
      chat.expected = null;
    }
    // Черновик стал сессией на этой странице: строку этого чата не нажимали. Не «новый» тот чат, для которого у шима
    // есть имя, — задача прямого переключения или последняя нажатая строка с той же сессией: иначе после
    // пересоздания черновиком запасный путь назвал бы открытый чат индексом и без ключа.
    if (session && chat.page === 'chat' && !chat.session) {
      chat.fresh = !(chat.direct && session === chat.direct.id) && !lastNamesSession(session);
    }
    // Задача прямого переключения названа — в том числе раньше шага слежения: пересозданное приложение меняет DOM,
    // и наблюдатель мутаций называет чат при появлении. Запрос окончен сейчас: иначе действие пользователя до
    // следующего шага отменило бы исполненный запрос.
    if (session && chat.direct && session === chat.direct.id) finishDirect();
    var ref = session ? openChatRef() : null;
    var value = ref ? JSON.stringify(chatRecord(ref.key, ref.title, session, ref.project)) : null;
    if (value === openChatSaved) return;
    try {
      if (value) localStorage.setItem(OPEN_KEY, value); else localStorage.removeItem(OPEN_KEY);
      openChatSaved = value;
    } catch (e) {}
  }
  var rememberTimer = null;
  function scheduleRemember() {
    if (rememberTimer) return;
    rememberTimer = setTimeout(function () {
      rememberTimer = null;
      // Сбой шима не должен уходить на страницу и мешать сообщению о ней.
      try { remember(document.querySelector(ROW + '[' + ACTIVE + '="true"]')); } catch (e) {}
      try { trackOpenChat(); } catch (e) {}
      // Страница сменилась со списка на чат или обратно: приложение узнаёт текущий чат.
      try { reportChat(); } catch (e) {}
    }, 150);
  }
  function watchActiveChat() {
    // Нажатие на строку надёжно называет открытый чат; атрибут активной строки покрывает остальные случаи.
    document.addEventListener('click', function (event) {
      var target = event.target;
      // Сбой шима не должен уходить в код страницы.
      try {
        var row = target && target.closest ? target.closest(ROW) : null;
        remember(row);
        expectRow(row);
      } catch (e) {}
    }, true);
    try {
      new MutationObserver(scheduleRemember).observe(document.documentElement, {
        subtree: true, childList: true, attributes: true, attributeFilter: [ACTIVE]
      });
    } catch (e) {}
    // Автоодобрение: слушатели действия пользователя и проверка по изменениям DOM не чаще раза в 200 мс.
    try { watchAutoApprove(); } catch (e) {}
    scheduleRemember();
  }
  function stopRestore() {
    clearInterval(restore.timer);
    restore.timer = null;
    window.removeEventListener('pointerdown', cancelRestore, true);
    window.removeEventListener('keydown', cancelRestore, true);
  }
  function cancelRestore() {
    restore.cancelled = true;
    if (restore.timer === null) return;
    stopRestore();
    send({ m: 'diag', k: 'restore_cancelled' });
  }
  // Настройка запуска открывает чат, который был открыт в момент закрытия приложения. Запись читается до первого
  // прохода по странице: новая страница начинается со списка и снимает её.
  function startRestore() {
    var saved = loadOpenChat();
    if (!saved || (!saved.key && !saved.title)) return;
    var attempts = 0;
    // Список чатов появляется позже страницы: ждём его, но первое действие пользователя отменяет ожидание.
    window.addEventListener('pointerdown', cancelRestore, true);
    window.addEventListener('keydown', cancelRestore, true);
    restore.timer = setInterval(function () {
      attempts++;
      // Оболочка вернула страницу чата после перезагрузки: сохранённый чат уже открыт, клика не нужно.
      if (isCurrentChat(saved)) {
        stopRestore();
        send({ m: 'diag', k: 'restore_same' });
        return;
      }
      var row = null;
      // Чужое исключение в DOM не должно уходить на страницу и оставлять ожидание живым.
      try { row = findTarget(saved); } catch (e) {}
      if (!row && attempts < 180) return;
      stopRestore();
      send({ m: 'diag', k: row ? 'restore_found' : 'restore_missing' });
      if (row) row.click();
    }, 500);
  }
  // Открытым чат считается только по панели — на странице черновика последнего чата в DOM нет. Запрос без ключа
  // сверяется по названию, с идентификатором — по нему: тот же чат узнают запись без ключа и ключ другого вида,
  // а чат-тёзка с другим идентификатором — не тот.
  function isCurrentChat(request) {
    if (request && request.draft === 1) return paneSessionId() === 'draft';
    var shown = !!request && chat.page === 'chat' && !!chat.session && chat.session === openChatId();
    if (!shown) return false;
    if (request.id) return chat.session === String(request.id);
    var current = openChatRef();
    return !!current && (
      (request.key && current.key === request.key) ||
      (!request.key && request.title && current.title === request.title)
    );
  }
  // Пропсы мобильной оболочки: у её волокна есть renderTaskHome — им страница рисует список чатов.
  function shellProps() {
    return ancestorWhere(document.querySelector(SHELL_PAGE), function (f) {
      var p = f.memoizedProps;
      return p && typeof p.renderTaskHome === 'function' ? p : null;
    });
  }
  // Задачи дерева — в нём все чаты, чьих строк нет в DOM. Дерево ищут по всему дереву волокон (findTree), а не
  // среди предков оболочки: на широком окне (альбомная ориентация, планшет) оболочки нет.
  function treeTasks() {
    var tree = findTree();
    return tree && Array.isArray(tree.tasks) ? tree.tasks : null;
  }
  // Ключ строки двух видов: в обычных видах списка «<ключ проекта>:<taskId>», в виде по группам — кодированный
  // «<ключ проекта>\0<taskId>». Ключ проекта — identity без краевых пробелов, иначе путь.
  function taskRowKeys(task) {
    var workspace = String((task.workspaceIdentity || '').trim() || task.workspacePath || '');
    var id = String(task.taskId || '');
    return [workspace + ':' + id, encodeURIComponent(workspace + '\u0000' + id)];
  }

  // Ключ строки по названию — того же вида, что у последней известной строки списка: кодированный ключ вида
  // «по группам» всегда несёт код NUL (%00), обычный — «<ключ проекта>:<taskId>».
  function directRowKey(keys) {
    // Последняя известная строка — и тогда, когда открытый чат родился из черновика: у него нет ключа строки.
    var known = [chat.last, loadOpenChat(), loadChatRef()].filter(function (ref) { return ref && ref.key; })[0];
    return known && known.key.indexOf('%00') >= 0 ? keys[1] : keys[0];
  }
  // Задача дерева по ключу строки, затем по идентификатору, запасно по названию — как строка списка: у записи
  // избранного ключ бывает другого вида, а название — устаревшим.
  function findTask(tasks, request) {
    if (request.key) {
      var key = String(request.key);
      for (var i = 0; i < tasks.length; i++) {
        if (tasks[i] && taskRowKeys(tasks[i]).indexOf(key) >= 0) return tasks[i];
      }
    }
    if (request.id) {
      var id = String(request.id);
      for (var k = 0; k < tasks.length; k++) {
        if (tasks[k] && String(tasks[k].taskId || '') === id) return tasks[k];
      }
    }
    if (request.title) {
      var title = String(request.title);
      for (var j = 0; j < tasks.length; j++) {
        if (tasks[j] && normTitle(tasks[j].title) === normTitle(title)) return tasks[j];
      }
    }
    return null;
  }
  // Результат вызова вендора может быть обещанием: отказ шим не разбирает, но и не рвёт страницу.
  function quiet(result) {
    if (result && typeof result.catch === 'function') result.catch(function () {});
  }
  // Прямое переключение — со страницы чата или черновика: те же вызовы, что делает вендор по клику по строке, ручками
  // элемента, который строит renderTaskHome. Своё рабочее пространство открывает выбор задачи (onSelectTask);
  // onWebRemoteTaskOpen — уведомление вендора «телефон открыл задачу», само оно не переключает. Другое пространство
  // открывает переключатель (openOtherWorkspace). Ручки ищут по форме; не нашлись, нет дерева или задачи, задача без
  // названия, другое пространство без переключателя у элемента — прежний путь «домой → клик по строке», он же
  // единственный на списке и для запроса без названия.
  // Открытие черновика: со страницы чата — обработчиком «новый чат» вендора, без списка. Слежение ждёт панель
  // draft до 9 секунд; тихий отказ ведёт прежним путём через список и его кнопку.
  function openDraftDirect(request) {
    if (!document.querySelector(MOBILE_CHAT)) return false;
    var handles = null;
    try {
      var props = shellProps();
      var sidebar = props && props.renderTaskHome({ navigateToChat: function () {}, setSwitching: function () {} });
      handles = sidebar && sidebar.props;
    } catch (e) {
      return false;
    }
    if (!handles || typeof handles.onCreateTask !== 'function') return false;
    chat.direct = null;
    directRequest = null;
    send({ m: 'diag', k: 'open_direct' });
    try { quiet(handles.onCreateTask()); } catch (e) {}
    clearInterval(directTimer);
    var attempts = 0;
    directTimer = setInterval(function () {
      attempts++;
      try { trackOpenChat(); reportChat(); } catch (e) {}
      if (paneSessionId() === 'draft') {
        clearInterval(directTimer);
        directTimer = null;
        window.removeEventListener('pointerdown', cancelOpen, true);
        window.removeEventListener('keydown', cancelOpen, true);
        return;
      }
      if (attempts < 30) return;
      clearInterval(directTimer);
      directTimer = null;
      window.removeEventListener('pointerdown', cancelOpen, true);
      window.removeEventListener('keydown', cancelOpen, true);
      openByRows({ draft: 1 });
    }, 300);
    window.addEventListener('pointerdown', cancelOpen, true);
    window.addEventListener('keydown', cancelOpen, true);
    return true;
  }
  function openDirect(request) {
    if (!request) return false;
    if (request.draft === 1) return openDraftDirect(request);
    if (!document.querySelector(MOBILE_CHAT)) return false;
    var task = null;
    var handles = null;
    try {
      var props = shellProps();
      var tasks = props && treeTasks();
      task = tasks ? findTask(tasks, request) : null;
      // Чат без названия сообщением не называется: такой задаче — прежний путь, как и строке без названия.
      if (!task || !normTitle(task.title)) return false;
      var sidebar = props.renderTaskHome({ navigateToChat: function () {}, setSwitching: function () {} });
      handles = sidebar && sidebar.props;
    } catch (e) {
      return false;
    }
    if (!handles || typeof handles.onSelectTask !== 'function') return false;
    var workspace = String((task.workspaceIdentity || '').trim() || task.workspacePath || '');
    var active = String((handles.workspaceIdentity || '').trim() || handles.workspacePath || '');
    var switcher = handles.webRemoteControlWorkspaceSwitcher;
    var cross = !!workspace && workspace !== active;
    if (!workspace || (cross && (!switcher || typeof switcher.switchWorkspace !== 'function'))) return false;
    // Клика по строке не было: чат назовёт trackOpenChat, когда страница в самом деле покажет задачу, — ключом
    // запроса, иначе ключом строки того же вида, что у последней известной строки. Обработчик мог не переключить:
    // неоткрытый чат приложению не называется.
    var keys = taskRowKeys(task);
    chat.direct = {
      id: String(task.taskId || ''),
      key: request.key && keys.indexOf(String(request.key)) >= 0 ? String(request.key) : directRowKey(keys),
      title: normTitle(task.title),
      cross: cross,
    };
    send({ m: 'diag', k: 'open_direct' });
    directRequest = request;
    // Сбой после первого вызова вендора не рвёт страницу; не переключит — остаётся прежний путь (watchDirect).
    try {
      if (typeof handles.onWebRemoteTaskOpen === 'function') {
        quiet(handles.onWebRemoteTaskOpen({ crossWorkspace: cross }));
      }
      if (cross) {
        openOtherWorkspace(switcher, handles, task, workspace);
      } else {
        quiet(handles.onSelectTask(task.workspacePath, task.taskId, task.workspaceIdentity));
        // Состояние просмотра сообщил бы и репортёр вендора после смены задачи: вызов необязателен.
        if (switcher && typeof switcher.updateMobileViewState === 'function') {
          quiet(switcher.updateMobileViewState(workspace, task.taskId));
        }
      }
    } catch (e) {}
    watchDirect();
    return true;
  }
  // Другое рабочее пространство — ветка вендора из той же функции открытия задачи: состояние переключения, затем
  // переключатель с ключом пространства, задачей и намерением навигации «чат». Выбор задачи и состояние просмотра
  // эта ветка не вызывает: их ведёт пересозданное приложение. Переключатель ждёт мост рабочего пространства —
  // секунды и дольше; ответив, вендор пересоздаёт приложение с задачей. Пока переключение в полёте (crossing),
  // слежение не считает окно.
  var crossing = null;
  function openOtherWorkspace(switcher, handles, task, workspace) {
    // Аргументы — в том же составе и порядке, что у вендора: задача, хост задачи, намерение навигации «чат» и отметка
    // непрочитанного — по ней мост рабочего пространства помечает задачу прочитанной.
    var options = { taskId: task.taskId };
    if (task.hostId) options.taskHostId = task.hostId;
    options.mobileNavigationIntent = 'chat';
    if (typeof task.unreadAt === 'number') options.markTaskReadExpectedUnreadAt = task.unreadAt;
    // Чат назовёт trackOpenChat, когда пересозданное приложение покажет задачу, — ключом и названием запроса: строку
    // списка никто не нажимал, а последняя нажатая строка — прежний чат. Ожидание переживает снятый запрос: вендор
    // переключает и после отмены.
    var flight = { direct: chat.direct, expected: expectRef(chat.direct.key, chat.direct.title, chat.direct.id) };
    crossing = flight;
    // Состояние переключения — уведомление вендора: пока оно держится, репортёр положения телефона молчит.
    try {
      if (typeof handles.onWebRemoteTaskSwitchingChange === 'function') {
        quiet(handles.onWebRemoteTaskSwitchingChange(true));
      }
    } catch (e) {}
    var pending;
    try {
      pending = switcher.switchWorkspace(workspace, options);
    } catch (e) {
      pending = Promise.reject(e);
    }
    // Отказ переключателя — внутреннее дело шима: без обработки он ушёл бы на страницу необработанным.
    Promise.resolve(pending).then(function () { workspaceSwitched(true, flight, handles); }, function () { workspaceSwitched(false, flight, handles); });
  }
  // Переключатель ответил. Успех — приложение пересоздаётся: слежение начинается заново и ждёт страницу с задачей,
  // ожидание её назовёт — и после снятого запроса. Отказ — вендор снял бы состояние переключения и показал ошибку:
  // шим снимает состояние сам, ожидание сбрасывает, запрос окончен без запасного пути (тоста у элемента нет). Запрос
  // к этому времени мог быть снят или заменён — тогда состояние и ожидание; ответ переключения, сменённого новым
  // перекидыванием в другое пространство, не трогает ничего: состояние держит новое.
  function workspaceSwitched(ok, flight, handles) {
    if (crossing !== flight) return;
    crossing = null;
    if (!ok) {
      if (typeof handles.onWebRemoteTaskSwitchingChange === 'function') {
        try { quiet(handles.onWebRemoteTaskSwitchingChange(false)); } catch (e) {}
      }
      if (chat.expected === flight.expected) chat.expected = null;
    }
    if (chat.direct !== flight.direct) return;
    if (ok) {
      watchDirect();
      return;
    }
    stopOpen();
    reportChat();
  }
  // Переключение меняет только атрибут панели и текст: наблюдатель мутаций таких правок не видит. Поэтому шим сам
  // смотрит на панель, пока задача прямого переключения не откроется, — тогда её назовёт trackOpenChat: шагом
  // слежения или наблюдателем мутаций (пересозданное приложение меняет DOM). Вендор мог принять вызов и тихо не
  // переключить: по истечении окна нужный чат откроет прежний путь.
  var directTimer = null;
  // Запрос прямого переключения: по нему идёт запасный путь, если вендор тихо не переключил.
  var directRequest = null;
  // Запрос прямого переключения окончен: слежение и слушатели отмены сняты — действие пользователя больше не отменяет
  // законченный запрос. Чата другого пространства оконченный запрос не держит: возврат к списку снова сообщается
  // приложению.
  function finishDirect() {
    if (directTimer === null) return;
    clearInterval(directTimer);
    directTimer = null;
    if (chat.direct && chat.direct.cross) chat.direct = null;
    window.removeEventListener('pointerdown', cancelOpen, true);
    window.removeEventListener('keydown', cancelOpen, true);
  }
  function watchDirect() {
    clearInterval(directTimer);
    var attempts = 0;
    directTimer = setInterval(function () {
      // Другое рабочее пространство переключается, пока переключатель не ответит, — секунды и дольше: иначе запасный
      // путь нажал бы «домой» посреди переключения. Окно считается после ответа.
      if (!(crossing && crossing.direct === chat.direct)) attempts++;
      try { trackOpenChat(); reportChat(); } catch (e) {}
      // Страница ушла с чата: запрос окончен без запасного пути. Задача открылась: запрос окончен названием
      // (finishDirect в trackOpenChat) — в этот шаг или раньше, наблюдателем мутаций.
      if (!chat.direct) {
        finishDirect();
        return;
      }
      // Оконченный запрос запасного пути не имеет и на последнем шаге окна.
      if (directTimer === null || attempts < 10) return;
      clearInterval(directTimer);
      // Задача не открылась: возврат к списку и клик по строке — тот же запасный путь, что без прямого переключения.
      chat.direct = null;
      // Приложению — состояние страницы: пока шёл запрос другого пространства, возврат к списку не сообщался.
      try { reportChat(); } catch (e) {}
      openByRows(directRequest);
    }, 300);
  }
  // Список рисует первые строки проекта, остальные — за «Показать ещё». Кнопка закреплённых после нажатия сворачивает
  // список обратно, поэтому её нажимают один раз за запрос; предел нажатий держит длину списка на экране.
  var MORE_BUTTON = '[data-task-list-show-more]';
  var PINNED_SECTION = '[data-testid="project-pinned-tasks"]';
  var MAX_REVEAL = 40;
  var reveal = { pressed: 0, pinned: false };
  function revealMore() {
    var buttons = document.querySelectorAll(MORE_BUTTON);
    for (var i = 0; i < buttons.length && reveal.pressed < MAX_REVEAL; i++) {
      var pinned = !!buttons[i].closest(PINNED_SECTION);
      if (pinned && reveal.pinned) continue;
      if (pinned) reveal.pinned = true;
      buttons[i].click();
      reveal.pressed++;
      send({ m: 'diag', k: 'open_reveal' });
    }
  }
  // Кнопка «домой» шапки страницы чата: её нажимают системное «Назад» (backHome) и запасный путь (openByRows).
  function pressHome() {
    var section = document.querySelector(MOBILE_CHAT);
    var header = section ? section.firstElementChild : null;
    var home = header ? header.querySelector('button') : null;
    if (!home || !home.querySelector(HOME_ICON)) return false;
    home.click();
    return true;
  }

  // Прежний путь: из открытого чата — возврат к списку кнопкой «домой», затем строка по ключу, идентификатору или
  // названию. Список чатов появляется позже страницы: ждём его, но первое действие пользователя отменяет ожидание.
  function openByRows(request) {
    openPending = true;
    var attempts = 0;
    var leaving = false;
    reveal.pressed = 0;
    reveal.pinned = false;
    openTimer = setInterval(function () {
      attempts++;
      // Из открытого чата списка в DOM нет: сначала возврат к списку той же кнопкой, что «Назад».
      if (!leaving && document.querySelector(MOBILE_CHAT)) {
        leaving = true;
        // Той же кнопкой, что системное «Назад», но без отмены: иначе путь отменил бы собственный запрос.
        try {
          if (pressHome()) send({ m: 'diag', k: 'back_home' });
        } catch (e) {}
      }
      // Чужое исключение в DOM не должно уходить на страницу и оставлять ожидание живым.
      var row = null;
      try { row = findTarget(request); } catch (e) {}
      // Строки нет — список раскрывается кнопкой «Показать ещё»: нажатие меняет список, поиск повторится на
      // следующем шаге.
      if (!row) {
        try { revealMore(); } catch (e) {}
        if (attempts < 180) return;
      }
      stopOpen();
      var clicked = false;
      if (row) {
        try {
          row.click();
          clicked = true;
        } catch (e) {}
      }
      send({ m: 'diag', k: clicked ? 'open_found' : 'open_missing' });
    }, 500);
    window.addEventListener('pointerdown', cancelOpen, true);
    window.addEventListener('keydown', cancelOpen, true);
    return true;
  }
  function stopOpen() {
    clearInterval(openTimer);
    openTimer = null;
    openPending = false;
    // Окно слежения прямого переключения заканчивается вместе с ожиданием списка: у запасного пути свой срок.
    clearInterval(directTimer);
    directTimer = null;
    directRequest = null;
    // Запрос другого пространства снят: возврат к списку снова сообщается приложению. Ожидание чата остаётся —
    // вендор переключает и после отмены.
    if (chat.direct && chat.direct.cross) chat.direct = null;
    window.removeEventListener('pointerdown', cancelOpen, true);
    window.removeEventListener('keydown', cancelOpen, true);
  }
  function cancelOpen() {
    stopOpen();
    send({ m: 'diag', k: 'open_cancelled' });
  }
  if (document.documentElement) watchActiveChat(); else document.addEventListener('DOMContentLoaded', watchActiveChat);
  // --- Артефакты side view (пункты 7.51–7.52): кнопка на вкладке, байты — в мост частями. ---
  var artifacts = { observer: null, timer: null };
  function artifactText(key, fallback) {
    var messages = activeMessages();
    var text = messages ? messages[key] : '';
    return typeof text === 'string' && text ? text : fallback;
  }
  function cleanArtifactName(raw) {
    var name = String(raw || '').split(/[\\/]/).pop();
    name = name.replace(/[\u0000-\u001f\u007f]/g, '').trim();
    if (!name) name = 'artifact';
    // Предел моста — 128 знаков UTF-16; суррогатная пара на границе не разрывается.
    var cut = name.slice(0, 128);
    var last = cut.charCodeAt(cut.length - 1);
    if (last >= 0xD800 && last <= 0xDBFF) cut = cut.slice(0, 127);
    return cut;
  }
  function artifactTitle(tab) {
    var title = '';
    try {
      var node = tab.querySelector('[data-testid="workflow-artifact-title"]');
      title = node ? normTitle(node.textContent) : '';
    } catch (e) {}
    return cleanArtifactName(title || 'artifact');
  }
  function artifactKindOf(tab) {
    try {
      if (tab.querySelector('[data-testid="workflow-artifact-image"]')) return 'image';
    } catch (e) {}
    try {
      if (tab.querySelector('[data-testid="workflow-artifact-html-card"]')) return 'html';
    } catch (e) {}
    return '';
  }
  function artifactButtonOf(tab) {
    try {
      return tab.querySelector('[' + ARTIFACT_BUTTON + ']');
    } catch (e) {
      return null;
    }
  }
  function artifactVersion(tab) {
    // В бандлах 4.0.0 и 4.2.0 атрибута версии у контейнера нет: версия стоит в подписи
    // data-testid="workflow-artifact-version" — «3» либо локализованное «v3 / 5» (versionOf).
    var raw = '';
    try {
      var node = tab.querySelector('[data-testid="workflow-artifact-version"]');
      raw = node ? node.textContent : '';
    } catch (e) {}
    var match = String(raw || '').match(/\d+/);
    return match ? parseInt(match[0], 10) : 0;
  }
  function artifactMime(raw, fallback) {
    var mime = String(raw || '').split(';')[0].trim().toLowerCase();
    return /^[-\/a-z0-9.+]+$/.test(mime) ? mime : fallback;
  }
  function imageMime(name, type) {
    var mime = artifactMime(type, '');
    if (mime.indexOf('image/') === 0) return mime;
    var lower = String(name || '').toLowerCase();
    if (/\.png$/.test(lower)) return 'image/png';
    if (/\.jpe?g$/.test(lower)) return 'image/jpeg';
    if (/\.gif$/.test(lower)) return 'image/gif';
    if (/\.webp$/.test(lower)) return 'image/webp';
    if (/\.svg$/.test(lower)) return 'image/svg+xml';
    if (/\.bmp$/.test(lower)) return 'image/bmp';
    return 'image/png';
  }
  // Base64 без btoa и без огромного apply: чанк 384 КиБ даёт ровно 512 КиБ текста.
  function base64Of(bytes) {
    var chars = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/';
    var out = '';
    for (var i = 0; i < bytes.length; i += 3) {
      var a = bytes[i];
      var b = i + 1 < bytes.length ? bytes[i + 1] : 0;
      var c = i + 2 < bytes.length ? bytes[i + 2] : 0;
      out += chars.charAt(a >> 2);
      out += chars.charAt(((a & 3) << 4) | (b >> 4));
      out += i + 1 < bytes.length ? chars.charAt(((b & 15) << 2) | (c >> 6)) : '=';
      out += i + 2 < bytes.length ? chars.charAt(c & 63) : '=';
    }
    return out;
  }
  function base64Bytes(text) {
    var binary = atob(text);
    var bytes = new Uint8Array(binary.length);
    for (var i = 0; i < binary.length; i++) bytes[i] = binary.charCodeAt(i);
    return bytes;
  }
  function artifactChunks(bytes) {
    var chunks = [];
    if (!bytes.length) {
      chunks.push(new Uint8Array(0));
      return chunks;
    }
    for (var at = 0; at < bytes.length; at += ARTIFACT_CHUNK_BYTES) {
      chunks.push(bytes.subarray(at, Math.min(bytes.length, at + ARTIFACT_CHUNK_BYTES)));
    }
    return chunks;
  }
  // RPC-чанки страницы сохраняются как есть, слишком большие режутся до предела сообщения.
  function normalizeArtifactChunks(chunks) {
    var out = [];
    for (var i = 0; i < chunks.length; i++) {
      var chunk = chunks[i];
      if (chunk.length <= ARTIFACT_CHUNK_BYTES) {
        out.push(chunk);
        continue;
      }
      for (var at = 0; at < chunk.length; at += ARTIFACT_CHUNK_BYTES) {
        out.push(chunk.subarray(at, Math.min(chunk.length, at + ARTIFACT_CHUNK_BYTES)));
      }
    }
    if (!out.length) out.push(new Uint8Array(0));
    return out;
  }
  function sendArtifactMessage(message) {
    if (!cfg.openArtifacts) return false;
    send(message);
    return true;
  }
  function sendArtifactChunks(name, mime, chunks) {
    var parts = normalizeArtifactChunks(chunks);
    for (var i = 0; i < parts.length; i++) {
      var message = {
        m: 'artifact',
        name: name,
        mime: mime,
        part: i,
        total: parts.length,
        data: base64Of(parts[i])
      };
      if (!sendArtifactMessage(message)) return false;
    }
    return true;
  }
  // Провайдер V4ConversationProvider: метод чтения артефакта ищут по форме по всему дереву волокон, как дерево задач.
  function findArtifactReader() {
    var el = hostNode();
    if (!el) return null;
    var top = el[fiberKey(el)];
    var steps = 0;
    while (top && top.return && steps++ < 500) top = top.return;
    var root = top && top.stateNode && top.stateNode.current ? top.stateNode.current : top;
    var stack = [root];
    var visited = 0;
    while (stack.length) {
      var node = stack.pop();
      if (!node) continue;
      if (++visited > 200000) break;
      var props = node.memoizedProps;
      var value = props && props.value;
      if (value && typeof value.workflowRunArtifactRead === 'function') {
        return { fn: value.workflowRunArtifactRead, self: value };
      }
      if (props && typeof props.workflowRunArtifactRead === 'function') {
        return { fn: props.workflowRunArtifactRead, self: props };
      }
      if (node.sibling) stack.push(node.sibling);
      if (node.child) stack.push(node.child);
    }
    return null;
  }
  function artifactTooLarge() {
    var error = new Error('artifact too large');
    error.code = 'too_large';
    return error;
  }
  function readHtmlArtifact(tab) {
    var reader = findArtifactReader();
    var sessionId = openChatId();
    var artifactId = '';
    var runId = '';
    try {
      artifactId = tab.getAttribute('data-workflow-artifact-id') || '';
      runId = tab.getAttribute('data-workflow-run-id') || '';
    } catch (e) {}
    if (!reader || !sessionId || !artifactId || !runId) return Promise.reject(new Error('artifact ids'));
    var version = artifactVersion(tab);
    var name = artifactTitle(tab);
    var chunks = [];
    var received = 0;
    var offset = 0;
    var mediaType = 'text/html';
    var requests = 0;
    function nextChunk() {
      requests++;
      if (requests > 10000) return Promise.reject(new Error('artifact loop'));
      return Promise.resolve()
        .then(function () {
          return reader.fn.call(reader.self, {
            sessionId: sessionId,
            runId: runId,
            artifactId: artifactId,
            version: version,
            offset: offset,
            limit: ARTIFACT_CHUNK_BYTES
          });
        })
        .then(function (response) {
          if (!response || typeof response !== 'object') throw new Error('artifact response');
          if (typeof response.totalBytes === 'number' && isFinite(response.totalBytes) &&
              response.totalBytes > ARTIFACT_MAX_BYTES) {
            throw artifactTooLarge();
          }
          if (typeof response.mediaType === 'string' && response.mediaType) {
            mediaType = artifactMime(response.mediaType, 'text/html');
          }
          if (typeof response.dataBase64 !== 'string') throw new Error('artifact data');
          var bytes = base64Bytes(response.dataBase64);
          received += bytes.length;
          if (received > ARTIFACT_MAX_BYTES) throw artifactTooLarge();
          chunks.push(bytes);
          if (response.nextOffset === null) return true;
          var next = response.nextOffset;
          if (typeof next !== 'number' || !isFinite(next) || next <= offset) {
            throw new Error('artifact offset');
          }
          offset = next;
          return nextChunk();
        });
    }
    return nextChunk().then(function () {
      return sendArtifactChunks(name, mediaType, chunks);
    });
  }
  function readImageArtifact(tab) {
    var image = null;
    try {
      image = tab.querySelector('[data-testid="workflow-artifact-image"]') || tab.querySelector('img');
    } catch (e) {}
    var src = image ? String(image.getAttribute('src') || image.src || '') : '';
    if (!src) return Promise.reject(new Error('artifact image'));
    var name = artifactTitle(tab);
    return Promise.resolve()
      .then(function () {
        return fetch(src);
      })
      .then(function (response) {
        if (!response || response.ok === false) throw new Error('artifact fetch');
        return response.blob();
      })
      .then(function (blob) {
        var size = blob && typeof blob.size === 'number' ? blob.size : 0;
        if (size > ARTIFACT_MAX_BYTES) throw artifactTooLarge();
        return blob.arrayBuffer().then(function (buffer) {
          return { bytes: new Uint8Array(buffer), type: blob.type || '' };
        });
      })
      .then(function (result) {
        if (result.bytes.length > ARTIFACT_MAX_BYTES) throw artifactTooLarge();
        return sendArtifactChunks(name, imageMime(name, result.type), [result.bytes]);
      });
  }
  function setArtifactBusy(button, busy) {
    try {
      button.disabled = busy;
      button.textContent = busy
        ? artifactText(ARTIFACT_LOADING_KEY, 'Загрузка артефакта…')
        : artifactText(ARTIFACT_OPEN_KEY, 'Открыть артефакт');
    } catch (e) {}
  }
  function startArtifact(tab, kind, button) {
    if (button.disabled || !cfg.openArtifacts) return;
    setArtifactBusy(button, true);
    var done = false;
    function finish() {
      if (done) return;
      done = true;
      setArtifactBusy(button, false);
    }
    function succeed() {
      if (done) return;
      if (cfg.openArtifacts) send({ m: 'diag', k: 'artifact_sent' });
      finish();
    }
    function fail(error) {
      if (done) return;
      if (cfg.openArtifacts) {
        var reason = error && error.code === 'too_large' ? 'too_large' : 'read';
        send({ m: 'diag', k: 'artifact_fail', reason: reason });
      }
      finish();
    }
    try {
      send({ m: 'diag', k: 'artifact_fetch' });
      var work = kind === 'image' ? readImageArtifact(tab) : readHtmlArtifact(tab);
      Promise.resolve(work).then(function (sent) {
        if (sent === false) fail();
        else succeed();
      }, fail);
    } catch (e) {
      fail();
    }
  }
  function createArtifactButton(tab, kind) {
    var button;
    try {
      button = document.createElement('button');
    } catch (e) {
      return null;
    }
    button.type = 'button';
    button.setAttribute(ARTIFACT_BUTTON, '1');
    button.setAttribute(ARTIFACT_KIND, kind);
    button.textContent = artifactText(ARTIFACT_OPEN_KEY, 'Открыть артефакт');
    button.addEventListener('click', function (event) {
      try {
        if (event && event.preventDefault) event.preventDefault();
        if (event && event.stopPropagation) event.stopPropagation();
      } catch (e) {}
      startArtifact(tab, kind, button);
    });
    return button;
  }
  function removeArtifactButton(button) {
    try {
      if (button && button.parentNode) button.parentNode.removeChild(button);
    } catch (e) {}
  }
  function syncArtifacts() {
    artifacts.timer = null;
    var tabs = [];
    try {
      tabs = document.querySelectorAll(ARTIFACT_TAB);
    } catch (e) {
      return;
    }
    for (var i = 0; i < tabs.length; i++) {
      var tab = tabs[i];
      var button = artifactButtonOf(tab);
      if (!cfg.openArtifacts) {
        removeArtifactButton(button);
        continue;
      }
      var kind = artifactKindOf(tab);
      if (!kind) {
        removeArtifactButton(button);
        continue;
      }
      if (button && button.getAttribute(ARTIFACT_KIND) !== kind) {
        removeArtifactButton(button);
        button = null;
      }
      if (button) {
        if (!button.disabled) button.textContent = artifactText(ARTIFACT_OPEN_KEY, 'Открыть артефакт');
        continue;
      }
      var created = createArtifactButton(tab, kind);
      if (created) {
        try {
          tab.appendChild(created);
        } catch (e) {}
      }
    }
  }
  function scheduleArtifacts() {
    if (artifacts.timer !== null) return;
    artifacts.timer = setTimeout(function () {
      try {
        syncArtifacts();
      } catch (e) {}
    }, 0);
  }
  function watchArtifacts() {
    if (artifacts.observer || typeof MutationObserver !== 'function' || !document.documentElement) return;
    try {
      artifacts.observer = new MutationObserver(function () {
        scheduleArtifacts();
      });
      artifacts.observer.observe(document.documentElement, { subtree: true, childList: true, attributes: true });
    } catch (e) {}
  }

  window.ZcodeShim = {
    configure: function (next) {
      if (next && typeof next.bypass === 'boolean') cfg.bypass = next.bypass;
      if (next && typeof next.blockTelemetry === 'boolean') cfg.blockTelemetry = next.blockTelemetry;
      if (next && typeof next.allChats === 'boolean') cfg.allChats = next.allChats;
      if (next && typeof next.openArtifacts === 'boolean') cfg.openArtifacts = next.openArtifacts;
      if (next && typeof next.chatRefs === 'boolean') cfg.chatRefs = next.chatRefs;
      // Артефакты: наблюдатель вкладок ставится один раз, настройка сразу ставит или снимает кнопки.
      try { watchArtifacts(); } catch (e) {}
      try { syncArtifacts(); } catch (e) {}
      // Страница готова: ссылки на чанки уже в документе.
      try { loadStrings(); } catch (e) {}
      // Значки — из главного модуля страницы; их сбой оставляет приложению запасной набор.
      try { loadIcons(); } catch (e) {}
      if (!restore.decided) {
        restore.decided = true;
        scheduleRemember();
        if (!openPending && next && next.reopen === true) startRestore();
      }
      // Производительность — после восстановления: сбой в её слушателях не должен мешать остальному.
      try { applyPerformance(next); } catch (e) {}
      // Автопрокрутка имён — настройкой и передним планом: смена скорости идёт и уже запущенным строкам.
      try { applyScroll(next); } catch (e) {}
      // Автоодобрение: настройки и список проектов; смена настройки прерывает начатое.
      try { applyAutoApprove(next); } catch (e) {}
      // Отсылки к чатам: включение ставит наблюдателя и запускает разбор, выключение снимает всё.
      try { applyRefs(); } catch (e) {}
      // Стиль страницы — для списков приложения: наблюдатель темы и первый отчёт; их сбой оставляет списки в теме приложения.
      try { watchStyle(); } catch (e) {}
      try { reportStyle(); } catch (e) {}
      // Опрос индекса — последним: он опирается на готовую страницу и не должен мешать настройке шима.
      try { startIndexPoll(); } catch (e) {}
      return cfg.bypass;
    },
    open: function (request) {
      // Запрос из уведомления важнее восстановления: он и решает, какой чат открыть.
      restore.decided = true;
      // Пользователь идёт в чат: показанный деревом вопрос он увидит сам, и индекс его не повторит.
      try { acknowledgeOpen(request); } catch (e) {}
      if (restore.timer !== null) cancelRestore();
      // Новый запрос заменяет предыдущий: иначе оба дождутся списка и откроют разные чаты.
      if (openPending) stopOpen();
      // Открытый чат запрошен повторно: возврат к списку перезагружал бы его.
      if (isCurrentChat(request)) {
        // Ждущий запрос прямого переключения снят: иначе по истечении его окна страница ушла бы к другому чату.
        stopOpen();
        send({ m: 'diag', k: 'open_same' });
        return true;
      }
      // Со страницы чата нужный чат открывается сразу, без списка; не вышло — прежний путь.
      if (openDirect(request)) {
        // Первое действие пользователя отменяет и запасный путь после тихого отказа вендора.
        window.addEventListener('pointerdown', cancelOpen, true);
        window.addEventListener('keydown', cancelOpen, true);
        return true;
      }
      // Прежний запрос мог остаться в окне слежения прямого переключения: новый запрос заменяет и его.
      stopOpen();
      return openByRows(request);
    },
    backHome: function () {
      // Открытый чат: «Назад» ведёт в список той же кнопкой, что и в шапке страницы, — первым ребёнком
      // section с данными страницы. Сбой шима не уходит в приложение: оно просто сворачивается.
      try {
        // «Назад» — первое действие пользователя: ждущий запрос (ожидание строки или окно слежения) отменяется, как
        // от касания. Нажатие кнопки синтетическое — событий pointerdown и keydown страница не получает.
        if (openPending || directTimer !== null) cancelOpen();
        if (!pressHome()) return false;
        send({ m: 'diag', k: 'back_home' });
        return true;
      } catch (e) {
        return false;
      }
    },
    // Список слежения — избранное, недавние и текущий чаты приложения: по нему сверяются названия с деревом задач
    // и индексом.
    watchChats: function (list) {
      var next = [];
      if (Array.isArray(list)) {
        for (var i = 0; i < list.length && next.length < MAX_WATCHED; i++) {
          var item = list[i];
          if (!item || typeof item !== 'object') continue;
          var key = typeof item.key === 'string' ? item.key : '';
          var title = typeof item.title === 'string' ? normTitle(item.title) : '';
          // Нечитаемая запись пропускается и места в списке не занимает.
          if (!key && !title) continue;
          var decoded = key;
          try { decoded = decodeURIComponent(key); } catch (e) {}
          var project = storedProject(item.project);
          next.push({ key: key, title: title, id: typeof item.id === 'string' ? item.id : '', project: project, decoded: decoded });
        }
      }
      watched = next;
      // Новый список сверяется заново: приложение присылает его после изменения своих записей, и запись с
      // прежним названием, пришедшая позже отчёта (избранное прочитано после него), не должна глохнуть по
      // прежней паре «ключ, название». Повторов нет: у сведённой записи название и идентификатор уже те же.
      titleSent = Object.create(null);
      // Сверка идёт сразу — деревом и индексом: иначе первое сообщение ждало бы следующего шага опроса.
      try { syncTitles(findTree(), findIndex()); } catch (e) {}
    }
  };
  send({ m: 'diag', k: 'shim_installed' });
})();
"""

    /**
     * Скрипт таблиц для шима: заголовки ввода и префиксы текста уведомления — из ресурсов приложения. Шим читает
     * их из `window.ZcodeShimTables`; в его собственном тексте переводов страницы нет. Ставится перед шимом.
     */
    fun tablesScript(inputTitles: List<String>, prefixes: List<String>): String {
        val tables = JSONObject()
            .put("input", JSONArray(inputTitles))
            .put("prefixes", JSONArray(prefixes))
        return "window.ZcodeShimTables = " + tables + ";"
    }

    /**
     * Шим вместе с таблицами: в документ уходит одним скриптом — у вставки на старте документа один скрипт,
     * и таблицы должны выполниться раньше шима.
     */
    fun withTables(inputTitles: List<String>, prefixes: List<String>): String =
        tablesScript(inputTitles, prefixes) + "\n" + SCRIPT
}
