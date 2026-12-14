package ru.obutrimov.zcodeagent.contract

/**
 * JS-шим страницы вендора (бандлы 4.0.0 и 4.2.0): подменяет window.Notification, обходит проверку фокуса,
 * оборачивает WebSocket, помнит и восстанавливает последний активный чат.
 *
 * Тип уведомления шим узнаёт по таблице переводов самой страницы — экспорту чанка IntlProvider-*.js:
 * заголовок сообщения даёт id, по нему нативная сторона выбирает тип на любой локали. Встроенные списки
 * заголовков и префиксов остаются запасным путём, пока таблица не загружена или не нашлась.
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
 * Статус соединения для уведомления сессии: на каждом шаге опроса шим смотрит на оболочку страницы — нарисован ли
 * список или чат и нет ли плашки переподключения — и сообщает приложению об изменении (сообщение link). На широком
 * окне, где вендор рисует настольную раскладку без оболочки, соединение решает только плашка.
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

    /** Скрипт шима; вставляется на старте документа в origin вендора. Текст дословный, без отступов. */
    val SCRIPT: String = """
(function () {
  'use strict';
  if (window.ZcodeShim) return;
  var cfg = { bypass: false, staticStatusText: false, noBlur: false, allChats: false };
  var ROW = '[data-task-item-key]';
  var TITLE = '[data-task-title-copy="original"]';
  var BADGE = '[data-task-interaction-badge]';
  var ACTIVE = 'data-mobile-active-task';
  var MOBILE_CHAT = '[data-mobile-page="chat"]';
  var HOME_ICON = '.lucide-arrow-left';
  var INDEX_POLL_MS = 1000;
  var SHELL_PAGE = '[data-mobile-page]';
  var RECONNECT_NOTICE = '[data-web-remote-control-reconnect-notice]';
  var MOBILE_QUERY = '(max-width: 767px)';
  var LINK_SKIP_SCANS = 5;
  var SEEN_KEY = 'zcodeAgent:seenInteractions:v1';
  var PANE = '[data-session-pane-root]';
  var GUARD_CALLER = 'showTaskNotification';
  var PREFIXES = ['任务：', 'Task: ', 'タスク: ', 'Задача: ', '작업: '];
  var INPUT_TITLES = ['需要你的回复', 'Your response is needed', '回答が必要です', 'Требуется ваш ответ', '응답이 필요합니다', '需要你的确认', 'Your confirmation is needed', '確認が必要です', 'Требуется ваше подтверждение', '확인이 필요합니다', '计划等待确认', 'Plan awaiting approval', 'プランの承認待ち', 'План ожидает одобрения', '계획 승인 대기 중'];
  var TITLE_KEYS = ['notification.completed', 'notification.error', 'notification.inputRequired', 'notification.permissionRequired', 'notification.planApprovalRequired', 'plugin.discovery.confirmTitle', 'offPeak.notify.completed.title', 'offPeak.notify.failed.title'];
  var INPUT_KEYS = ['notification.inputRequired', 'notification.permissionRequired', 'notification.planApprovalRequired'];
  var CHUNK_MARK = '/IntlProvider-';
  var strings = { state: 'idle', keyByTitle: null, table: null, prefixes: PREFIXES.slice(), missing: false };
  function send(message) {
    var bridge = window.ZcodeNative;
    if (bridge && typeof bridge.postMessage === 'function') bridge.postMessage(JSON.stringify(message));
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
  function isActive(row) {
    return !!row && row.getAttribute(ACTIVE) === 'true';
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
  // 1 — чат, вызвавший событие, открыт; 0 — не открыт; -1 — неизвестно.
  function originOpen(taskTitle, needsInput) {
    if (taskTitle) {
      var row = rowByTitle(taskTitle);
      return row ? (isActive(row) ? 1 : 0) : -1;
    }
    if (needsInput) {
      var badged = document.querySelectorAll(ROW + ' ' + BADGE);
      var openCount = 0;
      for (var i = 0; i < badged.length; i++) {
        if (isActive(badged[i].closest(ROW))) openCount++;
      }
      if (badged.length === 1 && openCount === 1) return 1;
      if (badged.length >= 1 && openCount === 0) return 0;
    }
    return -1;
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
  var ICON_NAMES = ['smartphone', 'message-circle-question-mark', 'shield-question-mark', 'clock-alert'];
  // Значки отдельных чанков: страницу собирают с ними в ссылках modulepreload — как с чанком таблицы переводов.
  var CHUNK_ICONS = ['loader-circle', 'triangle-alert'];
  var COLOR_ROLES = { success: 'text-success', destructive: 'text-destructive', warning: 'text-warning', unread: 'bg-icon-blue' };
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
  function Notification(title, options) {
    var opts = options || {};
    var text = title === undefined ? '' : String(title);
    var body = opts.body === undefined ? '' : String(opts.body);
    var tag = opts.tag === undefined ? '' : String(opts.tag);
    var id = idOf(text);
    var taskTitle = cutTask(taskTitleOf(body));
    var open =
      questionOpen !== null
        ? questionOpen
        : originOpen(taskTitle, INPUT_TITLES.indexOf(text) >= 0 || INPUT_KEYS.indexOf(id) >= 0);
    this.title = text;
    this.body = body;
    this.tag = tag;
    this.onclick = null;
    // Мост вызывается последним: сначала объект уведомления приводится к виду настоящего.
    send({ m: 'notify', id: id, title: text, body: body, tag: tag, task: taskTitle, open: open });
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
  var NativeWebSocket = window.WebSocket;
  if (NativeWebSocket) {
    var WrappedWebSocket = function (url, protocols) {
      var socket = protocols === undefined ? new NativeWebSocket(url) : new NativeWebSocket(url, protocols);
      try {
        socket.addEventListener('open', function () { send({ m: 'ws', state: 'open' }); });
        socket.addEventListener('close', function () { send({ m: 'ws', state: 'close' }); });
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
  // Уведомления о вопросах во всех чатах. Страница строит их только для чата, открытого на экране; остальные
  // шим находит в индексе сессий — состоянии React-компонента проекта. Индекс ищут по форме, а не по месту в дереве.
  var index = { timer: null, scans: 0, found: false, ever: false, seen: null, titles: {} };
  var link = { sent: undefined };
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
  // Открытый чат — панель с идентификатором сессии; черновик нового чата сессией индекса не является.
  function openChatId() {
    var pane = document.querySelector(PANE);
    var id = pane ? String(pane.getAttribute('data-session-id') || '') : '';
    return id === 'draft' ? '' : id;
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
  // пространства) или 'tree' (дерево задач): зовёт счётчики <source>_notify и <source>_no_text.
  function showQuestion(name, titleKey, tag, source) {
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
    try {
      new Notification(title, { body: typeof body === 'string' ? body : '', tag: tag });
    } finally {
      questionOpen = null;
    }
  }
  function notifyChat(session, pending) {
    var id = String(session.sessionId);
    showQuestion(cutTask(String(session.title || '')), interactionKey(pending), id + ':' + pending.interactionId, 'index');
  }
  // Числа уведомления сессии — по дереву задач страницы: в нём чаты всех проектов и «Задачи» вне проектов, какое бы
  // рабочее пространство ни открыто. Активные — чаты в работе и в фоне без вопроса; требует внимания — ждущие
  // ответа, упавшие и непросмотренные завершения. Состояние чата считает тот же читатель, что список активных
  // чатов (treeKind), с теми же фильтрами (taskCounted): чат в двух состояниях считается один раз. Непросмотренное
  // завершение — отметка компьютера (unreadAt) у задачи дерева, своей записи приложение не держит.
  // Ошибка требует внимания, пока отметку приложения не снимут открытием чата на телефоне или новым запуском чата:
  // чтение чата на компьютере её не снимает, как значок ошибки в списке компьютера. Открытые ошибки шим помнит
  // в localStorage по идентификатору сессии — переживают перезагрузку страницы.
  var track = { errors: null, pending: null, sent: '', statusSent: undefined, treeSent: false };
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
  // Чат в работе или требующий внимания — одно состояние на чат, важное раньше: ошибка, ожидание подтверждения
  // (разрешение или установка плагина), ожидание ответа (включая одобрение плана), отложенный вопрос, работа,
  // непросмотренное завершение. Проверка хуков — не вопрос пользователю, как в уведомлениях.
  var STATUS_RANK = { error: 0, permission: 1, input: 2, snoozed: 3, running: 4, unread: 5 };
  // Мост принимает сообщение до 4096 символов: список с длинными названиями обрезается с конца.
  var MAX_STATUS_ITEMS = 24;
  var MAX_STATUS_TITLE = 80;
  var MAX_STATUS_LENGTH = 3600;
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
          'tree'
        );
      } catch (e) {}
    }
    if (changed) savePending();
  }
  function trackStatuses(tree, state) {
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
      var item = { id: id, title: Array.from(title).slice(0, MAX_STATUS_TITLE).join(''), code: kind };
      // Имя проекта — когда дерево его знает; чат вне проектов несёт пустое имя.
      var project = projectName(tree, task);
      if (project !== null) item.project = project;
      // Активен только фоновой работой — ход окончен.
      if (kind === 'running' && !treeRunning(task)) item.bg = 1;
      item.fresh = kind === 'unread' ? task.unreadAt : (task[ACTIVITY] && task[ACTIVITY].lastActivityAt) || task.updatedAt || 0;
      items.push(item);
    }
    // Сортировка устойчива: важное раньше, внутри одного состояния — свежие раньше, затем порядок дерева.
    items.sort(function (a, b) {
      return STATUS_RANK[a.code] - STATUS_RANK[b.code] || b.fresh - a.fresh;
    });
    for (var f = 0; f < items.length; f++) delete items[f].fresh;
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
  // Соединение страницы видно по её оболочке: нарисован список или чат и нет плашки переподключения. Первые шаги опроса
  // страница ещё грузится: соединение неизвестно, а не потеряно.
  function trackLink() {
    if (index.scans <= LINK_SKIP_SCANS) return;
    var on = !document.querySelector(RECONNECT_NOTICE) && !(shellExpected() && !document.querySelector(SHELL_PAGE));
    if (on === link.sent) return;
    link.sent = on;
    send({ m: 'link', on: on ? 1 : 0 });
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

  // Шире границы мобильной раскладки вендора (альбомная ориентация, планшет) оболочки нет: там соединение видно только
  // по плашке переподключения. Родной matchMedia — минуя обёртку производительности, она не мешает странице.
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
  function scanIndex() {
    var state = null;
    // Сбой поиска не должен уходить в интервал: следующий шаг пройдёт заново.
    try { state = findIndex(); } catch (e) {}
    // Дерево задач — один поиск на шаг: имя проекта читают список активных, сообщение чата и сверка названий.
    try { page.tree = findTree(); } catch (e) {}
    index.scans++;
    try { trackLink(); } catch (e) {}
    try { trackFailure(); } catch (e) {}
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
    try { trackStatuses(page.tree, state); } catch (e) {}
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
    var value = chat.session && ref && (ref.key || ref.title) ? JSON.stringify([ref.key || '', cutTask(ref.title), project]) : '';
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
  function openDirect(request) {
    if (!request || !document.querySelector(MOBILE_CHAT)) return false;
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
  window.ZcodeShim = {
    configure: function (next) {
      if (next && typeof next.bypass === 'boolean') cfg.bypass = next.bypass;
      if (next && typeof next.allChats === 'boolean') cfg.allChats = next.allChats;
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
}
