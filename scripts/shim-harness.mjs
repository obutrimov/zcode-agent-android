// Поведенческая проверка шима страницы без устройства: текст ZcodeShim.SCRIPT выполняется в заглушке DOM.
// Запуск: node scripts/shim-harness.mjs [подстрока имени] [--parallel [N]] [--timing] — без аргумента идут все
// сценарии; --parallel — полный прогон долями в отдельных процессах (аргументы описаны перед прогоном).
// Первое несовпадение печатает имя сценария и завершает процесс с кодом 1.
import { spawn } from 'node:child_process';
import { existsSync, mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';

const SHIM_SOURCE = join(
  dirname(fileURLToPath(import.meta.url)),
  '..',
  'app/src/main/java/ru/obutrimov/zcodeagent/contract/ZcodeShim.kt',
);
const SCRIPT_START = 'val SCRIPT: String = """';
const LAST_KEY = 'zcodeAgent:lastChat:v1';
// Чат, открытый в момент закрытия приложения: его открывает настройка запуска.
const OPEN_KEY = 'zcodeAgent:openChat:v1';
// Черновик нового чата: ключ проекта mobile:test/local/proj-main в хранилище вендора.
const DRAFT_PROJECT_KEY = 'zcode-v4-composer-project-drafts:v1:' + JSON.stringify(['mobile:test', 'local', 'proj-main']);
const ROW_QUERY = 'data-task-item-key';
// Блок проекта в списке страницы: обёртка строк с именем проекта — запасной путь шима без дерева задач.
const PROJECT_QUERY = 'data-project-name';
const TITLE_QUERY = 'data-task-title-copy';
// Бегущая строка названия в списке страницы: рамка длинных названий и атрибут её дорожки (пункт 7.29).
const MARQUEE_QUERY = '.task-title-marquee';
const SCROLL_TRACK_ATTR = 'data-task-title-marquee-track';
const BADGE_QUERY = 'data-task-interaction-badge';
// Кнопка «Показать ещё» в списке чатов и раздел закреплённых, где она сворачивает список обратно.
const MORE_QUERY = 'data-task-list-show-more';
const PINNED_QUERY = 'project-pinned-tasks';
// Вкладка артефакта side view: контейнер вендора и кнопка, которую ставит шим (пункты 7.51–7.52).
const ARTIFACT_QUERY = '[data-workflow-artifact-id]';
const ARTIFACT_BUTTON_ATTR = 'data-zcode-artifact-open';
const ARTIFACT_OPEN_KEY = 'chat.toolCall.workflow.run.artifacts.open';
const ARTIFACT_LOADING_KEY = 'chat.toolCall.workflow.run.artifacts.loading';
const ARTIFACT_MAX_BYTES = 52428800;
// Период шага ожидания открытия: в окружении с manualOpen интервал не идёт по времени, его вызывает сценарий.
const OPEN_POLL_MS = 500;
// Период шага слежения прямого переключения: в окружении с manualDirect интервал не идёт по времени, его вызывает
// сценарий.
const DIRECT_WATCH_MS = 300;
const ACTIVE_ATTR = 'data-mobile-active-task';
const PRELOAD_QUERY = 'modulepreload';
const PANE_QUERY = '[data-session-pane-root]';
const RECONNECT_QUERY = '[data-web-remote-control-reconnect-notice]';
// Период опроса индекса сессий: интервал с ним не идёт по времени, его шаг вызывает сценарий.
const INDEX_POLL_MS = 1000;
const SEEN_KEY = 'zcodeAgent:seenInteractions:v1';
// Запись непросмотренных завершений прежнего подсчёта чисел уведомления (шим её удаляет) и запись открытых ошибок.
const UNSEEN_KEY = 'zcodeAgent:unseenDone:v1';
const ERROR_KEY = 'zcodeAgent:errorRead:v1';
// Вопросы чатов вне открытого рабочего пространства, о которых шим уже уведомил по дереву задач.
const PENDING_KEY = 'zcodeAgent:seenPending:v1';
// Завершения и ошибки чатов вне открытого рабочего пространства, о которых шим уже уведомил по дереву задач.
const DONE_KEY = 'zcodeAgent:seenDone:v1';
const FIBER_PREFIX = '__reactFiber$';
// Лимит один на весь прогон, а не на сценарий: полный набор идёт около двух минут, самый долгий сценарий — около
// шести секунд.
const WATCHDOG_SECONDS = 240;
const LOAD_TIMEOUT_MS = 3000;
// Правила производительности шима и идентификатор его элемента style: заглушка знает их, чтобы найти стиль в документе.
const STATIC_TEXT_RULE =
  '.animated-gradient-text,.animated-gradient-text *,.animated-gradient-text *::before,.animated-gradient-text *::after{animation:none!important}';
const NO_BLUR_RULE = '*,*::before,*::after{-webkit-backdrop-filter:none!important;backdrop-filter:none!important}';
const STYLE_ID = 'zcode-agent-perf';
// Вычисленный стиль элемента без своего класса — как у текста страницы.
const DEFAULT_STYLE = { color: 'rgb(26, 26, 26)', backgroundColor: 'rgba(0, 0, 0, 0)' };

// Стиль страницы для заглушки: вычисленные значения переменных темы, какие читает проба шима (readStyle) —
// столбцы zai-dark и zai-light спецификации 7.22. Цвета — rgb() и rgba(): их принимает canvas заглушки.
const DARK_STYLE = {
  '--text-ui-base': '14px',
  '--text-ui-sm': '12px',
  '--color-foreground': 'rgb(245, 245, 245)',
  '--color-foreground-subtle': 'rgba(212, 212, 212, 0.6)',
  '--color-popover': 'rgb(43, 43, 43)',
};
const LIGHT_STYLE = {
  '--text-ui-base': '14px',
  '--text-ui-sm': '12px',
  '--color-foreground': 'rgb(23, 23, 23)',
  '--color-foreground-subtle': 'rgba(23, 23, 23, 0.7)',
  '--color-popover': 'rgb(255, 255, 255)',
};
// Сообщения style, какие шим собирает из этих тем: цвета — ARGB, размеры — пиксели шрифта страницы.
const DARK_SENT = { m: 'style', base: 14, small: 12, text: '#FFF5F5F5', muted: '#99D4D4D4', surface: '#FF2B2B2B' };
const LIGHT_SENT = { m: 'style', base: 14, small: 12, text: '#FF171717', muted: '#B3171717', surface: '#FFFFFFFF' };
// Стиль элемента, заданный переменной («var(--text-ui-base)»), — вычисленное значение из темы страницы; без
// темы и для прочих записей — как был. Объект живой, как в браузере: проба шима меняет свойства элемента и
// перечитывает тот же результат.
function themedStyle(node, theme, base) {
  if (!theme || !node || !node.style) return base;
  return Object.defineProperties({ ...base }, {
    fontSize: { get: () => themedValue(node.style.fontSize, theme, base.fontSize) },
    color: { get: () => themedValue(node.style.color, theme, base.color) },
  });
}
function themedValue(declared, theme, fallback) {
  const variable = /^var\(([\w-]+)\)$/.exec(declared || '');
  return variable && theme[variable[1]] !== undefined ? theme[variable[1]] : fallback;
}

let current = 'чтение шима';

function check(condition, message) {
  if (condition) return;
  console.error(`FAIL ${current}: ${message}`);
  process.exit(1);
}

const wait = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

async function waitFor(condition, timeoutMs) {
  const deadline = Date.now() + timeoutMs;
  while (!condition()) {
    if (Date.now() >= deadline) return false;
    await wait(25);
  }
  return true;
}

// Тексты ключей-заголовков и префикса задачи — из чанка IntlProvider бандла 4.2.0. База en-US уже влита в локали:
// поэтому в ru-RU текст plugin.discovery.confirmTitle остаётся английским.
const STRINGS = {
  'en-US': {
    'notification.completed': 'Task completed',
    'notification.error': 'Task error occurred',
    'notification.inputRequired': 'Your response is needed',
    'notification.permissionRequired': 'Your confirmation is needed',
    'notification.planApprovalRequired': 'Plan awaiting approval',
    'plugin.discovery.confirmTitle': 'Official plugin recommendation',
    'offPeak.notify.completed.title': 'Idle-time task finished',
    'offPeak.notify.failed.title': 'Idle-time task failed',
    'notification.taskWithTitle': 'Task: {title}',
    'notification.planApprovalBody': 'Review the plan to continue.',
    'chat.toolCall.workflow.run.artifacts.open': 'Open artifact',
    'chat.toolCall.workflow.run.artifacts.loading': 'Loading artifact…',
  },
  'ru-RU': {
    'notification.completed': 'Задача завершена',
    'notification.error': 'Ошибка в задаче',
    'notification.inputRequired': 'Требуется ваш ответ',
    'notification.permissionRequired': 'Требуется ваше подтверждение',
    'notification.planApprovalRequired': 'План ожидает одобрения',
    'plugin.discovery.confirmTitle': 'Official plugin recommendation',
    'offPeak.notify.completed.title': 'Задача на время простоя завершена',
    'offPeak.notify.failed.title': 'Ошибка задачи на время простоя',
    'notification.taskWithTitle': 'Задача: {title}',
    'notification.planApprovalBody': 'Просмотрите план, чтобы продолжить.',
    'chat.toolCall.workflow.run.artifacts.open': 'Открыть артефакт',
    'chat.toolCall.workflow.run.artifacts.loading': 'Загрузка артефакта…',
  },
  'tr-TR': {
    'notification.completed': 'Görev tamamlandı',
    'notification.error': 'Görev sırasında hata oluştu',
    'notification.inputRequired': 'Yanıtınız gerekiyor',
    'notification.permissionRequired': 'Onayınız gerekiyor',
    'notification.planApprovalRequired': 'Plan onay bekliyor',
    'plugin.discovery.confirmTitle': 'Resmî eklenti önerisi',
    'offPeak.notify.completed.title': 'Boş zaman görevi tamamlandı',
    'offPeak.notify.failed.title': 'Boş zaman görevi başarısız oldu',
    'notification.taskWithTitle': 'Görev: {title}',
    'notification.planApprovalBody': 'Devam etmek için planı gözden geçirin.',
    'chat.toolCall.workflow.run.artifacts.open': 'Artefaktı aç',
    'chat.toolCall.workflow.run.artifacts.loading': 'Artefakt yükleniyor…',
  },
  'es-ES': {
    'notification.completed': 'Tarea completada',
    'notification.error': 'Se produjo un error en la tarea',
    'notification.inputRequired': 'Se necesita tu respuesta',
    'notification.permissionRequired': 'Se necesita tu confirmación',
    'notification.planApprovalRequired': 'Plan pendiente de aprobación',
    'plugin.discovery.confirmTitle': 'Plugin oficial recomendado',
    'offPeak.notify.completed.title': 'Tarea en tiempo inactivo finalizada',
    'offPeak.notify.failed.title': 'Error en la tarea en tiempo inactivo',
    'notification.taskWithTitle': 'Tarea: {title}',
    'notification.planApprovalBody': 'Revisa el plan para continuar.',
    'chat.toolCall.workflow.run.artifacts.open': 'Abrir artefacto',
    'chat.toolCall.workflow.run.artifacts.loading': 'Cargando artefacto…',
  },
};

// Выдуманная локаль с одним текстом у двух ключей: обратное соответствие «текст → ключ» неоднозначно.
const CLASHING_LOCALE = {
  'notification.completed': 'Xx completed',
  'notification.error': 'Xx error',
  'notification.inputRequired': 'Xx input',
  'notification.permissionRequired': 'Xx pending',
  'notification.planApprovalRequired': 'Xx pending',
  'plugin.discovery.confirmTitle': 'Xx plugin',
  'offPeak.notify.completed.title': 'Xx idle done',
  'offPeak.notify.failed.title': 'Xx idle failed',
  'notification.taskWithTitle': 'Xx: {title}',
};

// Прочие экспорты чанка, как в бандле: плоский словарь en-US, служебный объект и функции.
// Имена экспортов минифицированы, поэтому таблицу ищут по форме, а не по имени.
const CHUNK_NOISE = [
  `export const a = ${JSON.stringify(STRINGS['en-US'])};`,
  'export const o = { defaultLocale: "en-US" };',
  'export function c() {}',
  'export function l() {}',
  'export function n() {}',
  'export function r() {}',
  'export function s() {}',
  'export function t() {}',
  'export function u() {}',
].join('\n');

const textOf = (locale, key) => STRINGS[locale][key];
const twoLocales = (messages) => JSON.stringify({ 'en-US': messages('en-US'), 'tr-TR': messages('tr-TR') });
const INPUT_ONLY = twoLocales((locale) => ({
  'notification.inputRequired': textOf(locale, 'notification.inputRequired'),
}));
const MESSAGE_PARTS = twoLocales((locale) => ({
  'notification.inputRequired': [textOf(locale, 'notification.inputRequired')],
  'notification.taskWithTitle': [textOf(locale, 'notification.taskWithTitle')],
}));

// Таблица без заголовка подтверждения в базовой локали: уведомлению такого вида нечем назваться.
const PARTIAL_EN_US = { ...STRINGS['en-US'] };
delete PARTIAL_EN_US['notification.permissionRequired'];
// Таблица без заголовков завершения и ошибки: уведомление по дереву строить нечем, остаётся счётчик.
const NO_DONE_EN_US = { ...STRINGS['en-US'] };
delete NO_DONE_EN_US['notification.completed'];
delete NO_DONE_EN_US['notification.error'];

// Таблица — экспорт i; вид missing в список не входит: ссылка на файл есть, самого файла нет.
const CHUNK_TABLES = {
  ready: `export const i = ${JSON.stringify(STRINGS)};`,
  partial: `export const i = ${JSON.stringify({ ...STRINGS, 'en-US': PARTIAL_EN_US })};`,
  noDone: `export const i = ${JSON.stringify({ ...STRINGS, 'en-US': NO_DONE_EN_US })};`,
  ambiguous: `export const i = ${JSON.stringify({ ...STRINGS, 'xx-XX': CLASHING_LOCALE })};`,
  // Обёртка: локали лежат на уровень глубже, чем ожидает поиск по форме.
  shape: `export const i = { defaultLocale: "en-US", messages: ${JSON.stringify(STRINGS)} };`,
  // Приманка отличается от таблицы ровно одним условием формы: массив, одна локаль, нет taskWithTitle, не строки.
  decoys: [
    `export const b = [${JSON.stringify(STRINGS['en-US'])}, ${JSON.stringify(STRINGS['tr-TR'])}];`,
    `export const d = ${JSON.stringify({ 'en-US': STRINGS['en-US'] })};`,
    `export const e = ${INPUT_ONLY};`,
    `export const j = ${MESSAGE_PARTS};`,
  ].join('\n'),
};
const CHUNK_NAME = 'IntlProvider-Q7Xb2Kd9.js';
// Первый чанк страницы вендора: настоящего кода в двойнике нет, таблицы тем более.
const HELPER_NAME = 'chunk-Bj-mKKzh.js';
const HELPER_SOURCE = 'export function s(value) { return value; }\n';
let chunkRoot = null;

/** Каталог фиктивных чанков: создаётся при первом обращении. */
function ensureChunkRoot() {
  if (!chunkRoot) {
    // Без package.json с type=module Node разбирает .js этого каталога как CommonJS, и экспорты становятся ошибкой.
    chunkRoot = mkdtempSync(join(tmpdir(), 'zcode-shim-harness-'));
    writeFileSync(join(chunkRoot, 'package.json'), '{"type":"module"}');
    process.on('exit', () => rmSync(chunkRoot, { recursive: true, force: true }));
  }
  return chunkRoot;
}

function preloadLink(href) {
  return {
    rel: PRELOAD_QUERY,
    href,
    getAttribute: (name) => (name === 'href' ? href : name === 'rel' ? PRELOAD_QUERY : null),
  };
}

/** Ссылки modulepreload со страницы вендора: первым идёт чужой чанк, таблицу узнают по имени IntlProvider-<hash>.js. */
function preloadLinks(chunk) {
  const assets = join(ensureChunkRoot(), chunk, 'assets');
  mkdirSync(assets, { recursive: true });
  const sources = new Map([
    [join(assets, HELPER_NAME), HELPER_SOURCE],
    [join(assets, CHUNK_NAME), CHUNK_TABLES[chunk] && `${CHUNK_NOISE}\n${CHUNK_TABLES[chunk]}\n`],
  ]);
  for (const [path, source] of sources) {
    if (source && !existsSync(path)) writeFileSync(path, source);
  }
  return [...sources.keys()].map((path) => preloadLink(pathToFileURL(path).href));
}

// Договор о сообщении значка: с ним харнесс сверяет то, что шим отправляет за готовый значок, и его же читает
// юнит-тест моста (BridgeProtocolTest) — обе стороны сверяются с одним файлом. Контур smartphone в нём из бандла
// вендора: узлы одинаковые в 4.0.0 и 4.2.0.
const ICON_MESSAGES = JSON.parse(
  readFileSync(
    join(dirname(fileURLToPath(import.meta.url)), '..', 'app/src/test/resources/icon-messages.json'),
    'utf8',
  ),
);

// Таблицы заголовков для шима — из того же файла ресурсов, откуда их читает приложение: заголовки ввода и
// префиксы текста десяти локалей. В документ нативная сторона ставит их перед шимом (window.ZcodeShimTables).
const SHIM_TABLES = shimTablesOf(
  readFileSync(
    join(
      dirname(fileURLToPath(import.meta.url)),
      '..',
      'app/src/main/res/values/vendor_notification.xml',
    ),
    'utf8',
  ),
);
function shimTablesOf(xml) {
  const items = (name) => {
    const block = xml.match(new RegExp(`<string-array name="${name}"[^>]*>([\\s\\S]*?)</string-array>`));
    if (!block) throw new Error(`в файле ресурсов нет массива ${name}`);
    // Как платформа: текст элемента в кавычках берётся без кавычек.
    return [...block[1].matchAll(/<item>(.*?)<\/item>/g)].map(([, raw]) =>
      raw.startsWith('"') && raw.endsWith('"') ? raw.slice(1, -1) : raw,
    );
  };
  return { input: items('vendor_titles_needs_input'), prefixes: items('vendor_body_prefixes') };
}
// Контуры значка из бандлов вендора — те же данные, что в образце icon-messages.json: с ним сверяется отправка шима.
const BUNDLE_ICON_NODES = {
  'message-circle-question-mark': [
    ['path', { d: 'M2.992 16.342a2 2 0 0 1 .094 1.167l-1.065 3.29a1 1 0 0 0 1.236 1.168l3.413-.998a2 2 0 0 1 1.099.092 10 10 0 1 0-4.777-4.719', key: '1sd12s' }],
    ['path', { d: 'M9.09 9a3 3 0 0 1 5.83 1c0 2-3 3-3 3', key: '1u773s' }],
    ['path', { d: 'M12 17h.01', key: 'p32p05' }],
  ],
  'shield-question-mark': [
    ['path', { d: 'M20 13c0 5-3.5 7.5-7.66 8.95a1 1 0 0 1-.67-.01C7.5 20.5 4 18 4 13V6a1 1 0 0 1 1-1c2 0 4.5-1.2 6.24-2.72a1.17 1.17 0 0 1 1.52 0C14.51 3.81 17 5 19 5a1 1 0 0 1 1 1z', key: 'oel41y' }],
    ['path', { d: 'M9.1 9a3 3 0 0 1 5.82 1c0 2-3 3-3 3', key: 'mhlwft' }],
    ['path', { d: 'M12 17h.01', key: 'p32p05' }],
  ],
  'clock-alert': [
    ['path', { d: 'M12 6v6l4 2', key: 'mmk7yg' }],
    ['path', { d: 'M20 12v5', key: '12wsvk' }],
    ['path', { d: 'M20 21h.01', key: '1p6o6n' }],
    ['path', { d: 'M21.25 8.2A10 10 0 1 0 16 21.16', key: '17fp9f' }],
  ],
  hourglass: [
    ['path', { d: 'M5 22h14', key: 'ehvnwv' }],
    ['path', { d: 'M5 2h14', key: 'pdyrp9' }],
    ['path', { d: 'M17 22v-4.172a2 2 0 0 0-.586-1.414L12 12l-4.414 4.414A2 2 0 0 0 7 17.828V22', key: '1d314k' }],
    ['path', { d: 'M7 2v4.172a2 2 0 0 0 .586 1.414L12 12l4.414-4.414A2 2 0 0 0 17 6.172V2', key: '1vvvr6' }],
  ],
  pin: [
    ['path', { d: 'M12 17v5', key: 'pin01' }],
    ['path', { d: 'M9 10.76a2 2 0 0 1-1.11 1.79l-1.78.9A2 2 0 0 0 5 15.24V16a1 1 0 0 0 1 1h12a1 1 0 0 0 1-1v-.76a2 2 0 0 0-1.11-1.79l-1.78-.9A2 2 0 0 1 15 10.76V7a1 1 0 0 1 1-1 2 2 0 0 0 0-4H8a2 2 0 0 0 0 4 1 1 0 0 1 1 1z', key: 'pin02' }],
  ],
  'loader-circle': [['path', { d: 'M21 12a9 9 0 1 1-6.219-8.56', key: '13zald' }]],
  'triangle-alert': [
    ['path', { d: 'm21.73 18-8-14a2 2 0 0 0-3.48 0l-8 14A2 2 0 0 0 4 21h16a2 2 0 0 0 1.73-3', key: 'wmoenq' }],
    ['path', { d: 'M12 9v4', key: 'juzpu7' }],
    ['path', { d: 'M12 17h.01', key: 'p32p05' }],
  ],
};
const PHONE_NODES = ICON_MESSAGES.find((message) => message.nodes).nodes;
// Двойник фабрики вендора (createLucideIcon): forwardRef-компонент с displayName, render строит элемент с iconNode.
const LUCIDE_FACTORY = `
function icon(name, iconNode) {
  const Component = { render(props, ref) { return { props: { ref, iconNode, className: props.className || '' } }; } };
  Component.displayName = name;
  return Component;
}
`;
// Главный модуль страницы в двойнике: ready несёт все значки главного модуля и приманку, noHourglass — те же
// значки без песочных часов; прочие виды — по одному изъяну; failed — ссылки на модуль есть, файла нет.
const mainReadySource = (withHourglass) => `${LUCIDE_FACTORY}
globalThis.__zcodeMainLoads += 1;
export const helper = 's';
export const Shape = icon('SmartphoneOutline', [['path', { d: 'M3 3h18v18H3z', key: 'decoy' }]]);
export const Phone = icon('Smartphone', ${JSON.stringify(PHONE_NODES)});
export const Question = icon('MessageCircleQuestionMark', ${JSON.stringify(BUNDLE_ICON_NODES['message-circle-question-mark'])});
export const Shield = icon('ShieldQuestionMark', ${JSON.stringify(BUNDLE_ICON_NODES['shield-question-mark'])});
export const Clock = icon('ClockAlert', ${JSON.stringify(BUNDLE_ICON_NODES['clock-alert'])});
${withHourglass ? `export const Hourglass = icon('Hourglass', ${JSON.stringify(BUNDLE_ICON_NODES.hourglass)});` : ''}
export const Pin = icon('Pin', ${JSON.stringify(BUNDLE_ICON_NODES.pin)});
export const none = null;
`;
const MAIN_SOURCES = {
  ready: mainReadySource(true),
  noHourglass: mainReadySource(false),
  decoy: `${LUCIDE_FACTORY}
globalThis.__zcodeMainLoads += 1;
export const Shape = icon('SmartphoneOutline', [['path', { d: 'M3 3h18v18H3z', key: 'decoy' }]]);
export const Base = icon('Icon', [['path', { d: 'M2 2h20v20H2z', key: 'base' }]]);
`,
  invalid: `${LUCIDE_FACTORY}
globalThis.__zcodeMainLoads += 1;
export const Phone = icon('Smartphone', [['path', 'M12 18h.01']]);
`,
  broken: `${LUCIDE_FACTORY}
globalThis.__zcodeMainLoads += 1;
export const Phone = { displayName: 'Smartphone', render() { throw new Error('значок сломан'); } };
`,
  failed: null,
};

// Чанк значка в двойнике — как у вендора: узлы и компонент в одном модуле, фабрика — отдельным чанком.
const ICON_CHUNK_NAMES = ['loader-circle', 'triangle-alert'];
const FACTORY_CHUNK = 'createLucideIcon-Test0001.js';
// Фабрика вендора называет компонент именем значка в PascalCase: двойник делает то же.
const pascalName = (name) => name.split('-').map((part) => part[0].toUpperCase() + part.slice(1)).join('');
const iconChunkSource = (name) =>
  `import{t as e}from"./${FACTORY_CHUNK}";var t=${JSON.stringify(BUNDLE_ICON_NODES[name])},n=e(\`${pascalName(name)}\`,t);export{t as n,n as t};\n`;

/** Тег главного модуля страницы нужного вида: файл модуля свой на вызов — модуль вычисляется один раз на процесс.
 * chunks — рядом с модулем лежат чанки двух значков; их ссылки modulepreload возвращаются в chunks; 'wrapped' — у каждого чанка есть обёртка, и её ссылка в документе первой.
 */
function mainScript(kind, name = 'index-AbCd1234.js', { chunks = false } = {}) {
  const assets = join(mkdtempSync(join(ensureChunkRoot(), 'main-')), 'assets');
  mkdirSync(assets, { recursive: true });
  const file = join(assets, name);
  if (MAIN_SOURCES[kind] && !existsSync(file)) writeFileSync(file, MAIN_SOURCES[kind]);
  globalThis.__zcodeMainLoads = 0;
  const script = { src: pathToFileURL(file).href, chunks: [] };
  if (!chunks) return script;
  const files = new Map([[join(assets, FACTORY_CHUNK), `${LUCIDE_FACTORY}export { icon as t };\n`]]);
  const links = [];
  ICON_CHUNK_NAMES.forEach((icon, at) => {
    const definition = join(assets, `${icon}-Test000${at + 2}.js`);
    files.set(definition, iconChunkSource(icon));
    if (chunks === 'wrapped') {
      // Обёртка над чанком значка: в документе её ссылка первой, значок отдают оба файла.
      const wrapper = join(assets, `${icon}-Wrap000${at + 2}.js`);
      files.set(wrapper, `export * from './${icon}-Test000${at + 2}.js';\n`);
      links.push(wrapper);
    }
    links.push(definition);
  });
  for (const [path, source] of files) writeFileSync(path, source);
  script.chunks = links.map((path) => preloadLink(pathToFileURL(path).href));
  return script;
}

/** Страница со всеми восемью значками: главный модуль и ссылки modulepreload на два чанка значков. */
function iconPage(env) {
  const main = mainScript('ready', 'index-AbCd1234.js', { chunks: true });
  env.mainScripts.push(main);
  env.preloads.push(...main.chunks);
}

/** Сырая строка Kotlin между открывающими и закрывающими тройными кавычками — без обработки, как её видит WebView. */
function extractShim(source) {
  const start = source.indexOf(SCRIPT_START);
  if (start < 0) throw new Error(`нет строки "${SCRIPT_START}"`);
  const from = start + SCRIPT_START.length;
  const end = source.indexOf('"""', from);
  if (end < 0) throw new Error('нет закрывающих тройных кавычек');
  return source.slice(from, end);
}

/**
 * Заглушка страницы: список чатов, localStorage, WebSocket и настоящая видимость документа.
 * chunk — вид фиктивного чанка таблицы переводов (ключ CHUNK_TABLES либо missing).
 * Без него ссылки modulepreload на странице нет. bare — без Element, matchMedia и готового документа:
 * шим должен пропустить хуки производительности молча. manualOpen — шаг ожидания открытия чата не идёт по
 * времени: его вызывает сценарий (env.openStep). manualDirect — шаг слежения прямого переключения не идёт по
 * времени: его вызывает сценарий (env.directStep).
 */
function makeEnv(shim, chunk, options = {}) {
  const bare = options.bare === true;
  const env = {
    sent: [],
    clicks: [],
    // Нажатые строки целиком: у двух чатов может быть одно название.
    clicked: [],
    // Хранилище можно разделить с другим окружением: так проверяют память страницы после её перезагрузки.
    store: options.store || {},
    rows: [],
    writes: 0,
    // Ключи, которые шим писал или удалял в localStorage: проверка, что чужие записи (например, черновик) не тронуты.
    storeWrites: [],
    lang: '',
    indexTick: null,
    indexStarts: 0,
    paneRoot: null,
    // Кнопки «Показать ещё» в списке чатов: env.showMore.
    moreButtons: [],
    // Кнопка «Новый чат» списка: её ставит сценарий (env.taskNewButton).
    taskNew: null,
    // Плашка переподключения мобильной оболочки: null — страницы не закрывает.
    reconnectNotice: null,
    // Окно уже 767 px — телефонная раскладка вендора с оболочкой.
    mobileViewport: true,
    react: null,
    preloads: chunk ? preloadLinks(chunk) : [],
    // Теги script[type="module"][src] страницы: главный модуль узнают по адресу.
    mainScripts: [],
    // Вычисленные стили по классу элемента: цвета ролей значков.
    styles: {},
    // Вкладки артефактов side view, blob-адреса изображений и вызовы чтения артефакта через контекст страницы.
    artifactTabs: [],
    blobs: Object.create(null),
    fetchCalls: [],
    artifactReads: [],
    // Слой сообщений и запасная область отсылок (S-036): сценарий строит их минимальным DOM.
    refLayer: null,
    refScope: null,
  };
  const windowListeners = {};
  const documentListeners = {};
  const observers = [];
  // Анимации Element.prototype.animate по элементам: их читают getAnimations рамки и строки.
  const animations = [];
  let visibility = 'visible';
  let focused = true;

  function dispatch(listeners, type, target, event) {
    // Настоящее действие пользователя — isTrusted true; синтетическое событие шима — false, как в браузере.
    const source = event || { type, target, isTrusted: true };
    if (source.target === undefined) source.target = target;
    (listeners[type] || []).slice().forEach((handler) => handler(source));
  }

  function fire(type, target) {
    const event = { type, target: target || document, isTrusted: true };
    dispatch(windowListeners, type, event.target, event);
    dispatch(documentListeners, type, event.target, event);
  }

  // Событие, созданное страницей: isTrusted false, слушатели окна и документа его видят.
  function fireSynthetic(event, target) {
    if (event.isTrusted === undefined) event.isTrusted = false;
    event.target = target;
    dispatch(windowListeners, event.type, target, event);
    dispatch(documentListeners, event.type, target, event);
  }

  function listenerBag(listeners) {
    return {
      addEventListener(type, handler) {
        listeners[type] = listeners[type] || [];
        // Как в браузере: тот же слушатель того же типа повторно не ставится.
        if (!listeners[type].includes(handler)) listeners[type].push(handler);
      },
      removeEventListener(type, handler) {
        listeners[type] = (listeners[type] || []).filter((other) => other !== handler);
      },
    };
  }

  function Document() {}
  Object.defineProperty(Document.prototype, 'visibilityState', { get: () => visibility, configurable: true });
  Object.defineProperty(Document.prototype, 'hidden', { get: () => visibility === 'hidden', configurable: true });

  // Родные списки media-запросов: по одному объекту на текст запроса, значение — системная настройка движения.
  const mediaLists = new Map();
  let reduceMotion = false;
  // Широкое окно от узкого отличает тот же запрос, что у вендора: шире 767 px оболочки страницы нет.
  const MOBILE_QUERY = '(max-width: 767px)';
  const systemMatches = (query) =>
    /prefers-reduced-motion/.test(query)
      ? (/no-preference/.test(query) ? !reduceMotion : reduceMotion)
      : query === MOBILE_QUERY
        ? env.mobileViewport
        : false;
  // Прототип родного списка — отдельный объект, как в браузере: обёртка шима наследует его, а media на нём —
  // аксессор только для чтения. Запись в media обёртки в строгом режиме падает, как на настоящей странице.
  function MediaQueryList(query) {
    Object.defineProperty(this, 'query', { value: query });
  }
  Object.defineProperty(MediaQueryList.prototype, 'media', {
    get() {
      return this.query;
    },
  });
  function matchMedia(query) {
    const media = String(query);
    if (!mediaLists.has(media)) {
      const listeners = new Set();
      const list = new MediaQueryList(media);
      // Родной список носит media собственным свойством; запись через Object.assign теперь падала бы на аксессоре.
      Object.defineProperty(list, 'media', { value: media, enumerable: true });
      Object.defineProperty(list, 'matches', { get: () => systemMatches(media) });
      Object.assign(list, {
        addEventListener(type, handler) {
          if (type === 'change' && handler) listeners.add(handler);
        },
        removeEventListener(type, handler) {
          if (type === 'change') listeners.delete(handler);
        },
        listenerCount: () => listeners.size,
        emit: () => [...listeners].forEach((handler) => handler({ type: 'change', matches: systemMatches(media) })),
      });
      mediaLists.set(media, list);
    }
    return mediaLists.get(media);
  }
  function Element() {}
  Element.prototype.querySelectorAll = function () {
    return [];
  };
  // Заглушка Element.prototype.animate: объект анимации с playbackRate и playState; cancel снимает
  // анимацию с элемента, как в браузере — getAnimations её больше не видит.
  Element.prototype.animate = function () {
    const entry = { owner: this, animation: null };
    entry.animation = {
      playbackRate: 1,
      playState: 'running',
      cancel() {
        entry.animation.playState = 'idle';
        const at = animations.indexOf(entry);
        if (at >= 0) animations.splice(at, 1);
      },
    };
    animations.push(entry);
    return entry.animation;
  };
  // Узел дерева для элемента style: родитель с детьми, как head и корневой элемент документа.
  const branch = () => ({
    children: [],
    appendChild(node) {
      node.parentNode = this;
      this.children.push(node);
      return node;
    },
    removeChild(node) {
      // Как в DOM: снятие не-ребёнка бросает — шим не должен полагаться на молчаливую заглушку.
      if (!this.children.includes(node)) throw new Error('узел не ребёнок этого родителя');
      this.children = this.children.filter((other) => other !== node);
      node.parentNode = null;
      return node;
    },
  });
// --- Минимальный DOM отсылок (S-036): текстовые узлы, элементы слоя сообщений, Range, TreeWalker, события. ---
  let nodeOrder = 0;
  const nextNodeOrder = () => ++nodeOrder;
  function topNode(node) {
    let top = node;
    while (top && top.parentNode) top = top.parentNode;
    return top;
  }
  function nodeContains(root, node) {
    for (let at = node; at; at = at.parentNode) if (at === root) return true;
    return false;
  }
  function nodeConnected(node) {
    const top = topNode(node);
    return top === document || top === document.documentElement || top === head || top === document.body;
  }
  function comparePosition(self, other) {
    if (self === other) return 0;
    return other && other._order > self._order ? 4 : 2;
  }
  function matchesSelector(el, selector) {
    if (!el || el.nodeType !== 1 || typeof selector !== 'string') return false;
    const sel = selector.trim();
    if (!sel) return false;
    if (sel.charAt(0) === '#') return el.id === sel.slice(1);
    if (sel.charAt(0) === '.') return String(el.className || '').split(/\s+/).includes(sel.slice(1));
    const attr = /^\[([\w-]+)(?:\s*=\s*["']?([^\]"']*)["']?)?\]$/.exec(sel);
    if (attr) {
      if (!el.hasAttribute(attr[1])) return false;
      return attr[2] === undefined || el.getAttribute(attr[1]) === attr[2];
    }
    return el.nodeName === sel.toUpperCase();
  }
  function dispatchNodeEvent(target, event) {
    const e = event || {};
    if (e.target === undefined) e.target = target;
    if (!e.stopPropagation) {
      e._stopped = false;
      e.stopPropagation = function () { e._stopped = true; };
    }
    if (!e.preventDefault) e.preventDefault = function () {};
    let node = target;
    while (node) {
      const list = (node._listeners && node._listeners[e.type]) || [];
      for (const handler of list.slice()) {
        handler.call(node, e);
        if (e._stopped) return;
      }
      node = node.parentNode;
    }
    dispatch(documentListeners, e.type, target, e);
  }
  function MiniText(data) {
    this.nodeType = 3;
    this.nodeName = '#text';
    this.data = String(data);
    this.parentNode = null;
    this._order = nextNodeOrder();
    // Прямоугольники отрезков сценарий задаёт сам: раскладки в заглушке нет.
    this.__rects = null;
  }
  Object.defineProperties(MiniText.prototype, {
    nodeValue: {
      get() { return this.data; },
      set(value) { this.data = String(value); },
    },
    textContent: {
      get() { return this.data; },
      set(value) { this.data = String(value); },
    },
    parentElement: {
      get() { return this.parentNode && this.parentNode.nodeType === 1 ? this.parentNode : null; },
    },
    isConnected: { get() { return nodeConnected(this); } },
  });
  MiniText.prototype.compareDocumentPosition = function (other) { return comparePosition(this, other); };
  MiniText.prototype.contains = function (other) { return nodeContains(this, other); };
  MiniText.prototype.remove = function () {
    if (this.parentNode) this.parentNode.removeChild(this);
  };

  function MiniElement(tag, attrs) {
    this.nodeType = 1;
    this.tag = String(tag || 'div').toLowerCase();
    // У SVG nodeName строчный, как в браузере; у HTML-элементов — заглавный.
    this.nodeName = this.tag === 'svg' ? 'svg' : this.tag.toUpperCase();
    this.tagName = this.nodeName;
    this.childNodes = [];
    this.parentNode = null;
    this.style = {};
    this.attrs = {};
    this.className = '';
    this.id = '';
    this.clientLeft = 0;
    this._rect = { left: 0, top: 0, width: 0, height: 0, x: 0, y: 0 };
    this._listeners = Object.create(null);
    this._order = nextNodeOrder();
    if (attrs) for (const name of Object.keys(attrs)) this.setAttribute(name, attrs[name]);
  }
  Object.defineProperties(MiniElement.prototype, {
    children: { get() { return this.childNodes.filter((node) => node.nodeType === 1); } },
    firstElementChild: { get() { return this.children[0] || null; } },
    parentElement: {
      get() { return this.parentNode && this.parentNode.nodeType === 1 ? this.parentNode : null; },
    },
    isConnected: { get() { return nodeConnected(this); } },
  });
  MiniElement.prototype.appendChild = function (node) {
    if (!node) return node;
    if (node.parentNode) node.parentNode.removeChild(node);
    node.parentNode = this;
    this.childNodes.push(node);
    node._order = nextNodeOrder();
    return node;
  };
  MiniElement.prototype.removeChild = function (node) {
    const at = this.childNodes.indexOf(node);
    if (at < 0) throw new Error('узел не ребёнок этого родителя');
    this.childNodes.splice(at, 1);
    node.parentNode = null;
    return node;
  };
  MiniElement.prototype.remove = function () {
    if (this.parentNode) this.parentNode.removeChild(this);
  };
  MiniElement.prototype.setAttribute = function (name, value) {
    this.attrs[name] = String(value);
    if (name === 'id') this.id = String(value);
    if (name === 'class') this.className = String(value);
  };
  MiniElement.prototype.getAttribute = function (name) {
    return Object.hasOwn(this.attrs, name) ? this.attrs[name] : null;
  };
  MiniElement.prototype.hasAttribute = function (name) { return Object.hasOwn(this.attrs, name); };
  MiniElement.prototype.addEventListener = function (type, handler) {
    const list = this._listeners[type] || (this._listeners[type] = []);
    if (!list.includes(handler)) list.push(handler);
  };
  MiniElement.prototype.removeEventListener = function (type, handler) {
    this._listeners[type] = (this._listeners[type] || []).filter((other) => other !== handler);
  };
  MiniElement.prototype.contains = function (node) { return nodeContains(this, node); };
  MiniElement.prototype.closest = function (selector) {
    let at = this;
    while (at && at.nodeType === 1) {
      if (matchesSelector(at, selector)) return at;
      at = at.parentNode;
    }
    return null;
  };
  MiniElement.prototype.querySelector = function (selector) {
    for (const child of this.childNodes) {
      if (child.nodeType !== 1) continue;
      if (matchesSelector(child, selector)) return child;
      const found = child.querySelector(selector);
      if (found) return found;
    }
    return null;
  };
  MiniElement.prototype.getBoundingClientRect = function () { return this._rect; };
  MiniElement.prototype.getClientRects = function () { return [this._rect]; };
  MiniElement.prototype.compareDocumentPosition = function (other) { return comparePosition(this, other); };
  MiniElement.prototype.dispatchEvent = function (event) {
    dispatchNodeEvent(this, event);
    return true;
  };
  MiniElement.prototype.click = function () {
    dispatchNodeEvent(this, { type: 'click', target: this, isTrusted: false });
  };

  function MiniRange() {
    this.startContainer = null;
    this.startOffset = 0;
    this.endContainer = null;
    this.endOffset = 0;
  }
  MiniRange.prototype.setStart = function (node, offset) {
    this.startContainer = node;
    this.startOffset = offset | 0;
  };
  MiniRange.prototype.setEnd = function (node, offset) {
    this.endContainer = node;
    this.endOffset = offset | 0;
  };
  MiniRange.prototype.getClientRects = function () {
    const node = this.startContainer;
    if (!node) return [];
    if (node.__rects && node.__rects.length) return node.__rects.map((rect) => ({ ...rect }));
    const el = node.nodeType === 1 ? node : node.parentElement;
    return el && typeof el.getBoundingClientRect === 'function' ? [{ ...el.getBoundingClientRect() }] : [];
  };
  MiniRange.prototype.getBoundingClientRect = function () {
    const rects = this.getClientRects();
    if (!rects.length) return { left: 0, top: 0, width: 0, height: 0, x: 0, y: 0 };
    const left = Math.min(...rects.map((rect) => rect.left));
    const top = Math.min(...rects.map((rect) => rect.top));
    const right = Math.max(...rects.map((rect) => rect.left + rect.width));
    const bottom = Math.max(...rects.map((rect) => rect.top + rect.height));
    return { left, top, width: right - left, height: bottom - top, x: left, y: top };
  };
  MiniRange.prototype.toString = function () {
    if (!this.startContainer || this.startContainer !== this.endContainer) return '';
    const node = this.startContainer;
    if (node.nodeType === 3) return node.data.slice(this.startOffset, this.endOffset);
    return node.textContent || '';
  };

  const NODE_FILTER = {
    SHOW_TEXT: 4,
    SHOW_ELEMENT: 1,
    SHOW_ALL: 0xffffffff,
    FILTER_ACCEPT: 1,
    FILTER_REJECT: 2,
    FILTER_SKIP: 3,
  };
  function MiniTreeWalker(root, whatToShow, filter) {
    this.root = root;
    this.whatToShow = whatToShow === undefined ? NODE_FILTER.SHOW_ALL : whatToShow;
    this.filter = filter || null;
    this._nodes = [];
    this._at = -1;
    const accept = (node) => {
      if (this.whatToShow !== NODE_FILTER.SHOW_ALL) {
        const bit = node.nodeType === 3 ? NODE_FILTER.SHOW_TEXT : node.nodeType === 1 ? NODE_FILTER.SHOW_ELEMENT : 0;
        if (!(this.whatToShow & bit)) return false;
      }
      if (this.filter) {
        const fn = typeof this.filter === 'function' ? this.filter : this.filter.acceptNode;
        if (fn) {
          const result = fn.call(this.filter, node);
          if (result === NODE_FILTER.FILTER_REJECT || result === NODE_FILTER.FILTER_SKIP) return false;
        }
      }
      return true;
    };
    const walk = (node) => {
      for (const child of node.childNodes || []) {
        if (accept(child)) this._nodes.push(child);
        if (child.nodeType === 1) walk(child);
      }
    };
    walk(root);
  }
  MiniTreeWalker.prototype.nextNode = function () {
    this._at += 1;
    return this._at < this._nodes.length ? this._nodes[this._at] : null;
  };

  // Кадр страницы: автоматический таймер, а сценарий может вызвать его сам (env.frame()).
  let rafSeq = 0;
  const rafs = new Map();
  function requestAnimationFrame(callback) {
    const id = ++rafSeq;
    const timer = setTimeout(() => {
      rafs.delete(id);
      callback(Date.now());
    }, 16);
    rafs.set(id, { timer, callback });
    return id;
  }
  function cancelAnimationFrame(id) {
    const item = rafs.get(id);
    if (!item) return;
    clearTimeout(item.timer);
    rafs.delete(id);
  }
  function flushFrames() {
    const items = Array.from(rafs.values());
    rafs.clear();
    for (const item of items) {
      clearTimeout(item.timer);
      item.callback(Date.now());
    }
  }

// Цвет sRGB из строк rgb(), rgba(), #rgb, #rrggbb и #rrggbbaa; прочий вид канвас не принимает.
function srgbOf(css) {
  if (typeof css !== 'string') return null;
  const hex = /^#([\da-f]{3,4}|[\da-f]{6}|[\da-f]{8})$/i.exec(css);
  if (hex) {
    const full = hex[1].length <= 4 ? [...hex[1]].map((digit) => digit + digit).join('') : hex[1];
    const [r, g, b] = [0, 2, 4].map((at) => parseInt(full.slice(at, at + 2), 16));
    const a = full.length === 8 ? Math.round((parseInt(full.slice(6, 8), 16) * 255) / 255) : 255;
    return { rgba: [r, g, b, a] };
  }
  const functional = /^rgba?\(\s*(\d{1,3})\s*,\s*(\d{1,3})\s*,\s*(\d{1,3})\s*(?:,\s*(0|1|0?\.\d+)\s*)?\)$/.exec(css);
  if (functional) {
    const [r, g, b] = [1, 2, 3].map((at) => Number(functional[at]));
    const a = functional[4] === undefined ? 255 : Math.round(Number(functional[4]) * 255);
    return { rgba: [r, g, b, a] };
  }
  return null;
}

// Канвас 1×1: fillStyle принимает только настоящий цвет и хранит его как записали, заливка даёт цвет пикселя.
function canvas() {
  let fill = '#000';
  let pixel = [0, 0, 0, 0];
  const context = {
    set fillStyle(value) {
      if (srgbOf(value)) fill = value;
    },
    get fillStyle() {
      return fill;
    },
    clearRect() {
      pixel = [0, 0, 0, 0];
    },
    fillRect() {
      pixel = srgbOf(fill).rgba;
    },
    getImageData() {
      return { data: pixel.slice() };
    },
  };
  return { tag: 'canvas', width: 0, height: 0, getContext: (kind) => (kind === '2d' ? context : null) };
}

// Элемент для пробы цвета — с классом, канвас — с контекстом; кнопка — со слушателями и атрибутами: шим ставит
// свою кнопку на вкладку артефакта и меняет её подпись во время переноса.
function createdElement(env, tag) {
  // Отсылки (S-036): слой и плашки — настоящие узлы минимального DOM с детьми, стилем и событиями.
  if (tag === 'div' || tag === 'span') return new MiniElement(tag);
  if (tag === 'canvas') return canvas();
  if (tag === 'button') {
    return {
      tag,
      className: '',
      id: '',
      textContent: '',
      get innerText() {
        return this.textContent;
      },
      set innerText(value) {
        this.textContent = String(value);
      },
      parentNode: null,
      style: {},
      disabled: false,
      attrs: {},
      dataset: {},
      listeners: {},
      setAttribute(name, value) {
        this.attrs[name] = String(value);
      },
      getAttribute(name) {
        return Object.hasOwn(this.attrs, name) ? this.attrs[name] : null;
      },
      addEventListener(type, handler) {
        (this.listeners[type] = this.listeners[type] || []).push(handler);
      },
      removeEventListener(type, handler) {
        this.listeners[type] = (this.listeners[type] || []).filter((other) => other !== handler);
      },
      click() {
        if (this.disabled) return;
        const event = {
          type: 'click',
          target: this,
          isTrusted: false,
          preventDefault() {},
          stopPropagation() {},
        };
        for (const handler of (this.listeners.click || []).slice()) handler(event);
        if (typeof this.onclick === 'function') this.onclick(event);
      },
      remove() {
        if (this.parentNode && typeof this.parentNode.removeChild === 'function') {
          this.parentNode.removeChild(this);
        }
      },
    };
  }
  return { tag, id: '', textContent: '', parentNode: null, style: {} };
}

  // --- Автоодобрение: карточка разрешения, выбор режима и окно подтверждения полного доступа. ---
  Object.assign(env, {
    responses: [],
    keydowns: [],
    dialogs: [],
    cards: [],
    card: null,
  });

  function activeDialog() {
    for (let at = env.dialogs.length - 1; at >= 0; at -= 1) {
      if (env.dialogs[at].open) return env.dialogs[at];
    }
    return null;
  }

  // Окно «Включить полный доступ?»: отметка риска включает кнопку подтверждения, как у Radix.
  function confirmDialog(onConfirm) {
    const state = { open: true, checked: false };
    const dialog = {
      kind: 'dialog',
      state,
      get open() { return state.open; },
      contains(node) {
        return node === dialog || node === dialog.risk || node === dialog.confirm;
      },
      closest(selector) {
        return selector.includes('yolo-confirmation-dialog') ? dialog : null;
      },
    };
    dialog.risk = {
      kind: 'risk',
      clicks: 0,
      get checked() { return state.checked; },
      getAttribute(name) {
        return name === 'aria-checked' ? (state.checked ? 'true' : 'false') : null;
      },
      click() {
        this.clicks += 1;
        state.checked = !state.checked;
      },
      closest(selector) {
        return selector.includes('yolo-confirmation-dialog') ? dialog : null;
      },
    };
    dialog.confirm = {
      kind: 'confirm',
      clicks: 0,
      get disabled() { return !state.checked; },
      click() {
        this.clicks += 1;
        if (!state.checked) return;
        state.open = false;
        onConfirm();
      },
      closest(selector) {
        return selector.includes('yolo-confirmation-dialog') ? dialog : null;
      },
    };
    return dialog;
  }

  function closeCard(card) {
    card.open = false;
    if (env.card === card) env.card = null;
  }

  /**
   * Карточка разрешения вендора. fullAccess — есть опция полного доступа (modeSwitch — строка); picker — выбор
   * режима; stuck — ответ страницы пришёл, а карточка осталась (повтор шима); responding — ответ страницы ещё идёт.
   */
  env.permissionCard = function permissionCard({
    requestId = 'req-1',
    kind = 'Bash',
    modeSwitch,
    origin,
    fullAccess = true,
    picker = false,
    mode = 'guarded',
    responding = false,
    stuck = false,
  } = {}) {
    const card = {
      requestId,
      kind,
      modeSwitch,
      origin,
      fullAccess,
      hasPicker: picker,
      pickerMode: mode,
      responding,
      stuck,
      open: true,
      menuOpen: false,
      optionClicks: 0,
      allowClicks: 0,
      yoloClicks: 0,
      keydowns: [],
      dialog: null,
      responses: [],
      seenAt: null,
    };
    const request = {
      type: 'permission_request',
      requestId,
      kind,
      title: kind,
      options: [{ optionId: 'allowOnce', kind: 'allowOnce' }],
    };
    if (typeof modeSwitch === 'string') request.modeSwitch = modeSwitch;
    if (origin) request.origin = origin;
    if (fullAccess) request.options.push({ optionId: 'fullAccess', kind: 'custom' });

    function respond(optionId) {
      const record = { requestId, optionId, at: clockNow };
      card.responses.push(record);
      env.responses.push(record);
      if (!card.stuck) closeCard(card);
    }

    const props = {
      get request() { return request; },
      onRespond(id, option) {
        if (id !== requestId) return;
        respond(option && option.optionId);
      },
      get responding() { return card.responding; },
    };
    const fiber = { memoizedProps: props, return: null, alternate: null, child: null, sibling: null };
    const allowOnce = {
      kind: 'allowOnce',
      getAttribute(name) {
        if (name === 'data-permission-option-kind') return 'allowOnce';
        if (name === 'data-testid') return 'permission-option-allowOnce';
        return null;
      },
      closest(selector) {
        if (selector.includes('data-permission-option-kind')) return allowOnce;
        if (selector.includes('role="listbox"')) return listbox;
        return null;
      },
      contains: (node) => node === allowOnce,
      click() {
        if (!card.open) return;
        card.optionClicks += 1;
        respond('allowOnce');
      },
      ['__reactFiber$test']: fiber,
    };
    const listbox = {
      kind: 'listbox',
      querySelector(selector) {
        const option = /data-permission-option-kind="([^"]+)"/.exec(selector);
        if (option) return card.open && option[1] === 'allowOnce' ? allowOnce : null;
        return null;
      },
      contains: (node) => card.contains(node),
      closest(selector) {
        return selector.includes('role="listbox"') ? listbox : null;
      },
    };
    const modePicker = picker
      ? {
          kind: 'picker',
          getAttribute(name) {
            if (name === 'data-mode') return card.pickerMode;
            if (name === 'data-testid') return 'permission-target-picker';
            return null;
          },
          dispatchEvent(event) {
            card.keydowns.push(event);
            env.keydowns.push(event);
            if (event && event.key === 'ArrowDown') card.menuOpen = true;
            fireSynthetic(event, modePicker);
            return true;
          },
          contains: (node) => node === modePicker || node === yoloItem,
          closest: () => null,
        }
      : null;
    const yoloItem = {
      kind: 'yolo',
      click() {
        if (!card.menuOpen) return;
        card.yoloClicks += 1;
        card.pickerMode = 'yolo';
        card.menuOpen = false;
      },
      getAttribute(name) {
        return name === 'data-testid' ? 'permission-target-yolo' : null;
      },
      closest: () => null,
    };
    const allowSwitch = fullAccess
      ? {
          kind: 'allowSwitch',
          click() {
            if (!card.open) return;
            card.allowClicks += 1;
            const dialog = confirmDialog(() => respond('fullAccess'));
            card.dialog = dialog;
            env.dialogs.push(dialog);
          },
          getAttribute(name) {
            return name === 'data-testid' ? 'permission-allow-switch' : null;
          },
          closest: () => null,
        }
      : null;
    Object.assign(card, {
      request,
      props,
      fiber,
      allowOnce,
      listbox,
      picker: modePicker,
      yolo: yoloItem,
      allowSwitch,
      close: () => closeCard(card),
      contains(node) {
        if (!node) return false;
        if (node === allowOnce || node === listbox || node === modePicker || node === yoloItem || node === allowSwitch) return true;
        return !!card.dialog && card.dialog.contains(node);
      },
    });
    env.cards.push(card);
    env.card = card;
    return card;
  };

  // Окно подтверждения без карточки: ручная смена режима в панели инструментов страницы.
  env.openYoloConfirm = function openYoloConfirm(onConfirm) {
    const dialog = confirmDialog(onConfirm || (() => {}));
    env.dialogs.push(dialog);
    return dialog;
  };

  env.clearPermissionCard = function clearPermissionCard() {
    env.card = null;
  };

  // --- Автоодобрение неоткрытых чатов (пункт 7.46): контекст слоя данных страницы у панели открытого чата. ---
  env.peeks = [];
  env.commands = [];
  env.activePeeks = 0;
  env.maxPeeks = 0;

  // Ответ sendCommand: статус страницы. Thenable — шим может читать его синхронно или ждать обещанием.
  function commandReply(result) {
    const value = result && typeof result === 'object' ? result : {};
    return {
      ...value,
      then(resolve, reject) {
        return Promise.resolve(value).then(resolve, reject);
      },
      catch(reject) {
        return Promise.resolve(value).catch(reject);
      },
    };
  }

  /**
   * Провайдер слоя данных, как у панели диалога вендора: значение волокна несёт sendCommand и layer.acquire.
   * Заглядывание отдаёт хранилище сессии: состояние задаёт сценарий через context.set(sessionId, state) — до
   * заглядывания или во время него; release и число одновременных заглядываний видны в env.peeks/env.maxPeeks.
   */
  env.contextProvider = function contextProvider({ reply } = {}) {
    const states = new Map();
    const handles = new Set();
    const box = (sessionId) => {
      if (!states.has(sessionId)) states.set(sessionId, { value: { status: 'connecting', snapshot: null } });
      return states.get(sessionId);
    };
    const context = {
      // По умолчанию команда принята; сценарий задаёт duplicate, noop или отказ.
      reply: reply === undefined ? { status: 'accepted', accepted: true } : reply,
      set(sessionId, state) {
        const slot = box(sessionId);
        slot.value = state;
        for (const handle of [...handles]) if (handle.sessionId === sessionId) handle.push(state);
      },
      sendCommand(command) {
        env.commands.push(command);
        const result = typeof context.reply === 'function' ? context.reply(command) : context.reply;
        return commandReply(result);
      },
    };
    const layer = {
      acquire(sessionId) {
        const slot = box(sessionId);
        const listeners = new Set();
        const record = { sessionId, released: false, releases: 0, at: clockNow };
        env.peeks.push(record);
        env.activePeeks += 1;
        env.maxPeeks = Math.max(env.maxPeeks, env.activePeeks);
        let active = true;
        const handle = {
          sessionId,
          openKind: 'peek',
          startedAt: clockNow,
          store: {
            getState: () => slot.value,
            subscribe(listener) {
              listeners.add(listener);
              return () => listeners.delete(listener);
            },
          },
          release() {
            if (!active) return;
            active = false;
            record.released = true;
            record.releases += 1;
            env.activePeeks -= 1;
            handles.delete(handle);
          },
          push(state) {
            slot.value = state;
            for (const listener of [...listeners]) listener();
          },
        };
        handles.add(handle);
        return handle;
      },
    };
    context.value = { sendCommand: context.sendCommand, layer };
    // Волокно панели ведёт к провайдеру: ancestorWhere поднимается от узла панели по return.
    context.attach = (pane = env.paneRoot) => {
      if (!pane) return false;
      const provider = {
        memoizedProps: { value: context.value },
        return: null,
        alternate: null,
        child: null,
        sibling: null,
      };
      pane[FIBER_PREFIX + 'context'] = {
        memoizedProps: {},
        return: provider,
        alternate: null,
        child: null,
        sibling: null,
      };
      return true;
    };
    context.attach();
    return context;
  };

  // Селекторы карточки и окна — маршрутизация документа; undefined — селектор не наш.
  function autoApproveElement(selector) {
    const card = env.card;
    if (selector === '[data-permission-option-kind]' || selector === 'button[data-permission-option-kind]') {
      return card && card.open ? card.allowOnce : null;
    }
    const option = /^button\[data-permission-option-kind="([^"]+)"\]$/.exec(selector);
    if (option) return card && card.open && option[1] === 'allowOnce' ? card.allowOnce : null;
    if (selector === '[role="listbox"]') return card && card.open ? card.listbox : null;
    if (selector === '[data-testid="permission-target-picker"]') return card && card.open ? card.picker : null;
    if (selector === '[data-testid="permission-target-yolo"]') {
      return card && card.open && card.menuOpen ? card.yolo : null;
    }
    if (selector === '[data-testid="permission-allow-switch"]') return card && card.open ? card.allowSwitch : null;
    const dialog = activeDialog();
    if (selector === '[data-testid="yolo-confirmation-dialog"]') return dialog;
    if (selector === '[data-testid="yolo-confirmation-risk"]') return dialog ? dialog.risk : null;
    if (selector === '[data-testid="yolo-confirmation-confirm"]') return dialog ? dialog.confirm : null;
    return undefined;
  }

  const head = branch();
  const styleOf = (root) => root.children.find((node) => node.id === STYLE_ID)?.textContent ?? null;

  const document = new Document();
  Object.assign(
    document,
    listenerBag(documentListeners),
    {
      // Язык документа записывает чанк переводов: по нему шим выбирает сообщения активной локали.
      documentElement: Object.defineProperty(branch(), 'lang', {
        get: () => env.lang,
        configurable: true,
      }),
      hasFocus: () => focused,
      querySelector: (selector) => {
        // Корневой элемент приложения: под ним дерево React, пока его не задал сценарий.
        if (selector === '#root') return env.react ? env.react.container : null;
        // Вкладки артефактов side view.
        if (selector.includes('data-workflow-artifact-id')) return env.artifactTabs[0] || null;
        if (selector === 'img[data-testid="workflow-artifact-image"]') {
          const tab = env.artifactTabs.find((item) => item.kind === 'image');
          return tab ? tab.image : null;
        }
        // Слой сообщений и слой плашек отсылок (S-036): их строит сценарий минимальным DOM.
        if (selector === '[data-v4-timeline-message-layer]') return env.refLayer || null;
        if (selector === '#zcode-agent-refs-layer') {
          return env.refLayer ? env.refLayer.querySelector(selector) : null;
        }
        // Панель открытого чата: идентификатор сессии или draft; на странице списка элемента нет.
        if (selector === PANE_QUERY) return env.refScope || env.paneRoot || null;
        // Плашка переподключения вендора: пока элемент в документе, страница не соединена.
        if (selector === RECONNECT_QUERY) return env.reconnectNotice;
        // Кнопка «Новый чат» списка: её нажимает запасной путь открытия черновика.
        if (selector === '[data-testid="task-new-button"]') return env.taskNew || null;
        // Карточка разрешения и окно подтверждения автоодобрения.
        const auto = autoApproveElement(selector);
        if (auto !== undefined) return auto;
        // Селектор данных страницы разбирается как в браузере: значение атрибута в селекторе необязательно.
        const page = /^\[data-mobile-page(?:="([^"]*)")?\]$/.exec(selector);
        // До первой страницы оболочки env.shell — метод-помощник, а не элемент.
        const shell = typeof env.shell === 'function' ? null : env.shell;
        if (page) return shell && (page[1] === undefined || page[1] === shell.page) ? shell : null;
        return selector.includes(ACTIVE_ATTR) ? env.rows.find((row) => row.active) || null : null;
      },
      querySelectorAll: (selector) => {
        // Вкладки артефактов side view; с конкретным идентификатором — только они.
        if (selector.includes('data-workflow-artifact-id')) {
          const exact = /\[data-workflow-artifact-id="([^"]*)"\]/.exec(selector);
          return env.artifactTabs.filter((tab) => !exact || tab.artifactId === exact[1]);
        }
        if (selector.includes('workflow-artifact-image')) {
          return env.artifactTabs.filter((tab) => tab.kind === 'image').map((tab) => tab.image);
        }
        if (selector.includes('workflow-artifact-html-card')) {
          return env.artifactTabs.filter((tab) => tab.kind === 'html').map((tab) => tab.htmlCard);
        }
        if (selector === MARQUEE_QUERY) return env.rows.filter((row) => row.box).map((row) => row.box);
        if (selector === 'script[type="module"][src]') return env.mainScripts.slice();
        if (selector.includes(PRELOAD_QUERY)) return env.preloads.slice();
        if (selector.includes(BADGE_QUERY)) {
          return env.rows.filter((row) => row.badge).map((row) => ({ closest: () => row }));
        }
        if (selector.includes(MORE_QUERY)) return env.moreButtons.slice();
        if (selector.includes('data-permission-option-kind')) {
          const card = env.card;
          if (!card || !card.open) return [];
          const option = /data-permission-option-kind="([^"]+)"/.exec(selector);
          return !option || option[1] === 'allowOnce' ? [card.allowOnce] : [];
        }
        return selector.includes(ROW_QUERY) ? env.rows.slice() : [];
      },
    },
    // Готовый документ: шим вставляет элемент style в head, без него — в корневой элемент.
    bare
      ? {}
      : {
          head,
          // Тело документа — узел дерева, как head: шим вставляет в него пробы цвета и снимает их.
          body: branch(),
          createElement: (tag) => createdElement(env, tag),
          getElementById: (id) => head.children.find((node) => node.id === id) || null,
          createTreeWalker: (root, whatToShow, filter) => new MiniTreeWalker(root, whatToShow, filter),
          createRange: () => new MiniRange(),
        },
        // Публичные узлы минимального DOM: сценарии отсылок строят слой и текстовые узлы.
        MiniElement,
        MiniText,
        NODE_FILTER,
  );

  // Ключ строки — закодированный атрибут data-task-item-key; без него ключа у строки нет.
  function Row(title, active, badge, key) {
    this.title = title;
    this.active = Boolean(active);
    this.badge = Boolean(badge);
    this.key = key || null;
  }
  Row.prototype.querySelector = function (selector) {
    return selector.includes(TITLE_QUERY) ? { textContent: this.title, closest: () => this } : null;
  };
  Row.prototype.getAttribute = function (name) {
    if (name === 'data-task-item-key') return this.key;
    return name === ACTIVE_ATTR && this.active ? 'true' : null;
  };
  Row.prototype.closest = function (selector) {
    if (selector.includes(ROW_QUERY)) return this;
    // Блок проекта страницы с data-project-name: имя — то, что задал сценарий (env.inBlock).
    return selector.includes(PROJECT_QUERY) && this.project !== undefined ? { getAttribute: () => this.project } : null;
  };
  Row.prototype.click = function () {
    env.clicks.push(this.title);
    env.clicked.push(this);
    fire('click', this);
  };
  Row.prototype.matches = function (selector) {
    return selector.includes(ROW_QUERY);
  };
  // Анимации самой строки: спиннер состояния живёт на строке, а не в рамке названия.
  Row.prototype.getAnimations = function () {
    return animations.filter((entry) => entry.owner === this).map((entry) => entry.animation);
  };
  // События строки: вендор реагирует наведением и уходом, слушатели документа видят цель — саму строку.
  Row.prototype.dispatchEvent = function (event) {
    if (event && event.type === 'mouseenter') vendorEnter(this);
    else if (event && event.type === 'mouseleave') vendorLeave(this);
    fireSynthetic(event, this);
  };
  // Модель вендора бегущей строки: наведение строки заводит его таймер (1 с), по истечении едут две
  // анимации — дорожка и рамка; уход и stopVendor останавливают. Таймер не идёт по времени, его
  // запускает сценарий (vendorWait); stopVendor — вендор остановил строку без события, как смена
  // названия или ширины.
  let vendorTimers = [];
  function vendorAnimate(row) {
    if (!row.box) return;
    Element.prototype.animate.call(row.box.track, { transform: 'translateX(-10px)' });
    Element.prototype.animate.call(row.box, { mask: 'linear-gradient(90deg, transparent, black)' });
  }
  function vendorEnter(row) {
    row.enters = (row.enters || 0) + 1;
    if (!vendorTimers.some((timer) => timer.row === row)) vendorTimers.push({ row });
  }
  function vendorLeave(row) {
    row.leaves = (row.leaves || 0) + 1;
    vendorTimers = vendorTimers.filter((timer) => timer.row !== row);
    vendorStop(row);
  }
  function vendorStop(row) {
    if (!row.box) return;
    // Копия: cancel снимает анимацию с массива, итерация по живому списку пропускала бы записи.
    for (const entry of animations.slice()) {
      if (entry.owner === row.box || entry.owner === row.box.track) entry.animation.cancel();
    }
  }

  // Кнопка шапки: класс иконки внутри или ничего.
  function Button(icon) {
    this.icon = icon;
    this.clicks = 0;
  }
  Button.prototype.querySelector = function (selector) {
    return this.icon && selector === this.icon ? {} : null;
  };
  Button.prototype.click = function () {
    this.clicks += 1;
  };
  // Кнопка «Показать ещё» в списке: по нажатию добавляет скрытые строки и снимается. stays — остаётся и после
  // нажатия, как кнопка закреплённых, что сворачивает список обратно; broken — бросает и снимается.
  function MoreButton(page, hidden, { stays = false, pinned = false, broken = false } = {}) {
    this.clicks = 0;
    this.closest = (selector) => (selector.includes(PINNED_QUERY) && pinned ? {} : null);
    this.click = () => {
      this.clicks += 1;
      if (!stays) page.moreButtons = page.moreButtons.filter((button) => button !== this);
      if (broken) throw new Error('сбой вендора');
      for (const [title, key] of hidden) page.add(title, false, false, key);
    };
  }
  // Мобильная оболочка вендора: section с данными страницы, первым ребёнком — шапка с кнопками.
  function Shell(page, buttons) {
    this.page = page;
    this.firstElementChild = { querySelector: (selector) => (selector === 'button' ? buttons[0] || null : null) };
  }
  Shell.prototype.getAttribute = function (name) {
    return name === 'data-mobile-page' ? this.page : null;
  };

  // Дерево React по приложению: корневой фибер → компонент с цепочкой хуков и провайдер контекста с деревом
  // задач; состояние индекса — один из хуков. Соседние волокна связаны, как в React: от корня дерево обходят по
  // child и sibling — так шим ищет и индекс, и дерево задач.
  function attachReact(env) {
    const hook = { memoizedState: null, baseState: null, queue: {}, next: null };
    // Хук той же формы, что индекс, но раньше него в цепочке: сценарии подкладывают сюда приманку.
    const decoy = { memoizedState: 1, baseState: 1, queue: {}, next: hook };
    const firstHook = { memoizedState: 0, baseState: 0, queue: {}, next: decoy };
    const hooks = { memoizedState: firstHook, child: null, sibling: null };
    const current = { tag: 3, stateNode: null, child: hooks, sibling: null };
    current.stateNode = { current };
    // Провайдер контекста с деревом задач — сосед компонента с хуками, под тем же корнем: значение {tree,
    // factTree}, как у вендора. Пока сценарий не задал дерево, значения у провайдера нет — страница его ещё не
    // построила.
    const context = { memoizedProps: {}, child: null, sibling: null, return: current };
    hooks.sibling = context;
    // Актуальный провайдер дерева: после перерисовки — новое волокно, setTree пишет в него.
    let provider = context;
    const leaf = { memoizedState: null, child: null, sibling: null, return: { return: current } };
    env.react = {
      // Контейнер #root без ключа фибера: ссылка на фибер лежит на его дочернем элементе.
      container: { firstElementChild: { [FIBER_PREFIX + 'test']: leaf } },
      leaf,
      hook,
      // Корневой фибер, компонент с хуками и провайдер дерева: fiberShell крепит к ним оболочку и её секцию.
      // provider — актуальный провайдер: после перерисовки (fiberShell со stale) это новое волокно.
      current,
      hooks,
      context,
      get provider() {
        return provider;
      },
      setProvider(fiber) {
        provider = fiber;
      },
      // Состояние меняется новой ссылкой, как в React: шим не держит прежний снимок.
      set(sessions, status = 'live') {
        hook.memoizedState = { signature: 'project-1', sessions, status };
      },
      setDecoy(state) {
        decoy.memoizedState = state;
      },
      // Дерево задач с проектами (по умолчанию — один открытый проект): значение провайдера меняется новой
      // ссылкой, как в React. Без проектов задачи с проектом считаются задачами удалённых проектов.
      setTree(tasks, projects = [PROJECT]) {
        provider.memoizedProps = { value: { tree: { tasks, projects }, factTree: {} } };
      },
      // Метод чтения артефакта в значении V4ConversationProvider: шим находит его обходом волокон по форме.
      // Дерево, если его задал сценарий, остаётся рядом: значение меняется новой ссылкой, как в React.
      setArtifactReader(read) {
        const current = (provider.memoizedProps && provider.memoizedProps.value) || {};
        provider.memoizedProps = {
          value: { ...current, workflowRunArtifactRead: read, workflowRunArtifacts: current.workflowRunArtifacts || {} },
        };
      },
      // Дерева у провайдера больше нет.
      dropTree() {
        provider.memoizedProps = {};
      },
    };
    // Экран неудачи: корень React рисует компонент со свойством failure вместо приложения. deep — свойство
    // лежит не на прямом ребёнке корня: так страница его не рисует. broken — чтение свойства бросает.
    env.showFailure = (reason, { deep = false, broken = false } = {}) => {
      const plain = { return: current, alternate: null };
      const screen = { return: deep ? plain : current, alternate: null };
      Object.defineProperty(screen, 'memoizedProps', {
        get: () => {
          if (broken) throw new Error('сбой страницы');
          return { failure: { reason } };
        },
      });
      env.react.leaf.return = reason === null ? plain : screen;
    };
  }

  // Вкладка артефакта side view: контейнер вендора с идентификаторами, телом-изображением или HTML-карточкой.
// Шим ставит свою кнопку внутрь контейнера; сценарии находят её по ARTIFACT_BUTTON_ATTR.
function ArtifactTab({
  artifactId = 'art-1',
  runId = 'run-1',
  version = 1,
  versionCount = 1,
  kind = 'image',
  title = 'diagram.png',
  src = 'blob:https://zcode.z.ai/artifact-1',
  mediaType = 'image/png',
} = {}) {
  this.artifactId = artifactId;
  this.runId = runId;
  this.version = version;
  this.kind = kind;
  this.title = title;
  this.src = src;
  this.mediaType = mediaType;
  this.children = [];
  // Контейнер вендора 4.0.0/4.2.0 несёт только идентификаторы и источник; атрибута версии у него нет.
  this.dataset = {
    workflowArtifactId: artifactId,
    workflowRunId: runId,
    artifactSource: 'journal',
  };
  const attrs = {
    'data-workflow-artifact-id': artifactId,
    'data-workflow-run-id': runId,
    'data-artifact-source': 'journal',
  };
  this.getAttribute = (name) => (Object.hasOwn(attrs, name) ? attrs[name] : null);
  this.titleNode = { textContent: title, getAttribute: () => 'workflow-artifact-title' };
  // Одна версия — подпись «3» (artifacts.version), несколько — локализованное «v3 / 5» (artifacts.versionOf).
  this.versionNode = {
    textContent: versionCount > 1 ? `v${version} / ${versionCount}` : String(version),
    getAttribute: () => 'workflow-artifact-version',
  };
  this.image = {
    tag: 'img',
    src,
    getAttribute: (name) => {
      if (name === 'src') return src;
      if (name === 'data-testid') return 'workflow-artifact-image';
      return null;
    },
  };
  this.htmlCard = {
    tag: 'div',
    textContent: title,
    getAttribute: (name) => (name === 'data-testid' ? 'workflow-artifact-html-card' : null),
  };
}
ArtifactTab.prototype.querySelector = function (selector) {
  if (selector.includes('workflow-artifact-image') || selector === 'img') {
    return this.kind === 'image' ? this.image : null;
  }
  if (selector.includes('workflow-artifact-html-card')) return this.kind === 'html' ? this.htmlCard : null;
  if (selector.includes('workflow-artifact-title')) return this.titleNode;
  if (selector.includes('workflow-artifact-version')) return this.versionNode;
  if (selector.includes(ARTIFACT_BUTTON_ATTR)) return artifactButton(this);
  if (selector === 'button') return artifactButton(this);
  return null;
};
Object.defineProperty(ArtifactTab.prototype, 'firstChild', {
  get() {
    return this.children[0] || null;
  },
});
ArtifactTab.prototype.appendChild = function (node) {
  node.parentNode = this;
  this.children.push(node);
  return node;
};
ArtifactTab.prototype.insertBefore = function (node) {
  return this.appendChild(node);
};
ArtifactTab.prototype.removeChild = function (node) {
  if (!this.children.includes(node)) throw new Error('узел не ребёнок вкладки артефакта');
  this.children = this.children.filter((other) => other !== node);
  node.parentNode = null;
  return node;
};
ArtifactTab.prototype.contains = function (node) {
  return node === this || this.children.includes(node);
};

// Кнопка шима на вкладке: атрибут ставится и через setAttribute, и как свойство dataset.
function artifactButton(tab) {
  const found = [];
  const walk = (node) => {
    if (!node) return;
    const attr = node.getAttribute && node.getAttribute(ARTIFACT_BUTTON_ATTR);
    const dataset = node.dataset && node.dataset.zcodeArtifactOpen;
    if (attr !== null && attr !== undefined || dataset !== undefined) found.push(node);
    for (const child of node.children || []) walk(child);
  };
  for (const child of tab.children) walk(child);
  return found[0] || null;
}

const localStorage = {
    getItem: (key) => (Object.hasOwn(env.store, key) ? env.store[key] : null),
    setItem: (key, value) => {
      env.writes += 1;
      env.storeWrites.push(key);
      if (env.failWrites) throw new Error('QuotaExceededError');
      env.store[key] = String(value);
    },
    removeItem: (key) => {
      env.storeWrites.push(key);
      if (env.failWrites) throw new Error('QuotaExceededError');
      delete env.store[key];
    },
  };

  function WebSocket(url, protocols) {
    this.url = url;
    this.protocols = protocols;
    this.handlers = {};
    // Кадры, которые страница отдала в соединение: записываются как есть, включая двоичные.
    this.sent = [];
  }
  WebSocket.prototype.addEventListener = function (type, handler) {
    (this.handlers[type] = this.handlers[type] || []).push(handler);
  };
  WebSocket.prototype.send = function (data) {
    this.sent.push(data);
  };
  WebSocket.prototype.emit = function (type) {
    (this.handlers[type] || []).slice().forEach((handler) => handler({ type }));
  };
  WebSocket.CONNECTING = 0;
  WebSocket.OPEN = 1;
  WebSocket.CLOSING = 2;
  WebSocket.CLOSED = 3;

  function MutationObserver(callback) {
    this.callback = callback;
    this.active = false;
    this.target = null;
    this.options = null;
    this.observe = (target, options) => {
      this.target = target;
      this.options = options || null;
      this.active = true;
      if (!observers.includes(this)) observers.push(this);
    };
    this.disconnect = () => {
      this.active = false;
    };
  }

  // Таймеры шима: сценарий видит, не осталось ли работы после выключения отсылок.
  const liveTimeouts = new Set();
  const shimSetTimeout = (handler, ms, ...args) => {
    let id;
    id = setTimeout(function () {
      liveTimeouts.delete(id);
      if (typeof handler === 'function') handler(...args);
    }, ms);
    liveTimeouts.add(id);
    return id;
  };
  const shimClearTimeout = (id) => {
    liveTimeouts.delete(id);
    clearTimeout(id);
  };

  // Шаги ожидания открытия (интервал 500 мс) в окружении с manualOpen: не идут по времени, их вызывает сценарий.
  let openSteps = [];
  // Шаги слежения прямого переключения (интервал 300 мс) в окружении с manualDirect: не идут по времени, их вызывает
  // сценарий.
  let directSteps = [];
  // Таймеры шима — и глобальные, и window.*: интервал опроса индекса не идёт по времени, его шаг сохраняется в
  // env.indexTick и вызывается сценарием; шаг ожидания открытия — в env.openStep, шаг слежения — в env.directStep.
  const timers = {
    setTimeout: shimSetTimeout,
    clearTimeout: shimClearTimeout,
    setInterval: (handler, ms) => {
      if (ms === OPEN_POLL_MS && options.manualOpen) {
        const id = `open-step-${openSteps.length}`;
        openSteps.push({ id, handler });
        return id;
      }
      if (ms === DIRECT_WATCH_MS && options.manualDirect) {
        const id = `direct-step-${directSteps.length}`;
        directSteps.push({ id, handler });
        return id;
      }
      if (ms !== INDEX_POLL_MS) return setInterval(handler, ms);
      env.indexStarts += 1;
      env.indexTick = handler;
      return 'index';
    },
    clearInterval: (id) => {
      if (typeof id === 'string' && id.startsWith('open-step-')) openSteps = openSteps.filter((step) => step.id !== id);
      else if (typeof id === 'string' && id.startsWith('direct-step-')) directSteps = directSteps.filter((step) => step.id !== id);
      else if (id === 'index') env.indexTick = null;
      else clearInterval(id);
    },
  };
  // Стиль страницы заглушки: переменные темы — их даёт сценарий (env.pageStyle); без них проба шима не читается.
  let theme = null;
  // fetch(blob:) страницы: байты лежат в env.blobs, ответ даёт arrayBuffer и blob с размером и типом.
// size можно задать отдельно: так сценарий превышения 50 МБ не держит в памяти сам файл.
async function pageFetch(url) {
  const key = String(url);
  env.fetchCalls.push(key);
  const blob = env.blobs[key];
  if (!blob) {
    return {
      ok: false,
      status: 404,
      arrayBuffer: async () => new ArrayBuffer(0),
      blob: async () => ({ size: 0, type: '', arrayBuffer: async () => new ArrayBuffer(0) }),
    };
  }
  if (blob.delay) await wait(blob.delay);
  const bytes = blob.bytes instanceof Uint8Array ? blob.bytes : Uint8Array.from(blob.bytes || []);
  const buffer = bytes.buffer.slice(bytes.byteOffset, bytes.byteOffset + bytes.byteLength);
  const type = blob.type || '';
  const size = blob.size === undefined ? bytes.length : blob.size;
  return {
    ok: true,
    status: 200,
    arrayBuffer: async () => buffer.slice(0),
    blob: async () => ({ size, type, arrayBuffer: async () => buffer.slice(0) }),
  };
}
const window = Object.assign(listenerBag(windowListeners), {
    document,
    // Высота окна страницы: рамки названий сравниваются с ней — строка на экране или нет.
    innerHeight: 800,
    WebSocket,
    Notification: function NativeNotification() {},
    fetch: pageFetch,
    btoa: (text) => Buffer.from(String(text), 'binary').toString('base64'),
    atob: (text) => Buffer.from(String(text), 'base64').toString('binary'),
    KeyboardEvent: function KeyboardEvent(type, init = {}) {
      this.type = type;
      this.key = init.key || '';
      this.isTrusted = false;
      // Время события — для проверки пауз между повторами.
      this.at = clockNow;
    },
    matchMedia: bare ? undefined : matchMedia,
    ZcodeNative: { postMessage: (raw) => env.sent.push(JSON.parse(raw)) },
    // Таблицы шима — списки из ресурсов приложения, как их ставит нативная сторона перед шимом
    // (ZcodeShim.tablesScript); noTables — ставки не было, tables — списки сценария.
    ZcodeShimTables: options.noTables ? undefined : options.tables || SHIM_TABLES,
    // Вычисленный стиль: у элемента с классом — свойства этого класса из env.styles; элемент с переменной темы
    // в свойстве читает её значение из env.pageStyle.
    getComputedStyle: (node) =>
      themedStyle(node, theme, {
        ...DEFAULT_STYLE,
        position: (node && node.position) || 'relative',
        ...(node && node.className && env.styles[node.className] ? env.styles[node.className] : undefined),
      }),
    requestAnimationFrame: bare ? undefined : requestAnimationFrame,
    cancelAnimationFrame: bare ? undefined : cancelAnimationFrame,
    NodeFilter: bare ? undefined : NODE_FILTER,
    ...timers,
  });
  window.window = window;

  // Событие мыши для синтетических mouseenter и mouseleave шима: важен только тип.
  function MouseEvent(type) {
    this.type = type;
    this.isTrusted = false;
  }
  // Часы шима: Date передаётся параметром new Function и затеняет глобальный — срок повтора
  // автопрокрутки (2,2 с) не ждётся по-настоящему, сценарий подвигает время (env.clock).
  let clockNow = Date.now();
  const ShimDate = { now: () => clockNow };

  function install() {
    // Глобалы страницы передаются параметрами: шим работает только с ними. Таймеры — те же функции, что у window:
    // в браузере глобальные setTimeout и setInterval суть window.*, и сценарий с manualOpen заменяет ими шаг
    // ожидания открытия.
    new Function(
      'window',
      'document',
      'localStorage',
      'MutationObserver',
      'WebSocket',
      'Document',
      'Element',
      'setTimeout',
      'clearTimeout',
      'setInterval',
      'clearInterval',
      'MouseEvent',
      'Date',
      'fetch',
      'requestAnimationFrame',
      'cancelAnimationFrame',
      'NodeFilter',
      shim,
    )(
      window,
      document,
      localStorage,
      MutationObserver,
      WebSocket,
      Document,
      bare ? undefined : Element,
      timers.setTimeout,
      timers.clearTimeout,
      timers.setInterval,
      timers.clearInterval,
      MouseEvent,
      ShimDate,
      pageFetch,
      bare ? undefined : requestAnimationFrame,
      bare ? undefined : cancelAnimationFrame,
      bare ? undefined : NODE_FILTER,
    );
  }
  install();

  Object.assign(env, {
    window,
    document,
    nativeWebSocket: WebSocket,
    install,
    fire,
    mutate: (records) => {
      const list = records === undefined ? [] : Array.isArray(records) ? records : [records];
      observers.filter((observer) => observer.active).forEach((observer) => observer.callback(list));
    },
    // Слой сообщений отсылок: position static сценарий задаёт отдельно; scope — запасная область панели.
    mountRefsLayer({ positioned = true, rect, scope = false, sessionId = '' } = {}) {
      const host = new MiniElement('div', { 'data-v4-timeline-message-layer': '' });
      host.className = 'zcode-refs-layer';
      host.position = positioned ? 'relative' : 'static';
      if (rect) host._rect = { ...host._rect, ...rect };
      if (scope) {
        const pane = new MiniElement('div', {
          'data-session-pane-root': '',
          'data-session-id': sessionId,
        });
        pane.appendChild(host);
        document.documentElement.appendChild(pane);
        env.refScope = pane;
      } else {
        document.documentElement.appendChild(host);
      }
      env.refLayer = host;
      return host;
    },
    refElement(tag, attrs, parent, rect) {
      const element = new MiniElement(tag, attrs);
      if (rect) element._rect = { ...element._rect, ...rect };
      if (parent) parent.appendChild(element);
      return element;
    },
    refText(parent, text, rects) {
      const node = new MiniText(text);
      if (rects) node.__rects = rects.map((rect) => ({ ...rect }));
      if (parent) parent.appendChild(node);
      return node;
    },
    refOverlay() {
      if (!env.refLayer) return null;
      return env.refLayer.children.find((child) => child.id === 'zcode-agent-refs-layer') || null;
    },
    refPlaques() {
      const overlay = env.refOverlay();
      return overlay ? overlay.children.filter((child) => child.nodeType === 1) : [];
    },
    refStyle() {
      return env.head.children.find((node) => node.id === 'zcode-agent-refs')?.textContent ?? null;
    },
    clickNode(node) {
      if (!node) return;
      if (typeof node.click === 'function') {
        node.click();
        return;
      }
      dispatchNodeEvent(node, { type: 'click', target: node, isTrusted: false });
    },
    frame: flushFrames,
    pendingFrames: () => rafs.size,
    pendingTimeouts: () => liveTimeouts.size,
    add(title, active, badge, key) {
      const row = new Row(title, active, badge, key);
      env.rows.push(row);
      return row;
    },
    // Строка лежит в блоке проекта списка — обёртке страницы с data-project-name; имя блока читает нажатие строки.
    inBlock(row, name) {
      row.project = name;
    },
    // Мобильная оболочка вендора: страница 'home' или 'chat', в шапке чата — кнопки с данными классами иконок.
    // Первая страница оболочки; повторная смена — showPage: после вызова env.shell хранит уже объект страницы.
    shell(page, icons) {
      return env.showPage(page, icons);
    },
    showPage(page, icons = []) {
      const buttons = icons.map((icon) => new Button(icon));
      env.shell = new Shell(page, buttons);
      return buttons;
    },
    // Дерево React с состоянием индекса: по умолчанию пустой список в статусе live.
    reactPage() {
      // Дерево одно на страницу: повторный вызов возвращает его же, приманки и состояние не теряются.
      if (!env.react) attachReact(env);
      return env.react;
    },
    // Панель открытого чата: data-session-id — идентификатор сессии или draft; null — панель закрыта.
    pane(sessionId) {
      env.paneRoot = sessionId === null ? null : { getAttribute: (name) => (name === 'data-session-id' ? sessionId : null) };
    },
    // Кнопка «Показать ещё»: hidden — скрытые строки [название, ключ]; возвращает кнопку.
    showMore(hidden = [], options = {}) {
      const button = new MoreButton(env, hidden, options);
      env.moreButtons.push(button);
      return button;
    },
    // Вкладка артефакта side view: сценарий задаёт вид (image/html), идентификаторы, версию и заголовок.
    artifactTab(options = {}) {
      const tab = new ArtifactTab(options);
      env.artifactTabs.push(tab);
      return tab;
    },
    // Кнопка шима на вкладке: null, пока её нет.
    artifactButton(tab) {
      return artifactButton(tab);
    },
    // Сообщения artifact в порядке отправки.
    artifactMessages() {
      return env.sent.filter((message) => message.m === 'artifact');
    },
    // Один шаг ожидания открытия в окружении с manualOpen: интервал 500 мс без времени.
    openStep: () => openSteps.slice().forEach((step) => step.handler()),
    // Один шаг слежения прямого переключения в окружении с manualDirect: интервал 300 мс без времени.
    directStep: () => directSteps.slice().forEach((step) => step.handler()),
    // Длинная строка с бегущей строкой названия: рамка .task-title-marquee с дорожкой; rect — положение
    // рамки на экране, enters и leaves — счётчики событий строки. Спиннер состояния живёт на строке:
    // анимации рамки и её дорожки — getAnimations рамки, спиннера — getAnimations строки.
    marqueeRow(title, rect = { top: 10, bottom: 50 }) {
      const row = new Row(title, false, false, null);
      row.rect = rect;
      row.enters = 0;
      row.leaves = 0;
      const track = {
        hasAttribute: (name) => name === SCROLL_TRACK_ATTR,
      };
      const box = {
        track,
        firstElementChild: track,
        hasAttribute: () => false,
        getBoundingClientRect: () => row.rect,
        closest: (selector) => (selector.includes(ROW_QUERY) ? row : null),
        getAnimations: () =>
          animations.filter((entry) => entry.owner === box || entry.owner === track).map((entry) => entry.animation),
      };
      row.box = box;
      env.rows.push(row);
      return row;
    },
    // Таймер вендора (1 с) истёк: строки едут — по две анимации на строку.
    vendorWait() {
      vendorTimers.slice().forEach((timer) => vendorAnimate(timer.row));
      vendorTimers = [];
    },
    stopVendor(row) {
      vendorTimers = vendorTimers.filter((timer) => timer.row !== row);
      vendorStop(row);
    },
    // Подвинуть время шима: срок повтора автопрокрутки не ждётся по-настоящему.
    clock(advance) {
      clockNow += advance;
    },
    now: () => clockNow,
    get animate() {
      return Element.prototype.animate;
    },
    // Плашка переподключения: true — страница не соединена, false — плашки нет.
    reconnect(shown) {
      env.reconnectNotice = shown ? {} : null;
    },
    save(title) {
      env.store[LAST_KEY] = JSON.stringify({ title });
    },
    // Текст черновика нового чата в хранилище вендора: пустой текст удаляет область, как запись страницы.
    draft(text) {
      let record = {};
      try { record = JSON.parse(env.store[DRAFT_PROJECT_KEY] || '{}'); } catch (error) {}
      const scopes = record && record.scopes && typeof record.scopes === 'object' ? { ...record.scopes } : {};
      if (typeof text === 'string' && text.trim()) {
        scopes.__draft__ = { ...(scopes.__draft__ || {}), text, updatedAt: clockNow };
      } else {
        delete scopes.__draft__;
      }
      if (Object.keys(scopes).length) env.store[DRAFT_PROJECT_KEY] = JSON.stringify({ ...record, scopes });
      else delete env.store[DRAFT_PROJECT_KEY];
    },
    // Кнопка «Новый чат» списка: quiet — вендор принял нажатие, но страницу не сменил.
    taskNewButton({ quiet = false } = {}) {
      const button = {
        clicks: 0,
        click() {
          this.clicks += 1;
          if (quiet) return;
          env.showPage('chat', ['.lucide-arrow-left']);
          env.pane('draft');
          env.mutate();
        },
      };
      env.taskNew = button;
      return button;
    },
    // Чат, открытый в момент закрытия приложения: с такой записью настройка запуска открывает его снова.
    saveOpen(key, title, session = '') {
      env.store[OPEN_KEY] = JSON.stringify({ key, title, session });
    },
    saved() {
      try {
        return JSON.parse(env.store[LAST_KEY] || 'null').title;
      } catch (error) {
        return undefined;
      }
    },
    diags: () => env.sent.filter((message) => message.m === 'diag').map((message) => message.k),
    // Стиль страницы: вычисленные значения переменных темы — их читает проба шима. Без вызова стиль не читается;
    // повторный вызов — смена темы или размера шрифта страницы.
    pageStyle(values) {
      theme = values;
    },
    // Число живых наблюдателей мутаций: disconnect снимает наблюдателя, повторная настройка не плодит их.
    observerCount: () => observers.filter((observer) => observer.active).length,
    listenerCount: (type) =>
      (windowListeners[type] || []).length + (documentListeners[type] || []).length,
    setHidden(hidden) {
      visibility = hidden ? 'hidden' : 'visible';
      fire('visibilitychange');
    },
    prototypeVisibility: () => Document.prototype.visibilityState,
    prototypeHidden: () => Document.prototype.hidden,
    // Выборка кружков индикатора — как в бандле вендора; следом шим ждёт запрос reduce.
    circles: () => Element.prototype.querySelectorAll.call(null, 'circle'),
    // Родной matchMedia: с ним сравнивают список, который шим отдал странице.
    matchMedia,
    get queryAll() {
      return Element.prototype.querySelectorAll;
    },
    setReduceMotion(value) {
      reduceMotion = value;
      // Системное событие получают все родные списки о движении.
      for (const [media, list] of mediaLists) {
        if (/prefers-reduced-motion/.test(media)) list.emit();
      }
    },
    head,
    style: () => styleOf(head),
    rootStyle: () => styleOf(document.documentElement),
  });
  return env;
}

/** Уведомление страницы и ушедшее из конструктора сообщение моста — синхронно, как его видит страница. */
function notify(env, title, options) {
  const before = env.sent.length;
  new env.window.Notification(title, options);
  const message = env.sent.slice(before).find((sent) => sent.m === 'notify');
  check(message, `конструктор Notification не отправил notify: ${title}`);
  return message;
}

/** Запасной путь: уведомление разбирается списками шима из ресурсов приложения, id пустой. */
function expectFallback(env, note) {
  env.add('Отчёт', true);
  env.add('Альфа', true, true);
  const done = notify(env, 'Задача завершена', { body: 'Задача: Отчёт', tag: 'task-1' });
  check(!done.id, `${note}: уведомлению приписан id: ${JSON.stringify(done)}`);
  check(done.task === 'Отчёт', `${note}: название задачи не из встроенных префиксов: ${JSON.stringify(done)}`);
  check(done.open === 0, `${note}: чат «Отчёт» признан открытым на списке: ${JSON.stringify(done)}`);
  const input = notify(env, 'Требуется ваш ответ', { body: 'Вопрос' });
  check(!input.id && input.open === 0, `${note}: вопрос на списке признан открытым чатом: ${JSON.stringify(input)}`);
  // Локали 4.2.0 шим знает и без таблицы страницы: списки из ресурсов приложения стоят в окне (ZcodeShimTables).
  const turkish = notify(env, 'Görev tamamlandı', { body: 'Görev: Отчёт' });
  check(
    !turkish.id && turkish.task === 'Отчёт' && turkish.open === 0,
    `${note}: заголовок локали 4.2.0 не разобран списками из ресурсов: ${JSON.stringify(turkish)}`,
  );
}

/** Таблицы нет: запасной путь и счётчик strings_missing. */
async function expectNoTable(env, note) {
  expectFallback(env, note);
  const missing = await waitFor(() => env.diags().includes('strings_missing'), LOAD_TIMEOUT_MS);
  check(missing, `${note}: нет счётчика strings_missing: ${env.diags()}`);
  check(!env.diags().includes('strings_ready'), `${note}: таблица признана найденной: ${env.diags()}`);
  // Счётчик уходит один раз за период без таблицы, а не на каждом уведомлении.
  const missingTimes = env.diags().filter((name) => name === 'strings_missing').length;
  check(missingTimes === 1, `${note}: счётчик strings_missing ушёл ${missingTimes} раз, ожидается один`);
}

/** Элемент индекса сессий: идентификатор, название и ожидание — вид и идентификатор взаимодействия. */
function session(sessionId, title, pending) {
  return { sessionId, title, phase: 'running', ...(pending ? { pendingInteraction: pending } : {}) };
}

const pending = (kind, interactionId, toolName) => ({ interactionId, kind, ...(toolName ? { toolName } : {}) });
/** Задача в терминальной фазе: завершена успешно (по умолчанию), прервана или упала; четвёртый
 * аргумент — фоновая работа завершённого сеанса (hasBackgroundWork индекса). */
const finished = (sessionId, title, phase = 'completedSuccess', background = false) => ({
  sessionId,
  title,
  phase,
  ...(background ? { hasBackgroundWork: true } : {}),
});
/** Сообщения stats об окружении в виде «активные/требующие внимания», по порядку отправки. */
const statsOf = (env) => env.sent.filter((message) => message.m === 'stats').map((message) => `${message.active}/${message.attention}`);
/** Ключи хранилища с записями чисел уведомления: прежней непросмотренных и открытых ошибок. */
const statRecords = (store) => Object.keys(store).filter((key) => key === UNSEEN_KEY || key === ERROR_KEY);
// Сообщения status об окружении: каждый список — коды и названия его чатов через «;», по порядку отправки.
const statusesOf = (env) =>
  env.sent
    .filter((message) => message.m === 'status')
    .map((message) => message.items.map((item) => `${item.code}:${item.title}`).join(';'));
// Сообщения order об окружении: ранги списка слежения, по порядку отправки.
const ordersOf = (env) => env.sent.filter((message) => message.m === 'order');
// Элементы последнего сообщения status — с признаками pin/bg, которых не видно в statusesOf.
const statusItemsOf = (env) => (env.sent.filter((message) => message.m === 'status').at(-1) || { items: [] }).items;
// Список слежения по задачам дерева: идентификатор и название; ранг считает шим.
const watchTasks = (env, tasks) =>
  env.window.ZcodeShim.watchChats(tasks.map((item) => ({ id: item.taskId, title: item.title })));
// Идентификаторы в порядке ранга последнего сообщения order: так виден полный порядок страницы.
const pageOrderOf = (env) => {
  const message = ordersOf(env).at(-1);
  if (!message) return [];
  return message.items.slice().sort((a, b) => a.r - b.r).map((item) => item.id);
};
/** Сообщения link об окружении: 1 — страница соединена, 0 — нет; по порядку отправки. */
const linksOf = (env) => env.sent.filter((message) => message.m === 'link').map((message) => message.on);
// Сообщения link с точным состоянием транспорта страницы: «on/state» по порядку отправки; без состояния — «on/-».
const linkStatesOf = (env) =>
  env.sent.filter((message) => message.m === 'link').map((message) => `${message.on}/${message.state ?? '-'}`);
// Сообщения экрана неудачи: причина либо null — экрана нет.
const failsOf = (env) => env.sent.filter((message) => message.m === 'fail').map((message) => message.reason);

/** Сообщения notify, построенные шимом по индексу: конструктор страницы в этих сценариях не вызывается. */
const notifiesOf = (env) => env.sent.filter((message) => message.m === 'notify');

const times = (env, name) => env.diags().filter((other) => other === name).length;

// Кадр телеметрии страницы вендора: событие в payload с типом telemetry-report.
const telemetryFrame = (event) =>
  JSON.stringify({ type: 'data', payload: { zcode_type: 'telemetry-report', event }, client_ts: 1 });
// Сокет страницы через обёртку шима.
const telemetrySocket = (env) => new env.window.WebSocket('wss://zcode.z.ai/api/v1/remote/ws2');

// Сообщения style об окружении: по порядку отправки.
const stylesOf = (env) => env.sent.filter((message) => message.m === 'style');
// Сообщения style равны ожидаемым по полям — каким бы ни был порядок ключей.
const sameStyles = (env, expected) =>
  stylesOf(env).length === expected.length &&
  stylesOf(env).every(
    (message, at) =>
      JSON.stringify(Object.entries(message).sort()) === JSON.stringify(Object.entries(expected[at]).sort()),
  );
// Считает элементы, поставленные шимом в корневой элемент после вызова: проба стиля — единственный такой.
function countProbes(env) {
  const root = env.document.documentElement;
  const appendChild = root.appendChild;
  let count = 0;
  root.appendChild = (node) => {
    count += 1;
    return appendChild.call(root, node);
  };
  return () => count;
}
// Сообщения шима о странице: открытый чат, черновик или список.
const chatsOf = (env) => env.sent.filter((message) => message.m === 'chat');
// Сессия панели страницы: data-session-id, без панели null — так сценарии видят переключение.
const paneOf = (env) => (env.paneRoot ? env.paneRoot.getAttribute('data-session-id') : null);
// Отчёты шима о названиях чатов из списка слежения: по порядку отправки.
const titlesOf = (env) => env.sent.filter((message) => message.m === 'title');
// Сообщения icon об окружении: контуры и цвета ролей, по порядку отправки.
const iconsOf = (env) => env.sent.filter((message) => message.m === 'icon');
// Шим ответил о значках: нашёл или не нашёл.
const iconsDone = (env) =>
  waitFor(() => ['icons_ready', 'icons_missing'].some((name) => env.diags().includes(name)), LOAD_TIMEOUT_MS);
// Запись открытого чата: без записи null.
const openChatOf = (env) => {
  try {
    return JSON.parse(env.store[OPEN_KEY] || 'null');
  } catch (error) {
    return undefined;
  }
};
/**
 * Запись о вопросах дерева без момента показа: идентификатор задачи → запись. «Счётчики» — дерево показало
 * уведомление, индекс показ ещё не принял; «=счётчики» — то же, но чат после показа открывали; «~счётчики» — задачу
 * ведёт индекс. Порядок — как в хранилище (список пар по порядку появления); без записи null, запись иного вида —
 * undefined.
 */
const pendingShown = (env) => {
  try {
    const pairs = JSON.parse(env.store[PENDING_KEY] || 'null');
    if (!Array.isArray(pairs)) return pairs ? undefined : null;
    return Object.fromEntries(pairs.map(([id, record]) => [id, record.replace(/@\d+$/, '')]));
  } catch (error) {
    return undefined;
  }
};

/**
 * Страница с индексом, включённым опросом и — если задано tree — деревом задач; к моменту возврата таблица
 * переводов загружена.
 */
async function indexPage(
  shim,
  chunk,
  { lang = 'ru-RU', store, sessions = [], status = 'live', pane = null, tree, projects, config = {} } = {},
) {
  const env = makeEnv(shim, chunk, store ? { store } : {});
  env.lang = lang;
  env.reactPage().set(sessions, status);
  // Дерева нет, пока сценарий его не задал: страница его ещё не построила.
  if (tree) env.reactPage().setTree(tree, projects);
  env.pane(pane);
  env.window.ZcodeShim.configure({ bypass: false, reopen: false, allChats: true, ...config });
  check(typeof env.indexTick === 'function', 'опрос индекса не запущен');
  await waitFor(() => env.diags().includes('strings_ready'), LOAD_TIMEOUT_MS);
  return env;
}

// Открытый чат: нажатие на строку списка, затем страница чата с панелью; шим называет чат в отложенном колбэке.
async function enterChat(env, row, sessionId) {
  row.click();
  env.showPage('chat', ['.lucide-arrow-left', '.lucide-sun']);
  env.pane(sessionId);
  env.mutate();
  await waitFor(() => chatsOf(env).length > 0, 800);
}

// Задачи дерева страницы — как у провайдера контекста над мобильной оболочкой: идентификатор задачи равен
// идентификатору сессии панели; ключ проекта — identity без краевых пробелов, иначе путь.
const TASKS = [
  { taskId: 'sess-a', title: 'Альфа', workspacePath: '/ws', workspaceIdentity: '' },
  { taskId: 'sess-b', title: 'Бета', workspacePath: '/ws', workspaceIdentity: '  ', unreadAt: 123 },
  { taskId: 'sess-c', title: 'Гамма', workspacePath: '/other', workspaceIdentity: 'other-host' },
];
/** Ключ строки вида по группам: кодированный «<ключ проекта>\0<taskId>». */
const groupedKey = (task) =>
  encodeURIComponent(`${(task.workspaceIdentity || '').trim() || task.workspacePath}\u0000${task.taskId}`);
// Проект дерева задач: открытый проект компьютера local.
const PROJECT = { id: 'proj-main', hostId: 'local' };
// Ключ, под которым вендор приклеивает к задаче дерева её активность.
const ACTIVITY_KEY = '__zcodeSessionActivity';
/**
 * Задача дерева страницы — как у провайдера контекста: идентификатор задачи равен идентификатору сессии панели.
 * Активность (фаза хода phase, фоновая работа background, счётчики ожиданий permissions и inputs, время lastActivityAt
 * — at) приклеена к задаче, как это делает вендор. project — проект компьютера (по умолчанию открытый PROJECT),
 * null — чат вне проектов («Задачи»); archived — архивная; unreadAt — отметка компьютера о непросмотренном
 * завершении. Рабочее пространство задачи — её проект, для чата вне проектов — черновик.
 */
function task(
  taskId,
  title,
  {
    project = PROJECT.id,
    hostId = 'local',
    phase,
    background = false,
    permissions = 0,
    inputs = 0,
    at,
    unreadAt,
    archived = false,
    pinned = false,
    createdAt,
    updatedAt = 0,
  } = {},
) {
  const live = phase || background || permissions || inputs;
  return {
    taskId,
    hostId,
    projectId: project,
    workspacePath: project === null ? `/drafts/${taskId}` : `/ws/${project}`,
    workspaceIdentity: '',
    title,
    ...(archived ? { archived: true } : {}),
    ...(pinned ? { pinned: true } : {}),
    ...(createdAt === undefined ? {} : { createdAt }),
    ...(unreadAt === undefined ? {} : { unreadAt }),
    updatedAt,
    ...(live || at !== undefined
      ? {
          [ACTIVITY_KEY]: {
            ...(phase ? { phase } : {}),
            ...(background ? { hasBackgroundWork: true } : {}),
            ...(permissions || inputs
              ? { pendingInteractions: { permissionCount: permissions, userInputCount: inputs } }
              : {}),
            ...(at === undefined ? {} : { lastActivityAt: at }),
          },
        }
      : {}),
  };
}

/**
 * Волокна React под общим корнем с индексом (env.react) — как на странице вендора: провайдер контекста с деревом
 * задач {tree, factTree}, под ним оболочка с пропсом renderTaskHome и сама секция. Открытие задачи — вызовы вендора из его функции открытия задачи (бандлы
 * 4.0.0 и 4.2.0): уведомление onWebRemoteTaskOpen({crossWorkspace}), выбор onSelectTask(workspacePath, taskId,
 * workspaceIdentity) и состояние просмотра switcher.updateMobileViewState(ключ пространства, taskId). Журналы:
 * order — виды вызовов по порядку, notified — уведомления, selected — аргументы выбора, views — аргументы
 * состояния просмотра; given — переходы, которые элемент получил от шима. Другое рабочее пространство — ветка
 * вендора из той же функции: состояние переключения onWebRemoteTaskSwitchingChange и переключатель
 * switcher.switchWorkspace(ключ пространства, {taskId, taskHostId?, mobileNavigationIntent,
 * markTaskReadExpectedUnreadAt?}); журналы — switches (состояния по порядку) и workspaces ([ключ, аргументы]).
 * Выбор меняет панель (data-session-id):
 * переключение проверяют по странице, а не по журналу; уведомление панель не меняет. stale — после перерисовки:
 * волокно секции держит возврат на прежнего родителя, актуальные пропсы — у его alternate, прежний провайдер
 * остаётся с прежним значением дерева. fail — выбор бросает
 * ('throw'), принимает вызов и ничего не меняет ('quiet') или и выбор, и переключатель возвращают отклонённые
 * обещания ('reject'). select — у элемента нет onSelectTask; switcher — нет переключателя; notify — нет уведомления;
 * provider — дерева у провайдера нет; projects — проекты дерева (по умолчанию ни одного: задача с проектом —
 * задача удалённого проекта). workspace — путь и identity элемента сайдбара: ключ активного пространства.
 * other — ответ переключателя на другое пространство: 'ok' (по умолчанию) — приложение пересоздано с задачей
 * (пространство элемента становится пространством задачи), 'quiet' — обещание исполнено, страница прежняя,
 * 'lost' — пересоздано без задачи (черновик), 'reject' — отклонённое обещание, 'throw' — исключение при вызове;
 * delay — сколько переключатель ждёт моста, load — сколько новое приложение рисует экран загрузки (страницы
 * чата нет), в миллисекундах.
 * Дерево провайдера — задачи и проекты параметров: заданное setTree дерево заменяется. Журнал given пишет и
 * диагностика списка (она зовёт renderTaskHome до первого ушедшего счётчика): сценарии с тиками опроса после
 * вызова given не проверяют.
 * transport — состояние транспорта страницы (строка автомата вендора): на волокне оболочки появляется хук магазина
 * useSyncExternalStore — queue.value снимок отрисовки, getSnapshot читает живое значение env.transport; хук доступен
 * как env.transportHook. decoy — перед ним хук другого магазина (строка вне списка состояний транспорта). Без
 * transport хука нет. Секция мобильной раскладки в документе — только после env.showPage: без неё (широкое окно)
 * волокно оболочки ищут обходом от корня.
 */
function fiberShell(
  env,
  {
    tasks = TASKS,
    projects = [],
    stale = false,
    fail = '',
    provider = true,
    select = true,
    switcher = true,
    notify = true,
    newTask = 'ok',
    other = 'ok',
    delay = 0,
    load = 0,
    workspace = { path: '/ws', identity: '' },
    transport = null,
    decoy = false,
  } = {},
) {
  const order = [];
  const notified = [];
  const selected = [];
  const views = [];
  // Другое рабочее пространство: состояния переключения и вызовы переключателя с аргументами; waiting —
  // запросы моста в полёте: новый запрос отменяет прежний, как вендор.
  const switches = [];
  const workspaces = [];
  const waiting = [];
  const created = [];
  const given = [];
  // Журнал пишет только актуальное волокно: устаревшее оставляло бы строку.
  const journal = (kind, log, value, fresh) => {
    if (!fresh) {
      order.push(`устаревшее волокно: ${kind}`);
      return;
    }
    order.push(kind);
    log.push(value);
  };
  // renderTaskHome — чистая функция оболочки: строит элемент сайдбара с ручками вендора.
  const renderTaskHome = (fresh) => (controls) => {
    given.push(controls);
    return {
      props: {
        workspacePath: workspace.path,
        workspaceIdentity: workspace.identity,
        onWebRemoteTaskOpen: notify
          ? (notice) => {
              journal('notice', notified, notice, fresh);
            }
          : undefined,
        onSelectTask: select
          ? (path, taskId, identity) => {
              journal('select', selected, [path, taskId, identity], fresh);
              if (!fresh) return;
              if (fail === 'throw') throw new Error('сбой вендора');
              // Как handleSelectTask вендора: выбранная задача становится активной — панель показывает её сессию.
              if (fail === 'quiet') return;
              env.pane(taskId);
              return fail === 'reject' ? Promise.reject(new Error('сбой выбора вендора')) : undefined;
            }
          : undefined,
        onWebRemoteTaskSwitchingChange: notify
          ? (on) => {
              journal('switching', switches, on, fresh);
            }
          : undefined,
        onCreateTask: newTask === 'absent'
          ? undefined
          : (arg) => {
              journal('create', created, arg, fresh);
              if (!fresh) return;
              if (newTask === 'throw') throw new Error('сбой создания черновика');
              if (newTask === 'quiet') return;
              env.pane('draft');
              return newTask === 'reject' ? Promise.reject(new Error('сбой создания черновика')) : undefined;
            },
        webRemoteControlWorkspaceSwitcher: switcher
          ? {
              updateMobileViewState: (key, taskId) => {
                journal('view', views, [key, taskId], fresh);
                return fail === 'reject' ? Promise.reject(new Error('сбой переключателя вендора')) : undefined;
              },
              // Ветка вендора для другого рабочего пространства. Переключатель ждёт моста (delay), затем вендор
              // пересоздаёт приложение: пока оно грузится (load), страницы чата нет, затем — чат с задачей, lost —
              // черновик. После пересоздания пространство элемента — пространство задачи: чат стал «своим».
              switchWorkspace: (key, options) => {
                journal('workspace', workspaces, [key, options], fresh);
                if (!fresh) return undefined;
                if (other === 'throw') throw new Error('сбой переключателя вендора');
                return new Promise((resolve, reject) => {
                  // Новый запрос моста отменяет прежний — тот отвечает ошибкой версии.
                  waiting.splice(0).forEach((abort) => abort(new Error('Web remote control version changed')));
                  let abort;
                  const timer = setTimeout(() => {
                    waiting.splice(waiting.indexOf(abort), 1);
                    if (other === 'reject') {
                      reject(new Error('мост рабочего пространства не ответил'));
                      return;
                    }
                    if (other === 'quiet') {
                      resolve();
                      return;
                    }
                    const opened = tasks.find((item) => item && item.taskId === options.taskId) || {};
                    workspace.path = opened.workspacePath || '';
                    workspace.identity = opened.workspaceIdentity || '';
                    const show = () => {
                      env.showPage('chat', ['.lucide-arrow-left']);
                      env.pane(other === 'lost' ? 'draft' : options.taskId);
                      env.mutate();
                      resolve();
                    };
                    if (!load) {
                      show();
                      return;
                    }
                    env.shell = null;
                    env.pane(null);
                    env.mutate();
                    setTimeout(show, load);
                  }, delay);
                  // Отмена новым запросом снимает таймер: отменённый переключатель уже ничего не пересоздаёт.
                  abort = (error) => {
                    clearTimeout(timer);
                    reject(error);
                  };
                  waiting.push(abort);
                });
              },
            }
          : undefined,
      },
    };
  };
  const attach = (fiber) => {
    Object.defineProperty(env.shell, FIBER_PREFIX + 'shell', {
      value: fiber,
      enumerable: true,
      configurable: true,
    });
  };
  const tree = provider ? { value: { tree: { tasks, projects }, factTree: {} } } : {};
  // Хук магазина транспорта на волокне оболочки — как useSyncExternalStore в React 19: memoizedState — снимок
  // отрисовки, queue = { value, getSnapshot } — общий у отрисовок объект, живое значение читает getSnapshot.
  const transportHook =
    transport === null
      ? null
      : {
          memoizedState: transport,
          baseState: null,
          queue: { value: transport, getSnapshot: () => env.transport },
          next: null,
        };
  env.transport = transport;
  env.transportHook = transportHook;
  // Посторонний хук — другой магазин с функцией снимка: в цепочке он стоит раньше хука транспорта.
  const transportHooks =
    transportHook && decoy
      ? { memoizedState: 'light', baseState: null, queue: { value: 'light', getSnapshot: () => 'light' }, next: transportHook }
      : transportHook;
  // Оболочка висит под общим корнем (env.react): провайдер — сосед компонента с хуками, под ним оболочка и секция.
  // От корня шим обходит дерево и находит и индекс, и дерево задач.
  const react = env.reactPage();
  const { context, current: root, hooks } = react;
  if (!stale) {
    const section = { memoizedProps: {}, return: null };
    const shell = { memoizedProps: { renderTaskHome: renderTaskHome(true) }, return: null, child: null };
    section.return = shell;
    shell.return = context;
    shell.memoizedState = transportHooks;
    context.memoizedProps = tree;
    context.child = shell;
    shell.child = section;
    root.stateNode.current = root;
    react.setProvider(context);
    attach(section);
    return { order, notified, selected, views, switches, workspaces, created, given };
  }
  // Перерисовка: провайдер получил новое дерево, остальные компоненты обновления не имеют. Новое дерево
  // волокон — оно же current (stateNode.current корня): корень → копия компонента с хуками → новый провайдер с
  // новым значением → новая оболочка. Поддерево секции пропущено: её волокно держит return на прежнего
  // родителя, актуальные пропсы — у alternate прежних родителей. Прежний провайдер остаётся с прежним
  // значением: так проверяют, что шим читает current, а не устаревшее дерево.
  const section = { memoizedProps: {}, return: null };
  const shell = { memoizedProps: { renderTaskHome: renderTaskHome(false) }, return: null, alternate: null };
  const shellNow = {
    memoizedProps: { renderTaskHome: renderTaskHome(true) },
    return: null,
    alternate: shell,
    child: section,
  };
  const contextNow = { memoizedProps: tree, return: null, alternate: context, child: shellNow };
  const hooksNow = {
    memoizedState: hooks.memoizedState,
    return: null,
    child: null,
    sibling: contextNow,
    alternate: hooks,
  };
  const rootNow = { return: null, alternate: root, child: hooksNow, stateNode: root.stateNode };
  // Хук магазина общий у обеих отрисовок: его читают и прежнее, и актуальное волокно оболочки.
  shell.memoizedState = transportHooks;
  shellNow.memoizedState = transportHooks;
  section.return = shell;
  context.child = shell;
  shell.child = section;
  // Прежняя оболочка остаётся под прежним провайдером, как до перерисовки: цепочка возвратов от секции не рвётся.
  shell.return = context;
  shellNow.return = contextNow;
  contextNow.return = rootNow;
  hooksNow.return = rootNow;
  shell.alternate = shellNow;
  context.alternate = contextNow;
  hooks.alternate = hooksNow;
  root.alternate = rootNow;
  root.stateNode.current = rootNow;
  react.setProvider(contextNow);
  attach(section);
  return { order, notified, selected, views, switches, workspaces, created, given };
}

/**
 * Мобильная оболочка открыта на пространство проекта proj-main (ключ пространства — путь /ws/proj-main): открытое
 * рабочее пространство шиму известно, граница «вне открытого пространства» считается по ключу задачи.
 */
function openShell(env, tasks, projects) {
  env.showPage('home');
  return fiberShell(env, { tasks, projects, workspace: { path: '/ws/proj-main', identity: '' } });
}

// --- Автоодобрение (пункт 7.45): настройки, шаги по карточке и окно подтверждения. ---
const AUTO_PROJECT_KEY = 'local::proj-main';

function autoConfig(overrides = {}) {
  return {
    autoApprove: {
      fullAccess: false,
      confirm: false,
      workflow: false,
      subagents: false,
      projects: [AUTO_PROJECT_KEY],
      ...overrides,
    },
  };
}

// Страница открытого чата с деревом задач и настройками автоодобрения.
async function autoPage(shim, { tree, projects, config, store, pane = 'sess-a', sessions } = {}) {
  return indexPage(shim, 'ready', {
    store,
    sessions,
    tree: tree || [task('sess-a', 'Отчёт')],
    projects: projects || [PROJECT],
    pane,
    config: config || autoConfig({ fullAccess: true, confirm: true, workflow: true, subagents: true }),
  });
}

// Шаг проверки шима со сдвигом часов: пауза 2 с после появления карточки не ждётся по-настоящему.
function autoStep(env) {
  env.clock(2100);
  env.indexTick();
}

function autoRun(env, steps = 5) {
  for (let step = 0; step < steps; step += 1) autoStep(env);
}

// Решение и действия для одной карточки в свежем окружении.
async function autoOutcome(shim, cardOptions, config) {
  const env = await autoPage(shim, { config });
  const card = env.permissionCard(cardOptions);
  autoRun(env);
  return { env, card, options: env.responses.map((response) => response.optionId) };
}

const autoDiags = (env) => env.sent.filter((message) => message.m === 'diag' && message.k === 'auto_approve');

// --- Автоодобрение неоткрытых чатов (пункт 7.46): кандидат, снимок слоя и окружение без переключения экрана. ---
const AUTO_PROJECTS = [{ id: 'proj-main', hostId: 'local', name: 'Проект' }];

/** Payload ожидающего разрешения в снимке слоя: вид, инструмент, опции и необязательные modeSwitch/origin. */
function autoPayload({ toolName = 'Bash', modeSwitch, origin, fullAccess = true, kind = 'permission' } = {}) {
  const payload = { kind, toolName, options: [{ optionId: 'allowOnce', kind: 'allowOnce' }] };
  if (fullAccess) payload.options.push({ optionId: 'fullAccess', kind: 'custom' });
  if (typeof modeSwitch === 'string') payload.modeSwitch = modeSwitch;
  if (origin) payload.origin = origin;
  return payload;
}

function peekRecord(interactionId, payload) {
  return { interactionId, kind: 'permission', payload };
}

function peekState(sessionId, records) {
  return { status: 'live', snapshot: { sessionId, pendingInteractions: records } };
}

/**
 * Открытый чат sess-a, готовая таблица переводов и — по умолчанию — контекст слоя данных. Кандидатов сценарий
 * добавляет после первого шага опроса: до подключения контекста их на странице не было.
 */
async function elsewherePage(shim, { config, projects, store, context = true, reply } = {}) {
  const env = await autoPage(shim, {
    tree: [task('sess-a', 'Отчёт')],
    projects: projects || AUTO_PROJECTS,
    config: config || autoConfig({ fullAccess: true, confirm: true, workflow: true, subagents: true }),
    store,
    sessions: [session('sess-a', 'Отчёт')],
    pane: 'sess-a',
  });
  const ctx = context ? env.contextProvider({ reply }) : null;
  return { env, ctx };
}

/** Тики опроса, пока условие не станет истинным: ответ команды может прийти обещанием после шага. */
async function tickUntil(env, predicate, { steps = 6, gap = 250, advance = 100 } = {}) {
  for (let step = 0; step < steps; step += 1) {
    if (predicate()) return true;
    env.clock(advance);
    env.indexTick();
    if (await waitFor(predicate, gap)) return true;
  }
  return predicate();
}

// --- Автоодобрение с заставкой (пункт 7.47): экран-источник, цель и сообщения заставки. ---
const approvingOf = (env) => env.sent.filter((message) => message.m === 'approving');
const switchDiags = (env) =>
  env.sent.filter((message) => message.m === 'diag' && message.k === 'auto_approve_switch');

async function waitStrings(env) {
  await waitFor(() => env.diags().includes('strings_ready'), LOAD_TIMEOUT_MS);
}

function approvalConfig(overrides = {}) {
  return autoConfig({ fullAccess: true, confirm: true, workflow: true, subagents: true, ...overrides });
}

/** Экран списка с целью за строкой: контекст слоя данных на списке недоступен, часть 3 идёт через список. */
async function approvalListPage(shim, { config, row = true } = {}) {
  const env = makeEnv(shim, 'ready', { manualOpen: true, manualDirect: true });
  env.reactPage().set([], 'live');
  env.reactPage().setTree([], AUTO_PROJECTS);
  env.showPage('home');
  env.pane(null);
  if (row) env.add('Соседний', false, false, '/ws/proj-main:sess-b');
  env.window.ZcodeShim.configure({
    bypass: false,
    reopen: false,
    allChats: true,
    ...(config || approvalConfig()),
  });
  await waitStrings(env);
  return env;
}

function armListTarget(env, { toolName = 'Bash' } = {}) {
  env.reactPage().set(
    [session('sess-b', 'Соседний', pending('permission', 'i-1', toolName))],
    'live',
  );
  env.reactPage().setTree([task('sess-b', 'Соседний', { permissions: 1 })], AUTO_PROJECTS);
  env.indexTick();
}

/**
 * Страница чата или черновика без контекста слоя данных: часть 2 недоступна, часть 3 открывает цель напрямую.
 * newTask — поведение onCreateTask: 'ok' показывает черновик, 'quiet' не меняет страницу, 'absent' — ручки нет.
 */
async function approvalChatPage(shim, { pane = 'sess-a', newTask = 'ok', config, openTask = true } = {}) {
  const env = makeEnv(shim, 'ready', { manualOpen: true, manualDirect: true });
  const baseTasks = openTask
    ? [task('sess-a', 'Отчёт'), task('sess-b', 'Соседний')]
    : [task('sess-b', 'Соседний')];
  env.reactPage().set(openTask ? [session('sess-a', 'Отчёт')] : [], 'live');
  env.reactPage().setTree(baseTasks, AUTO_PROJECTS);
  const [home] = env.showPage('chat', ['.lucide-arrow-left']);
  env.pane(pane);
  const fibers = fiberShell(env, {
    tasks: baseTasks,
    projects: AUTO_PROJECTS,
    workspace: { path: '/ws/proj-main', identity: '' },
    newTask,
  });
  // Контекст слоя есть, но заглядывание не удаётся: часть 2 отмечает неудачу, и запрос уходит пути с заставкой.
  const ctx = env.contextProvider();
  ctx.value.layer.acquire = () => {
    throw new Error('слой недоступен');
  };
  env.window.ZcodeShim.configure({
    bypass: false,
    reopen: false,
    allChats: true,
    ...(config || approvalConfig()),
  });
  await waitStrings(env);
  // Первый отложенный проход шима: страница-источник названа приложению до запуска заставки.
  await wait(200);
  return { env, fibers, home };
}

function armChatTarget(env, { openTask = true, toolName = 'Bash' } = {}) {
  const target = task('sess-b', 'Соседний', { permissions: 1 });
  const tasks = openTask ? [task('sess-a', 'Отчёт'), target] : [target];
  const sessions = openTask
    ? [session('sess-a', 'Отчёт'), session('sess-b', 'Соседний', pending('permission', 'i-1', toolName))]
    : [session('sess-b', 'Соседний', pending('permission', 'i-1', toolName))];
  env.reactPage().set(sessions, 'live');
  env.reactPage().setTree(tasks, AUTO_PROJECTS);
  env.indexTick();
}

async function waitApprovingOn(env) {
  const shown = await waitFor(() => approvingOf(env).some((message) => message.on === 1), 1000);
  check(shown, `заставка не показана: ${JSON.stringify(approvingOf(env))}`);
  return approvingOf(env);
}

/** Проходы опроса без двухсекундной паузы открытой карточки: путь заставки не должен от неё зависеть. */
async function settleApproving(env, rounds = 6) {
  for (let step = 0; step < rounds; step += 1) {
    env.clock(100);
    env.indexTick();
    await wait(40);
  }
}

// Окружение с загруженной таблицей переводов: настройка открытия артефактов задана, страница готова.
async function artifactEnv(shim, openArtifacts) {
  const env = makeEnv(shim, 'ready');
  env.lang = 'ru-RU';
  env.window.ZcodeShim.configure({ bypass: false, reopen: false, openArtifacts });
  const ready = await waitFor(() => env.diags().includes('strings_ready'), LOAD_TIMEOUT_MS);
  check(ready, `таблица переводов не загрузилась: ${env.diags()}`);
  return env;
}

const base64 = (bytes) => Buffer.from(bytes).toString('base64');

// --- 7.41: отсылки к другим чатам. Фикстуры повторяют 21 случай прототипа (check.cjs match). ---
const REF = {
  full: 'sess_test_aaaaaaaa-1111-2222-3333-444444444444',
  short: 'sess_test_bbbbbbbb-1111-2222-3333-555555555555',
  unknown: 'sess_test_cccccccc-1111-2222-3333-666666666666',
  own: 'sess_test_dddddddd-1111-2222-3333-777777777777',
  pairA: 'sess_test_1a2b3c4d-8888-4999-8aaa-888888888888',
  pairB: 'sess_test_1a2b3c4d-9999-4aaa-8bbb-999999999999',
  legacy: 'session_eeeeeeee-1111-2222-3333-888888888888',
  twinA: 'sess_test_ffffffff-1111-2222-3333-999999999991',
  twinB: 'sess_test_ffffffff-1111-2222-3333-999999999992',
  long: 'sess_test_12121212-1111-2222-3333-aaaaaaaaaaaa',
  shortTitle: 'sess_test_34343434-1111-2222-3333-bbbbbbbbbbbb',
  control: 'sess_test_c0c0c0c0-1111-2222-3333-cccccccccccc',
};
const REF_TITLE = {
  twin: 'ZCode Android: две задачи с одним названием',
  long: 'ZCode Android: разбор моста между страницей и приложением',
  short: 'Коротко',
};
const REF_TASKS = [
  { taskId: REF.full, title: 'Задача с полной отсылкой по идентификатору' },
  { taskId: REF.short, title: 'Задача с короткой отсылкой по идентификатору' },
  { taskId: REF.own, title: 'ZCode Android: открытый сейчас чат' },
  { taskId: REF.pairA, title: 'ZCode Android: первая задача пары с общим началом' },
  { taskId: REF.pairB, title: 'ZCode Android: вторая задача пары с общим началом' },
  { taskId: REF.legacy, title: 'Задача со старой формой идентификатора' },
  { taskId: REF.twinA, title: REF_TITLE.twin },
  { taskId: REF.twinB, title: REF_TITLE.twin },
  { taskId: REF.long, title: REF_TITLE.long },
  { taskId: REF.shortTitle, title: REF_TITLE.short },
  { taskId: REF.control, title: 'Контрольная задача отсылок' },
];
const refCut = (id) => id.slice(0, 13);
// Имя, текст, число отрезков-отсылок (без контрольной).
const REF_CASES = [
  ['полный идентификатор', `сессия ${REF.full} ждёт`, 1],
  ['сокращённый со знаком многоточия', `сессия ${refCut(REF.short)}… ждёт`, 1],
  ['сокращённый с тремя точками', `сессия ${refCut(REF.short)}... ждёт`, 1],
  ['первые восемь знаков без знаков обрыва', `сессия ${refCut(REF.short)} ждёт`, 1],
  ['идентификатор в скобках и с точкой', `запись (${REF.full}).`, 1],
  ['старая форма session_', `старая ${REF.legacy} ждёт`, 1],
  ['неизвестный идентификатор', `сессия ${REF.unknown} ждёт`, 0],
  ['три знака после префикса', 'строка sess_0f1 не отсылка', 0],
  ['открытый чат', `сессия ${REF.own} ждёт`, 0],
  ['сокращённый идентификатор пары', `исследователь ${refCut(REF.pairA)}… проверяет`, 1],
  ['полный идентификатор второй задачи пары', `исследователь ${REF.pairB} проверяет`, 1],
  ['одно название у двух задач', `чат «${REF_TITLE.twin}» завершён`, 1],
  ['длинное название', `чат «${REF_TITLE.long}» завершён`, 1],
  ['короткое название', `задача ${REF_TITLE.short} завершена`, 0],
  ['название внутри слова', `чат x${REF_TITLE.long}y завершён`, 0],
  ['название с переносом строки внутри', `чат «${REF_TITLE.long.replace(' ', '\n')}» завершён`, 0],
  ['идентификатор в разметке кода', `запись \`${REF.full}\` в тексте`, 1],
  ['две отсылки в одном абзаце', `сессия ${REF.full} и чат «${REF_TITLE.long}»`, 2],
  ['полный идентификатор в чужом слове', `xsess_${REF.full.slice(5)}x`, 0],
  ['сокращённый идентификатор в чужом слове', `xsess_${refCut(REF.short).slice(5)}… в слове`, 0],
  ['идентификатор после скобки и кавычки', `(${REF.full}) «${refCut(REF.short)}…»`, 2],
];

/** Окружение отсылок: дерево, открытый чат, слой сообщений; настройка chatRefs — параметром. */
async function refsEnv(
  shim,
  { tasks = REF_TASKS, current = REF.own, layer = true, positioned = true, projects, config = {} } = {},
) {
  const env = makeEnv(shim, 'ready');
  env.lang = 'ru-RU';
  env.reactPage().set([], 'live');
  env.reactPage().setTree(tasks, projects);
  env.pane(current || null);
  if (layer) env.mountRefsLayer({ positioned });
  env.window.ZcodeShim.configure({ bypass: false, reopen: false, allChats: true, ...config });
  check(typeof env.indexTick === 'function', 'опрос индекса не запущен');
  await waitFor(() => env.diags().includes('strings_ready'), LOAD_TIMEOUT_MS);
  return env;
}

/** Мутация страницы, затем время разбора (250 мс) и кадр сверки. */
async function refsMutate(env, records) {
  env.mutate(records);
  await wait(400);
  env.frame();
  await wait(30);
}

const refAdded = (parent, node) => ({ target: parent, type: 'childList', addedNodes: [node], removedNodes: [] });
const refRemoved = (parent, node) => ({ target: parent, type: 'childList', addedNodes: [], removedNodes: [node] });
const refCharacter = (node) => ({ target: node, type: 'characterData', addedNodes: [], removedNodes: [] });
const refAttributes = (target) => ({
  target,
  type: 'attributes',
  attributeName: 'style',
  addedNodes: [],
  removedNodes: [],
});
const refIds = (items) => items.map((item) => item.id).sort();

function refSearchScenarios() {
  const scenarios = REF_CASES.map(([name, text, hits]) => [
    `отсылки/поиск: ${name}`,
    async (shim) => {
      const env = await refsEnv(shim, { config: { chatRefs: true } });
      // Контрольная отсылка в том же слое: без неё нулевой случай прошёл бы и без реализации.
      const control = env.refText(env.refLayer, `контроль ${REF.control}`, [
        { left: 0, top: 0, width: 10, height: 10 },
      ]);
      const node = env.refText(env.refLayer, text, [{ left: 20, top: 0, width: 220, height: 16 }]);
      await refsMutate(env, [refAdded(env.refLayer, control), refAdded(env.refLayer, node)]);
      const expected = hits + 1;
      const actual = env.refPlaques().length;
      check(
        actual === expected,
        `плашек ${actual}, ожидалось ${expected} (контрольная одна): ${name}`,
      );
    },
  ]);
  scenarios.push([
    'отсылки/поиск: задача с негодным для моста идентификатором не помечается',
    async (shim) => {
      const env = await refsEnv(shim, {
        tasks: [...REF_TASKS, { taskId: 'sess_abcd ef', title: 'Задача с негодным идентификатором' }],
        config: { chatRefs: true },
      });
      const node = env.refText(env.refLayer, 'сессия sess_abcd ждёт', [
        { left: 0, top: 0, width: 20, height: 10 },
      ]);
      await refsMutate(env, [refAdded(env.refLayer, node)]);
      const actual = env.refPlaques().length;
      check(actual === 0, `плашка негодного id: ${actual}`);
    },
  ]);
  return scenarios;
}

const refShowScenarios = [
  [
    'отсылки/показ: плашки по прямоугольникам слоя',
    async (shim) => {
      const env = await refsEnv(shim, {
        tasks: [{ taskId: REF.full, title: 'Задача с полной отсылкой по идентификатору' }],
        config: { chatRefs: true },
      });
      const layer = env.refLayer;
      layer._rect = { left: 100, top: 50, width: 300, height: 400, x: 100, y: 50 };
      layer.clientLeft = 2;
      const node = env.refText(layer, `сессия ${REF.full} ждёт`, [
        { left: 110, top: 70, width: 80, height: 16 },
        { left: 110, top: 88, width: 60, height: 16 },
      ]);
      await refsMutate(env, [refAdded(layer, node)]);
      const overlay = env.refOverlay();
      check(!!overlay, 'слой плашек не создан');
      check(overlay.parentNode === layer, 'слой плашек не ребёнок слоя сообщений');
      const style = env.refStyle();
      check(typeof style === 'string' && style.includes('zcode-agent-refs-layer'), `стиль слоя: ${style}`);
      check(style.includes('height: 0'), `высота слоя не нулевая: ${style}`);
      check(style.includes('--color-icon-blue'), `цвет не из переменной страницы: ${style}`);
      check(style.includes('color-mix') && style.includes('18%'), `фон плашки не 18%: ${style}`);
      check(style.includes('box-shadow'), `нет линии снизу: ${style}`);
      check(/transition:\s*none/.test(style), `у плашек не снят переход: ${style}`);
      const plaques = env.refPlaques();
      check(plaques.length === 2, `плашек ${plaques.length} вместо двух прямоугольников`);
      const css = plaques.map((plaque) => plaque.style.cssText).join('|');
      check(css.includes('translate(12px,22px)'), `сдвиг первой плашки: ${css}`);
      check(css.includes('translate(12px,40px)'), `сдвиг второй плашки: ${css}`);
      check(css.includes('width:80px') && css.includes('height:16px'), `размер плашки: ${css}`);
      check(node.parentNode === layer, 'текстовый узел обёрнут элементом');
    },
  ],
  [
    'отсылки/показ: новейшие 40, старейшие вытесняются',
    async (shim) => {
      const tasks = [];
      const ids = [];
      for (let i = 0; i < 45; i++) {
        const id = `sess_bulk${String(i).padStart(4, '0')}-aaaa-bbbb-cccc`;
        ids.push(id);
        tasks.push({ taskId: id, title: `Массовая задача номер ${i} для проверки предела` });
      }
      const env = await refsEnv(shim, { tasks, current: null, config: { chatRefs: true } });
      const layer = env.refLayer;
      const nodes = ids.map((id, i) =>
        env.refText(layer, `узел ${i} сессия ${id}`, [{ left: i, top: 0, width: 5, height: 10 }]));
      await refsMutate(env, nodes.map((node) => refAdded(layer, node)));
      const plaques = env.refPlaques();
      check(plaques.length === 40, `плашек ${plaques.length} вместо 40`);
      const xs = plaques
        .map((plaque) => /translate\(([-\d.]+)px/.exec(plaque.style.cssText))
        .filter(Boolean)
        .map((match) => Number(match[1]))
        .sort((a, b) => a - b);
      const expected = Array.from({ length: 40 }, (_, i) => i + 5);
      check(
        JSON.stringify(xs) === JSON.stringify(expected),
        `остались не новейшие отсылки: ${JSON.stringify(xs)}`,
      );
    },
  ],
  [
    'отсылки/показ: переписанный текст снимает устаревшую отсылку',
    async (shim) => {
      const env = await refsEnv(shim, {
        tasks: [{ taskId: REF.full, title: 'Задача с полной отсылкой по идентификатору' }],
        config: { chatRefs: true },
      });
      const node = env.refText(env.refLayer, `сессия ${REF.full} ждёт`, [
        { left: 10, top: 20, width: 80, height: 16 },
      ]);
      await refsMutate(env, [refAdded(env.refLayer, node)]);
      check(env.refPlaques().length === 1, `отсылка не показана: ${env.refPlaques().length}`);
      node.data = 'обычный текст без отсылки';
      await refsMutate(env, [refCharacter(node)]);
      check(env.refPlaques().length === 0, `устаревшая плашка осталась: ${env.refPlaques().length}`);
    },
  ],
  [
    'отсылки/показ: стёртый текст снимает устаревшую отсылку',
    async (shim) => {
      const env = await refsEnv(shim, {
        tasks: [{ taskId: REF.full, title: 'Задача с полной отсылкой по идентификатору' }],
        config: { chatRefs: true },
      });
      const node = env.refText(env.refLayer, `сессия ${REF.full} ждёт`, [
        { left: 10, top: 20, width: 80, height: 16 },
      ]);
      await refsMutate(env, [refAdded(env.refLayer, node)]);
      check(env.refPlaques().length === 1, `отсылка не показана: ${env.refPlaques().length}`);
      node.data = '';
      await refsMutate(env, [refCharacter(node)]);
      check(env.refPlaques().length === 0, `плашка осталась после стирания текста: ${env.refPlaques().length}`);
    },
  ],
  [
    'отсылки/показ: сдвиг хода обновляет положение плашки',
    async (shim) => {
      const env = await refsEnv(shim, {
        tasks: [{ taskId: REF.full, title: 'Задача с полной отсылкой по идентификатору' }],
        config: { chatRefs: true },
      });
      const turn = env.refElement('div', { 'data-v4-turn-unit': '' }, env.refLayer);
      const row = env.refElement('div', { 'data-row-id': 'row-1' }, turn);
      const node = env.refText(row, `сессия ${REF.full}`, [{ left: 10, top: 100, width: 80, height: 16 }]);
      await refsMutate(env, [refAdded(env.refLayer, turn)]);
      const before = env.refPlaques()[0]?.style.cssText || '';
      check(before.includes('translate(10px,100px)'), `начальное положение: ${before}`);
      node.__rects = [{ left: 10, top: 220, width: 80, height: 16 }];
      await refsMutate(env, [refAttributes(turn)]);
      const after = env.refPlaques()[0]?.style.cssText || '';
      check(after.includes('translate(10px,220px)'), `плашка не сдвинулась за ходом: ${after}`);
    },
  ],
  [
    'отсылки/показ: прокрутка виртуализации заменяет плашку',
    async (shim) => {
      const env = await refsEnv(shim, {
        tasks: [{ taskId: REF.full, title: 'Задача с полной отсылкой по идентификатору' }],
        config: { chatRefs: true },
      });
      const layer = env.refLayer;
      const first = env.refText(layer, `сессия ${REF.full}`, [{ left: 10, top: 10, width: 80, height: 16 }]);
      await refsMutate(env, [refAdded(layer, first)]);
      check(env.refPlaques().length === 1, 'первая отсылка не показана');
      first.remove();
      const second = env.refText(layer, `сессия ${REF.full}`, [{ left: 10, top: 300, width: 80, height: 16 }]);
      await refsMutate(env, [
        refRemoved(layer, first),
        refAdded(layer, second),
      ]);
      const plaques = env.refPlaques();
      check(plaques.length === 1, `плашек после замены ${plaques.length}`);
      check(
        (plaques[0]?.style.cssText || '').includes('translate(10px,300px)'),
        `плашка осталась на прежнем месте: ${plaques[0]?.style.cssText}`,
      );
    },
  ],
  [
    'отсылки/показ: static-слой не показывает и даёт ref_unavailable один раз',
    async (shim) => {
      const env = await refsEnv(shim, {
        tasks: [{ taskId: REF.full, title: 'Задача с полной отсылкой по идентификатору' }],
        positioned: false,
        config: { chatRefs: true },
      });
      const node = env.refText(env.refLayer, `сессия ${REF.full} ждёт`, [
        { left: 10, top: 20, width: 80, height: 16 },
      ]);
      await refsMutate(env, [refAdded(env.refLayer, node)]);
      check(env.refPlaques().length === 0, 'плашки показаны при position: static');
      check(times(env, 'ref_unavailable') === 1, `ref_unavailable: ${env.diags()}`);
      env.window.ZcodeShim.configure({ chatRefs: true });
      await refsMutate(env, [refCharacter(node)]);
      check(times(env, 'ref_unavailable') === 1, `ref_unavailable повторён: ${env.diags()}`);
      // Слой стал позиционированным: отсылка появляется, счётчик не повторяется.
      env.refLayer.position = 'relative';
      await refsMutate(env, [refAttributes(env.refLayer)]);
      check(env.refPlaques().length === 1, 'отсылка не появилась после смены position');
      check(times(env, 'ref_unavailable') === 1, `ref_unavailable после восстановления: ${env.diags()}`);
    },
  ],
  [
    'отсылки/показ: нет слоя — ref_unavailable один раз',
    async (shim) => {
      const env = await refsEnv(shim, {
        tasks: [{ taskId: REF.full, title: 'Задача с полной отсылкой по идентификатору' }],
        current: null,
        layer: false,
        config: { chatRefs: true },
      });
      await wait(400);
      check(times(env, 'ref_unavailable') === 1, `ref_unavailable: ${env.diags()}`);
      env.window.ZcodeShim.configure({ chatRefs: true });
      await wait(400);
      check(times(env, 'ref_unavailable') === 1, `ref_unavailable повторён: ${env.diags()}`);
    },
  ],
  [
    'отсылки/настройка: выключенная не ставит наблюдателя, таймеров и слоя; включение работает',
    async (shim) => {
      const env = makeEnv(shim, 'ready');
      env.lang = 'ru-RU';
      env.reactPage().set([], 'live');
      env.reactPage().setTree(REF_TASKS);
      env.pane(REF.own);
      const layer = env.mountRefsLayer({});
      const node = env.refText(layer, `сессия ${REF.full} ждёт`, [
        { left: 10, top: 20, width: 80, height: 16 },
      ]);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false, chatRefs: false });
      await wait(250);
      const observersOff = env.observerCount();
      const timeoutsOff = env.pendingTimeouts();
      const listenersOff = [env.listenerCount('scroll'), env.listenerCount('resize')].join('/');
      await refsMutate(env, [refAdded(layer, node)]);
      check(env.refOverlay() === null, 'слой плашек создан при выключенной настройке');
      check(env.refPlaques().length === 0, 'плашки показаны при выключенной настройке');
      check(
        env.pendingTimeouts() === timeoutsOff,
        `выключенная настройка держит таймеры: было ${timeoutsOff}, стало ${env.pendingTimeouts()}`,
      );
      check(
        [env.listenerCount('scroll'), env.listenerCount('resize')].join('/') === listenersOff,
        'выключенная настройка держит слушатели',
      );
      env.window.ZcodeShim.configure({ chatRefs: true });
      const shown = await waitFor(() => env.refPlaques().length === 1, 1500);
      check(shown, 'включение настройки не показало отсылку');
      const observersOn = env.observerCount();
      const listenersOn = [env.listenerCount('scroll'), env.listenerCount('resize')].join('/');
      check(
        observersOn === observersOff + 1,
        `наблюдателей при включении ${observersOn}, ожидался ${observersOff + 1}`,
      );
      env.window.ZcodeShim.configure({ chatRefs: true });
      check(
        env.observerCount() === observersOn,
        `повторный configure плодит наблюдателя: ${env.observerCount()} вместо ${observersOn}`,
      );
      check(
        [env.listenerCount('scroll'), env.listenerCount('resize')].join('/') === listenersOn,
        'повторный configure плодит слушатели',
      );
      env.window.ZcodeShim.configure({ chatRefs: false });
      await wait(100);
      check(env.refOverlay() === null, 'выключение не сняло слой плашек');
      check(
        env.observerCount() === observersOff,
        `выключение не сняло наблюдателя: ${env.observerCount()} вместо ${observersOff}`,
      );
      check(
        [env.listenerCount('scroll'), env.listenerCount('resize')].join('/') === listenersOff,
        'выключение не сняло слушатели',
      );
      env.window.ZcodeShim.configure({ chatRefs: true });
      const again = await waitFor(() => env.refPlaques().length === 1, 1500);
      check(again, 'повторное включение не восстановило показ');
    },
  ],
  [
    'отсылки/показ: текст служебных тегов не разбирается',
    async (shim) => {
      const env = await refsEnv(shim, {
        tasks: [
          { taskId: REF.full, title: 'Задача с полной отсылкой по идентификатору' },
          { taskId: REF.control, title: 'Контрольная задача отсылок' },
        ],
        config: { chatRefs: true },
      });
      const layer = env.refLayer;
      const control = env.refText(layer, `контроль ${REF.control}`, [
        { left: 0, top: 0, width: 10, height: 10 },
      ]);
      const hidden = [];
      for (const tag of ['script', 'style', 'noscript', 'textarea', 'svg']) {
        const element = env.refElement(tag, {}, layer);
        hidden.push(env.refText(element, `сессия ${REF.full}`, [{ left: 1, top: 1, width: 5, height: 5 }]));
      }
      await refsMutate(env, [
        refAdded(layer, control),
        ...hidden.map((node) => refAdded(layer, node.parentNode)),
      ]);
      check(
        env.refPlaques().length === 1,
        `служебный текст дал отсылки: плашек ${env.refPlaques().length}`,
      );
      // Динамически добавленный текст служебного узла и его characterData — тоже мимо разбора.
      const dynamic = env.refText(hidden[0].parentNode, `сессия ${REF.full}`, [
        { left: 2, top: 2, width: 5, height: 5 },
      ]);
      await refsMutate(env, [refAdded(hidden[0].parentNode, dynamic)]);
      check(env.refPlaques().length === 1, 'добавленный в script текст дал отсылку');
      dynamic.data = `сессия ${REF.full}`;
      await refsMutate(env, [refCharacter(dynamic)]);
      check(env.refPlaques().length === 1, 'characterData служебного узла дал отсылку');
    },
  ],
];

const refClickScenarios = [
  [
    'отсылки/нажатие: один кандидат — ref_click и открытие, страница клик не получает',
    async (shim) => {
      const env = await refsEnv(shim, {
        tasks: [{ taskId: REF.full, title: 'Задача с полной отсылкой по идентификатору' }],
        config: { chatRefs: true },
      });
      const node = env.refText(env.refLayer, `сессия ${REF.full} ждёт`, [
        { left: 10, top: 20, width: 80, height: 16 },
      ]);
      await refsMutate(env, [refAdded(env.refLayer, node)]);
      check(env.refPlaques().length === 1, 'отсылка не показана');
      let pageClicks = 0;
      env.refLayer.addEventListener('click', () => { pageClicks += 1; });
      const opened = [];
      const nativeOpen = env.window.ZcodeShim.open;
      env.window.ZcodeShim.open = (request) => { opened.push(request); };
      env.clickNode(env.refPlaques()[0]);
      await wait(30);
      env.window.ZcodeShim.open = nativeOpen;
      check(times(env, 'ref_click') === 1, `ref_click: ${env.diags()}`);
      check(times(env, 'ref_pick') === 0, `ref_pick при одном кандидате: ${env.diags()}`);
      check(!env.sent.some((message) => message.m === 'refs'), 'ушло сообщение refs при одном кандидате');
      check(
        opened.length === 1 && opened[0].id === REF.full &&
          opened[0].title === 'Задача с полной отсылкой по идентификатору',
        `открытие чата: ${JSON.stringify(opened)}`,
      );
      check(pageClicks === 0, `клик по плашке ушёл странице: ${pageClicks}`);
    },
  ],
  [
    'отсылки/нажатие: несколько кандидатов — refs с проектом и ref_pick',
    async (shim) => {
      const projects = [{ id: 'p', hostId: 'h', name: 'Проект' }];
      const tasks = [
        {
          taskId: REF.pairA,
          title: 'ZCode Android: первая задача пары с общим началом',
          projectId: 'p',
          hostId: 'h',
        },
        {
          taskId: REF.pairB,
          title: 'ZCode Android: вторая задача пары с общим началом',
          projectId: 'p',
          hostId: 'h',
        },
      ];
      const env = await refsEnv(shim, { tasks, projects, config: { chatRefs: true } });
      const node = env.refText(env.refLayer, `исследователь ${refCut(REF.pairA)}… проверяет`, [
        { left: 10, top: 20, width: 80, height: 16 },
      ]);
      await refsMutate(env, [refAdded(env.refLayer, node)]);
      check(env.refPlaques().length === 1, 'отсылка пары не показана');
      let pageClicks = 0;
      env.refLayer.addEventListener('click', () => { pageClicks += 1; });
      const opened = [];
      const nativeOpen = env.window.ZcodeShim.open;
      env.window.ZcodeShim.open = (request) => { opened.push(request); };
      env.clickNode(env.refPlaques()[0]);
      await wait(30);
      env.window.ZcodeShim.open = nativeOpen;
      const messages = env.sent.filter((message) => message.m === 'refs');
      check(messages.length === 1, `сообщений refs: ${messages.length}`);
      const items = messages[0].items;
      check(
        JSON.stringify(refIds(items)) === JSON.stringify([REF.pairA, REF.pairB].sort()),
        `кандидаты: ${JSON.stringify(items)}`,
      );
      const titles = Object.fromEntries(items.map((item) => [item.id, item.title]));
      check(
        titles[REF.pairA] === 'ZCode Android: первая задача пары с общим началом' &&
          titles[REF.pairB] === 'ZCode Android: вторая задача пары с общим началом',
        `названия кандидатов: ${JSON.stringify(items)}`,
      );
      check(
        items.every((item) => item.project === 'Проект'),
        `проект кандидатов: ${JSON.stringify(items)}`,
      );
      check(times(env, 'ref_pick') === 1, `ref_pick: ${env.diags()}`);
      check(times(env, 'ref_click') === 0, `ref_click при нескольких кандидатах: ${env.diags()}`);
      check(opened.length === 0, `открытие при нескольких кандидатах: ${JSON.stringify(opened)}`);
      const diag = JSON.stringify(env.sent.filter((message) => message.m === 'diag'));
      check(
        !diag.includes(REF.pairA) && !diag.includes(REF.pairB) && !diag.includes('Проект') &&
          !diag.includes('ZCode Android'),
        `названия/идентификаторы в diag: ${diag}`,
      );
      check(pageClicks === 0, `клик по плашке ушёл странице: ${pageClicks}`);
    },
  ],
  [
    'отсылки/нажатие: больше 24 кандидатов — не отсылка',
    async (shim) => {
      const shared = 'Общее длинное название для проверки предела';
      const tasks = Array.from({ length: 25 }, (_, i) => ({
        taskId: `sess_many${i}-aaaa-bbbb-cccc`,
        title: shared,
      }));
      tasks.push({ taskId: REF.control, title: 'Контрольная задача отсылок' });
      const env = await refsEnv(shim, { tasks, current: null, config: { chatRefs: true } });
      const control = env.refText(env.refLayer, `контроль ${REF.control}`, [
        { left: 0, top: 0, width: 10, height: 10 },
      ]);
      const node = env.refText(env.refLayer, `чат «${shared}» завершён`, [
        { left: 20, top: 0, width: 120, height: 16 },
      ]);
      await refsMutate(env, [refAdded(env.refLayer, control), refAdded(env.refLayer, node)]);
      check(
        env.refPlaques().length === 1,
        `25 кандидатов дали отсылку: плашек ${env.refPlaques().length}`,
      );
      check(times(env, 'ref_click') === 0 && times(env, 'ref_pick') === 0, `счётчики: ${env.diags()}`);
    },
  ],
  [
    'отсылки/нажатие: мимо плашки клик остаётся странице',
    async (shim) => {
      const env = await refsEnv(shim, {
        tasks: [{ taskId: REF.full, title: 'Задача с полной отсылкой по идентификатору' }],
        config: { chatRefs: true },
      });
      const node = env.refText(env.refLayer, `сессия ${REF.full} ждёт`, [
        { left: 10, top: 20, width: 80, height: 16 },
      ]);
      await refsMutate(env, [refAdded(env.refLayer, node)]);
      check(env.refPlaques().length === 1, 'отсылка не показана');
      let pageClicks = 0;
      env.refLayer.addEventListener('click', () => { pageClicks += 1; });
      env.clickNode(env.refLayer);
      await wait(30);
      check(pageClicks === 1, `клик мимо плашки не дошёл до страницы: ${pageClicks}`);
      check(times(env, 'ref_click') === 0, `ref_click при клике мимо: ${env.diags()}`);
      check(times(env, 'ref_pick') === 0, `ref_pick при клике мимо: ${env.diags()}`);
      check(!env.sent.some((message) => message.m === 'refs'), 'refs при клике мимо');
    },
  ],
  [
    'отсылки/нажатие: безымянный чат открывается прежним путём',
    async (shim) => {
      const env = await refsEnv(shim, {
        tasks: [{ taskId: REF.full, title: '' }],
        config: { chatRefs: true },
      });
      const node = env.refText(env.refLayer, `сессия ${REF.full} ждёт`, [
        { left: 10, top: 20, width: 80, height: 16 },
      ]);
      await refsMutate(env, [refAdded(env.refLayer, node)]);
      check(env.refPlaques().length === 1, 'отсылка безымянного чата не показана');
      const opened = [];
      const nativeOpen = env.window.ZcodeShim.open;
      env.window.ZcodeShim.open = (request) => { opened.push(request); };
      env.clickNode(env.refPlaques()[0]);
      await wait(30);
      env.window.ZcodeShim.open = nativeOpen;
      check(times(env, 'ref_click') === 1, `ref_click: ${env.diags()}`);
      check(times(env, 'ref_pick') === 0, `ref_pick при одном кандидате: ${env.diags()}`);
      check(
        opened.length === 1 && opened[0].id === REF.full && opened[0].title === '',
        `открытие безымянного чата: ${JSON.stringify(opened)}`,
      );
      check(!env.sent.some((message) => message.m === 'refs'), 'refs при одном безымянном кандидате');
    },
  ],
  [
    'отсылки/нажатие: безымянный и названный — диалог, а не прямое открытие названного',
    async (shim) => {
      const named = 'sess_mix01-aaaa-bbbb-cccc';
      const tasks = [
        { taskId: 'sess_mix00-aaaa-bbbb-cccc', title: '' },
        { taskId: named, title: 'Названный чат пары с общим началом идентификатора' },
      ];
      const env = await refsEnv(shim, { tasks, current: null, config: { chatRefs: true } });
      const node = env.refText(env.refLayer, 'сессия sess_mix0… ждёт', [
        { left: 10, top: 20, width: 80, height: 16 },
      ]);
      await refsMutate(env, [refAdded(env.refLayer, node)]);
      check(env.refPlaques().length === 1, 'отсылка пары не показана');
      const opened = [];
      const nativeOpen = env.window.ZcodeShim.open;
      env.window.ZcodeShim.open = (request) => { opened.push(request); };
      env.clickNode(env.refPlaques()[0]);
      await wait(30);
      env.window.ZcodeShim.open = nativeOpen;
      const messages = env.sent.filter((message) => message.m === 'refs');
      check(messages.length === 1, `сообщений refs: ${messages.length}`);
      check(
        messages[0].items.length === 1 && messages[0].items[0].id === named,
        `кандидаты диалога: ${JSON.stringify(messages[0].items)}`,
      );
      check(times(env, 'ref_pick') === 1, `ref_pick: ${env.diags()}`);
      check(times(env, 'ref_click') === 0, `ref_click при нескольких кандидатах: ${env.diags()}`);
      check(opened.length === 0, `названный чат открыт напрямую: ${JSON.stringify(opened)}`);
    },
  ],
  [
    'отсылки/нажатие: все кандидаты безымянные — открытие прежним путём',
    async (shim) => {
      const first = 'sess_anon0-aaaa-bbbb-cccc';
      const tasks = [
        { taskId: first, title: '' },
        { taskId: 'sess_anon1-aaaa-bbbb-cccc', title: '' },
      ];
      const env = await refsEnv(shim, { tasks, current: null, config: { chatRefs: true } });
      const node = env.refText(env.refLayer, 'сессия sess_anon… ждёт', [
        { left: 10, top: 20, width: 80, height: 16 },
      ]);
      await refsMutate(env, [refAdded(env.refLayer, node)]);
      check(env.refPlaques().length === 1, 'отсылка пары не показана');
      const opened = [];
      const nativeOpen = env.window.ZcodeShim.open;
      env.window.ZcodeShim.open = (request) => { opened.push(request); };
      env.clickNode(env.refPlaques()[0]);
      await wait(30);
      env.window.ZcodeShim.open = nativeOpen;
      check(
        opened.length === 1 && opened[0].id === first && opened[0].title === '',
        `открытие безымянного чата: ${JSON.stringify(opened)}`,
      );
      check(times(env, 'ref_click') === 1, `ref_click: ${env.diags()}`);
      check(!env.sent.some((message) => message.m === 'refs'), 'refs при безымянных кандидатах');
    },
  ],
  [
    'отсылки/нажатие: refs режется до длины сообщения моста',
    async (shim) => {
      const projects = [{ id: 'p', hostId: 'h', name: 'П'.repeat(130) }];
      const tasks = Array.from({ length: 24 }, (_, i) => ({
        taskId: `sess_cand${String(i).padStart(2, '0')}-aaaa-bbbb-cccc`,
        title: `Задача-кандидат номер ${i} ${'я'.repeat(80)}`,
        projectId: 'p',
        hostId: 'h',
      }));
      const env = await refsEnv(shim, { tasks, projects, current: null, config: { chatRefs: true } });
      const node = env.refText(env.refLayer, 'сессия sess_cand… ждёт', [
        { left: 10, top: 20, width: 80, height: 16 },
      ]);
      await refsMutate(env, [refAdded(env.refLayer, node)]);
      check(env.refPlaques().length === 1, 'отсылка кандидатов не показана');
      env.clickNode(env.refPlaques()[0]);
      await wait(30);
      const messages = env.sent.filter((message) => message.m === 'refs');
      check(messages.length === 1, `сообщений refs: ${messages.length}`);
      const length = JSON.stringify(messages[0]).length;
      check(length <= 4000, `длина сообщения refs ${length} больше 4000`);
      check(
        messages[0].items.length > 0 && messages[0].items.length < 24,
        `записей после усечения: ${messages[0].items.length}`,
      );
      check(times(env, 'ref_pick') === 1, `ref_pick: ${env.diags()}`);
    },
  ],
];

const scenarios = [

  // Пункты 7.51–7.52: кнопка на вкладке артефакта появляется только при включённой настройке.
  [
    'артефакт: кнопка только при настройке',
    async (shim) => {
      const env = await artifactEnv(shim, false);
      const tab = env.artifactTab({ kind: 'image', title: 'diagram.png' });
      env.mutate();
      await wait(100);
      check(env.artifactButton(tab) === null, 'кнопка поставлена при выключенной настройке');
      env.window.ZcodeShim.configure({ openArtifacts: true });
      env.mutate();
      const shown = await waitFor(() => env.artifactButton(tab) !== null, 1000);
      check(shown, 'кнопка не появилась после включения настройки');
      const button = env.artifactButton(tab);
      check(
        button.textContent === 'Открыть артефакт',
        `подпись кнопки не из таблицы переводов: «${button.textContent}»`,
      );
      env.window.ZcodeShim.configure({ openArtifacts: false });
      env.mutate();
      const removed = await waitFor(() => env.artifactButton(tab) === null, 1000);
      check(removed, 'кнопка не снята после выключения настройки');
      check(env.artifactMessages().length === 0, `ушли сообщения артефакта: ${JSON.stringify(env.artifactMessages())}`);
    },
  ],
  // Изображение: байты берутся из blob по objectUrl тега img и уходят одной частью.
  [
    'артефакт: изображение',
    async (shim) => {
      const env = await artifactEnv(shim, true);
      env.pane('sess-a');
      const bytes = Uint8Array.from([0, 1, 2, 3, 255]);
      const src = 'blob:https://zcode.z.ai/image-1';
      env.blobs[src] = { bytes, type: 'image/png' };
      const tab = env.artifactTab({ kind: 'image', title: 'diagram.png', src });
      env.mutate();
      const shown = await waitFor(() => env.artifactButton(tab) !== null, 1000);
      check(shown, 'кнопка изображения не появилась');
      env.artifactButton(tab).click();
      const sent = await waitFor(() => env.artifactMessages().length === 1, 1000);
      check(sent, `сообщение артефакта не ушло: ${JSON.stringify(env.sent)}`);
      const message = env.artifactMessages()[0];
      check(message.name === 'diagram.png', `имя файла: ${JSON.stringify(message)}`);
      check(message.mime === 'image/png', `MIME: ${JSON.stringify(message)}`);
      check(message.part === 0 && message.total === 1, `номера частей: ${JSON.stringify(message)}`);
      check(message.data === base64(bytes), `байты изображения: ${message.data}`);
      check(env.fetchCalls.join() === src, `fetch вызван не для objectUrl: ${env.fetchCalls}`);
      check(env.diags().includes('artifact_fetch'), `нет счётчика artifact_fetch: ${env.diags()}`);
      check(env.diags().includes('artifact_sent'), `нет счётчика artifact_sent: ${env.diags()}`);
    },
  ],
  // HTML: байты читаются RPC из контекста страницы своим циклом чанков до nextOffset === null.
  [
    'артефакт: HTML частями',
    async (shim) => {
      const env = await artifactEnv(shim, true);
      env.pane('sess-a');
      env.reactPage();
      const html = '<html><body><h1>Отчёт</h1><script>window.ok=1</script></body></html>';
      const bytes = new TextEncoder().encode(html);
      const chunk = 7;
      env.reactPage().setArtifactReader(async (request) => {
        env.artifactReads.push({ ...request });
        const offset = request.offset || 0;
        const end = Math.min(offset + chunk, bytes.length);
        return {
          mediaType: 'text/html',
          totalBytes: bytes.length,
          dataBase64: base64(bytes.slice(offset, end)),
          nextOffset: end < bytes.length ? end : null,
        };
      });
      const tab = env.artifactTab({
        kind: 'html',
        title: 'report.html',
        artifactId: 'art-1',
        runId: 'run-1',
        version: 3,
        versionCount: 5,
      });
      check(
        tab.getAttribute('data-workflow-artifact-version') === null,
        'харнесс моделирует атрибут версии, которого нет в бандлах вендора',
      );
      env.mutate();
      const shown = await waitFor(() => env.artifactButton(tab) !== null, 1000);
      check(shown, 'кнопка HTML не появилась');
      env.artifactButton(tab).click();
      const expectedParts = Math.ceil(bytes.length / chunk);
      const sent = await waitFor(() => env.artifactMessages().length === expectedParts, 1500);
      check(sent, `ушли не все части HTML: ${env.artifactMessages().length} из ${expectedParts}`);
      const messages = env.artifactMessages();
      check(
        messages.every((message) => message.mime === 'text/html' && message.name === 'report.html'),
        `имя или MIME HTML: ${JSON.stringify(messages)}`,
      );
      check(
        messages.every((message, at) => message.part === at && message.total === expectedParts),
        `нумерация частей: ${JSON.stringify(messages)}`,
      );
      const restored = Buffer.concat(messages.map((message) => Buffer.from(message.data, 'base64'))).toString();
      check(restored === html, `HTML собран не по порядку частей: «${restored}»`);
      const first = env.artifactReads[0] || {};
      check(
        first.sessionId === 'sess-a' && first.runId === 'run-1' && first.artifactId === 'art-1' &&
          Number(first.version) === 3,
        `идентификаторы чтения: ${JSON.stringify(first)}`,
      );
      check(
        env.artifactReads.map((request) => request.offset || 0).join(',') ===
          Array.from({ length: expectedParts }, (_, at) => at * chunk).join(','),
        `смещения чтения: ${JSON.stringify(env.artifactReads)}`,
      );
    },
  ],
  // Повторное нажатие во время переноса игнорируется; кнопка показывает состояние загрузки и возвращается.
  [
    'артефакт: перенос и состояние кнопки',
    async (shim) => {
      const env = await artifactEnv(shim, true);
      const bytes = Uint8Array.from([9, 8, 7, 6]);
      const src = 'blob:https://zcode.z.ai/image-slow';
      env.blobs[src] = { bytes, type: 'image/png', delay: 250 };
      const tab = env.artifactTab({ kind: 'image', title: 'slow.png', src });
      env.mutate();
      const shown = await waitFor(() => env.artifactButton(tab) !== null, 1000);
      check(shown, 'кнопка изображения не появилась');
      const button = env.artifactButton(tab);
      button.click();
      const loading = await waitFor(() => button.textContent === 'Загрузка артефакта…', 1000);
      check(loading, `кнопка не показала загрузку: «${button.textContent}»`);
      button.click();
      check(env.fetchCalls.length === 1, `повторное нажатие запустило второй перенос: ${env.fetchCalls.length}`);
      const sent = await waitFor(() => env.artifactMessages().length === 1, 1500);
      check(sent, 'перенос не завершился после повторного нажатия');
      check(
        button.textContent === 'Открыть артефакт',
        `подпись кнопки не восстановилась: «${button.textContent}»`,
      );
      check(env.artifactMessages().length === 1, 'повторное нажатие дало вторую отправку');
    },
  ],
  // Потолок 50 МБ: чтение отказывает, сообщения artifact не уходят, кнопка возвращается.
  [
    'артефакт: превышение 50 МБ',
    async (shim) => {
      const env = await artifactEnv(shim, true);
      env.pane('sess-a');
      env.reactPage();
      env.reactPage().setArtifactReader(async (request) => {
        env.artifactReads.push({ ...request });
        return {
          mediaType: 'text/html',
          totalBytes: ARTIFACT_MAX_BYTES + 1,
          dataBase64: '',
          nextOffset: null,
        };
      });
      const tab = env.artifactTab({ kind: 'html', title: 'huge.html' });
      env.mutate();
      const shown = await waitFor(() => env.artifactButton(tab) !== null, 1000);
      check(shown, 'кнопка HTML не появилась');
      const button = env.artifactButton(tab);
      button.click();
      const failed = await waitFor(() => env.diags().includes('artifact_fail'), 1000);
      check(failed, `нет счётчика artifact_fail: ${env.diags()}`);
      check(env.artifactMessages().length === 0, `слишком большой артефакт ушёл в мост: ${env.artifactMessages().length}`);
      check(env.artifactReads.length === 1, `лишние чтения после отказа: ${env.artifactReads.length}`);
      check(
        Number((env.artifactReads[0] || {}).version) === 1,
        `версия из одиночной подписи вкладки: ${JSON.stringify(env.artifactReads[0])}`,
      );
      check(
        button.textContent === 'Открыть артефакт',
        `кнопка не вернулась после отказа: «${button.textContent}»`,
      );
    },
  ],
  // Запоминание: по атрибуту активной строки, без повторных записей, по нажатию и по смене активной строки.
  [
    'запоминание последнего чата',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      const alpha = env.add('Альфа', true);
      await wait(400);
      check(env.saved() === 'Альфа', `активная строка не запомнилась: ${env.store[LAST_KEY]}`);
      check(env.writes === 1, `записей в localStorage: ${env.writes}`);
      for (let round = 0; round < 5; round += 1) env.mutate();
      await wait(400);
      check(env.writes === 1, `без смены чата записей стало: ${env.writes}`);
      const beta = env.add('Бета', false);
      // Страница переносит признак активной строки на нажатую строку: заглушка клика этого не делает.
      alpha.active = false;
      beta.active = true;
      env.fire('click', beta);
      check(env.saved() === 'Бета', `нажатие на строку не запомнило чат: ${env.store[LAST_KEY]}`);
      beta.active = false;
      env.add('Гамма', true);
      env.mutate();
      await wait(400);
      check(env.saved() === 'Гамма', `смена активной строки не запомнила чат: ${env.store[LAST_KEY]}`);
    },
  ],
  // Список чатов загружается позже страницы: до него нет ни кликов, ни исхода восстановления.
  [
    'восстановление после загрузки списка',
    async (shim) => {
      const env = makeEnv(shim);
      env.saveOpen('', 'Гамма');
      env.window.ZcodeShim.configure({ bypass: false, reopen: true });
      await wait(1100);
      check(env.clicks.length === 0, `клики до загрузки списка: ${env.clicks}`);
      const early = env.diags().filter((name) => name.startsWith('restore_'));
      check(early.length === 0, `исход восстановления до загрузки списка: ${early}`);
      env.add('Гамма', false);
      await wait(1300);
      check(env.clicks.join() === 'Гамма', `сохранённый чат не открылся: ${env.clicks}`);
      check(env.diags().includes('restore_found'), `нет счётчика restore_found: ${env.diags()}`);
      check(env.writes === 1 && env.saved() === 'Гамма', `открытый чат не запомнился: ${env.store[LAST_KEY]}`);
      // Открытый восстановлением чат записан снова.
      env.shell('chat', ['.lucide-arrow-left', '.lucide-sun']);
      env.pane('sess-g');
      env.mutate();
      await wait(400);
      check(
        JSON.stringify(openChatOf(env)) === JSON.stringify({ key: '', title: 'Гамма', session: 'sess-g' }),
        `восстановленный чат не записан: ${JSON.stringify(openChatOf(env))}`,
      );
      await wait(600);
      check(env.clicks.length === 1, `повторные клики: ${env.clicks}`);
      check(env.diags().filter((name) => name === 'restore_found').length === 1, `повторные restore_found: ${env.diags()}`);
    },
  ],
  // Первое действие пользователя отменяет ожидание сразу и снимает слушателей.
  [
    'действие пользователя отменяет восстановление',
    async (shim) => {
      const env = makeEnv(shim);
      const listeners = () => [env.listenerCount('pointerdown'), env.listenerCount('keydown')].join();
      const before = listeners();
      env.saveOpen('', 'Дельта');
      env.window.ZcodeShim.configure({ bypass: false, reopen: true });
      await wait(600);
      env.fire('pointerdown');
      check(env.diags().includes('restore_cancelled'), `первое действие не отменило ожидание: ${env.diags()}`);
      check(listeners() === before, 'слушатели ожидания не сняты');
      env.add('Дельта', false);
      await wait(1300);
      check(env.clicks.length === 0, `отменённое восстановление открыло чат: ${env.clicks}`);
      const outcome = env.diags().filter((name) => name.startsWith('restore_'));
      check(outcome.join() === 'restore_cancelled', `исход после отмены: ${outcome}`);
    },
  ],
  // Настройка выключена: восстановления и слушателей ожидания нет.
  [
    'восстановление выключено',
    async (shim) => {
      const env = makeEnv(shim);
      const listeners = () => [env.listenerCount('pointerdown'), env.listenerCount('keydown')].join();
      const before = listeners();
      env.saveOpen('', 'Дельта');
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      env.add('Дельта', false);
      await wait(1300);
      check(env.clicks.length === 0, `выключенное восстановление открыло чат: ${env.clicks}`);
      check(listeners() === before, 'выключенное восстановление оставило слушателей');
      const outcome = env.diags().filter((name) => name.startsWith('restore_'));
      check(outcome.length === 0, `события выключенного восстановления: ${outcome}`);
    },
  ],
  // Настройка приходит повторно: обход фокуса обновляется, восстановление не запускается заново.
  [
    'повторная настройка не перезапускает восстановление',
    async (shim) => {
      const env = makeEnv(shim);
      env.saveOpen('', 'Дельта');
      env.window.ZcodeShim.configure({ bypass: false, reopen: true });
      await wait(700);
      check(env.window.ZcodeShim.configure({ bypass: true, reopen: true }) === true, 'повторная настройка не вернула обход фокуса');
      check(env.clicks.length === 0, `клики до загрузки списка: ${env.clicks}`);
      env.add('Дельта', false);
      await wait(1300);
      check(env.clicks.join() === 'Дельта', `сохранённый чат не открылся один раз: ${env.clicks}`);
      check(env.diags().filter((name) => name === 'restore_found').length === 1, `восстановление запустилось повторно: ${env.diags()}`);
    },
  ],
  // Шим ставится один раз на страницу: повторная установка ничего не делает.
  [
    'повторная установка шима',
    (shim) => {
      const env = makeEnv(shim);
      const installed = env.window.ZcodeShim;
      env.install();
      check(env.window.ZcodeShim === installed, 'повторная установка заменила window.ZcodeShim');
      const installedEvents = env.diags().filter((name) => name === 'shim_installed');
      check(installedEvents.length === 1, `события shim_installed: ${installedEvents}`);
      // Обёртки производительности ставятся один раз: повторная установка не вкладывает их друг в друга.
      const wrappers = () => [env.window.matchMedia, env.queryAll];
      const installedWrappers = wrappers();
      env.install();
      check(
        wrappers().every((wrapper, index) => wrapper === installedWrappers[index]),
        'повторная установка вложила обёртки производительности',
      );
    },
  ],
  // Страница всегда «видима», а в diag уходит настоящее состояние.
  [
    'страница всегда видима',
    (shim) => {
      const env = makeEnv(shim);
      const shown = () => env.document.visibilityState === 'visible' && env.document.hidden === false;
      check(shown(), 'страница не видима на переднем плане');
      env.setHidden(true);
      check(shown(), 'в фоне страница видна как скрытая');
      check(env.prototypeVisibility() === 'hidden' && env.prototypeHidden() === true, 'подмена затронула геттеры прототипа Document');
      check(env.diags().at(-1) === 'page_hidden', `нет события page_hidden: ${env.diags()}`);
      env.setHidden(false);
      check(shown(), 'после возврата страница не видима');
      check(env.diags().at(-1) === 'page_visible', `нет события page_visible: ${env.diags()}`);
    },
  ],
  [
    'open отменяет ожидание восстановления',
    async (shim) => {
      const env = makeEnv(shim);
      env.saveOpen('', 'Сохранённый');
      env.window.ZcodeShim.configure({ bypass: false, reopen: true });
      await wait(600);
      env.window.ZcodeShim.open({ title: 'Запрошенный' });
      const cancelled = await waitFor(() => env.diags().includes('restore_cancelled'), 800);
      check(cancelled, `открытие не отменило ожидание восстановления: ${env.diags()}`);
      env.add('Сохранённый', true);
      env.add('Запрошенный', false);
      await wait(1300);
      check(env.clicks.join() === 'Запрошенный', `открыт не только чат запроса: ${env.clicks}`);
      check(env.diags().includes('open_found'), `нет счётчика open_found: ${env.diags()}`);
      const restored = env.diags().filter((name) => name === 'restore_found' || name === 'restore_missing');
      check(restored.length === 0, `восстановление завершилось само: ${restored}`);
    },
  ],
  [
    'configure после open не запускает восстановление',
    async (shim) => {
      const env = makeEnv(shim);
      env.saveOpen('', 'Сохранённый');
      env.window.ZcodeShim.open({ title: 'Запрошенный' });
      env.window.ZcodeShim.configure({ bypass: false, reopen: true });
      env.add('Сохранённый', true);
      env.add('Запрошенный', false);
      await wait(1300);
      check(env.clicks.join() === 'Запрошенный', `открыт не только чат запроса: ${env.clicks}`);
      check(env.diags().includes('open_found'), `нет счётчика open_found: ${env.diags()}`);
      const restored = env.diags().filter((name) => name.startsWith('restore_'));
      check(restored.length === 0, `восстановление запущено поверх запроса: ${restored}`);
    },
  ],
  // Настройка запуска помнит отдельной записью чат, открытый в момент закрытия: последний нажатый она не открывает.
  [
    'закрытый на списке открывается списком',
    async (shim) => {
      const env = makeEnv(shim);
      const listeners = () => [env.listenerCount('pointerdown'), env.listenerCount('keydown')].join();
      const before = listeners();
      // Чат был открыт, но перед закрытием пользователь вернулся к списку: осталась лишь запись последнего нажатого.
      env.save('Гамма');
      env.window.ZcodeShim.configure({ bypass: false, reopen: true });
      env.add('Гамма', false);
      await wait(1300);
      check(env.clicks.length === 0, `закрытый на списке открыл чат: ${env.clicks}`);
      check(listeners() === before, 'ожидание восстановления не снято');
      const outcome = env.diags().filter((name) => name.startsWith('restore_'));
      check(outcome.length === 0, `события восстановления без записи: ${outcome}`);
    },
  ],
  [
    'открытый чат помнится до возврата к списку',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, 'k-a'), 'sess-a');
      check(
        JSON.stringify(openChatOf(env)) === JSON.stringify({ key: 'k-a', title: 'Альфа', session: 'sess-a' }),
        `открытый чат не записан: ${JSON.stringify(openChatOf(env))}`,
      );
      // Возврат к списку снимает запись открытого чата. Последний нажатый остаётся: на нём держатся избранное
      // и предыдущий чат.
      env.showPage('home');
      env.pane(null);
      env.mutate();
      await waitFor(() => chatsOf(env).length > 1, 800);
      check(openChatOf(env) === null, `после возврата к списку чат записан: ${JSON.stringify(openChatOf(env))}`);
      check(env.saved() === 'Альфа', `последний нажатый чат потерян: ${env.store[LAST_KEY]}`);
    },
  ],
  [
    'запись открытого чата не переписывается без изменений',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, 'k-a'), 'sess-a');
      const writes = env.writes;
      for (let round = 0; round < 5; round += 1) env.mutate();
      await wait(400);
      check(env.writes === writes, `без смены чата записей стало: ${env.writes - writes}`);
      check(openChatOf(env) && openChatOf(env).key === 'k-a', `запись открытого чата: ${JSON.stringify(openChatOf(env))}`);
    },
  ],
  [
    'черновик не помнится как открытый чат',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, 'k-a'), 'sess-a');
      // Новый чат из страницы чата: панель черновика, списка между ними не было.
      env.pane('draft');
      env.mutate();
      await wait(400);
      check(openChatOf(env) === null, `черновик записан как открытый чат: ${JSON.stringify(openChatOf(env))}`);
    },
  ],
  // Восстановление ищет строку по ключу, запасно по названию — той же функцией, что запрос open.
  [
    'восстановление ищет по ключу',
    async (shim) => {
      const env = makeEnv(shim);
      // Два одноимённых чата различаются только ключом строки.
      env.add('Отчёт', false, false, 'k-a');
      const wanted = env.add('Отчёт', false, false, 'k-b');
      env.saveOpen('k-b', 'Отчёт');
      env.window.ZcodeShim.configure({ bypass: false, reopen: true });
      await waitFor(() => env.clicks.length === 1, 1300);
      check(env.clicked[0] === wanted, `открыт не тот чат: ${env.clicks}`);
      check(env.diags().includes('restore_found'), `нет счётчика restore_found: ${env.diags()}`);
    },
  ],
  // Страница без восстановления начинается со списка: прежний чат больше не открыт.
  [
    'новая страница без восстановления забывает чат',
    async (shim) => {
      const env = makeEnv(shim);
      env.saveOpen('', 'Гамма');
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await wait(400);
      check(openChatOf(env) === null, `на списке чат остался записан: ${JSON.stringify(openChatOf(env))}`);
    },
  ],
  [
    'отменённое восстановление забывает чат',
    async (shim) => {
      const env = makeEnv(shim);
      env.saveOpen('', 'Гамма');
      env.window.ZcodeShim.configure({ bypass: false, reopen: true });
      await wait(600);
      env.fire('pointerdown');
      // Список не загрузился, ожидание снято: следующий запуск откроет список.
      await wait(600);
      check(openChatOf(env) === null, `после отмены чат остался записан: ${JSON.stringify(openChatOf(env))}`);
      check(env.diags().includes('restore_cancelled'), `нет счётчика restore_cancelled: ${env.diags()}`);
    },
  ],
  [
    'возвращённый оболочкой чат не восстанавливается',
    async (shim) => {
      // После перезагрузки в чате оболочка сама открывает страницу чата: сохранённый чат уже открыт.
      const env = makeEnv(shim);
      env.saveOpen('k-a', 'Альфа');
      env.shell('chat', ['.lucide-arrow-left', '.lucide-sun']);
      env.pane('sess-a');
      env.window.ZcodeShim.configure({ bypass: false, reopen: true });
      const same = await waitFor(() => env.diags().includes('restore_same'), 1300);
      check(same, `открытый чат не признан: ${env.diags()}`);
      check(env.clicks.length === 0, `открытый чат открыт заново: ${env.clicks}`);
      check(env.listenerCount('pointerdown') === 0, `слушатели ожидания не сняты: ${env.listenerCount('pointerdown')}`);
      check(openChatOf(env) && openChatOf(env).key === 'k-a', `запись открытого чата: ${JSON.stringify(openChatOf(env))}`);
    },
  ],
  [
    'переподключение открывает чат снова',
    async (shim) => {
      const first = makeEnv(shim);
      first.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(first, first.add('Альфа', false, false, 'k-a'), 'sess-a');
      // Новое окружение с тем же localStorage: страница перезагружена на списке.
      const second = makeEnv(shim, undefined, { store: first.store });
      second.window.ZcodeShim.configure({ bypass: false, reopen: true });
      second.add('Альфа', false, false, 'k-a');
      await waitFor(() => second.clicks.length === 1, 1300);
      second.shell('chat', ['.lucide-arrow-left', '.lucide-sun']);
      second.pane('sess-a');
      second.mutate();
      await wait(400);
      check(second.diags().includes('restore_found'), `нет счётчика restore_found: ${second.diags()}`);
      check(
        JSON.stringify(openChatOf(second)) === JSON.stringify({ key: 'k-a', title: 'Альфа', session: 'sess-a' }),
        `открытый снова чат не записан: ${JSON.stringify(openChatOf(second))}`,
      );
    },
  ],
  [
    'до первого configure чат не запоминается',
    async (shim) => {
      const env = makeEnv(shim);
      env.add('Альфа', true);
      await wait(200);
      env.mutate();
      await wait(200);
      check(!Object.hasOwn(env.store, LAST_KEY), `до первой настройки записан чат: ${env.store[LAST_KEY]}`);
      check(env.writes === 0, `записей до первой настройки: ${env.writes}`);
      // Ключ появляется без изменений в списке: решение о восстановлении само запускает запоминание активной строки.
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await wait(400);
      check(env.saved() === 'Альфа', `после configure ключ не появился: ${env.store[LAST_KEY]}`);
    },
  ],
  [
    'open ждёт список дольше 4 секунд',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.open({ title: 'Запрошенный' });
      await wait(4600);
      check(env.clicks.length === 0, `клики до появления строки: ${env.clicks}`);
      check(!env.diags().includes('open_missing'), `открытие не дождалось списка: ${env.diags()}`);
      env.add('Запрошенный', false);
      await wait(1400);
      check(env.clicks.join() === 'Запрошенный', `поздно появившийся чат не открылся: ${env.clicks}`);
      check(env.diags().includes('open_found'), `нет счётчика open_found: ${env.diags()}`);
    },
  ],
  [
    'действие пользователя отменяет open',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.open({ title: 'Запрошенный' });
      await wait(300);
      env.fire('pointerdown');
      const cancelled = await waitFor(() => env.diags().includes('open_cancelled'), 700);
      check(cancelled, `действие пользователя не отменило открытие: ${env.diags()}`);
      env.add('Запрошенный', false);
      await wait(1300);
      check(env.clicks.length === 0, `отменённый запрос открыл чат: ${env.clicks}`);
      const outcome = env.diags().filter((name) => name === 'open_found' || name === 'open_missing');
      check(outcome.length === 0, `исход отменённого запроса: ${outcome}`);
    },
  ],
  // Обёртка WebSocket неотличима для страницы: имя, instanceof, константы и события соединения.
  [
    'обёртка WebSocket сохраняет тип',
    (shim) => {
      const env = makeEnv(shim);
      const Wrapped = env.window.WebSocket;
      const Native = env.nativeWebSocket;
      check(Wrapped !== Native, 'шим не подменяет window.WebSocket');
      check(Wrapped.name === 'WebSocket', `имя обёртки: ${Wrapped.name}`);
      check(typeof Wrapped[Symbol.hasInstance] === 'function', 'у обёртки нет Symbol.hasInstance');
      check(Wrapped.prototype === Native.prototype, 'обёртка подменяет прототип сокета');
      const states = ['CONNECTING', 'OPEN', 'CLOSING', 'CLOSED'];
      check(states.every((state) => Wrapped[state] === Native[state]), 'обёртка теряет константы состояний');
      const socket = new Wrapped('wss://example.invalid/socket', ['chat']);
      check(socket instanceof Native, 'обёртка не создаёт нативный сокет');
      check(socket instanceof Wrapped, 'сокет обёртки не проходит instanceof');
      check(!({} instanceof Wrapped), 'посторонний объект проходит instanceof');
      check(JSON.stringify(socket.protocols) === '["chat"]', 'обёртка теряет подпротоколы');
      const bare = new Wrapped('wss://example.invalid/socket');
      check(bare instanceof Native, 'обёртка не создаёт сокет без подпротоколов');
      socket.emit('open');
      socket.emit('close');
      const reported = env.sent.filter((message) => message.m === 'ws').map((message) => message.state);
      check(reported.join() === 'open,close', `состояния соединения в мост: ${reported}`);
    },
  ],
  // Пункт 7.35: кадры телеметрии страницы блокируются только при включённой настройке.
  [
    'телеметрия: выключена — кадр уходит',
    (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false, blockTelemetry: false });
      const socket = telemetrySocket(env);
      const frame = telemetryFrame({ event_name: 'session_create' });
      socket.send(frame);
      check(socket.sent.length === 1 && socket.sent[0] === frame, `кадр не ушёл дословно: ${socket.sent.length}`);
      check(times(env, 'telemetry_blocked') === 0, `счётчик при выключенной настройке: ${env.diags()}`);
    },
  ],
  [
    'телеметрия: включена — кадры не уходят',
    (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false, blockTelemetry: true });
      const socket = telemetrySocket(env);
      socket.send(telemetryFrame({ event_name: 'session_create' }));
      socket.send(telemetryFrame({ schema_version: 1, action: 'store_view' }));
      check(socket.sent.length === 0, `кадры телеметрии ушли в соединение: ${JSON.stringify(socket.sent)}`);
      check(times(env, 'telemetry_blocked') === 2, `счётчик блокировок: ${env.diags()}`);
      check(Object.hasOwn(socket, 'send'), 'send не перехвачен у экземпляра сокета');
    },
  ],
  [
    'телеметрия: прочие кадры уходят без изменений',
    (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false, blockTelemetry: true });
      const socket = telemetrySocket(env);
      const binary = Uint8Array.from([0, 1, 2, 255]);
      const frames = [
        JSON.stringify({ type: 'auth_init' }),
        JSON.stringify({ type: 'pair_status_query' }),
        JSON.stringify({ type: 'data', payload: { zcode_type: 'rpc-frame', seq: 1 } }),
        JSON.stringify({ type: 'data', payload: { zcode_type: 'rpc-frame-ack', seq: 1 } }),
        JSON.stringify({ type: 'data', payload: { zcode_type: 'mobile-task-view-update', seq: 2 } }),
        JSON.stringify({ type: 'data', payload: { zcode_type: 'mobile-view-state-update' } }),
        JSON.stringify({ type: 'data', payload: { zcode_type: 'mobile-diagnostic' } }),
        JSON.stringify({ type: 'data', payload: { zcode_type: 'app-error' } }),
        binary,
        'строка без признака',
      ];
      frames.forEach((frame) => socket.send(frame));
      check(socket.sent.length === frames.length, `ушло ${socket.sent.length} кадров из ${frames.length}`);
      frames.forEach((frame, at) => {
        check(socket.sent[at] === frame, `кадр ${at} изменён или потерян`);
      });
      check(times(env, 'telemetry_blocked') === 0, `счётчик на прочих кадрах: ${env.diags()}`);
    },
  ],
  [
    'телеметрия: признак внутри данных другого кадра не блокирует',
    (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false, blockTelemetry: true });
      const socket = telemetrySocket(env);
      const other = JSON.stringify({
        type: 'data',
        payload: { zcode_type: 'mobile-log', event: { name: 'telemetry-report' } },
      });
      const noPayload = JSON.stringify({ type: 'data', event: { name: 'telemetry-report' } });
      check(
        other.includes('"telemetry-report"') && noPayload.includes('"telemetry-report"'),
        'контрольные кадры не содержат признак телеметрии',
      );
      socket.send(other);
      socket.send(noPayload);
      check(
        socket.sent.length === 2 && socket.sent[0] === other && socket.sent[1] === noPayload,
        `кадры с признаком в данных не прошли: ${JSON.stringify(socket.sent)}`,
      );
      check(times(env, 'telemetry_blocked') === 0, `счётчик на чужих кадрах: ${env.diags()}`);
    },
  ],
  [
    'телеметрия: битый JSON уходит как есть',
    (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false, blockTelemetry: true });
      const socket = telemetrySocket(env);
      const broken = '{"type":"data","payload":{"zcode_type":"telemetry-report"';
      check(broken.includes('"telemetry-report"'), 'битый кадр не содержит признак телеметрии');
      socket.send(broken);
      check(socket.sent.length === 1 && socket.sent[0] === broken, 'битый кадр не ушёл дословно');
      check(times(env, 'telemetry_blocked') === 0, `битый кадр заблокирован: ${env.diags()}`);
    },
  ],
  [
    'телеметрия: до configure кадр уходит',
    (shim) => {
      const env = makeEnv(shim);
      const socket = telemetrySocket(env);
      const frame = telemetryFrame({ event_name: 'session_create' });
      socket.send(frame);
      check(socket.sent.length === 1 && socket.sent[0] === frame, 'кадр заблокирован до configure');
      check(times(env, 'telemetry_blocked') === 0, `счётчик до configure: ${env.diags()}`);
    },
  ],
  [
    'телеметрия: переключатель действует сразу',
    (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false, blockTelemetry: true });
      const socket = telemetrySocket(env);
      socket.send(telemetryFrame({ event_name: 'session_create' }));
      check(socket.sent.length === 0, `первый кадр ушёл при включённой блокировке: ${socket.sent.length}`);
      check(times(env, 'telemetry_blocked') === 1, `счётчик после первого кадра: ${env.diags()}`);

      env.window.ZcodeShim.configure({ blockTelemetry: false });
      const allowed = telemetryFrame({ event_name: 'plugin_discovery' });
      socket.send(allowed);
      check(
        socket.sent.length === 1 && socket.sent[0] === allowed,
        `после выключения кадр не ушёл: ${JSON.stringify(socket.sent)}`,
      );

      env.window.ZcodeShim.configure({ blockTelemetry: true });
      // Объект без поля оставляет прежнее значение настройки.
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      socket.send(telemetryFrame({ event_name: 'session_create' }));
      check(socket.sent.length === 1, `объект без поля сбросил блокировку: ${JSON.stringify(socket.sent)}`);
      check(times(env, 'telemetry_blocked') === 2, `счётчик после повторного включения: ${env.diags()}`);
    },
  ],
  [
    'телеметрия: счётчик без содержимого',
    (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false, blockTelemetry: true });
      const socket = telemetrySocket(env);
      socket.send(telemetryFrame({ event_name: 'session_create', secret: 'в журнал не попадает' }));
      const counters = env.sent.filter((message) => message.m === 'diag' && message.k === 'telemetry_blocked');
      check(counters.length === 1, `сообщений счётчика: ${counters.length}`);
      check(
        Object.keys(counters[0]).sort().join(',') === 'k,m',
        `в счётчике есть содержимое кадра: ${JSON.stringify(counters[0])}`,
      );
    },
  ],
  // V8 держит в стеке десять кадров по умолчанию: проверка фокуса должна находить вызывающую функцию глубже.
  [
    'проверка фокуса в глубоком стеке',
    (shim) => {
      const env = makeEnv(shim);
      const limitBefore = Error.stackTraceLimit;
      function showTaskNotification() {
        return chain();
      }
      let chain = () => env.document.hasFocus();
      for (let layer = 0; layer < 20; layer += 1) {
        chain = ((inner) => function () {
          return inner();
        })(chain);
      }
      const guards = () => env.diags().filter((name) => name === 'guard').length;
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      check(showTaskNotification() === true, 'без обхода проверки фокуса вернулся не фокус страницы');
      check(guards() === 0, 'без обхода ушёл счётчик guard');
      env.window.ZcodeShim.configure({ bypass: true, reopen: false });
      check(showTaskNotification() === false, 'обход не нашёл вызывающую функцию в глубоком стеке');
      check(guards() === 1, 'обход не отправил счётчик guard');
      check(Error.stackTraceLimit === limitBefore, `предел стека не восстановлен: ${Error.stackTraceLimit}`);
      check(env.document.hasFocus() === true, 'прямой вызов hasFocus сломан');
      check(guards() === 1, 'прямой вызов hasFocus отправил счётчик guard');
    },
  ],
  // Таблица переводов загружена: уведомление несёт id сообщения, название задачи взято по префиксу таблицы.
  [
    'таблица переводов загружена',
    async (shim) => {
      const env = makeEnv(shim, 'ready');
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      const loaded = await waitFor(() => env.diags().includes('strings_ready'), LOAD_TIMEOUT_MS);
      const done = notify(env, 'Görev tamamlandı', { body: 'Görev: Отчёт', tag: 'task-1' });
      check(done.id === 'notification.completed', `id уведомления: ${JSON.stringify(done)}`);
      check(done.task === 'Отчёт', `название задачи: ${JSON.stringify(done)}`);
      check(done.title === 'Görev tamamlandı' && done.body === 'Görev: Отчёт', `тексты уведомления: ${JSON.stringify(done)}`);
      check(done.tag === 'task-1', `tag уведомления: ${JSON.stringify(done)}`);
      const failed = notify(env, 'Se produjo un error en la tarea', { body: 'Tarea: Informe' });
      check(failed.id === 'notification.error' && failed.task === 'Informe', `вторая локаль: ${JSON.stringify(failed)}`);
      check(loaded && !env.diags().includes('strings_missing'), `диагностика загрузки: ${env.diags()}`);
    },
  ],
  // Заголовок ввода локали 4.2.0 после загрузки таблицы даёт тот же open на списке, что русский: id из таблицы.
  [
    'заголовок ввода новой локали',
    async (shim) => {
      const env = makeEnv(shim, 'ready');
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await waitFor(() => env.diags().includes('strings_ready'), LOAD_TIMEOUT_MS);
      const row = env.add('Альфа', true, true);
      const openOf = (title) => notify(env, title, { body: 'Вопрос' }).open;
      const titles = [
        'Se necesita tu respuesta',
        'Se necesita tu confirmación',
        'Yanıtınız gerekiyor',
        'Plan onay bekliyor',
      ];
      // На списке чата открытого нет: активная строка и отметка вопроса открытым чатом не считаются.
      for (const [active, badge] of [[true, true], [false, true], [false, false]]) {
        row.active = active;
        row.badge = badge;
        const reference = openOf('Требуется ваш ответ');
        check(reference === 0, `open русского заголовка ввода: ${reference}`);
        for (const title of titles) {
          const open = openOf(title);
          check(open === 0, `open заголовка «${title}»: ${open}, у русского — ${reference}`);
        }
      }
    },
  ],
  // Без таблицы шим работает как раньше, в diag уходит strings_missing.
  [
    'ссылки на таблицу нет',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await expectNoTable(env, 'ссылки на чанк нет');
    },
  ],
  [
    'импорт таблицы отклонён',
    async (shim) => {
      const env = makeEnv(shim, 'missing');
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await expectNoTable(env, 'импорт отклонён');
    },
  ],
  [
    'таблица без нужной формы',
    async (shim) => {
      const env = makeEnv(shim, 'shape');
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await expectNoTable(env, 'таблица без нужной формы');
    },
  ],
  [
    'лишние экспорты-приманки',
    async (shim) => {
      const env = makeEnv(shim, 'decoys');
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await expectNoTable(env, 'в чанке одни приманки');
    },
  ],
  // Импорт асинхронный: уведомление в том же тике приходит раньше таблицы и уходит без id — название дают списки
  // из ресурсов приложения.
  [
    'уведомление до загрузки таблицы',
    async (shim) => {
      const env = makeEnv(shim, 'ready');
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      const early = notify(env, 'Görev tamamlandı', { body: 'Görev: Отчёт' });
      check(!early.id, `уведомлению до загрузки приписан id: ${JSON.stringify(early)}`);
      check(early.task === 'Отчёт', `название задачи до загрузки таблицы: ${JSON.stringify(early)}`);
      const loaded = await waitFor(() => env.diags().includes('strings_ready'), LOAD_TIMEOUT_MS);
      const late = notify(env, 'Görev tamamlandı', { body: 'Görev: Отчёт' });
      check(late.id === 'notification.completed', `id после загрузки: ${JSON.stringify(late)}`);
      check(late.task === 'Отчёт', `название задачи после загрузки: ${JSON.stringify(late)}`);
      const notifies = env.sent.filter((sent) => sent.m === 'notify').length;
      check(notifies === 2, `сообщений notify отправлено: ${notifies}`);
      check(loaded, `таблица не загрузилась: ${env.diags()}`);
    },
  ],
  // Текст, стоящий у двух ключей, не распознаётся; однозначные тексты той же локали узнаются как раньше.
  [
    'текст двух ключей нераспознан',
    async (shim) => {
      const env = makeEnv(shim, 'ambiguous');
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      const loaded = await waitFor(() => env.diags().includes('strings_ready'), LOAD_TIMEOUT_MS);
      env.add('Альфа', true, true);
      const sibling = notify(env, 'Xx input', { body: 'Вопрос' });
      check(sibling.id === 'notification.inputRequired', `однозначный текст той же локали: ${JSON.stringify(sibling)}`);
      check(sibling.open === 0, `вопрос на списке признан открытым чатом: ${JSON.stringify(sibling)}`);
      const clash = notify(env, 'Xx pending', { body: 'Вопрос' });
      check(!clash.id, `текст двух ключей распознан: ${JSON.stringify(clash)}`);
      check(clash.open === 0, `текст двух ключей посчитан открытым чатом: ${JSON.stringify(clash)}`);
      check(loaded, `таблица не загрузилась: ${env.diags()}`);
    },
  ],
  // Ссылка на чанк с чужого origin пропускается: таблицу даёт своя ссылка, стоящая после чужой.
  [
    'чужой origin не импортируется',
    async (shim) => {
      const env = makeEnv(shim, 'ready');
      // Адрес страницы — тот же файловый origin, что и у фиктива: иначе своя ссылка тоже чужая.
      env.window.location = { href: pathToFileURL(join(chunkRoot, 'page.html')).href };
      env.preloads.unshift(preloadLink('https://evil.example/assets/IntlProvider-Q7Xb2Kd9.js'));
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      const loaded = await waitFor(() => env.diags().includes('strings_ready'), LOAD_TIMEOUT_MS);
      check(loaded, `своя ссылка не загружена после чужой: ${env.diags()}`);
      check(!env.diags().includes('strings_missing'), `чужая ссылка ушла в импорт: ${env.diags()}`);
    },
  ],
  // Длинный текст уведомления не раздувает сообщение за предел моста: шим обрезает название задачи.
  [
    'длинный текст уведомления',
    (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      const long = notify(env, 'Задача завершена', { body: 'Задача: ' + 'x'.repeat(2500), tag: 'task-1' });
      check(long.task.length <= 256, `название задачи не обрезано: ${long.task.length}`);
      check(JSON.stringify(long).length < 4096, `сообщение длиннее предела моста: ${JSON.stringify(long).length}`);
      const emoji = notify(env, 'Задача завершена', { body: 'Задача: ' + 'y'.repeat(255) + '\uD83D\uDE00' + 'z'.repeat(20) });
      check(emoji.task === 'y'.repeat(255), `суррогатная пара разрезана: длина ${emoji.task.length}`);
    },
  ],
  // Настройка выключена: список индикатора ведёт себя как родной — значение системное, системные события
  // доходят, а чужие запросы получают родной объект. Обёртка нужна и здесь: включение настройки должно
  // дойти до слушателя смонтированного индикатора.
  [
    'статичный индикатор выключен',
    (shim) => {
      const env = makeEnv(shim);
      const QUERY = '(prefers-reduced-motion: reduce)';
      const configure = (staticIndicator) =>
        env.window.ZcodeShim.configure({ bypass: false, reopen: false, staticIndicator });
      configure(false);
      env.circles();
      const list = env.window.matchMedia(QUERY);
      check(list !== env.matchMedia(QUERY), 'список индикатора отдан родным объектом: включение настройки его не найдёт');
      check(list.media === QUERY, `текст запроса списка: ${list.media}`);
      check(list.matches === false, `matches при выключенной настройке: ${list.matches}`);
      const seen = [];
      list.addEventListener('change', function (event) {
        seen.push(`${this.matches}:${event.matches}:${event.type}`);
      });
      env.setReduceMotion(true);
      env.setReduceMotion(false);
      check(
        seen.join() === 'true:true:change,false:false:change',
        `системные события при выключенной настройке: ${seen}`,
      );
      check(env.window.matchMedia(QUERY) === env.matchMedia(QUERY), 'чужой запрос обёрнут при выключенной настройке');
      check(env.style() === null, 'настройка индикатора вставила стиль');
    },
  ],
  // Настройка включена: подмена касается только запроса индикатора, чужие запросы — родные объекты.
  [
    'статичный индикатор включён',
    (shim) => {
      const env = makeEnv(shim);
      const own = (query) => {
        env.circles();
        return env.window.matchMedia(query);
      };
      env.window.ZcodeShim.configure({ bypass: false, reopen: false, staticIndicator: true });
      const list = own('(prefers-reduced-motion: reduce)');
      check(list.matches === true, 'свой запрос reduce не дал matches true');
      const nativePrototype = Object.getPrototypeOf(env.matchMedia('(prefers-reduced-motion: reduce)'));
      check(Object.getPrototypeOf(list) === nativePrototype, 'у списка индикатора не прототип родного списка');
      check(own('(prefers-reduced-motion: no-preference)').matches === false, 'свой запрос no-preference дал true');
      const foreign = [
        '(prefers-reduced-motion: reduce)',
        '(prefers-reduced-motion: no-preference)',
        '(min-width: 1px)',
      ];
      for (const query of foreign) {
        check(env.window.matchMedia(query) === env.matchMedia(query), `чужой запрос обёрнут: ${query}`);
      }
      check(env.matchMedia('(prefers-reduced-motion: reduce)').matches === false, 'системное значение изменилось');
    },
  ],
  // Настройка переключается при смонтированном индикаторе: шим сам присылает change, повтор тем же значением молчит.
  [
    'переключение настройки при живом индикаторе',
    (shim) => {
      const env = makeEnv(shim);
      const configure = (staticIndicator) =>
        env.window.ZcodeShim.configure({ bypass: false, reopen: false, staticIndicator });
      configure(false);
      env.circles();
      const list = env.window.matchMedia('(prefers-reduced-motion: reduce)');
      const seen = [];
      const handler = (event) => seen.push(event.matches);
      list.addEventListener('change', handler);
      // Повторная регистрация того же слушателя, как в браузере, не удваивает вызовы.
      list.addEventListener('change', handler);
      configure(false);
      check(seen.length === 0, `повторная настройка тем же значением прислала change: ${seen}`);
      configure(true);
      check(seen.length === 1 && seen.join() === 'true' && list.matches === true, `включение: события ${seen}, matches ${list.matches}`);
      env.setReduceMotion(true);
      env.setReduceMotion(false);
      check(seen.length === 1, `системные события просочились при включённой настройке: ${seen}`);
      configure(false);
      check(seen.join() === 'true,false' && list.matches === false, `выключение: события ${seen}, matches ${list.matches}`);
      env.setReduceMotion(true);
      check(seen.join() === 'true,false,true', `после выключения системное событие не дошло: ${seen}`);
      list.removeEventListener('change', handler);
      // Родной список не удерживается слушателем шима, когда своих слушателей не осталось.
      check(env.matchMedia('(prefers-reduced-motion: reduce)').listenerCount() === 0, 'родной слушатель остался на списке индикатора');
      env.setReduceMotion(false);
      configure(true);
      check(seen.length === 3, `снятый слушатель получил событие: ${seen}`);
    },
  ],
  // Устаревшие addListener/removeListener и onchange — те же слушатели события change.
  [
    'устаревшие слушатели списка',
    (shim) => {
      const env = makeEnv(shim);
      const configure = (staticIndicator) =>
        env.window.ZcodeShim.configure({ bypass: false, reopen: false, staticIndicator });
      env.circles();
      const list = env.window.matchMedia('(prefers-reduced-motion: reduce)');
      const seen = [];
      const handler = function () {
        seen.push(this.matches);
      };
      list.addListener(handler);
      list.onchange = (event) => seen.push(`onchange ${event.matches}`);
      configure(true);
      check(seen.join() === 'true,onchange true', `включение через устаревшие слушатели: ${seen}`);
      list.removeListener(handler);
      configure(false);
      check(seen.join() === 'true,onchange true,onchange false', `после removeListener: ${seen}`);
      list.onchange = null;
      configure(true);
      check(seen.length === 3, `снятый onchange получил событие: ${seen}`);
      check(env.matchMedia('(prefers-reduced-motion: reduce)').listenerCount() === 0, 'родной слушатель остался после устаревших снятий');
      // Список без слушателей шим больше не держит; новый onchange возвращает его шиму.
      list.onchange = (event) => seen.push(`снова ${event.matches}`);
      configure(false);
      check(seen.join() === 'true,onchange true,onchange false,снова false', `onchange после паузы: ${seen}`);
    },
  ],
  // Выборка кружков без запроса следом не задаёт чужой запрос как запрос индикатора: признак живёт до конца задачи.
  [
    'запрос в другой задаче — не индикатора',
    async (shim) => {
      const env = makeEnv(shim);
      const QUERY = '(prefers-reduced-motion: reduce)';
      env.window.ZcodeShim.configure({ bypass: false, reopen: false, staticIndicator: true });
      env.circles();
      await new Promise((resolve) => setTimeout(resolve, 0));
      check(env.window.matchMedia(QUERY) === env.matchMedia(QUERY), 'запрос другой задачи принят за запрос индикатора');
    },
  ],
  // Правила производительности живут в одном элементе style: появляются, меняются и снимаются настройкой.
  [
    'стили производительности',
    (shim) => {
      const env = makeEnv(shim);
      const configure = (performance) =>
        env.window.ZcodeShim.configure({ bypass: false, reopen: false, ...performance });
      check(env.style() === null, 'до первой настройки в документе есть стиль');
      configure({});
      check(env.style() === null, 'настройка без полей производительности вставила стиль');
      configure({ staticStatusText: true });
      check(env.style() === STATIC_TEXT_RULE, `правило текста статуса: ${env.style()}`);
      const element = env.head.children[0];
      configure({ staticStatusText: true, noBlur: true });
      check(env.style() === `${STATIC_TEXT_RULE}\n${NO_BLUR_RULE}`, `оба правила: ${env.style()}`);
      check(env.head.children.length === 1 && env.head.children[0] === element, 'смена правил создала второй стиль');
      configure({ staticStatusText: false, noBlur: true });
      check(env.style() === NO_BLUR_RULE, `правило размытия: ${env.style()}`);
      configure({ staticStatusText: false, noBlur: false });
      check(env.style() === null && env.head.children.length === 0, 'выключенные настройки оставили стиль');
      configure({ noBlur: true });
      check(env.style() === NO_BLUR_RULE, 'повторное включение не вернуло стиль');
      // Головы ещё нет: правило уходит в корневой элемент, как у скриптов на старте документа.
      delete env.document.head;
      configure({ noBlur: false });
      configure({ staticStatusText: true });
      check(env.rootStyle() === STATIC_TEXT_RULE, `стиль без head: ${env.rootStyle()}`);
    },
  ],
  // Заглушка без Element, matchMedia и готового документа: хуки пропускаются, остальной шим работает.
  [
    'без Element и matchMedia',
    async (shim) => {
      const env = makeEnv(shim, null, { bare: true });
      env.window.ZcodeShim.configure({
        bypass: false,
        reopen: false,
        staticIndicator: true,
        staticStatusText: true,
        noBlur: true,
      });
      await expectFallback(env, 'без Element и matchMedia');
    },
  ],
  // Исключение слушателя не обрывает ни рассылку, ни configure: браузер сообщает о нём и вызывает остальных.
  [
    'исключение слушателя не обрывает рассылку',
    async (shim) => {
      const env = makeEnv(shim);
      const QUERY = '(prefers-reduced-motion: reduce)';
      const configure = (staticIndicator) =>
        env.window.ZcodeShim.configure({ bypass: false, reopen: false, staticIndicator });
      configure(false);
      const own = () => {
        env.circles();
        return env.window.matchMedia(QUERY);
      };
      const first = own();
      const second = own();
      const seen = [];
      first.addEventListener('change', function () {
        seen.push('первый');
        throw new Error('бой');
      });
      first.addEventListener('change', () => seen.push('второй того же списка'));
      first.onchange = () => seen.push('onchange того же списка');
      second.addEventListener('change', () => seen.push('второй список'));
      // Ошибка слушателя уходит в общий обработчик страницы, как у браузера: здесь её ловит заглушка.
      const fatal = process.listeners('uncaughtException');
      process.removeAllListeners('uncaughtException');
      const reported = [];
      process.on('uncaughtException', (error) => reported.push(error.message));
      const returned = configure(true);
      await new Promise((resolve) => setTimeout(resolve, 30));
      process.removeAllListeners('uncaughtException');
      fatal.forEach((listener) => process.on('uncaughtException', listener));
      check(
        seen.join() === 'первый,второй того же списка,onchange того же списка,второй список',
        `рассылка после исключения: ${seen}`,
      );
      check(returned === false, `исключение слушателя сломало configure: возвращено ${returned}`);
      check(reported.join() === 'бой', `ошибка слушателя не сообщена: ${reported}`);
    },
  ],
  // Событие приходит, только когда значение списка действительно сменилось, — как у браузера.
  [
    'change только при смене значения',
    (shim) => {
      const env = makeEnv(shim);
      const QUERY = '(prefers-reduced-motion: reduce)';
      const configure = (staticIndicator) =>
        env.window.ZcodeShim.configure({ bypass: false, reopen: false, staticIndicator });
      env.setReduceMotion(true);
      configure(false);
      env.circles();
      const list = env.window.matchMedia(QUERY);
      const seen = [];
      list.addEventListener('change', (event) => seen.push(event.matches));
      // В системе reduce уже включён: настройка значение не меняет, события нет.
      configure(true);
      check(seen.length === 0, `включение при том же значении прислало change: ${seen}`);
      configure(false);
      check(seen.length === 0, `выключение при том же значении прислало change: ${seen}`);
      env.setReduceMotion(false);
      check(seen.join() === 'false', `системная смена: ${seen}`);
      configure(true);
      check(seen.join() === 'false,true', `включение после системной смены: ${seen}`);
      // Пока настройка включена, система значения не меняет.
      env.setReduceMotion(true);
      env.setReduceMotion(false);
      check(seen.join() === 'false,true', `система пробилась при включённой настройке: ${seen}`);
      configure(false);
      check(seen.join() === 'false,true,false', `выключение: ${seen}`);
    },
  ],
  // Нулевой слушатель браузер пропускает молча, объект-слушатель вызывается через handleEvent.
  [
    'нулевые и объектные слушатели',
    (shim) => {
      const env = makeEnv(shim);
      const QUERY = '(prefers-reduced-motion: reduce)';
      const configure = (staticIndicator) =>
        env.window.ZcodeShim.configure({ bypass: false, reopen: false, staticIndicator });
      configure(false);
      env.circles();
      const list = env.window.matchMedia(QUERY);
      const seen = [];
      list.addEventListener('change', null);
      check(env.matchMedia(QUERY).listenerCount() === 0, 'нулевой слушатель оставил след на родном списке');
      const listener = {
        handleEvent(event) {
          seen.push(`${this === listener}:${event.currentTarget === list}:${event.matches}`);
        },
      };
      list.addEventListener('change', listener);
      configure(true);
      check(seen.join() === 'true:true:true', `объект-слушатель: ${seen}`);
      list.removeEventListener('change', listener);
      check(env.matchMedia(QUERY).listenerCount() === 0, 'родной слушатель остался после объектного');
    },
  ],
  // «Назад» без истории WebView: шим уводит открытый чат в список той же кнопкой, что и в шапке страницы.
  [
    'назад из чата ведёт в список',
    (shim) => {
      const env = makeEnv(shim);
      const [home, theme] = env.shell('chat', ['.lucide-arrow-left', '.lucide-sun']);
      check(typeof env.window.ZcodeShim.backHome === 'function', 'в шиме нет функции backHome');
      const left = env.window.ZcodeShim.backHome();
      check(left === true, `назад из чата вернул ${left}`);
      check(home.clicks === 1 && theme.clicks === 0, `нажатия: домой ${home.clicks}, тема ${theme.clicks}`);
      check(env.diags().filter((name) => name === 'back_home').length === 1, `счётчики: ${env.diags()}`);
    },
  ],
  [
    'назад на списке не трогает страницу',
    (shim) => {
      const env = makeEnv(shim);
      // Даже если первым ребёнком списка оказалась кнопка с той же иконкой — на списке шим ничего не нажимает.
      const [stray] = env.shell('home', ['.lucide-arrow-left']);
      check(typeof env.window.ZcodeShim.backHome === 'function', 'в шиме нет функции backHome');
      const left = env.window.ZcodeShim.backHome();
      check(left === false, `назад на списке вернул ${left}`);
      check(stray.clicks === 0, `на списке нажата кнопка: ${stray.clicks}`);
      check(!env.diags().includes('back_home'), 'на списке ушёл счётчик back_home');
    },
  ],
  [
    'назад не нажимает чужую кнопку',
    (shim) => {
      const env = makeEnv(shim);
      // В шапке первой стоит кнопка с другой иконкой: кнопки «домой» в ней нет.
      const [theme, stray] = env.shell('chat', ['.lucide-sun', '.lucide-arrow-left']);
      check(typeof env.window.ZcodeShim.backHome === 'function', 'в шиме нет функции backHome');
      const left = env.window.ZcodeShim.backHome();
      check(left === false, `без кнопки домой назад вернул ${left}`);
      check(theme.clicks === 0 && stray.clicks === 0, `нажатия: тема ${theme.clicks}, чужая ${stray.clicks}`);
      check(!env.diags().includes('back_home'), 'без кнопки домой ушёл счётчик back_home');
    },
  ],
  [
    'назад вне оболочки не трогает страницу',
    (shim) => {
      const env = makeEnv(shim);
      check(typeof env.window.ZcodeShim.backHome === 'function', 'в шиме нет функции backHome');
      const left = env.window.ZcodeShim.backHome();
      check(left === false, `вне оболочки назад вернул ${left}`);
      check(!env.diags().includes('back_home'), 'вне оболочки ушёл счётчик back_home');
    },
  ],
  [
    'сбой внутри backHome не уходит в приложение',
    (shim) => {
      const env = makeEnv(shim);
      const [home] = env.shell('chat', ['.lucide-arrow-left']);
      check(typeof env.window.ZcodeShim.backHome === 'function', 'в шиме нет функции backHome');
      home.querySelector = () => {
        throw new Error('бой');
      };
      const left = env.window.ZcodeShim.backHome();
      check(left === false, `после сбоя назад вернул ${left}`);
      check(home.clicks === 0 && !env.diags().includes('back_home'), `после сбоя: нажатий ${home.clicks}, счётчики ${env.diags()}`);
    },
  ],
  // Страница уведомляет только об открытом чате: вопрос в неоткрытом чате уведомляет шим тем же сообщением notify.
  [
    'вопрос в неоткрытом чате уведомляет',
    async (shim) => {
      const env = await indexPage(shim, 'ready', {
        sessions: [session('sess-a', 'Отчёт', pending('userInput', 'i-1'))],
        pane: 'sess-open',
      });
      env.indexTick();
      const messages = notifiesOf(env);
      check(messages.length === 1, `сообщений notify: ${JSON.stringify(messages)}`);
      const [message] = messages;
      check(message.id === 'notification.inputRequired', `id уведомления: ${JSON.stringify(message)}`);
      check(message.title === 'Требуется ваш ответ', `заголовок активной локали: ${JSON.stringify(message)}`);
      check(message.task === 'Отчёт', `название: ${JSON.stringify(message)}`);
      check(message.tag === 'sess-a:i-1', `тег уведомления: ${JSON.stringify(message)}`);
      check(times(env, 'index_found') === 1 && times(env, 'index_notify') === 1, `счётчики: ${env.diags()}`);
    },
  ],
  // Опрос идёт всегда: числа уведомления сессии нужны и без уведомлений по всем чатам, а вопрос в неоткрытом
  // чате без настройки и при выключенной настройке сообщений не даёт.
  [
    'опрос индекса идёт и без уведомлений по всем чатам',
    async (shim) => {
      const env = makeEnv(shim, 'ready');
      env.lang = 'ru-RU';
      env.reactPage().set([session('sess-a', 'Отчёт', pending('userInput', 'i-1'))]);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      check(typeof env.indexTick === 'function' && env.indexStarts === 1, `опрос без поля allChats: запусков ${env.indexStarts}`);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false, allChats: false });
      check(env.indexStarts === 1, `повторный запуск опроса: ${env.indexStarts}`);
      await waitFor(() => env.diags().includes('strings_ready'), LOAD_TIMEOUT_MS);
      env.indexTick();
      const indexEvents = env.diags().filter((name) => name.startsWith('index_'));
      check(indexEvents.join() === 'index_found', `счётчики без настройки: ${env.diags()}`);
      check(notifiesOf(env).length === 0 && env.writes === 0, `сообщения без настройки: ${JSON.stringify(env.sent)}`);
    },
  ],
  // Открытый чат не дублируется: для него уведомление строит сама страница; вопрос помнится как присланный.
  [
    'вопрос в открытом чате не дублируется',
    async (shim) => {
      const env = await indexPage(shim, 'ready', {
        sessions: [
          session('sess-open', 'Текущий', pending('userInput', 'i-1')),
          session('sess-b', 'Соседний', pending('userInput', 'i-2')),
        ],
        pane: 'sess-open',
      });
      env.indexTick();
      const tags = notifiesOf(env).map((message) => message.tag);
      check(tags.join() === 'sess-b:i-2', `уведомления по открытым и закрытым чатам: ${tags}`);
      check(times(env, 'index_notify') === 1, `счётчики: ${env.diags()}`);
      // Тот же вопрос в закрывшемся чате уже считался присланным: отложенного уведомления нет.
      env.pane(null);
      env.indexTick();
      check(notifiesOf(env).length === 1, `закрывшийся чат уведомил о прежнем вопросе: ${JSON.stringify(notifiesOf(env))}`);
    },
  ],
  [
    'повторные шаги опроса молчат',
    async (shim) => {
      const env = await indexPage(shim, 'ready', {
        sessions: [session('sess-a', 'Отчёт', pending('userInput', 'i-1'))],
      });
      env.indexTick();
      for (let step = 0; step < 3; step += 1) env.indexTick();
      check(notifiesOf(env).length === 1, `сообщений notify: ${JSON.stringify(notifiesOf(env))}`);
      check(times(env, 'index_notify') === 1, `счётчики: ${env.diags()}`);
      // Состояние не менялось: перезаписи в localStorage нет.
      check(env.writes === 1, `записей в localStorage: ${env.writes}`);
      // Повторная настройка тем же значением не запускает второй опрос.
      env.window.ZcodeShim.configure({ bypass: false, reopen: false, allChats: true });
      env.indexTick();
      check(env.indexStarts === 1 && notifiesOf(env).length === 1, `опросов запущено: ${env.indexStarts}`);
    },
  ],
  // Выключенная настройка останавливает только уведомления: опрос идёт, и после включения уведомляет новый вопрос.
  [
    'выключение настройки молчит, но опрос идёт',
    async (shim) => {
      const env = await indexPage(shim, 'ready', {
        sessions: [session('sess-a', 'Отчёт', pending('userInput', 'i-1'))],
      });
      env.indexTick();
      env.reactPage().set([
        session('sess-a', 'Отчёт', pending('userInput', 'i-1')),
        session('sess-b', 'Соседний', pending('userInput', 'i-2')),
      ]);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false, allChats: false });
      check(
        typeof env.indexTick === 'function' && env.indexStarts === 1,
        `опрос остановлен выключением настройки: запусков ${env.indexStarts}`,
      );
      // Вопрос пришёл при выключенной настройке: без уведомления.
      env.indexTick();
      // Настройка без поля allChats положения не меняет.
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      env.indexTick();
      check(notifiesOf(env).length === 1, `после выключения: ${JSON.stringify(notifiesOf(env))}`);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false, allChats: true });
      check(env.indexStarts === 1, `опрос перезапущен включением настройки: ${env.indexStarts}`);
      env.indexTick();
      const tags = notifiesOf(env).map((message) => message.tag);
      check(tags.join() === 'sess-a:i-1,sess-b:i-2', `после повторного включения: ${tags}`);
    },
  ],
  [
    'новый вопрос после снятого',
    async (shim) => {
      const env = await indexPage(shim, 'ready', {
        sessions: [session('sess-a', 'Отчёт', pending('userInput', 'i-1'))],
      });
      env.indexTick();
      env.reactPage().set([session('sess-a', 'Отчёт')]);
      env.indexTick();
      const seen = JSON.parse(env.store[SEEN_KEY]);
      check(!Object.hasOwn(seen, 'sess-a') && notifiesOf(env).length === 1, `снятый вопрос: ${env.store[SEEN_KEY]}`);
      env.reactPage().set([session('sess-a', 'Отчёт', pending('userInput', 'i-9'))]);
      env.indexTick();
      const tags = notifiesOf(env).map((message) => message.tag);
      check(tags.join() === 'sess-a:i-1,sess-a:i-9', `новый вопрос: ${tags}`);
    },
  ],
  // Вид взаимодействия выбирает заголовок и текст; проверка хуков только запоминается.
  [
    'виды взаимодействия',
    async (shim) => {
      const env = await indexPage(shim, 'ready', {
        sessions: [
          session('sess-perm', 'Сборка', pending('permission', 'i-1')),
          session('sess-plan', 'План', pending('userInput', 'i-2', 'ExitPlanMode')),
          session('sess-hook', 'Хук', pending('workspaceHookReview', 'i-3')),
          session('sess-new', 'Незнакомый', pending('mystery', 'i-4')),
          session('sess-plugin', 'Плагин', pending('pluginInstall', 'i-5')),
        ],
      });
      env.indexTick();
      const byTag = Object.fromEntries(notifiesOf(env).map((message) => [message.tag, message]));
      check(
        Object.keys(byTag).sort().join() === 'sess-new:i-4,sess-perm:i-1,sess-plan:i-2,sess-plugin:i-5',
        `уведомлённые чаты: ${Object.keys(byTag)}`,
      );
      const line = (tag) => [byTag[tag].id, byTag[tag].title, byTag[tag].task].join('|');
      check(
        line('sess-perm:i-1') === 'notification.permissionRequired|Требуется ваше подтверждение|Сборка',
        `разрешение: ${JSON.stringify(byTag['sess-perm:i-1'])}`,
      );
      check(
        line('sess-plan:i-2') === 'notification.planApprovalRequired|План ожидает одобрения|',
        `план: ${JSON.stringify(byTag['sess-plan:i-2'])}`,
      );
      check(
        line('sess-new:i-4') === 'notification.inputRequired|Требуется ваш ответ|Незнакомый',
        `незнакомый вид: ${JSON.stringify(byTag['sess-new:i-4'])}`,
      );
      check(
        line('sess-plugin:i-5') === 'plugin.discovery.confirmTitle|Official plugin recommendation|Плагин',
        `плагин: ${JSON.stringify(byTag['sess-plugin:i-5'])}`,
      );
      const seen = JSON.parse(env.store[SEEN_KEY]);
      check(seen['sess-hook'] === 'i-3' && Object.keys(seen).length === 5, `запомненные ожидания: ${env.store[SEEN_KEY]}`);
    },
  ],
  // Таблица переводов ещё грузится: шаги опроса ничего не строят и не запоминают, уведомление не теряется.
  [
    'таблица переводов не готова',
    async (shim) => {
      const env = makeEnv(shim, 'ready');
      env.lang = 'ru-RU';
      env.reactPage().set([session('sess-a', 'Отчёт', pending('userInput', 'i-1'))]);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false, allChats: true });
      check(typeof env.indexTick === 'function', 'опрос индекса не запущен');
      env.indexTick();
      check(notifiesOf(env).length === 0 && env.writes === 0, `до таблицы: ${JSON.stringify(env.sent)}`);
      await waitFor(() => env.diags().includes('strings_ready'), LOAD_TIMEOUT_MS);
      env.indexTick();
      const messages = notifiesOf(env);
      check(messages.length === 1 && messages[0].title === 'Требуется ваш ответ', `после таблицы: ${JSON.stringify(messages)}`);
    },
  ],
  // Перезагрузка страницы: новое окружение с тем же localStorage молчит о присланном вопросе и уведомляет о новом.
  [
    'перезагрузка страницы помнит присланные уведомления',
    async (shim) => {
      const store = {};
      const first = await indexPage(shim, 'ready', {
        store,
        sessions: [session('sess-a', 'Отчёт', pending('userInput', 'i-1'))],
      });
      first.indexTick();
      check(notifiesOf(first).length === 1, `до перезагрузки: ${JSON.stringify(notifiesOf(first))}`);
      const second = await indexPage(shim, 'ready', {
        store,
        sessions: [
          session('sess-a', 'Отчёт', pending('userInput', 'i-1')),
          session('sess-b', 'Соседний', pending('userInput', 'i-2')),
        ],
      });
      second.indexTick();
      const tags = notifiesOf(second).map((message) => message.tag);
      check(tags.join() === 'sess-b:i-2', `после перезагрузки: ${JSON.stringify(notifiesOf(second))}`);
    },
  ],
  // Запись снимается, только когда сессия есть в индексе и ожидания больше нет; о пропавшей сессии запись остаётся.
  [
    'запись об ожидании снимается',
    async (shim) => {
      const env = await indexPage(shim, 'ready', {
        sessions: [
          session('sess-a', 'Отчёт', pending('userInput', 'i-1')),
          session('sess-b', 'Бета', pending('userInput', 'i-2')),
        ],
      });
      env.indexTick();
      env.reactPage().set([session('sess-a', 'Отчёт')]);
      env.indexTick();
      const seen = JSON.parse(env.store[SEEN_KEY]);
      check(!Object.hasOwn(seen, 'sess-a') && seen['sess-b'] === 'i-2', `запомненные ожидания: ${env.store[SEEN_KEY]}`);
    },
  ],
  // Индекса нет или он не готов: исключений и сообщений нет; потеря найденного индекса и возврат видны по счётчикам.
  [
    'индекс недоступен',
    async (shim) => {
      const missing = makeEnv(shim, 'ready');
      const tree = missing.reactPage();
      delete tree.container.firstElementChild[FIBER_PREFIX + 'test'];
      tree.set([session('sess-a', 'Отчёт', pending('userInput', 'i-1'))]);
      missing.window.ZcodeShim.configure({ bypass: false, reopen: false, allChats: true });
      check(typeof missing.indexTick === 'function', 'опрос индекса не запущен');
      // Первый шаг опроса идёт при настройке: десятый шаг — предел терпения.
      for (let step = 0; step < 8; step += 1) missing.indexTick();
      check(!missing.diags().includes('index_missing'), `ранний index_missing: ${missing.diags()}`);
      missing.indexTick();
      check(
        times(missing, 'index_missing') === 1 && notifiesOf(missing).length === 0 && missing.writes === 0,
        `без индекса: ${JSON.stringify(missing.sent)}`,
      );
      const slow = await indexPage(shim, 'ready', {
        sessions: [session('sess-a', 'Отчёт', pending('userInput', 'i-1'))],
        status: 'connecting',
      });
      slow.indexTick();
      check(
        slow.diags().includes('index_found') && notifiesOf(slow).length === 0 && slow.writes === 0,
        `индекс не live: ${JSON.stringify(slow.sent)}`,
      );
      // Живой индекс важнее индекса в другом состоянии, встретившегося в дереве раньше.
      slow.react.setDecoy({
        signature: 'project-1',
        sessions: [session('sess-decoy', 'Приманка', pending('userInput', 'i-9'))],
        status: 'connecting',
      });
      slow.reactPage().set([session('sess-a', 'Отчёт', pending('userInput', 'i-7'))]);
      slow.indexTick();
      const live = notifiesOf(slow).map((message) => message.tag);
      check(live.join() === 'sess-a:i-7', `живой индекс среди приманок: ${JSON.stringify(notifiesOf(slow))}`);
      delete slow.react.container.firstElementChild[FIBER_PREFIX + 'test'];
      slow.indexTick();
      check(slow.diags().includes('index_lost'), `потеря индекса: ${slow.diags()}`);
      slow.react.container.firstElementChild[FIBER_PREFIX + 'test'] = slow.react.leaf;
      slow.reactPage().set([session('sess-a', 'Отчёт', pending('userInput', 'i-8'))]);
      slow.indexTick();
      check(
        times(slow, 'index_found') === 2 && notifiesOf(slow).length === 2,
        `после возврата индекса: ${JSON.stringify(slow.sent)}`,
      );
    },
  ],
  // Хук похожей формы — не индекс: сообщений нет; потеря даёт index_lost, а index_missing молчит — индекс уже находили.
  [
    'похожий хук не считается индексом',
    async (shim) => {
      const env = await indexPage(shim, 'ready');
      env.react.setDecoy({ signature: 'project-1', sessions: { length: 1 }, status: 'live' });
      env.react.hook.memoizedState = null;
      for (let step = 0; step < 8; step += 1) env.indexTick();
      check(!env.diags().includes('index_missing'), `ранний index_missing: ${env.diags()}`);
      env.indexTick();
      check(
        env.diags().includes('index_lost') && !env.diags().includes('index_missing'),
        `счётчики без индекса: ${env.diags()}`,
      );
      check(notifiesOf(env).length === 0 && env.writes === 0, `сообщения по похожему хуку: ${JSON.stringify(env.sent)}`);
    },
  ],
  // Заголовок — из таблицы в локали документа: точное совпадение, часть языка, запасная en-US.
  [
    'локаль таблицы переводов',
    async (shim) => {
      const titleFor = async (lang) => {
        const env = await indexPage(shim, 'ready', {
          lang,
          sessions: [session('sess-a', 'Отчёт', pending('userInput', 'i-1'))],
        });
        env.indexTick();
        return notifiesOf(env).map((message) => message.title).join();
      };
      const cases = [
        ['ru-RU', 'Требуется ваш ответ', 'точное совпадение локали'],
        ['RU-ru', 'Требуется ваш ответ', 'совпадение без учёта регистра'],
        ['ru', 'Требуется ваш ответ', 'совпадение языковой части'],
        ['de-DE', 'Your response is needed', 'запасная локаль en-US'],
        ['', 'Your response is needed', 'без языка документа — en-US'],
      ];
      for (const [lang, expected, note] of cases) {
        const title = await titleFor(lang);
        check(title === expected, `${note}: ${title}`);
      }
    },
  ],
  // Названия нет — уведомление без текста; заголовка для вида в таблице нет — уведомления нет; длинное название обрезано.
  [
    'тексты уведомления из таблицы',
    async (shim) => {
      const env = await indexPage(shim, 'partial', {
        lang: 'en-US',
        sessions: [
          session('sess-blank', '', pending('userInput', 'i-1')),
          session('sess-perm', 'Сборка', pending('permission', 'i-2')),
        ],
      });
      env.indexTick();
      const messages = notifiesOf(env);
      check(messages.length === 1 && messages[0].tag === 'sess-blank:i-1', `сообщений notify: ${JSON.stringify(messages)}`);
      check(
        messages[0].title === 'Your response is needed' && messages[0].body === '' && !messages[0].task,
        `чат без названия: ${JSON.stringify(messages[0])}`,
      );
      check(times(env, 'index_no_text') === 1, `счётчики: ${env.diags()}`);
      const long = await indexPage(shim, 'ready', {
        lang: 'en-US',
        sessions: [
          session('sess-long', 'y'.repeat(255) + '\uD83D\uDE00' + 'z'.repeat(20), pending('userInput', 'i-1')),
        ],
      });
      long.indexTick();
      const [message] = notifiesOf(long);
      check(
        message.task === 'y'.repeat(255),
        `длинное название: ${JSON.stringify(message)}`,
      );
    },
  ],
  // Два вопроса одного чата подряд различимы для дедупликации приложения: тег называет и чат, и вопрос.
  [
    'второй вопрос того же чата отличается от первого',
    async (shim) => {
      const env = await indexPage(shim, 'ready', {
        sessions: [session('sess-a', 'Отчёт', pending('userInput', 'i-1'))],
      });
      env.indexTick();
      env.reactPage().set([session('sess-a', 'Отчёт')]);
      env.indexTick();
      env.reactPage().set([session('sess-a', 'Отчёт', pending('userInput', 'i-9'))]);
      env.indexTick();
      const tags = notifiesOf(env).map((message) => message.tag);
      check(tags.length === 2 && tags[0] !== tags[1], `теги двух вопросов одного чата: ${tags}`);
      check(tags.every((tag) => tag.startsWith('sess-a:')), `тег не называет чат: ${tags}`);
    },
  ],
  // Вопрос в чате вне открытого рабочего пространства (пункт 7.34, шаг 3): индекс знает только открытое
  // пространство, поэтому шим читает дерево задач. Уведомление для обоих источников строит одна функция шима.
  [
    'вопрос в чате другого пространства даёт уведомление',
    async (shim) => {
      const tasks = [task('sess-a', 'Отчёт'), task('sess-b', 'Проверка', { inputs: 1, project: 'site' })];
      const projects = [PROJECT, { id: 'site', hostId: 'local' }];
      const env = await indexPage(shim, 'ready', { tree: tasks, projects });
      openShell(env, tasks, projects);
      env.indexTick();
      const messages = notifiesOf(env);
      check(messages.length === 1, `сообщений notify: ${JSON.stringify(messages)}`);
      const [message] = messages;
      check(message.id === 'notification.inputRequired', `id уведомления: ${JSON.stringify(message)}`);
      check(message.title === 'Требуется ваш ответ', `заголовок активной локали: ${JSON.stringify(message)}`);
      check(message.task === 'Проверка', `название: ${JSON.stringify(message)}`);
      check(/^sess-b:0\/1:\d+$/.test(message.tag), `тег уведомления: ${JSON.stringify(message)}`);
      check(times(env, 'tree_notify') === 1 && times(env, 'index_notify') === 0, `счётчики: ${env.diags()}`);
      check(JSON.stringify(pendingShown(env)) === '{"sess-b":"0/1"}', `запись о показанном: ${env.store[PENDING_KEY]}`);
    },
  ],
  // Чат вне проектов («Задачи») живёт в собственном пространстве — оно не равно открытому проекту.
  [
    'вопрос в чате вне проектов даёт уведомление',
    async (shim) => {
      const tasks = [task('sess-a', 'Заметка', { inputs: 1, project: null })];
      const projects = [PROJECT];
      const env = await indexPage(shim, 'ready', { tree: tasks, projects });
      openShell(env, tasks, projects);
      env.indexTick();
      const messages = notifiesOf(env);
      check(
        messages.length === 1 && messages[0].task === 'Заметка',
        `сообщений notify: ${JSON.stringify(messages)}`,
      );
    },
  ],
  // Дерево различает разрешение и ответ; плана и проверки хуков — нет. Заголовок и текст — те же, что по индексу.
  [
    'вид ожидания по дереву выбирает заголовок',
    async (shim) => {
      const env = await indexPage(shim, 'ready', {
        tree: [
          task('sess-perm', 'Сборка', { permissions: 1, project: 'site' }),
          task('sess-input', 'Проверка', { inputs: 1, project: 'site' }),
          // Без названия — уведомление без текста, как по индексу.
          task('sess-blank', '', { inputs: 1, project: 'site' }),
        ],
        projects: [PROJECT, { id: 'site', hostId: 'local' }],
      });
      env.indexTick();
      const line = (id) => {
        const message = notifiesOf(env).find((other) => other.tag.startsWith(`${id}:`));
        return message
          ? [message.id, message.title, message.task].join('|')
          : `нет уведомления: ${JSON.stringify(notifiesOf(env))}`;
      };
      check(
        line('sess-perm') === 'notification.permissionRequired|Требуется ваше подтверждение|Сборка',
        `разрешение: ${line('sess-perm')}`,
      );
      check(
        line('sess-input') === 'notification.inputRequired|Требуется ваш ответ|Проверка',
        `ответ: ${line('sess-input')}`,
      );
      check(line('sess-blank') === 'notification.inputRequired|Требуется ваш ответ|', `без названия: ${line('sess-blank')}`);
    },
  ],
  // Задача замечена по появлению или росту счётчика: повторные шаги молчат, ответ на один из вопросов — тоже.
  [
    'вопрос по дереву замечен по появлению или росту счётчика',
    async (shim) => {
      const projects = [PROJECT, { id: 'site', hostId: 'local' }];
      const waiting = (inputs) => [task('sess-a', 'Отчёт', { inputs, project: 'site' })];
      const env = await indexPage(shim, 'ready', { tree: waiting(1), projects });
      env.indexTick();
      const writes = env.writes;
      for (let step = 0; step < 3; step += 1) env.indexTick();
      check(
        notifiesOf(env).length === 1 && env.writes === writes,
        `повторные шаги: уведомлений ${notifiesOf(env).length}, записей в localStorage ${env.writes - writes}`,
      );
      // Второй вопрос того же чата: счётчик вырос.
      env.reactPage().setTree(waiting(2), projects);
      env.indexTick();
      let tags = notifiesOf(env).map((message) => message.tag);
      check(tags.length === 2 && /^sess-a:0\/2:\d+$/.test(tags[1]), `рост счётчика: ${JSON.stringify(tags)}`);
      // На один вопрос ответили: счётчик меньше — уведомления нет, запись следует за счётчиком.
      env.reactPage().setTree(waiting(1), projects);
      env.indexTick();
      check(
        notifiesOf(env).length === 2 && JSON.stringify(pendingShown(env)) === '{"sess-a":"0/1"}',
        `убыль счётчика: ${JSON.stringify(notifiesOf(env))}, запись ${env.store[PENDING_KEY]}`,
      );
      // Снова два — новый вопрос после ответа.
      env.reactPage().setTree(waiting(2), projects);
      env.indexTick();
      tags = notifiesOf(env).map((message) => message.tag);
      check(tags.length === 3 && /^sess-a:0\/2:\d+$/.test(tags[2]), `новый вопрос после ответа: ${JSON.stringify(tags)}`);
    },
  ],
  // Запись снимается, когда дерево показывает, что ожиданий нет: новый вопрос после снятого снова уведомляет.
  [
    'запись о показанном по дереву снимается, когда ожиданий нет',
    async (shim) => {
      const projects = [PROJECT, { id: 'site', hostId: 'local' }];
      const env = await indexPage(shim, 'ready', {
        tree: [task('sess-a', 'Отчёт', { inputs: 1, project: 'site' })],
        projects,
      });
      env.indexTick();
      check(notifiesOf(env).length === 1, `до ответа: ${JSON.stringify(notifiesOf(env))}`);
      env.reactPage().setTree([task('sess-a', 'Отчёт', { project: 'site' })], projects);
      env.indexTick();
      check(JSON.stringify(pendingShown(env)) === '{}', `запись после ответа: ${env.store[PENDING_KEY]}`);
      env.reactPage().setTree([task('sess-a', 'Отчёт', { inputs: 1, project: 'site' })], projects);
      env.indexTick();
      const tags = notifiesOf(env).map((message) => message.tag);
      check(tags.length === 2 && /^sess-a:0\/1:\d+$/.test(tags[1]), `новый вопрос после снятого: ${JSON.stringify(tags)}`);
    },
  ],
  // Перезагрузка страницы: новое окружение с тем же localStorage молчит о присланных вопросах и уведомляет о новом.
  [
    'запись о показанном по дереву переживает перезагрузку страницы',
    async (shim) => {
      const store = {};
      const projects = [PROJECT, { id: 'site', hostId: 'local' }];
      const first = await indexPage(shim, 'ready', {
        store,
        tree: [task('sess-a', 'Отчёт', { inputs: 1, project: 'site' })],
        projects,
      });
      first.indexTick();
      check(notifiesOf(first).length === 1, `до перезагрузки: ${JSON.stringify(notifiesOf(first))}`);
      const second = await indexPage(shim, 'ready', {
        store,
        tree: [
          task('sess-a', 'Отчёт', { inputs: 1, project: 'site' }),
          task('sess-b', 'Соседний', { inputs: 1, project: 'site' }),
        ],
        projects,
      });
      second.indexTick();
      const tags = notifiesOf(second).map((message) => message.tag);
      check(tags.length === 1 && tags[0].startsWith('sess-b:'), `после перезагрузки: ${JSON.stringify(notifiesOf(second))}`);
    },
  ],
  // Хранилище держит последние сто записей, в памяти живёт всё показанное за жизнь страницы: иначе вытесненная
  // задача уведомляла бы снова на каждом шаге. После перезагрузки памяти нет — вопрос без записи уведомляет ещё раз.
  [
    'запись о показанном по дереву ограничена ста записями',
    async (shim) => {
      const store = {};
      const projects = [PROJECT, { id: 'site', hostId: 'local' }];
      const tasks = Array.from({ length: 101 }, (_, at) => task(`pending-${at}`, `Задача ${at}`, { inputs: 1, project: 'site' }));
      const records = () => Object.keys(pendingShown({ store }) || {});
      const first = await indexPage(shim, 'ready', { store, tree: tasks, projects });
      first.indexTick();
      check(notifiesOf(first).length === 101, `уведомлений: ${notifiesOf(first).length}`);
      check(
        pendingShown(store) !== null && records().length === 100 && !records().includes('pending-0') && records().includes('pending-100'),
        `запись о показанном: ${records().length} записей`,
      );
      first.indexTick();
      check(notifiesOf(first).length === 101, `вытесненная задача уведомила снова: ${notifiesOf(first).length}`);
      const second = await indexPage(shim, 'ready', { store, tree: tasks, projects });
      second.indexTick();
      const again = notifiesOf(second).map((message) => message.tag);
      check(again.length === 1 && again[0].startsWith('pending-0:'), `после перезагрузки: ${JSON.stringify(again)}`);
      check(records().length === 100 && !records().includes('pending-1') && records().includes('pending-0'), `записи после перезагрузки: ${records().length}`);
      second.indexTick();
      check(notifiesOf(second).length === 1, `после перезагрузки повторные шаги: ${notifiesOf(second).length}`);
    },
  ],
  // Открытый чат не дублируется: для него уведомление строит сама страница. Вопрос помнится с пометкой — дерево его
  // не показывало, — поэтому индекс, узнав сессию с опозданием, вправе показать вопрос после закрытия чата.
  [
    'вопрос в открытом чате не дублируется уведомлением по дереву',
    async (shim) => {
      const projects = [PROJECT, { id: 'site', hostId: 'local' }];
      const env = await indexPage(shim, 'ready', {
        pane: 'sess-open',
        tree: [task('sess-open', 'Текущий', { inputs: 1 }), task('sess-b', 'Соседний', { inputs: 1, project: 'site' })],
        projects,
      });
      env.indexTick();
      let tags = notifiesOf(env).map((message) => message.tag);
      check(tags.length === 1 && tags[0].startsWith('sess-b:'), `уведомления: ${JSON.stringify(tags)}`);
      const shown = pendingShown(env);
      check((shown || {})['sess-open'] === '~0/1', `открытый чат не запомнен: ${env.store[PENDING_KEY]}`);
      // Чат закрыли: о прежнем вопросе отложенного уведомления нет, о новом — есть.
      env.pane(null);
      env.indexTick();
      check(notifiesOf(env).length === 1, `закрывшийся чат уведомил о прежнем вопросе: ${JSON.stringify(notifiesOf(env))}`);
      env.reactPage().setTree(
        [task('sess-open', 'Текущий', { inputs: 2 }), task('sess-b', 'Соседний', { inputs: 1, project: 'site' })],
        projects,
      );
      env.indexTick();
      tags = notifiesOf(env).map((message) => message.tag);
      check(tags.length === 2 && tags[1].startsWith('sess-open:0/2:'), `новый вопрос закрывшегося чата: ${JSON.stringify(tags)}`);
    },
  ],
  // Чат открытого пространства остаётся за циклом по индексу — он точный (узнаёт вид вопроса). Дубля двух
  // источников нет; чат, которого индекс ещё не узнал (родился из черновика), тоже ждёт индекса.
  [
    'чат открытого пространства уведомляет только индекс',
    async (shim) => {
      const projects = [PROJECT, { id: 'site', hostId: 'local' }];
      const outside = task('sess-b', 'Проверка', { inputs: 1, project: 'site' });
      const fresh = task('sess-draft', 'Новый', { inputs: 1 });
      const tasks = [task('sess-a', 'Отчёт', { inputs: 1 }), outside, fresh];
      const env = await indexPage(shim, 'ready', {
        sessions: [session('sess-a', 'Отчёт', pending('userInput', 'i-1'))],
        tree: tasks,
        projects,
      });
      openShell(env, tasks, projects);
      env.indexTick();
      let tags = notifiesOf(env).map((message) => message.tag);
      check(
        tags.length === 2 && tags.includes('sess-a:i-1') && tags.some((tag) => tag.startsWith('sess-b:0/1:')),
        `уведомления: ${JSON.stringify(tags)}`,
      );
      check(times(env, 'index_notify') === 1 && times(env, 'tree_notify') === 1, `счётчики: ${env.diags()}`);
      // Запись с пометкой — задачу ведёт индекс (она в живом индексе или в открытом пространстве).
      check(
        JSON.stringify(pendingShown(env)) === '{"sess-a":"~0/1","sess-b":"0/1","sess-draft":"~0/1"}',
        `запись по дереву: ${env.store[PENDING_KEY]}`,
      );
      // Новый вопрос того же пространства и чат, который индекс узнал, — снова индекс, дерево молчит.
      env.reactPage().set([
        session('sess-a', 'Отчёт', pending('userInput', 'i-2')),
        session('sess-draft', 'Новый', pending('userInput', 'i-3')),
      ]);
      env.reactPage().setTree([task('sess-a', 'Отчёт', { inputs: 2 }), outside, fresh], projects);
      env.indexTick();
      tags = notifiesOf(env).map((message) => message.tag);
      check(
        tags.length === 4 &&
          tags.includes('sess-a:i-2') &&
          tags.includes('sess-draft:i-3') &&
          times(env, 'tree_notify') === 1,
        `второй шаг: ${JSON.stringify(tags)}`,
      );
      check(
        JSON.stringify(pendingShown(env)) === '{"sess-a":"~0/2","sess-b":"0/1","sess-draft":"~0/1"}',
        `запись второго шага: ${env.store[PENDING_KEY]}`,
      );
      // Шаг без изменений ничего не пишет: запись задачи индекса сравнивается по счётчикам, пометка не мешает.
      const writes = env.writes;
      env.indexTick();
      check(env.writes === writes, `шаг без изменений записал в localStorage: ${env.writes - writes}`);
    },
  ],
  // Задача живого индекса всегда за индексом, каким бы ни был ключ её пространства: иначе один чат уведомляли бы
  // два источника — индекс по взаимодействию, дерево по счётчикам.
  [
    'задача индекса остаётся за индексом при любом ключе пространства',
    async (shim) => {
      const projects = [PROJECT, { id: 'site', hostId: 'local' }];
      // Ключ задачи в дереве иной, чем у сайдбара, — а её сеанс есть в живом индексе.
      const indexed = { ...task('sess-x', 'Чужой', { inputs: 1 }), workspacePath: '/ws/other' };
      const tasks = [indexed, task('sess-b', 'Проверка', { inputs: 1, project: 'site' })];
      const env = await indexPage(shim, 'ready', {
        sessions: [session('sess-x', 'Чужой', pending('userInput', 'i-5'))],
        tree: tasks,
        projects,
      });
      openShell(env, tasks, projects);
      env.indexTick();
      const tags = notifiesOf(env).map((message) => message.tag);
      check(
        tags.length === 2 && tags.includes('sess-x:i-5') && tags.some((tag) => tag.startsWith('sess-b:')),
        `уведомления: ${JSON.stringify(tags)}`,
      );
      check(times(env, 'index_notify') === 1 && times(env, 'tree_notify') === 1, `счётчики: ${env.diags()}`);
      check(JSON.stringify(pendingShown(env)) === '{"sess-x":"~0/1","sess-b":"0/1"}', `запись по дереву: ${env.store[PENDING_KEY]}`);
    },
  ],
  // Широкое окно: мобильной оболочки нет, ключ открытого пространства шиму неизвестен. Вне пространства — задача,
  // которой нет в живом индексе; задача индекса остаётся за ним.
  [
    'без мобильной оболочки границу даёт живой индекс',
    async (shim) => {
      const env = await indexPage(shim, 'ready', {
        sessions: [session('sess-a', 'Отчёт', pending('userInput', 'i-1'))],
        tree: [task('sess-a', 'Отчёт', { inputs: 1 }), task('sess-b', 'Проверка', { inputs: 1, project: 'site' })],
        projects: [PROJECT, { id: 'site', hostId: 'local' }],
      });
      env.indexTick();
      const tags = notifiesOf(env).map((message) => message.tag).sort();
      check(tags.length === 2 && tags[0] === 'sess-a:i-1' && tags[1].startsWith('sess-b:0/1:'), `уведомления: ${JSON.stringify(tags)}`);
      check(times(env, 'index_notify') === 1 && times(env, 'tree_notify') === 1, `счётчики: ${env.diags()}`);
    },
  ],
  // Выключенная настройка молчит и для дерева; вопрос не теряется — уведомление уходит после включения.
  [
    'выключенная настройка молчит и для дерева',
    async (shim) => {
      const env = await indexPage(shim, 'ready', {
        tree: [task('sess-b', 'Проверка', { inputs: 1, project: 'site' })],
        projects: [PROJECT, { id: 'site', hostId: 'local' }],
      });
      env.window.ZcodeShim.configure({ bypass: false, reopen: false, allChats: false });
      env.indexTick();
      check(
        notifiesOf(env).length === 0 && !Object.hasOwn(env.store, PENDING_KEY),
        `при выключенной настройке: ${JSON.stringify(notifiesOf(env))}`,
      );
      env.window.ZcodeShim.configure({ bypass: false, reopen: false, allChats: true });
      env.indexTick();
      check(notifiesOf(env).length === 1, `после включения: ${JSON.stringify(notifiesOf(env))}`);
    },
  ],
  // Таблица переводов ещё грузится: шаги опроса ничего не строят и не запоминают, уведомление не теряется.
  [
    'таблица переводов не готова — дерево молчит, вопрос не теряется',
    async (shim) => {
      const env = makeEnv(shim, 'ready');
      env.lang = 'ru-RU';
      env.reactPage().set([]);
      env.reactPage().setTree([task('sess-b', 'Проверка', { inputs: 1, project: 'site' })], [PROJECT, { id: 'site', hostId: 'local' }]);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false, allChats: true });
      check(typeof env.indexTick === 'function', 'опрос индекса не запущен');
      env.indexTick();
      check(
        notifiesOf(env).length === 0 && !Object.hasOwn(env.store, PENDING_KEY),
        `до таблицы: ${JSON.stringify(env.sent)}`,
      );
      await waitFor(() => env.diags().includes('strings_ready'), LOAD_TIMEOUT_MS);
      env.indexTick();
      const messages = notifiesOf(env);
      check(messages.length === 1 && messages[0].title === 'Требуется ваш ответ', `после таблицы: ${JSON.stringify(messages)}`);
    },
  ],
  // Путь по дереву идёт при условиях цикла по индексу: без живого индекса шим молчит — источник каждого чата
  // тогда не определён и мог бы смениться с возвратом индекса. С возвратом вопрос не потерян.
  [
    'без живого индекса путь по дереву молчит',
    async (shim) => {
      const tasks = [task('sess-b', 'Проверка', { inputs: 1, project: 'site' })];
      const projects = [PROJECT, { id: 'site', hostId: 'local' }];
      const env = await indexPage(shim, 'ready', { status: 'connecting', tree: tasks, projects });
      openShell(env, tasks, projects);
      env.indexTick();
      check(
        notifiesOf(env).length === 0 && !Object.hasOwn(env.store, PENDING_KEY),
        `без живого индекса: ${JSON.stringify(notifiesOf(env))}`,
      );
      env.reactPage().set([], 'live');
      env.indexTick();
      check(notifiesOf(env).length === 1, `с возвратом индекса: ${JSON.stringify(notifiesOf(env))}`);
    },
  ],
  // Архивная задача и задача удалённого проекта не входят — тот же фильтр, что у списка активных чатов и чисел.
  [
    'архив и задачи удалённых проектов не уведомляют по дереву',
    async (shim) => {
      const env = await indexPage(shim, 'ready', {
        tree: [
          task('sess-a', 'Старое', { inputs: 1, archived: true }),
          task('sess-b', 'Удалённое', { inputs: 1, project: 'gone' }),
          task('sess-c', 'Живое', { inputs: 1, project: 'site' }),
        ],
        projects: [PROJECT, { id: 'site', hostId: 'local' }, { id: 'gone', hostId: 'local', deleted: true }],
      });
      env.indexTick();
      const tags = notifiesOf(env).map((message) => message.tag);
      check(tags.length === 1 && tags[0].startsWith('sess-c:'), `уведомления: ${JSON.stringify(tags)}`);
    },
  ],
  // Дерева нет (страница грузится, провайдер не найден) — о показанном ничего не известно: запись не снимается.
  [
    'без дерева запись о показанном не меняется',
    async (shim) => {
      const projects = [PROJECT, { id: 'site', hostId: 'local' }];
      const waiting = [task('sess-b', 'Проверка', { inputs: 1, project: 'site' })];
      const env = await indexPage(shim, 'ready', { tree: waiting, projects });
      env.indexTick();
      env.reactPage().dropTree();
      env.indexTick();
      check(JSON.stringify(pendingShown(env)) === '{"sess-b":"0/1"}', `запись без дерева: ${env.store[PENDING_KEY]}`);
      env.reactPage().setTree(waiting, projects);
      env.indexTick();
      check(notifiesOf(env).length === 1, `после возврата дерева: ${JSON.stringify(notifiesOf(env))}`);
    },
  ],
  // Сбой внутри прохода по дереву не уходит в интервал: следующий шаг проходит заново.
  [
    'сбой внутри прохода по дереву не уходит в интервал',
    async (shim) => {
      const projects = [PROJECT, { id: 'site', hostId: 'local' }];
      const broken = task('sess-broken', 'Сбой', { inputs: 1, project: 'site' });
      // Страница бросила при чтении задачи.
      Object.defineProperty(broken, 'taskId', {
        get() {
          throw new Error('сбой страницы');
        },
        enumerable: true,
      });
      const env = await indexPage(shim, 'ready', {
        tree: [broken, task('sess-a', 'Отчёт', { inputs: 1, project: 'site' })],
        projects,
      });
      let thrown = '';
      try {
        env.indexTick();
      } catch (error) {
        thrown = String(error && error.message);
      }
      check(thrown === '', `сбой ушёл из шага опроса: ${thrown}`);
      // Задача прочиталась — вопрос из неё уведомляет.
      env.reactPage().setTree([task('sess-a', 'Отчёт', { inputs: 1, project: 'site' })], projects);
      env.indexTick();
      const messages = notifiesOf(env);
      check(messages.length === 1 && messages[0].tag.startsWith('sess-a:'), `после сбоя: ${JSON.stringify(messages)}`);
    },
  ],
  // Один вопрос показывает один источник — дерево задач или индекс. Запись дерева без пометки означает, что дерево
  // показало уведомление при таких счётчиках; индекс, впервые узнав такую задачу, тот же вопрос не повторяет и
  // помечает запись. Широкое окно: оболочки нет, ключ пространства неизвестен, чат открытого пространства, которого
  // индекс ещё не узнал, уведомляет дерево.
  [
    'широкое окно: показанное по дереву индекс не повторяет',
    async (shim) => {
      const env = await indexPage(shim, 'ready', { tree: [task('sess-w', 'Отчёт', { inputs: 1 })] });
      env.indexTick();
      let tags = notifiesOf(env).map((message) => message.tag);
      check(tags.length === 1 && /^sess-w:0\/1:\d+$/.test(tags[0]), `по дереву: ${JSON.stringify(tags)}`);
      // Индекс узнал сессию с тем же вопросом.
      env.reactPage().set([session('sess-w', 'Отчёт', pending('userInput', 'i-9'))]);
      env.indexTick();
      check(notifiesOf(env).length === 1, `индекс повторил вопрос: ${JSON.stringify(notifiesOf(env))}`);
      check((pendingShown(env) || {})['sess-w'] === '~0/1', `запись после передачи: ${env.store[PENDING_KEY]}`);
      // На вопрос ответили и задали новый между шагами опроса: счётчик тот же, шаг в индексе проходит без ожидания.
      env.reactPage().set([session('sess-w', 'Отчёт')]);
      env.indexTick();
      env.reactPage().set([session('sess-w', 'Отчёт', pending('userInput', 'i-10'))]);
      env.indexTick();
      tags = notifiesOf(env).map((message) => message.tag);
      check(tags.length === 2 && tags[1] === 'sess-w:i-10', `новый вопрос индекса: ${JSON.stringify(tags)}`);
    },
  ],
  // Телефон перешёл в пространство чата — открытием по уведомлению: индекс узнаёт сессию, чей вопрос дерево уже
  // показало, и не повторяет его; новые вопросы уведомляет индекс. С возвратом в прежнее пространство дерево не
  // повторяет показанное индексом, новый вопрос уведомляет дерево.
  [
    'переход в пространство чата не повторяет показанное по дереву',
    async (shim) => {
      const projects = [PROJECT, { id: 'site', hostId: 'local' }];
      const waiting = (inputs) => [task('sess-b', 'Проверка', { inputs, project: 'site' })];
      const env = await indexPage(shim, 'ready', { tree: waiting(1), projects });
      // Оболочка открыта на пространство по пути — открытое пространство телефона.
      const shellOn = (path, tasks) => {
        env.showPage('home');
        fiberShell(env, { tasks, projects, workspace: { path, identity: '' } });
      };
      shellOn('/ws/proj-main', waiting(1));
      env.indexTick();
      let tags = notifiesOf(env).map((message) => message.tag);
      check(tags.length === 1 && tags[0].startsWith('sess-b:0/1:'), `по дереву: ${JSON.stringify(tags)}`);
      env.reactPage().set([session('sess-b', 'Проверка', pending('userInput', 'i-1'))]);
      shellOn('/ws/site', waiting(1));
      env.indexTick();
      check(notifiesOf(env).length === 1, `индекс повторил вопрос: ${JSON.stringify(notifiesOf(env))}`);
      env.reactPage().set([session('sess-b', 'Проверка', pending('userInput', 'i-2'))]);
      env.reactPage().setTree(waiting(2), projects);
      env.indexTick();
      tags = notifiesOf(env).map((message) => message.tag);
      check(tags.length === 2 && tags[1] === 'sess-b:i-2', `новый вопрос индекса: ${JSON.stringify(tags)}`);
      env.reactPage().set([]);
      shellOn('/ws/proj-main', waiting(2));
      env.indexTick();
      check(notifiesOf(env).length === 2, `дерево повторило показанное индексом: ${JSON.stringify(notifiesOf(env))}`);
      env.reactPage().setTree(waiting(3), projects);
      env.indexTick();
      tags = notifiesOf(env).map((message) => message.tag);
      check(tags.length === 3 && /^sess-b:0\/3:\d+$/.test(tags[2]), `новый вопрос дерева: ${JSON.stringify(tags)}`);
    },
  ],
  // Телефон ушёл в другое пространство: чат ушёл из индекса, и вопрос, показанный индексом, дерево не повторяет;
  // новый вопрос того чата уведомляет дерево.
  [
    'уход из пространства чата не повторяет показанное индексом',
    async (shim) => {
      const waiting = (inputs) => [task('sess-a', 'Отчёт', { inputs })];
      const env = await indexPage(shim, 'ready', {
        sessions: [session('sess-a', 'Отчёт', pending('userInput', 'i-1'))],
        tree: waiting(1),
      });
      openShell(env, waiting(1), [PROJECT]);
      env.indexTick();
      let tags = notifiesOf(env).map((message) => message.tag);
      check(tags.length === 1 && tags[0] === 'sess-a:i-1', `по индексу: ${JSON.stringify(tags)}`);
      env.reactPage().set([]);
      env.showPage('home');
      fiberShell(
        env,
        { tasks: waiting(1), projects: [PROJECT], workspace: { path: '/ws/other', identity: '' } },
      );
      env.indexTick();
      check(notifiesOf(env).length === 1, `дерево повторило показанное индексом: ${JSON.stringify(notifiesOf(env))}`);
      env.reactPage().setTree(waiting(2));
      env.indexTick();
      tags = notifiesOf(env).map((message) => message.tag);
      check(tags.length === 2 && /^sess-a:0\/2:\d+$/.test(tags[1]), `новый вопрос дерева: ${JSON.stringify(tags)}`);
    },
  ],
  // Чат вернулся в индекс (телефон — обратно в его пространство) с вопросом, показанным деревом: память индекса о
  // задаче снимается, когда дерево ведёт её запись, — тот же вопрос не повторяется и после ответа на соседний.
  [
    'возврат чата в индекс не повторяет показанное по дереву',
    async (shim) => {
      const waiting = (inputs) => [task('sess-a', 'Отчёт', { inputs })];
      const env = await indexPage(shim, 'ready', {
        sessions: [session('sess-a', 'Отчёт', pending('userInput', 'i-1'))],
        tree: waiting(1),
      });
      const shellOn = (path, tasks) => {
        env.showPage('home');
        fiberShell(env, { tasks, projects: [PROJECT], workspace: { path, identity: '' } });
      };
      openShell(env, waiting(1), [PROJECT]);
      env.indexTick();
      check(notifiesOf(env).length === 1, `по индексу: ${JSON.stringify(notifiesOf(env))}`);
      // Уход: показанное индексом дерево не повторяет; новый вопрос вне индекса показывает дерево.
      env.reactPage().set([]);
      shellOn('/ws/other', waiting(1));
      env.indexTick();
      env.reactPage().setTree(waiting(2));
      env.indexTick();
      let tags = notifiesOf(env).map((message) => message.tag);
      check(tags.length === 2 && /^sess-a:0\/2:\d+$/.test(tags[1]), `по дереву: ${JSON.stringify(tags)}`);
      // Возврат: индекс помнил бы первый вопрос — и повторил бы второй.
      env.reactPage().set([session('sess-a', 'Отчёт', pending('userInput', 'i-2'))]);
      openShell(env, waiting(2), [PROJECT]);
      env.indexTick();
      check(notifiesOf(env).length === 2, `индекс повторил показанное по дереву: ${JSON.stringify(notifiesOf(env))}`);
      // На первый вопрос ответили, второй ждёт: счётчик меньше, дерево молчит.
      env.reactPage().set([]);
      shellOn('/ws/other', waiting(2));
      env.indexTick();
      env.reactPage().setTree(waiting(1));
      env.indexTick();
      check(notifiesOf(env).length === 2, `убыль счётчика: ${JSON.stringify(notifiesOf(env))}`);
      env.reactPage().set([session('sess-a', 'Отчёт', pending('userInput', 'i-2'))]);
      openShell(env, waiting(1), [PROJECT]);
      env.indexTick();
      check(notifiesOf(env).length === 2, `индекс повторил после ответа: ${JSON.stringify(notifiesOf(env))}`);
      // Новый вопрос — снова индекс.
      env.reactPage().set([session('sess-a', 'Отчёт', pending('userInput', 'i-3'))]);
      env.reactPage().setTree(waiting(2));
      env.indexTick();
      tags = notifiesOf(env).map((message) => message.tag);
      check(tags.length === 3 && tags[2] === 'sess-a:i-3', `новый вопрос индекса: ${JSON.stringify(tags)}`);
    },
  ],
  // Индекс отстаёт от дерева на шаг: задача уже в индексе, ожидания в индексе ещё нет — запись дерева с пометкой.
  // Вопрос, которого дерево не показывало, индекс уведомляет.
  [
    'новый вопрос задачи индекса уведомляет, несмотря на запись дерева',
    async (shim) => {
      const tasks = [task('sess-a', 'Отчёт', { inputs: 1 })];
      const env = await indexPage(shim, 'ready', {
        sessions: [session('sess-a', 'Отчёт')],
        tree: tasks,
      });
      openShell(env, tasks, [PROJECT]);
      env.indexTick();
      check(notifiesOf(env).length === 0, `до ожидания индекса: ${JSON.stringify(notifiesOf(env))}`);
      env.reactPage().set([session('sess-a', 'Отчёт', pending('userInput', 'i-1'))]);
      env.indexTick();
      const tags = notifiesOf(env).map((message) => message.tag);
      check(tags.length === 1 && tags[0] === 'sess-a:i-1', `вопрос по индексу: ${JSON.stringify(tags)}`);
    },
  ],
  // Вопрос появился, пока чат был открыт: дерево его не показывало и помнит с пометкой. Индекс, узнав сессию после
  // закрытия чата, уведомляет — как до шага.
  [
    'вопрос открытого чата индекс показывает после закрытия чата',
    async (shim) => {
      const env = await indexPage(shim, 'ready', {
        pane: 'sess-open',
        tree: [task('sess-open', 'Текущий', { inputs: 1 })],
      });
      env.indexTick();
      check(notifiesOf(env).length === 0, `в открытом чате: ${JSON.stringify(notifiesOf(env))}`);
      env.pane(null);
      env.reactPage().set([session('sess-open', 'Текущий', pending('userInput', 'i-1'))]);
      env.indexTick();
      const tags = notifiesOf(env).map((message) => message.tag);
      check(tags.length === 1 && tags[0] === 'sess-open:i-1', `после закрытия чата: ${JSON.stringify(tags)}`);
    },
  ],
  // Признак «чат открыт» уведомления по дереву известен точно: его чат закрыт (открытый дерево не уведомляет).
  // Уведомление по индексу признак считает так же — по панели открытого чата, а не по строке списка:
  // активная строка — лишь последний чат, тёзка в списке чатом не считается.
  [
    'уведомление по дереву называет чат закрытым, а не чата-тёзки',
    async (shim) => {
      const tasks = [task('sess-a', 'Отчёт', { inputs: 1 }), task('sess-b', 'Текущий', { inputs: 1, project: 'site' })];
      const projects = [PROJECT, { id: 'site', hostId: 'local' }];
      const env = await indexPage(shim, 'ready', {
        sessions: [session('sess-a', 'Отчёт', pending('userInput', 'i-1'))],
        tree: tasks,
        projects,
      });
      openShell(env, tasks, projects);
      // В списке открытого пространства активны строки с теми же названиями, что у обоих чатов.
      env.add('Отчёт', true);
      env.add('Текущий', true);
      env.indexTick();
      const byTree = notifiesOf(env).find((message) => message.tag.startsWith('sess-b:'));
      const byIndex = notifiesOf(env).find((message) => message.tag === 'sess-a:i-1');
      check(byTree && byTree.open === 0, `признак уведомления по дереву: ${JSON.stringify(byTree)}`);
      check(byIndex && byIndex.open === 0, `признак уведомления по индексу: ${JSON.stringify(byIndex)}`);
    },
  ],
  // Хранилище держит последние сто записей по порядку появления. Объект перечисляет целочисленно-подобные ключи
  // вперёд и по возрастанию — запись хранится списком пар, иначе вытеснение брало бы не самую старую запись.
  [
    'записи о показанном хранятся по порядку появления',
    async (shim) => {
      const projects = [PROJECT, { id: 'site', hostId: 'local' }];
      const store = {};
      const early = ['99', 'b1', '5', 'zz', '100'].map((id) => task(id, `Задача ${id}`, { inputs: 1, project: 'site' }));
      const env = await indexPage(shim, 'ready', { store, tree: early, projects });
      env.indexTick();
      // Позже появились ещё задачи с числовыми идентификаторами — большими, чем первые.
      const later = Array.from(
        { length: 96 },
        (_, at) => task(String(1000 + at), `Поздняя ${at}`, { inputs: 1, project: 'site' }),
      );
      env.reactPage().setTree([...early, ...later], projects);
      env.indexTick();
      // Порядок читается из списка пар: объект перечисляет числовые ключи по возрастанию.
      const raw = JSON.parse(store[PENDING_KEY]);
      const kept = Array.isArray(raw) ? raw.map(([id]) => id) : Object.keys(raw);
      check(kept.length === 100, `записей в хранилище: ${kept.length}`);
      check(kept[0] === 'b1' && !kept.includes('99') && kept.includes('5'), `вытеснута не самая старая: ${kept.slice(0, 6)}`);
      check(notifiesOf(env).length === 101, `уведомлений: ${notifiesOf(env).length}`);
    },
  ],
  // О задаче, пропавшей из непустого дерева, ничего не известно — запись остаётся: вернувшаяся задача с теми же
  // счётчиками не уведомляет снова, с выросшими — уведомляет.
  [
    'задача, пропавшая из дерева, записи не снимает',
    async (shim) => {
      const projects = [PROJECT, { id: 'site', hostId: 'local' }];
      const env = await indexPage(shim, 'ready', {
        tree: [task('sess-b', 'Проверка', { inputs: 1, project: 'site' })],
        projects,
      });
      env.indexTick();
      // Задача исчезла из дерева, дерево непусто.
      env.reactPage().setTree([task('sess-a', 'Отчёт', { inputs: 1, project: 'site' })], projects);
      env.indexTick();
      check(
        JSON.stringify(pendingShown(env)) === '{"sess-b":"0/1","sess-a":"0/1"}',
        `запись без задачи: ${env.store[PENDING_KEY]}`,
      );
      // Задача вернулась с теми же счётчиками.
      env.reactPage().setTree(
        [task('sess-a', 'Отчёт', { project: 'site' }), task('sess-b', 'Проверка', { inputs: 1, project: 'site' })],
        projects,
      );
      env.indexTick();
      check(notifiesOf(env).length === 2, `вернувшаяся задача уведомила снова: ${JSON.stringify(notifiesOf(env))}`);
      env.reactPage().setTree([task('sess-b', 'Проверка', { inputs: 2, project: 'site' })], projects);
      env.indexTick();
      const tags = notifiesOf(env).map((message) => message.tag);
      check(tags.length === 3 && /^sess-b:0\/2:\d+$/.test(tags[2]), `новый вопрос вернувшейся задачи: ${JSON.stringify(tags)}`);
    },
  ],
  // В готовой таблице нет заголовка для вида ожидания: уведомление по дереву не строится, счётчик пути называет
  // источник; с полной таблицей вопрос уведомляет.
  [
    'заголовка вида нет в таблице — дерево молчит',
    async (shim) => {
      const projects = [PROJECT, { id: 'site', hostId: 'local' }];
      const tasks = [task('sess-perm', 'Сборка', { permissions: 1, project: 'site' })];
      const env = await indexPage(shim, 'partial', { lang: 'en-US', tree: tasks, projects });
      env.indexTick();
      check(notifiesOf(env).length === 0, `сообщений notify: ${JSON.stringify(notifiesOf(env))}`);
      check(times(env, 'tree_no_text') === 1 && times(env, 'index_no_text') === 0, `счётчики: ${env.diags()}`);
      const ready = await indexPage(shim, 'ready', { lang: 'en-US', tree: tasks, projects });
      ready.indexTick();
      const messages = notifiesOf(ready);
      check(messages.length === 1 && messages[0].tag.startsWith('sess-perm:'), `с таблицей: ${JSON.stringify(messages)}`);
    },
  ],
  // Давний показ дерева индекс не считает тем же вопросом: между шагами опроса вопрос мог смениться незаметно для
  // дерева (счётчики те же). Свежий показ — вопрос тот же (сценарии блока выше).
  [
    'давний показ дерева индекс не считает тем же вопросом',
    async (shim) => {
      const store = {};
      // Дерево показало вопрос пять минут назад.
      store[PENDING_KEY] = JSON.stringify([['sess-w', '0/1@' + (Date.now() - 300000)]]);
      const env = await indexPage(shim, 'ready', {
        store,
        sessions: [session('sess-w', 'Отчёт', pending('userInput', 'i-2'))],
        tree: [task('sess-w', 'Отчёт', { inputs: 1 })],
      });
      env.indexTick();
      const tags = notifiesOf(env).map((message) => message.tag);
      check(tags.length === 1 && tags[0] === 'sess-w:i-2', `вопрос индекса: ${JSON.stringify(tags)}`);
      check((pendingShown(env) || {})['sess-w'] === '~0/1', `запись после передачи: ${env.store[PENDING_KEY]}`);
      // Повторные шаги индекс молчит: вопрос он запомнил.
      env.indexTick();
      check(notifiesOf(env).length === 1, `повторный шаг: ${JSON.stringify(notifiesOf(env))}`);
    },
  ],
  // Показанное деревом ждёт индекса, пока индекс не примет запись, — и при росте счётчика: иначе запись
  // перемечалась бы до предъявления ожидания, и индекс повторял бы показанный вопрос.
  [
    'показанное деревом ждёт индекса и при росте счётчика',
    async (shim) => {
      const env = await indexPage(shim, 'ready', { tree: [task('sess-w', 'Отчёт', { inputs: 1 })] });
      env.indexTick();
      check(notifiesOf(env).length === 1, `по дереву: ${JSON.stringify(notifiesOf(env))}`);
      // Индекс узнал сессию, ожидания в индексе ещё нет; счётчик вырос — дерево молчит: задачу ведёт индекс.
      env.reactPage().set([session('sess-w', 'Отчёт')]);
      env.reactPage().setTree([task('sess-w', 'Отчёт', { inputs: 2 })]);
      env.indexTick();
      // Индекс предъявляет показанный вопрос: показ свежий, повтора нет.
      env.reactPage().set([session('sess-w', 'Отчёт', pending('userInput', 'i-1'))]);
      env.indexTick();
      check(notifiesOf(env).length === 1, `индекс повторил показанное: ${JSON.stringify(notifiesOf(env))}`);
      check((pendingShown(env) || {})['sess-w'] === '~0/2', `запись после передачи: ${env.store[PENDING_KEY]}`);
      env.reactPage().set([session('sess-w', 'Отчёт', pending('userInput', 'i-2'))]);
      env.indexTick();
      const tags = notifiesOf(env).map((message) => message.tag);
      check(tags.length === 2 && tags[1] === 'sess-w:i-2', `новый вопрос индекса: ${JSON.stringify(tags)}`);
    },
  ],
  // Пользователь открывает чат по уведомлению: показанный деревом вопрос он увидит в чате, и индекс не повторяет
  // его, каким бы давним ни был показ.
  [
    'открытие чата из уведомления гасит показ дерева',
    async (shim) => {
      const store = {};
      store[PENDING_KEY] = JSON.stringify([['sess-w', '0/1@' + (Date.now() - 300000)]]);
      const env = await indexPage(shim, 'ready', { store, tree: [task('sess-w', 'Отчёт', { inputs: 1 })] });
      env.showPage('home');
      env.window.ZcodeShim.open({ id: 'sess-w' });
      check((pendingShown(env) || {})['sess-w'] === '=0/1', `запись после запроса открытия: ${env.store[PENDING_KEY]}`);
      // Индекс узнаёт сессию, пока чат открывается, — и после: показ погашен.
      env.reactPage().set([session('sess-w', 'Отчёт', pending('userInput', 'i-2'))]);
      env.indexTick();
      check(notifiesOf(env).length === 0, `индекс уведомил открывавшийся чат: ${JSON.stringify(notifiesOf(env))}`);
      check((pendingShown(env) || {})['sess-w'] === '~0/1', `запись после передачи: ${env.store[PENDING_KEY]}`);
    },
  ],
  // Чат открыт при показе дерева: вопрос пользователь видит сам — показ погашен и для индекса.
  [
    'открытый чат гасит показ дерева',
    async (shim) => {
      const store = {};
      store[PENDING_KEY] = JSON.stringify([['sess-w', '0/1@' + (Date.now() - 300000)]]);
      const env = await indexPage(shim, 'ready', {
        store,
        pane: 'sess-w',
        tree: [task('sess-w', 'Отчёт', { inputs: 1 })],
      });
      env.indexTick();
      check((pendingShown(env) || {})['sess-w'] === '=0/1', `запись в открытом чате: ${env.store[PENDING_KEY]}`);
      env.pane(null);
      env.reactPage().set([session('sess-w', 'Отчёт', pending('userInput', 'i-2'))]);
      env.indexTick();
      check(notifiesOf(env).length === 0, `индекс уведомил просмотренный вопрос: ${JSON.stringify(notifiesOf(env))}`);
      check((pendingShown(env) || {})['sess-w'] === '~0/1', `запись после передачи: ${env.store[PENDING_KEY]}`);
    },
  ],
  // Новый вопрос после закрытия чата — новый показ: он снова ждёт индекса, пометка открытия к нему не относится.
  [
    'новый показ после открытия чата снова ждёт индекса',
    async (shim) => {
      const store = {};
      store[PENDING_KEY] = JSON.stringify([['sess-w', '0/1@' + (Date.now() - 300000)]]);
      const env = await indexPage(shim, 'ready', {
        store,
        pane: 'sess-w',
        tree: [task('sess-w', 'Отчёт', { inputs: 1 })],
      });
      env.indexTick();
      env.pane(null);
      env.reactPage().setTree([task('sess-w', 'Отчёт', { inputs: 2 })]);
      env.indexTick();
      const tags = notifiesOf(env).map((message) => message.tag);
      check(tags.length === 1 && /^sess-w:0\/2:\d+$/.test(tags[0]), `новый вопрос: ${JSON.stringify(tags)}`);
      check((pendingShown(env) || {})['sess-w'] === '0/2', `запись нового показа: ${env.store[PENDING_KEY]}`);
    },
  ],
  // Убыль счётчика до того, как индекс узнал задачу, — не новый показ: показ ждёт индекса с прежним моментом,
  // и свежий показанный вопрос индекс не повторяет.
  [
    'убыль счётчика сохраняет момент показа дерева',
    async (shim) => {
      const env = await indexPage(shim, 'ready', { tree: [task('sess-w', 'Отчёт', { inputs: 2 })] });
      env.indexTick();
      check(notifiesOf(env).length === 1, `по дереву: ${JSON.stringify(notifiesOf(env))}`);
      env.reactPage().setTree([task('sess-w', 'Отчёт', { inputs: 1 })]);
      env.indexTick();
      check(notifiesOf(env).length === 1, `убыль счётчика: ${JSON.stringify(notifiesOf(env))}`);
      check((pendingShown(env) || {})['sess-w'] === '0/1', `запись после убыли: ${env.store[PENDING_KEY]}`);
      env.reactPage().set([session('sess-w', 'Отчёт', pending('userInput', 'i-7'))]);
      env.indexTick();
      check(notifiesOf(env).length === 1, `индекс повторил показанное: ${JSON.stringify(notifiesOf(env))}`);
      check((pendingShown(env) || {})['sess-w'] === '~0/1', `запись после передачи: ${env.store[PENDING_KEY]}`);
    },
  ],
  // Открытие по уведомлению со страницы другого чата: на странице чата списка в DOM нет, поэтому шим сначала
  // возвращает страницу к списку той же кнопкой, что «Назад», и лишь затем ищет строку.
  [
    'open из чата сначала возвращается к списку',
    async (shim) => {
      const env = makeEnv(shim);
      const [home, theme] = env.shell('chat', ['.lucide-arrow-left', '.lucide-sun']);
      env.window.ZcodeShim.open({ title: 'Запрошенный' });
      const left = await waitFor(() => home.clicks === 1, 1300);
      check(left, `из открытого чата нет возврата к списку: нажатий «домой» ${home.clicks}`);
      check(theme.clicks === 0, `нажата чужая кнопка шапки: ${theme.clicks}`);
      check(env.diags().includes('back_home'), `нет счётчика back_home: ${env.diags()}`);
      check(env.clicks.length === 0, `клик по строке раньше списка: ${env.clicks}`);
      env.showPage('home');
      env.add('Запрошенный', false);
      await waitFor(() => env.clicks.length === 1, 1300);
      check(env.clicks.join() === 'Запрошенный', `после возврата к списку открыт не тот чат: ${env.clicks}`);
      check(env.diags().includes('open_found'), `нет счётчика open_found: ${env.diags()}`);
    },
  ],
  [
    'возврат к списку при открытии один раз',
    async (shim) => {
      const env = makeEnv(shim);
      const [home] = env.shell('chat', ['.lucide-arrow-left']);
      env.window.ZcodeShim.open({ title: 'Запрошенный' });
      // Список не появился: кнопка «домой» нажимается один раз за запрос, ожидание строки продолжается.
      await wait(1900);
      check(home.clicks === 1, `нажатий «домой» за запрос: ${home.clicks}`);
      check(!env.diags().includes('open_missing'), `ожидание списка прервано: ${env.diags()}`);
      check(env.listenerCount('pointerdown') === 1, `слушатели ожидания сняты: ${env.listenerCount('pointerdown')}`);
    },
  ],
  [
    'open на списке не трогает кнопку домой',
    async (shim) => {
      const env = makeEnv(shim);
      env.showPage('home');
      env.add('Запрошенный', false);
      env.window.ZcodeShim.open({ title: 'Запрошенный' });
      await waitFor(() => env.clicks.length === 1, 1300);
      check(env.clicks.join() === 'Запрошенный', `открыт не тот чат: ${env.clicks}`);
      check(!env.diags().includes('back_home'), `на списке нажата кнопка домой: ${env.diags()}`);
    },
  ],
  [
    'сбой возврата к списку не мешает открыть чат',
    async (shim) => {
      const env = makeEnv(shim);
      env.shell('chat', ['.lucide-arrow-left']);
      env.window.ZcodeShim.backHome = () => {
        throw new Error('сбой шапки');
      };
      env.window.ZcodeShim.open({ title: 'Запрошенный' });
      // Первый шаг ожидания приходит при открытой странице чата: сбой возврата не должен его оборвать.
      await wait(700);
      env.showPage('home');
      env.add('Запрошенный', false);
      await waitFor(() => env.clicks.length === 1, 1300);
      check(env.clicks.join() === 'Запрошенный', `после сбоя возврата чат не открыт: ${env.clicks}`);
    },
  ],
  // Избранное и предыдущий чат: шим называет приложению страницу и текущий чат, open ищет строку по ключу.
  [
    'строка и страница чата называют текущий чат',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      const row = env.add('Альфа', false, false, 'proj%3A%3Asess-a');
      row.click();
      env.shell('chat', ['.lucide-arrow-left', '.lucide-sun']);
      env.pane('sess-a');
      env.mutate();
      await waitFor(() => chatsOf(env).length > 0, 800);
      const [message] = chatsOf(env);
      check(message && message.open === 1, `сообщение о чате не ушло: ${JSON.stringify(env.sent)}`);
      check(message.key === 'proj%3A%3Asess-a', `ключ строки: ${JSON.stringify(message)}`);
      check(message.title === 'Альфа', `название чата: ${JSON.stringify(message)}`);
      check(env.diags().includes('chat_active'), `нет счётчика chat_active: ${env.diags()}`);
    },
  ],
  [
    'возврат к списку снимает текущий чат',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, 'k-a'), 'sess-a');
      env.showPage('home');
      env.pane(null);
      env.mutate();
      await waitFor(() => chatsOf(env).length > 1, 800);
      const last = chatsOf(env).at(-1);
      check(last && last.open === undefined && !('key' in last), `список не снял чат: ${JSON.stringify(chatsOf(env))}`);
      check(env.diags().includes('chat_home'), `нет счётчика chat_home: ${env.diags()}`);
    },
  ],
  [
    'черновик не называется чатом',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      // Нажатая строка помнится, но открыта панель черновика: добавлять в избранное нечего.
      env.add('Альфа', false, false, 'k-a').click();
      env.shell('chat', ['.lucide-arrow-left']);
      env.pane('draft');
      env.mutate();
      await waitFor(() => chatsOf(env).length > 0, 800);
      const [message] = chatsOf(env);
      check(message && message.open === 1 && !message.key && !message.title, `черновик назван чатом: ${JSON.stringify(message)}`);
    },
  ],
  [
    'чат после перезагрузки назван по сохранённой записи',
    async (shim) => {
      const first = makeEnv(shim);
      first.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(first, first.add('Альфа', false, false, 'k-a'), 'sess-a');
      // Новое окружение с тем же localStorage: страница перезагружена на открытом чате, нажатия не было.
      const second = makeEnv(shim, undefined, { store: first.store });
      second.shell('chat', ['.lucide-arrow-left']);
      second.pane('sess-a');
      second.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await waitFor(() => chatsOf(second).length > 0, 800);
      const [message] = chatsOf(second);
      check(message && message.key === 'k-a' && message.title === 'Альфа', `чат после перезагрузки: ${JSON.stringify(message)}`);
    },
  ],
  [
    'поиск по ключу важнее названия',
    async (shim) => {
      const env = makeEnv(shim);
      env.shell('home', []);
      env.add('Альфа', false, false, 'k-a');
      const beta = env.add('Бета', false, false, 'k-b');
      env.window.ZcodeShim.open({ key: 'k-b', title: 'Альфа' });
      await waitFor(() => env.clicks.length === 1, 1300);
      check(env.clicked[0] === beta, `открыт не тот чат: ${env.clicks}`);
      check(env.diags().includes('open_found'), `нет счётчика open_found: ${env.diags()}`);
    },
  ],
  [
    'повторное открытие текущего чата ничего не делает',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      env.add('Альфа', false, false, 'k-a').click();
      const [home] = env.shell('chat', ['.lucide-arrow-left', '.lucide-sun']);
      env.pane('sess-a');
      env.mutate();
      await waitFor(() => chatsOf(env).length > 0, 800);
      env.window.ZcodeShim.open({ key: 'k-a' });
      await wait(1300);
      check(env.diags().includes('open_same') && !env.diags().includes('open_found'), `текущий чат не признан открытым: ${env.diags()}`);
      check(home.clicks === 0 && !env.diags().includes('back_home'), `текущий чат ушёл к списку: нажатий ${home.clicks}`);
      check(env.listenerCount('pointerdown') === 0, `повторное открытие оставило слушателей: ${env.listenerCount('pointerdown')}`);
    },
  ],
  [
    'сообщение о чате уходит один раз',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, 'k-a'), 'sess-a');
      env.mutate();
      env.mutate();
      await wait(400);
      check(chatsOf(env).length === 1, `сообщений о чате: ${JSON.stringify(chatsOf(env))}`);
      check(times(env, 'chat_active') === 1, `счётчиков chat_active: ${env.diags()}`);
    },
  ],
  [
    'сообщение о чате не уходит до настройки',
    async (shim) => {
      const env = makeEnv(shim);
      env.add('Альфа', false, false, 'k-a').click();
      env.shell('chat', ['.lucide-arrow-left']);
      env.pane('sess-a');
      env.mutate();
      await wait(300);
      check(chatsOf(env).length === 0, `до первой настройки ушло: ${JSON.stringify(chatsOf(env))}`);
    },
  ],
  [
    'чужой ключ берёт запасное название',
    async (shim) => {
      const env = makeEnv(shim);
      env.shell('home', []);
      env.add('Альфа', false, false, 'k-a');
      env.window.ZcodeShim.open({ key: 'gone', title: 'Альфа' });
      await waitFor(() => env.clicks.length === 1, 1300);
      check(env.clicks.join() === 'Альфа', `запасной поиск по названию: ${env.clicks}`);
    },
  ],
  // Исправления по ревью: одноимённые чаты различаются ключом записи, открытым чат считается только по панели.
  [
    'одинаковые названия разных чатов различаются ключом',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Отчёт', false, false, 'k-a'), 'sess-a');
      env.showPage('home');
      env.pane(null);
      env.mutate();
      await waitFor(() => chatsOf(env).length > 1, 800);
      await enterChat(env, env.add('Отчёт', false, false, 'k-b'), 'sess-b');
      // Новое окружение с тем же localStorage: страница перезагружена на втором из одноимённых чатов.
      const second = makeEnv(shim, undefined, { store: env.store });
      second.shell('chat', ['.lucide-arrow-left']);
      second.pane('sess-b');
      second.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await waitFor(() => chatsOf(second).length > 0, 800);
      const [message] = chatsOf(second);
      check(message && message.key === 'k-b', `после перезагрузки назван другой чат: ${JSON.stringify(message)}`);
    },
  ],
  [
    'на странице черновика прежний чат открывается',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, 'k-a'), 'sess-a');
      env.showPage('chat', ['.lucide-arrow-left']);
      env.pane('draft');
      env.mutate();
      await waitFor(() => chatsOf(env).length > 1, 800);
      // Черновик: последний нажатый чат уже не открыт, запрос его ключа должен вернуть приложение к чату.
      env.window.ZcodeShim.open({ key: 'k-a' });
      const left = await waitFor(() => env.diags().includes('back_home'), 1300);
      check(left, `из черновика нет возврата к списку: ${env.diags()}`);
      env.showPage('home');
      await waitFor(() => env.clicks.length === 2, 1300);
      check(env.clicked[1] && env.clicked[1].key === 'k-a', `из черновика открыт не тот чат: ${env.clicks}`);
      check(!env.diags().includes('open_same'), `черновик принят за открытый чат: ${env.diags()}`);
    },
  ],
  [
    'открытие текущего чата по названию ничего не делает',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, 'k-a'), 'sess-a');
      // Запрос без ключа — путь уведомлений: тот же чат не должен перезагружаться через список.
      env.window.ZcodeShim.open({ title: 'Альфа' });
      await wait(1300);
      check(env.diags().includes('open_same'), `текущий чат не признан открытым: ${env.diags()}`);
      check(
        env.clicks.length === 1 && !env.diags().includes('back_home'),
        `текущий чат перезагружен: нажатий ${env.clicks.length}, счётчики ${env.diags()}`,
      );
      check(env.listenerCount('pointerdown') === 0, `слушатели ожидания остались: ${env.listenerCount('pointerdown')}`);
    },
  ],
  [
    'сбой чтения атрибута при нажатии не уходит на страницу',
    (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      const broken = env.add('Сломанный', false, false, 'k-a');
      broken.getAttribute = () => {
        throw new Error('чужой DOM');
      };
      // Исключение обработчика шима не должно доходить до кода страницы.
      let escaped = null;
      try {
        broken.click();
      } catch (error) {
        escaped = error;
      }
      check(escaped === null, `исключение шима ушло на страницу: ${escaped}`);
    },
  ],
  [
    'запрос текущего чата отменяет прежнее ожидание',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, 'k-a'), 'sess-a');
      // Первый запрос ждёт список, второй — текущий чат: первый не должен открыть другой чат позже.
      env.window.ZcodeShim.open({ title: 'Другой' });
      env.window.ZcodeShim.open({ key: 'k-a' });
      await wait(1300);
      check(
        env.clicks.length === 1 && env.listenerCount('pointerdown') === 0,
        `первый запрос жив: нажатий ${env.clicks.length}, слушателей ${env.listenerCount('pointerdown')}`,
      );
      check(env.diags().includes('open_same'), `нет счётчика open_same: ${env.diags()}`);
    },
  ],
  [
    'панель появляется позже страницы чата',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      env.add('Альфа', false, false, 'k-a').click();
      env.shell('chat', ['.lucide-arrow-left']);
      env.pane(null);
      env.mutate();
      await wait(400);
      // Страница без панели — ещё не чат: сообщение преждевременно называло бы черновик.
      check(chatsOf(env).length === 0, `сообщение раньше панели: ${JSON.stringify(chatsOf(env))}`);
      env.pane('sess-a');
      env.mutate();
      await waitFor(() => chatsOf(env).length > 0, 800);
      const [message] = chatsOf(env);
      check(
        message && message.key === 'k-a' && message.title === 'Альфа',
        `чат назван после панели: ${JSON.stringify(message)}`,
      );
    },
  ],
  [
    'запись хранилища недоступна: чат называется по нажатию',
    async (shim) => {
      const env = makeEnv(shim);
      env.save('Старый');
      // Хранилище переполнено или запрещено: запись последнего чата падает, в памяти чат всё равно известен.
      env.failWrites = true;
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Новый', false, false, 'k-n'), 'sess-n');
      const [message] = chatsOf(env);
      check(message && message.key === 'k-n' && message.title === 'Новый', `чат назван по устаревшей записи: ${JSON.stringify(message)}`);
    },
  ],
  // Числа уведомления сессии — по дереву задач страницы (пункт 7.34, шаг 2): в нём чаты всех проектов компьютера и
  // «Задачи» вне проектов, какое бы рабочее пространство ни открыто. Состояние чата считает тот же читатель, что
  // список активных чатов. Активные — выполняющиеся задачи (running и prewarming) и чаты в фоне; завершённые без
  // отметки компьютера непросмотренными не считаются.
  [
    'активные считаются по дереву задач',
    async (shim) => {
      const env = await indexPage(shim, 'ready', {
        tree: [task('sess-a', 'Отчёт', { phase: 'running' }), task('sess-b', 'Сборка', { phase: 'prewarming' }), task('sess-c', 'Готово')],
      });
      // Первый шаг опроса идёт при настройке: числа уходят сразу.
      check(statsOf(env).join() === '2/0', `числа активных: ${JSON.stringify(statsOf(env))}`);
      // Одна задача ушла из дерева, другая упала: ошибка требует внимания.
      env.reactPage().setTree([task('sess-a', 'Отчёт', { phase: 'running' }), task('sess-c', 'Готово', { phase: 'error' })]);
      env.indexTick();
      check(statsOf(env).join() === '2/0,1/1', `после ухода задачи из дерева: ${JSON.stringify(statsOf(env))}`);
    },
  ],
  // Открытый проект — не граница: индекс подписан на одно рабочее пространство и перечисляет только его сессии,
  // дерево задач держит чаты всех проектов и «Задачи» вне проектов.
  [
    'чат другого проекта и чат вне проектов входят в числа',
    async (shim) => {
      const env = await indexPage(shim, 'ready', {
        sessions: [session('sess-a', 'Сборка', pending('userInput', 'i-1'))],
        tree: [
          task('sess-a', 'Сборка', { inputs: 1 }),
          task('sess-b', 'Проверка', { phase: 'running', project: 'site' }),
          task('sess-c', 'Заметка', { phase: 'running', project: null }),
          task('sess-d', 'Черновик', { project: null, unreadAt: 300 }),
          task('sess-e', 'Сайт', { project: 'site', unreadAt: 400 }),
        ],
        projects: [PROJECT, { id: 'site', hostId: 'local' }],
      });
      // Активные — два чата вне индекса; требует внимания — чат открытого проекта, ещё один другого проекта и чат
      // вне проектов.
      check(statsOf(env).join() === '2/3', `числа по всем проектам: ${JSON.stringify(statsOf(env))}`);
    },
  ],
  // Смена проекта меняет индекс целиком; дерево то же — числа те же, и меняются они по дереву, а не по индексу.
  [
    'числа не зависят от открытого проекта',
    async (shim) => {
      const projects = [PROJECT, { id: 'cook', hostId: 'local' }, { id: 'site', hostId: 'local' }];
      const env = await indexPage(shim, 'ready', {
        sessions: [session('sess-a', 'Сборка')],
        tree: [
          task('sess-a', 'Сборка', { phase: 'running', project: 'cook' }),
          task('sess-b', 'Проверка', { phase: 'running', project: 'site' }),
          task('sess-c', 'Заметка', { phase: 'running', project: null }),
        ],
        projects,
      });
      check(statsOf(env).join() === '3/0', `числа при открытом другом проекте: ${JSON.stringify(statsOf(env))}`);
      // Открыли другой проект: индекс сменился, затем его не стало — числа прежние.
      env.reactPage().set([session('sess-b', 'Проверка')]);
      env.indexTick();
      env.reactPage().set([], 'idle');
      env.indexTick();
      check(statsOf(env).length === 1, `смена индекса сменила числа: ${JSON.stringify(statsOf(env))}`);
      // Дерево изменилось при потерянном индексе: вопрос без индекса — обычное ожидание ответа.
      env.reactPage().setTree(
        [
          task('sess-a', 'Сборка', { phase: 'running', project: 'cook' }),
          task('sess-b', 'Проверка', { inputs: 1, project: 'site' }),
          task('sess-c', 'Заметка', { phase: 'running', project: null }),
        ],
        projects,
      );
      env.indexTick();
      check(statsOf(env).join() === '3/0,2/1', `числа по дереву без индекса: ${JSON.stringify(statsOf(env))}`);
    },
  ],
  // Ждущая ответа или подтверждения задача требует внимания и не считается выполняющейся сейчас. Проверка хуков —
  // не вопрос пользователю: счётчиков ожидания у задачи нет, чат выполняется.
  [
    'ждущие ответа считаются требующими внимания',
    async (shim) => {
      const env = await indexPage(shim, 'ready', {
        sessions: [
          session('sess-a', 'Отчёт', pending('userInput', 'i-1')),
          session('sess-b', 'Сборка', pending('permission', 'i-2')),
          session('sess-c', 'План'),
          session('sess-hook', 'Хук', pending('workspaceHookReview', 'i-3')),
          session('sess-open', 'Текущий', pending('userInput', 'i-4')),
        ],
        pane: 'sess-open',
        tree: [
          task('sess-a', 'Отчёт', { inputs: 1 }),
          task('sess-b', 'Сборка', { permissions: 1 }),
          task('sess-c', 'План', { phase: 'running' }),
          task('sess-hook', 'Хук', { phase: 'running' }),
          task('sess-open', 'Текущий', { inputs: 1 }),
        ],
      });
      // Открытый чат тоже ждёт ответа.
      check(statsOf(env).join() === '2/3', `числа ждущих: ${JSON.stringify(statsOf(env))}`);
      env.reactPage().set([
        session('sess-a', 'Отчёт'),
        session('sess-b', 'Сборка', pending('permission', 'i-2')),
        session('sess-c', 'План'),
        session('sess-hook', 'Хук', pending('workspaceHookReview', 'i-3')),
        session('sess-open', 'Текущий'),
      ]);
      env.reactPage().setTree([
        task('sess-a', 'Отчёт', { phase: 'running' }),
        task('sess-b', 'Сборка', { permissions: 1 }),
        task('sess-c', 'План', { phase: 'running' }),
        task('sess-hook', 'Хук', { phase: 'running' }),
        task('sess-open', 'Текущий', { phase: 'running' }),
      ]);
      env.indexTick();
      // После ответов выполняются бывшие ждущие, включая открытый чат; подтверждение ждёт по-прежнему.
      check(statsOf(env).join() === '2/3,4/1', `после ответов: ${JSON.stringify(statsOf(env))}`);
    },
  ],
  // --- Завершения и ошибки чатов других рабочих пространств (пункт 7.54): шим читает дерево задач, потому что
  // индекс открытого пространства этих чатов не знает. Отметка завершения — unreadAt, ошибки — активность.
  [
    'чужое завершение: новая отметка даёт одно уведомление',
    async (shim) => {
      const projects = [PROJECT, { id: 'site', hostId: 'local' }];
      const calm = [task('sess-a', 'Отчёт'), task('sess-b', 'Проверка', { project: 'site' })];
      const env = await indexPage(shim, 'ready', { tree: calm, projects });
      env.indexTick();
      check(notifiesOf(env).length === 0, `до завершения: ${JSON.stringify(notifiesOf(env))}`);
      check(typeof env.store[DONE_KEY] === 'string', `первичная инициализация не записана: ${env.store[DONE_KEY]}`);
      env.reactPage().setTree(
        [task('sess-a', 'Отчёт'), task('sess-b', 'Проверка', { project: 'site', unreadAt: 500 })],
        projects,
      );
      env.indexTick();
      const messages = notifiesOf(env);
      check(messages.length === 1, `сообщений notify: ${JSON.stringify(messages)}`);
      const [message] = messages;
      check(message.id === 'notification.completed', `id уведомления: ${JSON.stringify(message)}`);
      check(message.title === 'Задача завершена', `заголовок: ${JSON.stringify(message)}`);
      check(message.body === 'Задача: Проверка', `тело: ${JSON.stringify(message)}`);
      check(message.task === 'Проверка', `название задачи: ${JSON.stringify(message)}`);
      check(message.sid === 'sess-b', `сессия: ${JSON.stringify(message)}`);
      check(message.open === 0, `признак открытого чата: ${JSON.stringify(message)}`);
      check(message.tag === 'sess-b:done', `тег: ${JSON.stringify(message)}`);
      check(message.bg === undefined, `признак фона: ${JSON.stringify(message)}`);
      check(times(env, 'tree_done') === 1, `счётчик tree_done: ${env.diags()}`);
      check(
        !JSON.stringify(env.sent.filter((sent) => sent.m === 'diag')).includes('Проверка'),
        `название чата в diag: ${JSON.stringify(env.sent.filter((sent) => sent.m === 'diag'))}`,
      );
      env.indexTick();
      check(notifiesOf(env).length === 1, `повторный шаг: ${JSON.stringify(notifiesOf(env))}`);
    },
  ],
  [
    'чужое завершение: повтор, исчезновение отметки, перезагрузка и новая отметка',
    async (shim) => {
      const store = {};
      const projects = [PROJECT, { id: 'site', hostId: 'local' }];
      const calm = [task('sess-b', 'Проверка', { project: 'site' })];
      const done = (unreadAt) => [task('sess-b', 'Проверка', { project: 'site', unreadAt })];
      const first = await indexPage(shim, 'ready', { store, tree: calm, projects });
      first.indexTick();
      first.reactPage().setTree(done(500), projects);
      first.indexTick();
      check(notifiesOf(first).length === 1, `первое завершение: ${JSON.stringify(notifiesOf(first))}`);
      first.indexTick();
      check(notifiesOf(first).length === 1, `повторный шаг: ${JSON.stringify(notifiesOf(first))}`);
      // Отметка исчезла и вернулась той же: запись не снимается, повторного уведомления нет.
      first.reactPage().setTree(calm, projects);
      first.indexTick();
      first.reactPage().setTree(done(500), projects);
      first.indexTick();
      check(notifiesOf(first).length === 1, `возврат той же отметки: ${JSON.stringify(notifiesOf(first))}`);
      // Перезагрузка читает то же хранилище — повтора нет.
      const second = await indexPage(shim, 'ready', { store, tree: done(500), projects });
      second.indexTick();
      check(notifiesOf(second).length === 0, `после перезагрузки: ${JSON.stringify(notifiesOf(second))}`);
      // Новая отметка — второе уведомление.
      second.reactPage().setTree(done(501), projects);
      second.indexTick();
      check(notifiesOf(second).length === 1, `новая отметка: ${JSON.stringify(notifiesOf(second))}`);
    },
  ],
  [
    'чужое завершение: первый запуск фиксирует текущие отметки без показа',
    async (shim) => {
      const store = {};
      const projects = [PROJECT, { id: 'site', hostId: 'local' }];
      const env = await indexPage(shim, 'ready', {
        store,
        tree: [
          task('sess-b', 'Проверка', { project: 'site', unreadAt: 500 }),
          task('sess-c', 'Сборка', { project: 'site', phase: 'error', at: 100 }),
        ],
        projects,
      });
      env.indexTick();
      check(notifiesOf(env).length === 0, `уведомления при первом запуске: ${JSON.stringify(notifiesOf(env))}`);
      check(
        typeof store[DONE_KEY] === 'string' && store[DONE_KEY].length > 2,
        `первичная инициализация не записана: ${store[DONE_KEY]}`,
      );
      // Отметки изменились после базового снимка — уведомления пошли.
      env.reactPage().setTree(
        [
          task('sess-b', 'Проверка', { project: 'site', unreadAt: 501 }),
          task('sess-c', 'Сборка', { project: 'site', phase: 'error', at: 200 }),
        ],
        projects,
      );
      env.indexTick();
      check(notifiesOf(env).length === 2, `новые отметки: ${JSON.stringify(notifiesOf(env))}`);
    },
  ],
  [
    'чужое завершение: индекс, открытый чат, архив и удалённый проект молчат',
    async (shim) => {
      const projects = [PROJECT, { id: 'site', hostId: 'local' }];
      const calm = [
        task('sess-a', 'Отчёт'),
        task('sess-open', 'Текущий', { project: 'site' }),
        task('sess-arch', 'Архив', { project: 'site', archived: true }),
        task('sess-del', 'Удалённый', { project: 'gone' }),
        task('sess-ok', 'Чужой', { project: 'site' }),
      ];
      const env = await indexPage(shim, 'ready', {
        sessions: [session('sess-a', 'Отчёт')],
        tree: calm,
        projects,
      });
      openShell(env, calm, projects);
      env.pane('sess-open');
      env.indexTick();
      env.reactPage().setTree(
        [
          task('sess-a', 'Отчёт', { unreadAt: 500 }),
          task('sess-open', 'Текущий', { project: 'site', phase: 'error', at: 10 }),
          task('sess-arch', 'Архив', { project: 'site', unreadAt: 500, archived: true }),
          task('sess-del', 'Удалённый', { project: 'gone', unreadAt: 500 }),
          task('sess-ok', 'Чужой', { project: 'site', unreadAt: 500 }),
        ],
        projects,
      );
      env.indexTick();
      const messages = notifiesOf(env);
      check(messages.length === 1, `сообщений notify: ${JSON.stringify(messages)}`);
      check(messages[0].sid === 'sess-ok', `уведомил не тот чат: ${JSON.stringify(messages)}`);
      check(
        times(env, 'tree_done') === 1 && times(env, 'tree_error') === 0,
        `счётчики: ${env.diags()}`,
      );
    },
  ],
  [
    'чужое завершение: ошибка уведомляет один раз, новый эпизод после running — снова',
    async (shim) => {
      const projects = [PROJECT, { id: 'site', hostId: 'local' }];
      const running = (at) => [task('sess-b', 'Сборка', { project: 'site', phase: 'running', at })];
      const failed = (at) => [task('sess-b', 'Сборка', { project: 'site', phase: 'error', at })];
      const env = await indexPage(shim, 'ready', { tree: running(100), projects });
      env.indexTick();
      env.reactPage().setTree(failed(200), projects);
      env.indexTick();
      let messages = notifiesOf(env);
      check(messages.length === 1, `первая ошибка: ${JSON.stringify(messages)}`);
      check(messages[0].id === 'notification.error', `id: ${JSON.stringify(messages[0])}`);
      check(messages[0].title === 'Ошибка в задаче', `заголовок: ${JSON.stringify(messages[0])}`);
      check(messages[0].body === 'Задача: Сборка', `тело: ${JSON.stringify(messages[0])}`);
      check(messages[0].tag === 'sess-b:error', `тег: ${JSON.stringify(messages[0])}`);
      check(messages[0].bg === undefined, `признак фона: ${JSON.stringify(messages[0])}`);
      env.indexTick();
      check(notifiesOf(env).length === 1, `повтор ошибки: ${JSON.stringify(notifiesOf(env))}`);
      // Новый запуск и новое падение — новый эпизод.
      env.reactPage().setTree(running(300), projects);
      env.indexTick();
      env.reactPage().setTree(failed(400), projects);
      env.indexTick();
      messages = notifiesOf(env);
      check(messages.length === 2, `новый эпизод: ${JSON.stringify(messages)}`);
      check(times(env, 'tree_error') === 2, `счётчик tree_error: ${env.diags()}`);
    },
  ],
  [
    'чужое завершение: фоновая работа даёт bg из дерева, а не из одноимённого сеанса',
    async (shim) => {
      const projects = [PROJECT, { id: 'site', hostId: 'local' }];
      const env = await indexPage(shim, 'ready', {
        sessions: [{ ...session('sess-x', 'Отчёт'), phase: 'completedSuccess' }],
        tree: [task('sess-b', 'Отчёт', { project: 'site', phase: 'running', at: 100 })],
        projects,
      });
      env.indexTick();
      env.reactPage().setTree(
        [task('sess-b', 'Отчёт', { project: 'site', phase: 'completedSuccess', background: true, at: 200, unreadAt: 500 })],
        projects,
      );
      env.indexTick();
      const messages = notifiesOf(env);
      check(messages.length === 1, `сообщений notify: ${JSON.stringify(messages)}`);
      check(messages[0].bg === 1, `признак фона не из дерева: ${JSON.stringify(messages[0])}`);
      check(times(env, 'done_busy') === 1, `счётчик done_busy: ${env.diags()}`);
      check(times(env, 'done_unmatched') === 0, `счётчик done_unmatched: ${env.diags()}`);
    },
  ],
  [
    'чужое завершение: одноимённый сеанс индекса не даёт чужого фона и done_unmatched',
    async (shim) => {
      const projects = [PROJECT, { id: 'site', hostId: 'local' }];
      const env = await indexPage(shim, 'ready', {
        sessions: [{ ...session('sess-x', 'Отчёт'), phase: 'error', hasBackgroundWork: true }],
        tree: [task('sess-b', 'Отчёт', { project: 'site' })],
        projects,
      });
      env.indexTick();
      env.reactPage().setTree([task('sess-b', 'Отчёт', { project: 'site', unreadAt: 500 })], projects);
      env.indexTick();
      const messages = notifiesOf(env);
      check(messages.length === 1, `сообщений notify: ${JSON.stringify(messages)}`);
      check(messages[0].bg === undefined, `чужой признак фона: ${JSON.stringify(messages[0])}`);
      check(times(env, 'done_busy') === 0, `счётчик done_busy: ${env.diags()}`);
      check(times(env, 'done_unmatched') === 0, `счётчик done_unmatched: ${env.diags()}`);
    },
  ],
  [
    'чужое завершение: выключенная настройка всех чатов его не глушит',
    async (shim) => {
      const projects = [PROJECT, { id: 'site', hostId: 'local' }];
      const env = await indexPage(shim, 'ready', {
        tree: [task('sess-b', 'Проверка', { project: 'site' })],
        projects,
        config: { allChats: false },
      });
      env.indexTick();
      env.reactPage().setTree([task('sess-b', 'Проверка', { project: 'site', unreadAt: 500 })], projects);
      env.indexTick();
      const messages = notifiesOf(env);
      check(messages.length === 1, `сообщений notify: ${JSON.stringify(messages)}`);
      check(messages[0].sid === 'sess-b', `уведомление: ${JSON.stringify(messages)}`);
    },
  ],
  [
    'чужое завершение: неготовая таблица переводов откладывает показ без записи отметки',
    async (shim) => {
      const store = {};
      const projects = [PROJECT, { id: 'site', hostId: 'local' }];
      const calm = [task('sess-b', 'Проверка', { project: 'site' })];
      const done = [task('sess-b', 'Проверка', { project: 'site', unreadAt: 500 })];
      // Первый запуск на готовой таблице: хранилище инициализировано базовым снимком.
      const first = await indexPage(shim, 'ready', { store, tree: calm, projects });
      first.indexTick();
      check(typeof store[DONE_KEY] === 'string', `первичная инициализация не записана: ${store[DONE_KEY]}`);
      // Таблица не загрузилась: отметка появилась, но показа и записи нет.
      const waiting = makeEnv(shim, 'missing', { store });
      waiting.lang = 'ru-RU';
      waiting.reactPage().set([], 'live');
      waiting.reactPage().setTree(done, projects);
      waiting.pane(null);
      waiting.window.ZcodeShim.configure({ bypass: false, reopen: false, allChats: true });
      await waitFor(() => waiting.diags().includes('strings_missing'), LOAD_TIMEOUT_MS);
      const before = store[DONE_KEY];
      waiting.indexTick();
      check(notifiesOf(waiting).length === 0, `показ без таблицы: ${JSON.stringify(notifiesOf(waiting))}`);
      check(store[DONE_KEY] === before, `отметка записана без таблицы: ${store[DONE_KEY]}`);
      // Таблица готова на следующей странице: отметка новая — уведомление уходит.
      const ready = await indexPage(shim, 'ready', { store, tree: done, projects });
      ready.indexTick();
      const messages = notifiesOf(ready);
      check(messages.length === 1, `показ после готовности таблицы: ${JSON.stringify(messages)}`);
      check(messages[0].sid === 'sess-b', `уведомление: ${JSON.stringify(messages)}`);
    },
  ],
  [
    'чужое завершение: одноимённые чаты разных пространств дают два уведомления',
    async (shim) => {
      const projects = [PROJECT, { id: 'site', hostId: 'local' }, { id: 'cook', hostId: 'local' }];
      const calm = [
        task('sess-b', 'Отчёт', { project: 'site' }),
        task('sess-c', 'Отчёт', { project: 'cook' }),
      ];
      const env = await indexPage(shim, 'ready', { tree: calm, projects });
      openShell(env, calm, projects);
      env.indexTick();
      env.reactPage().setTree(
        [
          task('sess-b', 'Отчёт', { project: 'site', unreadAt: 500 }),
          task('sess-c', 'Отчёт', { project: 'cook', unreadAt: 500 }),
        ],
        projects,
      );
      env.indexTick();
      const messages = notifiesOf(env);
      check(messages.length === 2, `сообщений notify: ${JSON.stringify(messages)}`);
      check(
        messages.map((message) => message.sid).sort().join() === 'sess-b,sess-c',
        `сессии: ${JSON.stringify(messages)}`,
      );
      check(
        messages.map((message) => message.tag).sort().join() === 'sess-b:done,sess-c:done',
        `теги: ${JSON.stringify(messages)}`,
      );
      check(
        messages.every((message) => message.task === 'Отчёт' && message.body === 'Задача: Отчёт'),
        `названия: ${JSON.stringify(messages)}`,
      );
    },
  ],
  [
    'чужое завершение: вытеснение из хранилища не повторяет показ',
    async (shim) => {
      const store = {};
      const projects = [PROJECT, { id: 'site', hostId: 'local' }];
      const many = Array.from(
        { length: 1001 },
        (_, at) => task(`sess-${at}`, `Задача ${at}`, { project: 'site', unreadAt: 1000 + at }),
      );
      const env = await indexPage(shim, 'ready', { store, tree: many, projects });
      env.indexTick();
      check(notifiesOf(env).length === 0, `уведомления при первом запуске: ${JSON.stringify(notifiesOf(env))}`);
      const saved = JSON.parse(store[DONE_KEY]);
      check(saved.items.length === 1000, `записей в хранилище: ${saved.items.length}`);
      check(!saved.items.some(([id]) => id === 'sess-0'), `вытеснена не самая старая: ${saved.items[0]}`);
      // Вытесненная запись остаётся в памяти страницы: повторный шаг молчит.
      env.indexTick();
      check(notifiesOf(env).length === 0, `вытесненная запись уведомила: ${JSON.stringify(notifiesOf(env))}`);
      // Новая отметка той же задачи — новое уведомление, запись возвращается в хранилище.
      const changed = many.slice();
      changed[0] = task('sess-0', 'Задача 0', { project: 'site', unreadAt: 2000 });
      env.reactPage().setTree(changed, projects);
      env.indexTick();
      const messages = notifiesOf(env);
      check(messages.length === 1 && messages[0].sid === 'sess-0', `новая отметка: ${JSON.stringify(messages)}`);
    },
  ],
  [
    'чужое завершение: без заголовка в таблице остаётся только счётчик, отметка не пишется',
    async (shim) => {
      const store = {};
      const projects = [PROJECT, { id: 'site', hostId: 'local' }];
      const calm = [task('sess-b', 'Проверка', { project: 'site' })];
      const done = [task('sess-b', 'Проверка', { project: 'site', unreadAt: 500 })];
      const env = await indexPage(shim, 'noDone', { lang: 'en-US', store, tree: calm, projects });
      env.indexTick();
      const baseline = store[DONE_KEY];
      env.reactPage().setTree(done, projects);
      env.indexTick();
      check(notifiesOf(env).length === 0, `сообщений notify: ${JSON.stringify(notifiesOf(env))}`);
      check(times(env, 'tree_done_no_text') === 1, `счётчик tree_done_no_text: ${env.diags()}`);
      check(store[DONE_KEY] === baseline, `отметка записана без текста: ${store[DONE_KEY]}`);
      // Повтор того же шага не спамит счётчиком.
      env.indexTick();
      check(times(env, 'tree_done_no_text') === 1, `повтор счётчика: ${env.diags()}`);
      // Перезагрузка с полной таблицей: отметки в хранилище нет — событие не потеряно.
      const ready = await indexPage(shim, 'ready', { store, tree: done, projects });
      ready.indexTick();
      const messages = notifiesOf(ready);
      check(messages.length === 1 && messages[0].sid === 'sess-b', `показ после перезагрузки: ${JSON.stringify(messages)}`);
    },
  ],
  [
    'чужое завершение: записанная отметка не зовёт renderTaskHome на каждом шаге',
    async (shim) => {
      const projects = [PROJECT, { id: 'site', hostId: 'local' }];
      const done = [task('sess-b', 'Проверка', { project: 'site', unreadAt: 500 })];
      const env = await indexPage(shim, 'ready', { tree: done, projects });
      const shell = openShell(env, done, projects);
      env.indexTick();
      const afterInit = shell.given.length;
      // Отметка уже в хранилище: ключ открытого пространства (вендорский renderTaskHome) не нужен.
      env.indexTick();
      check(shell.given.length === afterInit, `renderTaskHome на повторном шаге: +${shell.given.length - afterInit}`);
      // Новая отметка доходит до границы — ключ нужен.
      env.reactPage().setTree([task('sess-b', 'Проверка', { project: 'site', unreadAt: 501 })], projects);
      env.indexTick();
      check(shell.given.length === afterInit + 1, `renderTaskHome на новой отметке: +${shell.given.length - afterInit}`);
      check(notifiesOf(env).length === 1, `уведомление: ${JSON.stringify(notifiesOf(env))}`);
      env.indexTick();
      check(shell.given.length === afterInit + 1, `renderTaskHome после показа: +${shell.given.length - afterInit}`);
    },
  ],
  [
    'чужое завершение: завершение при открытом чате не уведомляет после ухода из него',
    async (shim) => {
      const projects = [PROJECT, { id: 'site', hostId: 'local' }];
      const calm = [task('sess-b', 'Проверка', { project: 'site' })];
      const env = await indexPage(shim, 'ready', { tree: calm, projects });
      openShell(env, calm, projects);
      env.pane('sess-b');
      env.indexTick();
      env.reactPage().setTree([task('sess-b', 'Проверка', { project: 'site', unreadAt: 500 })], projects);
      env.indexTick();
      check(notifiesOf(env).length === 0, `показ при открытом чате: ${JSON.stringify(notifiesOf(env))}`);
      env.pane(null);
      env.indexTick();
      check(notifiesOf(env).length === 0, `показ после ухода из чата: ${JSON.stringify(notifiesOf(env))}`);
      // Новая отметка после ухода — уведомление.
      env.reactPage().setTree([task('sess-b', 'Проверка', { project: 'site', unreadAt: 501 })], projects);
      env.indexTick();
      check(notifiesOf(env).length === 1, `новая отметка: ${JSON.stringify(notifiesOf(env))}`);
    },
  ],
  [
    'чужое завершение: задача без названия не уведомляет, появившееся название даёт событие',
    async (shim) => {
      const store = {};
      const projects = [PROJECT, { id: 'site', hostId: 'local' }];
      const env = await indexPage(shim, 'ready', {
        store,
        tree: [task('sess-b', '', { project: 'site' })],
        projects,
      });
      env.indexTick();
      const baseline = store[DONE_KEY];
      env.reactPage().setTree([task('sess-b', '', { project: 'site', unreadAt: 500 })], projects);
      env.indexTick();
      check(notifiesOf(env).length === 0, `уведомление без названия: ${JSON.stringify(notifiesOf(env))}`);
      check(times(env, 'tree_done_no_text') === 1, `счётчик: ${env.diags()}`);
      check(store[DONE_KEY] === baseline, `отметка записана без названия: ${store[DONE_KEY]}`);
      env.indexTick();
      check(times(env, 'tree_done_no_text') === 1, `повтор счётчика: ${env.diags()}`);
      // Название появилось при той же отметке — событие не потеряно.
      env.reactPage().setTree([task('sess-b', 'Проверка', { project: 'site', unreadAt: 500 })], projects);
      env.indexTick();
      const messages = notifiesOf(env);
      check(
        messages.length === 1 && messages[0].task === 'Проверка',
        `уведомление после названия: ${JSON.stringify(messages)}`,
      );
    },
  ],
  // Чат окончен вне открытого чата: компьютер поставил отметку unreadAt — завершение непросмотрено, пока чат не
  // откроют. Своей записи в localStorage число не держит.
  [
    'завершение вне открытого чата непросмотрено',
    async (shim) => {
      const env = await indexPage(shim, 'ready', {
        tree: [task('sess-a', 'Отчёт', { phase: 'running' }), task('sess-b', 'Сборка')],
      });
      env.reactPage().setTree([task('sess-a', 'Отчёт', { unreadAt: 500 }), task('sess-b', 'Сборка')]);
      env.indexTick();
      check(statsOf(env).join() === '1/0,0/1', `после завершения: ${JSON.stringify(statsOf(env))}`);
      // Чат открыт: отметка компьютера ещё стоит, но чат видели.
      env.pane('sess-a');
      env.indexTick();
      check(statsOf(env).join() === '1/0,0/1,0/0', `после открытия чата: ${JSON.stringify(statsOf(env))}`);
      check(statRecords(env.store).length === 0, `записи чисел в хранилище: ${JSON.stringify(statRecords(env.store))}`);
    },
  ],
  // Успех и прерывание — не непросмотренные завершения сами по себе: их делает такими отметка компьютера
  // (unreadAt), а не то, что страница видела чат выполняющимся. Ошибка требует внимания сама.
  [
    'оконченный без отметки компьютера не требует внимания, упавший — требует',
    async (shim) => {
      const env = await indexPage(shim, 'ready', {
        tree: [
          task('sess-a', 'Отчёт', { phase: 'running' }),
          task('sess-b', 'Сборка', { phase: 'running' }),
          task('sess-c', 'План', { phase: 'running' }),
        ],
      });
      env.reactPage().setTree([
        task('sess-a', 'Отчёт', { phase: 'completedSuccess' }),
        task('sess-b', 'Сборка', { phase: 'completedInterrupted' }),
        task('sess-c', 'План', { phase: 'error' }),
      ]);
      env.indexTick();
      check(statsOf(env).join() === '3/0,0/1', `числа после завершений: ${JSON.stringify(statsOf(env))}`);
      // Компьютер отметил оконченные чаты непрочитанными.
      env.reactPage().setTree([
        task('sess-a', 'Отчёт', { unreadAt: 200 }),
        task('sess-b', 'Сборка', { unreadAt: 300 }),
        task('sess-c', 'План', { phase: 'error' }),
      ]);
      env.indexTick();
      check(statsOf(env).join() === '3/0,0/1,0/3', `числа с отметками компьютера: ${JSON.stringify(statsOf(env))}`);
    },
  ],
  // Завершение открытого чата видно на экране: непросмотренным не считается, даже если компьютер поставил отметку.
  [
    'завершение открытого чата просмотрено',
    async (shim) => {
      const env = await indexPage(shim, 'ready', {
        pane: 'sess-a',
        tree: [task('sess-a', 'Отчёт', { phase: 'running' }), task('sess-b', 'Соседний', { phase: 'running' })],
      });
      env.reactPage().setTree([task('sess-a', 'Отчёт', { unreadAt: 500 }), task('sess-b', 'Соседний', { phase: 'running' })]);
      env.indexTick();
      check(statsOf(env).join() === '2/0,1/0', `завершение открытого чата посчитано: ${JSON.stringify(statsOf(env))}`);
    },
  ],
  // Ошибка требует внимания, пока чат не откроют на телефоне: шим помнит открытые ошибки по идентификатору сессии
  // в localStorage. Новый запуск чата снимает запись — новое падение снова требует внимания.
  [
    'ошибка открытого чата не требует внимания до нового запуска',
    async (shim) => {
      const failed = () => [task('sess-a', 'Отчёт', { phase: 'error' }), task('sess-b', 'Сборка', { phase: 'running' })];
      const store = {};
      const first = await indexPage(shim, 'ready', { store, tree: failed() });
      check(statsOf(first).join() === '1/1', `числа с ошибкой: ${JSON.stringify(statsOf(first))}`);
      first.pane('sess-a');
      first.indexTick();
      check(statsOf(first).join() === '1/1,1/0', `числа после открытия упавшего чата: ${JSON.stringify(statsOf(first))}`);
      check(store[ERROR_KEY] === '{"sess-a":true}', `запись открытых ошибок: ${store[ERROR_KEY]}`);
      // Перезагрузка страницы: запись переживает её, ошибка по-прежнему просмотрена.
      const second = await indexPage(shim, 'ready', { store, tree: failed() });
      check(statsOf(second).join() === '1/0', `числа после перезагрузки: ${JSON.stringify(statsOf(second))}`);
      second.reactPage().setTree([task('sess-a', 'Отчёт', { phase: 'running' }), task('sess-b', 'Сборка', { phase: 'running' })]);
      second.indexTick();
      check(statsOf(second).join() === '1/0,2/0', `числа после нового запуска: ${JSON.stringify(statsOf(second))}`);
      check(store[ERROR_KEY] === '{}', `запись после нового запуска: ${store[ERROR_KEY]}`);
      second.reactPage().setTree(failed());
      second.indexTick();
      check(statsOf(second).join() === '1/0,2/0,1/1', `числа после нового падения: ${JSON.stringify(statsOf(second))}`);
    },
  ],
  // Активность у задачи дерева может на время пропасть (хост офлайн: реестр отдаёт только записи источников,
  // которые в сети). Состояние чата тогда неизвестно — запись открытой ошибки держится, и вернувшаяся ошибка не
  // требует внимания снова: отметку снимают только открытие чата или новый запуск.
  [
    'потеря активности не снимает запись открытой ошибки',
    async (shim) => {
      const store = {};
      const env = await indexPage(shim, 'ready', { store, tree: [task('sess-a', 'Отчёт', { phase: 'error' })] });
      env.pane('sess-a');
      env.indexTick();
      check(store[ERROR_KEY] === '{"sess-a":true}', `запись открытых ошибок: ${store[ERROR_KEY]}`);
      // Хост ушёл в офлайн: у задачи нет ни активности, ни отметки компьютера.
      env.pane(null);
      env.reactPage().setTree([task('sess-a', 'Отчёт', {})]);
      env.indexTick();
      check(store[ERROR_KEY] === '{"sess-a":true}', `запись после потери активности: ${store[ERROR_KEY]}`);
      check(statsOf(env).join() === '0/1,0/0', `числа без активности: ${JSON.stringify(statsOf(env))}`);
      // Активность вернулась с той же ошибкой.
      env.reactPage().setTree([task('sess-a', 'Отчёт', { phase: 'error' })]);
      env.indexTick();
      check(store[ERROR_KEY] === '{"sess-a":true}', `запись после возврата ошибки: ${store[ERROR_KEY]}`);
      check(statsOf(env).join() === '0/1,0/0', `числа после возврата ошибки: ${JSON.stringify(statsOf(env))}`);
    },
  ],
  // Числа уходят на первом шаге и при изменении: шаги без изменений молчат и не пишут в хранилище.
  [
    'числа уходят при изменении и один раз на первом шаге',
    async (shim) => {
      const env = await indexPage(shim, 'ready', { tree: [task('sess-a', 'Отчёт', { phase: 'running' })] });
      // Первый шаг — первичная инициализация хранилища завершений: она пишет один раз, дальше шаги молчат.
      env.indexTick();
      const writes = env.writes;
      for (let step = 0; step < 3; step += 1) env.indexTick();
      check(statsOf(env).join() === '1/0', `числа без изменений: ${JSON.stringify(statsOf(env))}`);
      check(env.writes === writes, `записей в хранилище без изменений: ${env.writes - writes}`);
    },
  ],
  // Непросмотренное завершение — отметка компьютера в дереве: перезагруженная страница помнит её без своей записи.
  // Прежняя запись непросмотренных (подсчёт по индексу) больше не читается и удаляется.
  [
    'непросмотренное переживает перезагрузку страницы без записи в хранилище',
    async (shim) => {
      const store = { [UNSEEN_KEY]: '{"sess-a":true}' };
      const first = await indexPage(shim, 'ready', { store, tree: [task('sess-a', 'Отчёт', { phase: 'running' })] });
      check(!Object.hasOwn(store, UNSEEN_KEY), `прежняя запись непросмотренных осталась: ${store[UNSEEN_KEY]}`);
      check(statsOf(first).join() === '1/0', `числа с прежней записью: ${JSON.stringify(statsOf(first))}`);
      first.reactPage().setTree([task('sess-a', 'Отчёт', { unreadAt: 500 })]);
      first.indexTick();
      check(statsOf(first).join() === '1/0,0/1', `после завершения: ${JSON.stringify(statsOf(first))}`);
      const second = await indexPage(shim, 'ready', {
        store,
        tree: [task('sess-a', 'Отчёт', { unreadAt: 500 }), task('sess-b', 'Сборка', { phase: 'running' })],
      });
      check(statsOf(second).join() === '1/1', `числа после перезагрузки: ${JSON.stringify(statsOf(second))}`);
      check(statRecords(store).length === 0, `записи чисел в хранилище: ${JSON.stringify(statRecords(store))}`);
    },
  ],
  // Дерева нет (страница грузится, провайдер не найден, дерево потеряно) либо оно пусто — числа неизвестны:
  // уведомление остаётся с последними числами, что бы ни говорил индекс открытого проекта.
  [
    'без дерева задач числа не меняются',
    async (shim) => {
      const env = await indexPage(shim, 'ready', { sessions: [session('sess-a', 'Отчёт'), session('sess-c', 'План')] });
      env.indexTick();
      check(statsOf(env).length === 0, `числа без дерева: ${JSON.stringify(statsOf(env))}`);
      env.reactPage().setTree([task('sess-a', 'Отчёт', { phase: 'running' }), task('sess-c', 'План', { phase: 'running' })]);
      env.indexTick();
      check(statsOf(env).join() === '2/0', `числа живого дерева: ${JSON.stringify(statsOf(env))}`);
      // Дерево потеряно, индекс изменился; затем дерево пусто — числа прежние.
      env.reactPage().dropTree();
      env.reactPage().set([finished('sess-a', 'Отчёт'), session('sess-c', 'План', pending('userInput', 'i-1'))]);
      env.indexTick();
      env.indexTick();
      env.reactPage().setTree([], []);
      env.indexTick();
      check(statsOf(env).join() === '2/0', `числа без дерева: ${JSON.stringify(statsOf(env))}`);
      // Дерево вернулось с другими состояниями.
      env.reactPage().setTree([task('sess-a', 'Отчёт', { unreadAt: 600 }), task('sess-c', 'План', { inputs: 1 })]);
      env.indexTick();
      check(statsOf(env).join() === '2/0,0/2', `числа после возврата дерева: ${JSON.stringify(statsOf(env))}`);
      // Страница без дерева React — чисел не шлёт.
      const plain = makeEnv(shim, 'ready');
      plain.window.ZcodeShim.configure({ bypass: false, reopen: false });
      plain.indexTick();
      check(statsOf(plain).length === 0, `страница без дерева React прислала числа: ${JSON.stringify(plain.sent)}`);
    },
  ],
  // Числа идут при любой настройке уведомлений по всем чатам — и без живого индекса: источник — дерево.
  [
    'числа идут при выключенной настройке',
    async (shim) => {
      const env = makeEnv(shim, 'ready');
      env.lang = 'ru-RU';
      env.reactPage().setTree([task('sess-a', 'Отчёт', { inputs: 1 }), task('sess-b', 'Сборка')]);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false, allChats: false });
      await waitFor(() => env.diags().includes('strings_ready'), LOAD_TIMEOUT_MS);
      env.indexTick();
      check(statsOf(env).join() === '0/1', `числа при выключенной настройке: ${JSON.stringify(statsOf(env))}`);
      env.reactPage().setTree([task('sess-a', 'Отчёт', { phase: 'running' }), task('sess-b', 'Сборка')]);
      env.indexTick();
      check(statsOf(env).join() === '0/1,1/0', `числа при выключенной настройке после ответа: ${JSON.stringify(statsOf(env))}`);
      check(notifiesOf(env).length === 0, `уведомление при выключенной настройке: ${JSON.stringify(notifiesOf(env))}`);
    },
  ],
  // Задача учитывается, если она не в архиве и её проект не удалён, — те же фильтры, что у списка активных чатов.
  [
    'архив и задачи удалённых проектов в числа не входят',
    async (shim) => {
      const env = await indexPage(shim, 'ready', {
        tree: [
          task('sess-a', 'Отчёт', { phase: 'running' }),
          task('sess-b', 'Сборка', { phase: 'running', archived: true }),
          task('sess-c', 'Проверка', { phase: 'running', project: 'gone', unreadAt: 300 }),
          task('sess-d', 'Заметка', { phase: 'error', project: null }),
        ],
        projects: [PROJECT, { id: 'gone', hostId: 'local', deleted: true }],
      });
      // Активные — один, требует внимания — ошибка чата вне проектов.
      check(statsOf(env).join() === '1/1', `числа после фильтров: ${JSON.stringify(statsOf(env))}`);
    },
  ],
  // Пределы списка активных чатов — 24 чата, шаблон идентификатора, название — к числам не относятся: числа считают
  // всякую задачу с состоянием.
  [
    'пределы списка к числам не относятся',
    async (shim) => {
      const working = Array.from({ length: 30 }, (unused, at) => task(`work-${at}`, `Чат ${at}`, { phase: 'running' }));
      const env = await indexPage(shim, 'ready', {
        tree: [
          ...working,
          task('сессия с пробелом', 'Бета', { phase: 'running' }),
          task('   ', 'Гамма', { phase: 'running' }),
          task('x'.repeat(129), 'Дельта', { inputs: 1 }),
        ],
      });
      check(statsOf(env).join() === '32/1', `числа сверх пределов списка: ${JSON.stringify(statsOf(env))}`);
    },
  ],
  // У чата одно состояние, важное раньше: ждущий ответа не считается выполняющимся, упавший с ожиданием и
  // непросмотренным — одна единица внимания, работающий с отметкой компьютера — активный.
  [
    'чат в двух состояниях считается один раз',
    async (shim) => {
      const env = await indexPage(shim, 'ready', {
        tree: [
          task('sess-a', 'Сборка', { phase: 'running', inputs: 1 }),
          task('sess-b', 'Отчёт', { phase: 'error', permissions: 1, unreadAt: 700 }),
          task('sess-c', 'План', { phase: 'running', unreadAt: 800 }),
        ],
      });
      check(statsOf(env).join() === '1/2', `числа двойных состояний: ${JSON.stringify(statsOf(env))}`);
    },
  ],
  // Запись открытых ошибок ограничена сотней: у удалённых чатов отметки иначе копились бы без предела.
  [
    'запись открытых ошибок ограничена',
    async (shim) => {
      const failed = (from) =>
        Array.from({ length: 60 }, (unused, at) => task(`fail-${from + at}`, `Задача ${from + at}`, { phase: 'error' }));
      const env = await indexPage(shim, 'ready', { tree: [...failed(0), ...failed(60)] });
      // Чаты открывают на телефоне один за другим.
      for (let at = 0; at < 120; at += 1) {
        env.pane(`fail-${at}`);
        env.indexTick();
      }
      // Запись читается после проверки её наличия: шим без записи дал бы исключение, а не объяснённое падение.
      check(Object.hasOwn(env.store, ERROR_KEY), `запись открытых ошибок: ${env.store[ERROR_KEY]}`);
      const stored = Object.keys(JSON.parse(env.store[ERROR_KEY]));
      check(
        stored.length === 100 && !stored.includes('fail-0') && stored.includes('fail-119'),
        `запись открытых ошибок: ${stored.length} отметок, первая ${stored[0]}, последняя ${stored[stored.length - 1]}`,
      );
      // Вытесненные из записи двадцать старых снова требуют внимания — по одной на каждый шаг сверх предела.
      check(statsOf(env).at(-1) === '0/20' && statsOf(env).length === 101, `числа сверх предела: ${JSON.stringify(statsOf(env).slice(0, 3))}… ${statsOf(env).at(-1)}`);
    },
  ],
  // Мост закрылся ровно на изменении чисел: сообщение считается ушедшим только после отправки — повторится на
  // следующем шаге.
  [
    'сбой отправки чисел повторяет их на следующем шаге',
    async (shim) => {
      const env = await indexPage(shim, 'ready', { tree: [task('sess-a', 'Отчёт', { phase: 'running' })] });
      let closed = true;
      const post = env.window.ZcodeNative.postMessage;
      env.window.ZcodeNative.postMessage = (raw) => {
        if (closed && JSON.parse(raw).m === 'stats') {
          closed = false;
          throw new Error('мост закрыт');
        }
        post(raw);
      };
      env.reactPage().setTree([task('sess-a', 'Отчёт', { phase: 'running' }), task('sess-b', 'Сборка', { phase: 'running' })]);
      env.indexTick();
      env.indexTick();
      check(statsOf(env).join() === '1/0,2/0', `числа после сбоя моста: ${JSON.stringify(statsOf(env))}`);
    },
  ],
  // Шим ставится на старте документа, а configure приходит после приёма страницы: до него страница не трогает
  // запись открытого чата — иначе список снимет её раньше, чем восстановление прочтёт.
  [
    'до настройки страница не трогает запись',
    async (shim) => {
      const env = makeEnv(shim);
      env.saveOpen('', 'Гамма');
      env.showPage('home');
      for (let round = 0; round < 3; round += 1) env.mutate();
      await wait(400);
      check(
        JSON.stringify(openChatOf(env)) === JSON.stringify({ key: '', title: 'Гамма', session: '' }),
        `до настройки запись снята или перезаписана: ${JSON.stringify(openChatOf(env))}`,
      );
      env.window.ZcodeShim.configure({ bypass: false, reopen: true });
      env.add('Гамма', false);
      await waitFor(() => env.clicks.length === 1, 1300);
      check(env.clicks.join() === 'Гамма', `после настройки сохранённый чат не открылся: ${env.clicks}`);
    },
  ],
  [
    'до настройки чат не перезаписывает запись',
    async (shim) => {
      const env = makeEnv(shim);
      // Страница началась чатом, а последним нажимали другой: запись открытого чата важнее.
      env.save('Альфа');
      env.saveOpen('k-b', 'Бета');
      env.shell('chat', ['.lucide-arrow-left', '.lucide-sun']);
      env.pane('sess-b');
      env.mutate();
      await wait(400);
      check(
        JSON.stringify(openChatOf(env)) === JSON.stringify({ key: 'k-b', title: 'Бета', session: '' }),
        `до настройки запись перезаписана: ${JSON.stringify(openChatOf(env))}`,
      );
    },
  ],
  // Чат, родившийся из черновика, назван по индексу сессий: последняя нажатая строка — другой чат.
  [
    'чат из черновика не записывается чужим чатом',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, 'k-a'), 'sess-a');
      // Новый чат со страницы чата: списка между ними не было.
      env.pane('draft');
      env.mutate();
      await wait(400);
      env.reactPage().set([session('sess-new', 'Новый чат')]);
      env.pane('sess-new');
      env.mutate();
      await wait(400);
      env.indexTick();
      check(
        JSON.stringify(openChatOf(env)) === JSON.stringify({ key: '', title: 'Новый чат', session: 'sess-new' }),
        `чат из черновика записан чужим чатом или без названия: ${JSON.stringify(openChatOf(env))}`,
      );
    },
  ],
  [
    'чат из черновика открывается по названию',
    async (shim) => {
      const first = makeEnv(shim);
      first.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(first, first.add('Альфа', false, false, 'k-a'), 'sess-a');
      first.pane('draft');
      first.mutate();
      await wait(400);
      first.reactPage().set([session('sess-new', 'Новый чат')]);
      first.pane('sess-new');
      first.mutate();
      await wait(400);
      first.indexTick();
      // Перезагрузка на списке с тем же localStorage: ключа строки у нового чата нет, ищется по названию.
      const second = makeEnv(shim, undefined, { store: first.store });
      second.add('Альфа', false, false, 'k-a');
      const wanted = second.add('Новый чат', false, false, 'k-b');
      second.window.ZcodeShim.configure({ bypass: false, reopen: true });
      await waitFor(() => second.clicks.length === 1, 1300);
      check(second.clicked[0] === wanted, `открыт не тот чат: ${second.clicks}`);
      check(second.diags().includes('restore_found'), `нет счётчика restore_found: ${second.diags()}`);
    },
  ],
  [
    'после перезагрузки открытый чат не затирается',
    async (shim) => {
      // Страница перезагрузилась в чате, который назван только записью: последняя нажатая строка — другой чат.
      const env = makeEnv(shim);
      env.save('Альфа');
      env.saveOpen('', 'Новый чат', 'sess-new');
      env.shell('chat', ['.lucide-arrow-left', '.lucide-sun']);
      env.pane('sess-new');
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      env.mutate();
      await wait(400);
      check(
        JSON.stringify(openChatOf(env)) === JSON.stringify({ key: '', title: 'Новый чат', session: 'sess-new' }),
        `открытый чат затёрт последним нажатым: ${JSON.stringify(openChatOf(env))}`,
      );
    },
  ],
  [
    'без индекса чат из черновика остаётся без названия',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, 'k-a'), 'sess-a');
      env.pane('draft');
      env.mutate();
      await wait(400);
      env.pane('sess-new');
      env.mutate();
      await wait(400);
      for (let step = 0; step < 3; step += 1) env.indexTick();
      check(
        JSON.stringify(openChatOf(env)) === JSON.stringify({ key: '', title: '', session: 'sess-new' }),
        `без индекса чат из черновика назван чужим чатом: ${JSON.stringify(openChatOf(env))}`,
      );
    },
  ],
  [
    'после нажатия строки чат называется строкой',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, 'k-a'), 'sess-a');
      env.pane('draft');
      env.mutate();
      await wait(400);
      env.pane('sess-new');
      env.mutate();
      await wait(400);
      // Чат из черновика закрыт: следующая нажатая строка — снова обычный чат.
      env.showPage('home');
      env.pane(null);
      env.mutate();
      await wait(400);
      await enterChat(env, env.rows[0], 'sess-a');
      await wait(400);
      check(
        JSON.stringify(openChatOf(env)) === JSON.stringify({ key: 'k-a', title: 'Альфа', session: 'sess-a' }),
        `после нажатия строки чат назван не строкой: ${JSON.stringify(openChatOf(env))}`,
      );
    },
  ],
  // Соединение страницы видно по её оболочке: нарисован список или чат и нет плашки переподключения.
  [
    'соединение видно по списку чатов',
    async (shim) => {
      const env = await indexPage(shim, 'ready');
      env.shell('home', []);
      for (let step = 0; step < 4; step += 1) env.indexTick();
      check(linksOf(env).length === 0, `раннее сообщение о соединении: ${JSON.stringify(linksOf(env))}`);
      env.indexTick();
      check(linksOf(env).join() === '1', `список без плашки не признан соединением: ${JSON.stringify(linksOf(env))}`);
    },
  ],
  [
    'первые шаги опроса молчат о потере соединения',
    async (shim) => {
      const env = await indexPage(shim, 'ready');
      for (let step = 0; step < 4; step += 1) env.indexTick();
      check(linksOf(env).length === 0, `страница без оболочки названа потерянной раньше срока: ${JSON.stringify(linksOf(env))}`);
      env.indexTick();
      check(linksOf(env).join() === '0', `страница без оболочки не названа потерянной: ${JSON.stringify(linksOf(env))}`);
      for (let step = 0; step < 3; step += 1) env.indexTick();
      check(linksOf(env).join() === '0', `потеря соединения сообщена повторно: ${JSON.stringify(linksOf(env))}`);
    },
  ],
  [
    'плашка переподключения снимает соединение',
    async (shim) => {
      const env = await indexPage(shim, 'ready');
      env.shell('home', []);
      for (let step = 0; step < 5; step += 1) env.indexTick();
      env.reconnect(true);
      env.indexTick();
      env.reconnect(false);
      env.indexTick();
      check(linksOf(env).join() === '1,0,1', `плашка не меняет соединение: ${JSON.stringify(linksOf(env))}`);
    },
  ],
  [
    'страница чата тоже соединение',
    async (shim) => {
      const env = await indexPage(shim, 'ready');
      env.shell('chat', ['.lucide-arrow-left', '.lucide-sun']);
      env.pane('sess-a');
      for (let step = 0; step < 5; step += 1) env.indexTick();
      check(linksOf(env).join() === '1', `страница чата не признана соединением: ${JSON.stringify(linksOf(env))}`);
      // Экран ошибки вендора: оболочки в документе нет.
      env.shell = null;
      env.indexTick();
      check(linksOf(env).join() === '1,0', `страница без оболочки не названа потерянной: ${JSON.stringify(linksOf(env))}`);
    },
  ],
  [
    'плашка поверх страницы чата',
    async (shim) => {
      const env = await indexPage(shim, 'ready');
      env.shell('chat', ['.lucide-arrow-left']);
      env.pane('draft');
      env.reconnect(true);
      for (let step = 0; step < 5; step += 1) env.indexTick();
      env.reconnect(false);
      env.indexTick();
      check(linksOf(env).join() === '0,1', `плашка поверх чата не сняла соединение: ${JSON.stringify(linksOf(env))}`);
    },
  ],
  [
    'новая страница сообщает соединение заново',
    async (shim) => {
      const first = await indexPage(shim, 'ready');
      first.shell('home', []);
      for (let step = 0; step < 5; step += 1) first.indexTick();
      // Новое окружение с тем же localStorage: страница перезагружена, оболочка не нарисована.
      const second = makeEnv(shim, 'ready', { store: first.store });
      second.lang = 'ru-RU';
      second.window.ZcodeShim.configure({ bypass: false, reopen: false });
      for (let step = 0; step < 5; step += 1) second.indexTick();
      check(
        second.indexStarts === 1 && linksOf(second).join() === '0',
        `новая страница не сообщила состояние: ${JSON.stringify(linksOf(second))}`,
      );
    },
  ],
  [
    'широкий экран без оболочки не потеря',
    async (shim) => {
      // Шире 767 px вендор рисует настольную раскладку: оболочки в документе нет, соединение при этом есть.
      const env = await indexPage(shim, 'ready');
      env.mobileViewport = false;
      for (let step = 0; step < 4; step += 1) env.indexTick();
      check(linksOf(env).length === 0, `раннее сообщение о соединении: ${JSON.stringify(linksOf(env))}`);
      env.indexTick();
      check(linksOf(env).join() === '1', `широкий экран без оболочки назван потерянным: ${JSON.stringify(linksOf(env))}`);
      env.indexTick();
      check(linksOf(env).join() === '1', `соединение широкого экрана сообщено повторно: ${JSON.stringify(linksOf(env))}`);
    },
  ],
  [
    'широкий экран: потеря видна по плашке',
    async (shim) => {
      const env = await indexPage(shim, 'ready');
      env.mobileViewport = false;
      for (let step = 0; step < 5; step += 1) env.indexTick();
      env.reconnect(true);
      env.indexTick();
      env.reconnect(false);
      env.indexTick();
      check(linksOf(env).join() === '1,0,1', `плашка на широком экране не меняет соединение: ${JSON.stringify(linksOf(env))}`);
    },
  ],
  [
    'поворот телефона не рвёт соединение',
    async (shim) => {
      // Альбомная ориентация: окно стало шире 767 px, оболочка вендора исчезла.
      const env = await indexPage(shim, 'ready');
      env.shell('home', []);
      for (let step = 0; step < 5; step += 1) env.indexTick();
      env.mobileViewport = false;
      env.shell = null;
      env.indexTick();
      check(linksOf(env).join() === '1', `поворот назван потерей соединения: ${JSON.stringify(linksOf(env))}`);
      // Обратный поворот: окно снова узкое, а список ещё не нарисован.
      env.mobileViewport = true;
      env.indexTick();
      check(linksOf(env).join() === '1,0', `телефонная раскладка без оболочки не названа потерянной: ${JSON.stringify(linksOf(env))}`);
    },
  ],
  // Состояние транспорта страницы: мобильная оболочка читает внешний магазин хуком useSyncExternalStore
  // (fiberShell с transport), шим передаёт его с сообщением link. Связь с компьютером есть только в paired;
  // suspended — страница скрыта и держит сокет, потери нет. Без хука действует прежнее правило по плашке.
  [
    'состояние транспорта прочитано из хука оболочки',
    async (shim) => {
      const env = await indexPage(shim, 'ready');
      env.showPage('home');
      fiberShell(env, { transport: 'paired' });
      for (let step = 0; step < 5; step += 1) env.indexTick();
      check(linkStatesOf(env).join() === '1/paired', `состояние транспорта не прочитано: ${JSON.stringify(linkStatesOf(env))}`);
    },
  ],
  [
    'снимок читается живым, а не по значению отрисовки',
    async (shim) => {
      const env = await indexPage(shim, 'ready');
      env.showPage('home');
      fiberShell(env, { transport: 'paired' });
      for (let step = 0; step < 5; step += 1) env.indexTick();
      // Магазин сменился без перерисовки: значение отрисовки ещё paired, живое чтение — reconnecting.
      env.transport = 'reconnecting';
      env.indexTick();
      check(
        linkStatesOf(env).join() === '1/paired,0/reconnecting',
        `живое значение магазина не прочитано: ${JSON.stringify(linkStatesOf(env))}`,
      );
    },
  ],
  [
    'authenticating без плашки — связи нет',
    async (shim) => {
      // Сокет открыт, реле ещё не ответило: плашки нет, правило по оболочке назвало бы соединение имеющимся.
      const env = await indexPage(shim, 'ready');
      env.showPage('home');
      fiberShell(env, { transport: 'authenticating' });
      for (let step = 0; step < 5; step += 1) env.indexTick();
      check(linkStatesOf(env).join() === '0/authenticating', `authenticating назван соединением: ${JSON.stringify(linkStatesOf(env))}`);
    },
  ],
  [
    'waiting без плашки — связи нет',
    async (shim) => {
      // Телефон у реле, компьютера у реле нет: по плашке потеря не видна (путь V спецификации 7.24).
      const env = await indexPage(shim, 'ready');
      env.showPage('home');
      fiberShell(env, { transport: 'waiting' });
      for (let step = 0; step < 5; step += 1) env.indexTick();
      check(linkStatesOf(env).join() === '0/waiting', `waiting назван соединением: ${JSON.stringify(linkStatesOf(env))}`);
    },
  ],
  [
    'suspended считается соединением',
    async (shim) => {
      // Страница скрыта и держит сокет: связь не проверяется, потери нет.
      const env = await indexPage(shim, 'ready');
      env.showPage('home');
      fiberShell(env, { transport: 'suspended' });
      for (let step = 0; step < 5; step += 1) env.indexTick();
      check(linkStatesOf(env).join() === '1/suspended', `suspended назван потерей: ${JSON.stringify(linkStatesOf(env))}`);
    },
  ],
  [
    'error при нарисованной оболочке — связи нет',
    async (shim) => {
      const env = await indexPage(shim, 'ready');
      env.showPage('home');
      fiberShell(env, { transport: 'error' });
      for (let step = 0; step < 5; step += 1) env.indexTick();
      check(linkStatesOf(env).join() === '0/error', `необратимая неудача названа соединением: ${JSON.stringify(linkStatesOf(env))}`);
      // Конфликт сессий — та же необратимая неудача с другим состоянием.
      env.transport = 'kicked';
      env.indexTick();
      check(linkStatesOf(env).join() === '0/error,0/kicked', `конфликт сессий не ушёл состоянием: ${JSON.stringify(linkStatesOf(env))}`);
    },
  ],
  [
    'промежуточные состояния уходят в мост',
    async (shim) => {
      const env = await indexPage(shim, 'ready');
      env.showPage('home');
      fiberShell(env, { transport: 'paired' });
      for (let step = 0; step < 5; step += 1) env.indexTick();
      // Разрыв: пауза и попытка, сокет открыт, реле ждёт компьютер — флаг один, состояния разные.
      for (const state of ['reconnecting', 'authenticating', 'waiting']) {
        env.transport = state;
        env.indexTick();
      }
      check(
        linkStatesOf(env).join() === '1/paired,0/reconnecting,0/authenticating,0/waiting',
        `промежуточные состояния не ушли: ${JSON.stringify(linkStatesOf(env))}`,
      );
      env.indexTick();
      check(linkStatesOf(env).length === 4, `без изменения состояния ушло ещё сообщение: ${JSON.stringify(linkStatesOf(env))}`);
    },
  ],
  [
    'без хука действует правило по плашке',
    async (shim) => {
      // Другой бандл или хук не найден: у волокна оболочки цепочки хуков нет.
      const env = await indexPage(shim, 'ready');
      env.showPage('home');
      fiberShell(env);
      for (let step = 0; step < 5; step += 1) env.indexTick();
      env.reconnect(true);
      env.indexTick();
      env.reconnect(false);
      env.indexTick();
      check(linkStatesOf(env).join() === '1/-,0/-,1/-', `без хука правило по плашке не действует: ${JSON.stringify(linkStatesOf(env))}`);
      // Хук появился, но чтение магазина бросает: состояния по-прежнему нет, действует правило по плашке.
      fiberShell(env, { transport: 'paired' });
      env.transportHook.queue.getSnapshot = () => {
        throw new Error('сбой магазина');
      };
      env.indexTick();
      check(linkStatesOf(env).length === 3, `при сбое чтения магазина ушло состояние: ${JSON.stringify(linkStatesOf(env))}`);
      // Чтение наладилось: функция снимка ищется заново.
      env.transportHook.queue.getSnapshot = () => env.transport;
      env.indexTick();
      check(
        linkStatesOf(env).join() === '1/-,0/-,1/-,1/paired',
        `после сбоя состояние больше не ищется: ${JSON.stringify(linkStatesOf(env))}`,
      );
    },
  ],
  [
    'посторонний хук с функцией снимка не считается',
    async (shim) => {
      // Перед хуком транспорта — хук другого магазина: у него тоже queue с getSnapshot.
      const env = await indexPage(shim, 'ready');
      env.showPage('home');
      fiberShell(env, { transport: 'paired', decoy: true });
      for (let step = 0; step < 5; step += 1) env.indexTick();
      check(linkStatesOf(env).join() === '1/paired', `посторонний хук принят за хук транспорта: ${JSON.stringify(linkStatesOf(env))}`);
    },
  ],
  [
    'широкое окно: состояние ищется обходом от корня',
    async (shim) => {
      // Альбомная ориентация: секции мобильной раскладки в документе нет, волокно оболочки ищут от корня.
      const env = await indexPage(shim, 'ready');
      env.mobileViewport = false;
      fiberShell(env, { transport: 'paired' });
      for (let step = 0; step < 5; step += 1) env.indexTick();
      check(
        linkStatesOf(env).join() === '1/paired',
        `широкое окно: состояние не найдено обходом от корня: ${JSON.stringify(linkStatesOf(env))}`,
      );
      // Потеря в альбомной ориентации видна: плашки в широкой раскладке не бывает никогда.
      env.transport = 'reconnecting';
      env.indexTick();
      check(linkStatesOf(env).join() === '1/paired,0/reconnecting', `широкое окно: потеря не видна: ${JSON.stringify(linkStatesOf(env))}`);
    },
  ],
  [
    'экран неудачи при первой загрузке: состояния нет, действует правило по плашке',
    async (shim) => {
      // Приложение страницы не нарисовано — корень показывает экран статуса: волокна оболочки в дереве нет.
      const env = await indexPage(shim, 'ready');
      env.showFailure('relay-unavailable');
      for (let step = 0; step < 5; step += 1) env.indexTick();
      check(
        JSON.stringify(failsOf(env)) === JSON.stringify([null, 'relay-unavailable']),
        `экран неудачи не прочитан: ${JSON.stringify(failsOf(env))}`,
      );
      check(
        linkStatesOf(env).join() === '0/-',
        `без волокна оболочки ушло состояние или названо соединением: ${JSON.stringify(linkStatesOf(env))}`,
      );
    },
  ],
  [
    'функция снимка пережила экран неудачи',
    async (shim) => {
      const env = await indexPage(shim, 'ready');
      env.showPage('home');
      fiberShell(env, { transport: 'paired' });
      for (let step = 0; step < 5; step += 1) env.indexTick();
      // Необратимая неудача: страница рисует экран вместо приложения, оболочка размонтирована, магазин жив.
      env.shell = null;
      env.react.context.child = null;
      env.showFailure('desktop-disconnected');
      env.transport = 'error';
      env.indexTick();
      check(
        linkStatesOf(env).join() === '1/paired,0/error',
        `состояние после размонтирования оболочки не прочитано: ${JSON.stringify(linkStatesOf(env))}`,
      );
    },
  ],
  [
    'новая страница ищет состояние заново',
    async (shim) => {
      const first = await indexPage(shim, 'ready');
      first.showPage('home');
      fiberShell(first, { transport: 'paired' });
      for (let step = 0; step < 5; step += 1) first.indexTick();
      check(linkStatesOf(first).join() === '1/paired', `первая страница не прочитала состояние: ${JSON.stringify(linkStatesOf(first))}`);
      // Перезагрузка: новая страница с тем же localStorage читает свой магазин, а не функцию снимка прежней.
      const second = makeEnv(shim, 'ready', { store: first.store });
      second.lang = 'ru-RU';
      second.showPage('home');
      fiberShell(second, { transport: 'waiting' });
      second.window.ZcodeShim.configure({ bypass: false, reopen: false });
      for (let step = 0; step < 5; step += 1) second.indexTick();
      check(linkStatesOf(second).join() === '0/waiting', `новая страница не ищет состояние заново: ${JSON.stringify(linkStatesOf(second))}`);
    },
  ],
  // Прямое переключение: со страницы чата и черновика нужный чат открывают вызовы вендора из его функции открытия
  // задачи — уведомление, выбор задачи и состояние просмотра, — без показа списка. Переключение проверяют по
  // странице (панель, сообщения чата), а не по журналу вызовов заглушки: журнал сверяет лишь аргументы вызовов.
  [
    'переключение со страницы чата идёт напрямую',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, '/ws:sess-a'), 'sess-a');
      const [home] = env.showPage('chat', ['.lucide-arrow-left']);
      const fibers = fiberShell(env);
      env.window.ZcodeShim.open({ key: '/ws:sess-b', title: 'Бета' });
      // Задачу выбирает onSelectTask вендора: панель показывает запрошенную сессию, шим называет чат приложению.
      const named = await waitFor(() => chatsOf(env).some((message) => message.title === 'Бета'), 800);
      check(
        named && paneOf(env) === 'sess-b',
        `страница не переключилась: панель ${paneOf(env)}, сообщения ${JSON.stringify(chatsOf(env))}`,
      );
      const last = chatsOf(env).at(-1);
      check(last.key === '/ws:sess-b' && last.id === 'sess-b' && last.title === 'Бета', `приложению назван не тот чат: ${JSON.stringify(chatsOf(env))}`);
      // Вызовы — те же и в том же порядке, что делает вендор по клику по строке: путь, задача и пространство дерева.
      check(fibers.order.join() === 'notice,select,view', `вызовы вендора в ином порядке: ${JSON.stringify(fibers.order)}`);
      check(JSON.stringify(fibers.notified) === JSON.stringify([{ crossWorkspace: false }]), `уведомление вендора иное: ${JSON.stringify(fibers.notified)}`);
      check(JSON.stringify(fibers.selected) === JSON.stringify([['/ws', 'sess-b', '  ']]), `выбор задачи вендора иной: ${JSON.stringify(fibers.selected)}`);
      check(JSON.stringify(fibers.views) === JSON.stringify([['/ws', 'sess-b']]), `состояние просмотра вендора иное: ${JSON.stringify(fibers.views)}`);
      // Переход к списку и смена состояния переключения — пустые функции шима: страница чата остаётся.
      const controls = fibers.given[0];
      check(
        fibers.given.length === 1 && typeof controls.navigateToChat === 'function' && typeof controls.setSwitching === 'function',
        `оболочке передано не то: ${JSON.stringify(Object.keys(controls || {}))}`,
      );
      check(env.diags().includes('open_direct') && !env.diags().includes('back_home'), `счётчики: ${env.diags()}`);
      check(home.clicks === 0 && env.clicks.length === 1, `список показан: «домой» ${home.clicks}, кликов по строкам ${env.clicks.length}`);
      // После переключения слушатели отмены сняты: действие пользователя не отменяет законченный запрос.
      env.fire('pointerdown');
      check(
        !env.diags().includes('open_cancelled') && env.listenerCount('pointerdown') === 0 && env.listenerCount('keydown') === 0,
        `после переключения слушатели отмены остались: ${env.listenerCount('pointerdown')}, ${env.listenerCount('keydown')}, ${env.diags()}`,
      );
    },
  ],
  [
    'оба формата ключа строки находят задачу',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, '/ws:sess-a'), 'sess-a');
      env.showPage('chat', ['.lucide-arrow-left']);
      // Обычный вид списка: «<ключ проекта>:<taskId>»; ключ проекта — identity без краевых пробелов.
      const delta = { taskId: 'sess-d', title: 'Дельта', workspacePath: '/ws', workspaceIdentity: '' };
      const fibers = fiberShell(env, { tasks: TASKS.concat([delta]) });
      env.window.ZcodeShim.open({ key: '/ws:sess-b' });
      // Вид по группам: кодированный «<ключ проекта>\0<taskId>»; открывают из чата, который только что открыт напрямую.
      env.window.ZcodeShim.open({ key: groupedKey(delta) });
      const named = await waitFor(() => chatsOf(env).some((message) => message.title === 'Дельта'), 800);
      check(
        named && paneOf(env) === 'sess-d',
        `страница не переключилась: панель ${paneOf(env)}, сообщения ${JSON.stringify(chatsOf(env))}`,
      );
      check(
        JSON.stringify(fibers.selected) === JSON.stringify([['/ws', 'sess-b', '  '], ['/ws', 'sess-d', '']]),
        `выбраны не те задачи: ${JSON.stringify(fibers.selected)}`,
      );
    },
  ],
  [
    'по названию без ключа тоже напрямую',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, '/ws:sess-a'), 'sess-a');
      const [home] = env.showPage('chat', ['.lucide-arrow-left']);
      const fibers = fiberShell(env);
      // Путь уведомлений: ключа у записи нет.
      env.window.ZcodeShim.open({ title: 'Бета' });
      const named = await waitFor(() => chatsOf(env).some((message) => message.title === 'Бета'), 800);
      check(named && home.clicks === 0, `нажата кнопка «домой»: ${home.clicks}, панель ${paneOf(env)}, сообщения ${JSON.stringify(chatsOf(env))}`);
      check(JSON.stringify(fibers.selected) === JSON.stringify([['/ws', 'sess-b', '  ']]), `выбрана не та задача: ${JSON.stringify(fibers.selected)}`);
      const last = chatsOf(env).at(-1);
      // Ключа в запросе не было: шим называет чат ключом строки обычного вида — «<ключ проекта>:<taskId>».
      check(last.key === '/ws:sess-b' && last.title === 'Бета', `приложению назван не тот чат: ${JSON.stringify(chatsOf(env))}`);
    },
  ],
  [
    'с черновика переключение тоже напрямую',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, '/ws:sess-a'), 'sess-a');
      env.showPage('chat', ['.lucide-arrow-left']);
      env.pane('draft');
      env.mutate();
      await waitFor(() => chatsOf(env).length > 1, 800);
      fiberShell(env);
      env.window.ZcodeShim.open({ key: '/ws:sess-b', title: 'Бета' });
      const named = await waitFor(() => chatsOf(env).some((message) => message.title === 'Бета'), 800);
      check(named && paneOf(env) === 'sess-b', `из черновика не переключено: панель ${paneOf(env)}, сообщения ${JSON.stringify(chatsOf(env))}`);
      // Сессия появилась на странице черновика: это открытый запросом чат, а не родившийся из черновика, — у сообщения есть ключ.
      const last = chatsOf(env).at(-1);
      check(last.key === '/ws:sess-b' && last.title === 'Бета', `из черновика назван не тот чат: ${JSON.stringify(chatsOf(env))}`);
    },
  ],
  [
    'актуальные волокна после перерисовки',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, '/ws:sess-a'), 'sess-a');
      env.showPage('chat', ['.lucide-arrow-left']);
      const fibers = fiberShell(env, { stale: true });
      env.window.ZcodeShim.open({ key: '/ws:sess-b' });
      const named = await waitFor(() => chatsOf(env).some((message) => message.title === 'Бета'), 800);
      check(named && paneOf(env) === 'sess-b', `после перерисовки не переключено: панель ${paneOf(env)}, сообщения ${JSON.stringify(chatsOf(env))}`);
      // Устаревшее волокно писало бы в журнал строку, а не аргументы: взяты актуальные пропсы.
      check(JSON.stringify(fibers.selected) === JSON.stringify([['/ws', 'sess-b', '  ']]), `взяты устаревшие пропсы: ${JSON.stringify(fibers.selected)}`);
    },
  ],
  [
    'отказ вызовов вендора обещанием не рвёт страницу',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, '/ws:sess-a'), 'sess-a');
      env.showPage('chat', ['.lucide-arrow-left']);
      // И выбор, и переключатель вернули отклонённые обещания: вызовы вендора получают catch, отказ — внутреннее дело
      // страницы; без перехвата он уходит в глобальную ошибку.
      fiberShell(env, { fail: 'reject' });
      env.window.ZcodeShim.open({ key: '/ws:sess-b' });
      const named = await waitFor(() => chatsOf(env).some((message) => message.title === 'Бета'), 800);
      check(named && paneOf(env) === 'sess-b', `страница не переключилась: панель ${paneOf(env)}, сообщения ${JSON.stringify(chatsOf(env))}`);
    },
  ],
  // Запасные случаи: путь «домой → клик по строке» остаётся там, где прямому нечего делать.
  [
    'задачи нет в дереве — путь прежний',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, '/ws:sess-a'), 'sess-a');
      const [home] = env.showPage('chat', ['.lucide-arrow-left']);
      const fibers = fiberShell(env);
      env.window.ZcodeShim.open({ key: 'ws:no-such', title: 'Запрошенный' });
      const left = await waitFor(() => home.clicks === 1, 1300);
      check(
        left && fibers.selected.length === 0 && fibers.notified.length === 0 && !env.diags().includes('open_direct'),
        `чужой ключ ушёл в выбор вендора: ${JSON.stringify(fibers.selected)}, «домой» ${home.clicks}, ${env.diags()}`,
      );
      env.showPage('home');
      env.add('Запрошенный', false);
      await waitFor(() => env.clicks.length === 2, 1300);
      check(env.clicks[1] === 'Запрошенный', `после возврата к списку открыт не тот чат: ${env.clicks}`);
    },
  ],
  [
    'со страницы списка путь прежний',
    async (shim) => {
      const env = makeEnv(shim);
      env.showPage('home');
      const row = env.add('Запрошенный', false, false, '/ws:sess-b');
      const fibers = fiberShell(env);
      env.window.ZcodeShim.open({ key: '/ws:sess-b' });
      await waitFor(() => env.clicks.length === 1, 1300);
      check(
        env.clicked[0] === row && fibers.selected.length === 0 && fibers.notified.length === 0 && !env.diags().includes('open_direct'),
        `на списке сработал прямой путь: ${JSON.stringify(fibers.notified)}`,
      );
    },
  ],
  [
    'запрос без названия идёт прежним путём',
    async (shim) => {
      const env = makeEnv(shim);
      const [home] = env.showPage('chat', ['.lucide-arrow-left']);
      const fibers = fiberShell(env);
      // Уведомление о единственном ожидающем чате: какой чат, знает только список.
      env.window.ZcodeShim.open({ pending: true });
      await waitFor(() => env.diags().includes('back_home'), 1300);
      env.showPage('home');
      env.add('Запрошенный', false, true);
      await waitFor(() => env.clicks.length === 1, 1300);
      check(home.clicks === 1 && env.clicks.join() === 'Запрошенный' && fibers.selected.length === 0 && fibers.notified.length === 0, `запрос без названия: ${env.clicks}, ${env.diags()}`);
    },
  ],
  [
    'без волокон оболочки путь прежний',
    async (shim) => {
      const env = makeEnv(shim);
      const [home] = env.showPage('chat', ['.lucide-arrow-left']);
      // Ручек нет — широкий экран без оболочки или другая сборка вендора.
      env.window.ZcodeShim.open({ key: '/ws:sess-b', title: 'Бета' });
      await waitFor(() => home.clicks === 1, 1300);
      env.showPage('home');
      env.add('Бета', false, false, '/ws:sess-b');
      await waitFor(() => env.clicks.length === 1, 1300);
      check(env.clicked[0].key === '/ws:sess-b', `без волокон открыт не тот чат: ${env.clicks}`);
    },
  ],
  [
    'дерева задач нет — путь прежний',
    async (shim) => {
      const env = makeEnv(shim);
      const [home] = env.showPage('chat', ['.lucide-arrow-left']);
      const fibers = fiberShell(env, { provider: false });
      env.window.ZcodeShim.open({ key: '/ws:sess-b', title: 'Бета' });
      await waitFor(() => home.clicks === 1, 1300);
      env.showPage('home');
      env.add('Бета', false, false, '/ws:sess-b');
      await waitFor(() => env.clicks.length === 1, 1300);
      check(env.clicked[0].key === '/ws:sess-b' && fibers.selected.length === 0 && fibers.notified.length === 0, `без дерева задач: ${JSON.stringify(fibers.notified)}`);
    },
  ],
  [
    'сбой обработчика не уходит на страницу и оставляет прежний путь',
    async (shim) => {
      const env = makeEnv(shim, undefined, { manualOpen: true, manualDirect: true });
      const [home] = env.showPage('chat', ['.lucide-arrow-left']);
      const fibers = fiberShell(env, { fail: 'throw' });
      // Исключение в коде вендора не должно доходить до приложения.
      let escaped = null;
      try {
        env.window.ZcodeShim.open({ key: '/ws:sess-b', title: 'Бета' });
      } catch (error) {
        escaped = error;
      }
      check(escaped === null && fibers.selected.length === 1, `исключение выбора задачи ушло в приложение: ${escaped}`);
      check(env.diags().includes('open_direct') && home.clicks === 0, `до окна слежения нажата кнопка «домой»: ${home.clicks}, ${env.diags()}`);
      // Вендор бросил и не переключил: по истечении окна (десять шагов слежения) — возврат к списку и клик по строке.
      // Первый шаг ожидания списка нажимает «домой», на втором находится строка.
      for (let step = 0; step < 10; step += 1) env.directStep();
      env.openStep();
      const left = home.clicks === 1;
      env.showPage('home');
      env.add('Бета', false, false, '/ws:sess-b');
      env.openStep();
      await waitFor(() => env.clicks.length === 1, 1300);
      check(
        left && env.clicked[0].key === '/ws:sess-b' && env.diags().includes('open_found'),
        `после сбоя обработчика: ${env.clicks}, счётчики ${env.diags()}`,
      );
    },
  ],
  [
    'тихий отказ не называет неоткрытый чат и ведёт прежним путём',
    async (shim) => {
      const env = makeEnv(shim, undefined, { manualOpen: true, manualDirect: true });
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, '/ws:sess-a'), 'sess-a');
      const [home] = env.showPage('chat', ['.lucide-arrow-left']);
      const fibers = fiberShell(env, { fail: 'quiet' });
      env.window.ZcodeShim.open({ key: '/ws:sess-b', title: 'Бета' });
      check(fibers.selected.length === 1 && env.listenerCount('pointerdown') === 1, `выбор не дошёл до вендора или нет слушателя отмены: ${JSON.stringify(fibers.selected)}, слушателей ${env.listenerCount('pointerdown')}`);
      env.mutate();
      // Отложенный проход шима по странице успевает, как и по времени; затем восемь шагов слежения — 2,4 секунды
      // из трёх.
      await wait(200);
      for (let step = 0; step < 8; step += 1) env.directStep();
      // В окне слежения (3 секунды) страница осталась в прежнем чате: приложению назван он, записи — о нём.
      check(home.clicks === 0 && !chatsOf(env).some((message) => message.title === 'Бета'), `в окне слежения нажата кнопка «домой»: ${home.clicks}, ${JSON.stringify(chatsOf(env))}`);
      check(env.saved() === 'Альфа', `запись последнего чата переписана: ${env.store[LAST_KEY]}`);
      const open = openChatOf(env);
      check(open && open.key === '/ws:sess-a' && open.session === 'sess-a', `запись открытого чата рассогласована: ${JSON.stringify(open)}`);
      // По истечении окна — прежний путь: возврат к списку и клик по строке, тот же, что без прямого переключения.
      // Ещё два шага — окно кончилось, запасный путь начался; первый шаг ожидания списка нажимает «домой».
      for (let step = 0; step < 2; step += 1) env.directStep();
      env.openStep();
      const left = home.clicks === 1;
      // Слушатель один, как в браузере: повторная постановка того же слушателя ничего не меняет.
      check(
        left && env.listenerCount('pointerdown') === 1 && env.listenerCount('keydown') === 1,
        `запасный путь: «домой» ${home.clicks}, слушателей ${env.listenerCount('pointerdown')}, ${env.listenerCount('keydown')}`,
      );
      env.showPage('home');
      env.add('Бета', false, false, '/ws:sess-b');
      env.openStep();
      await waitFor(() => env.clicks.length === 2, 1300);
      check(env.clicks[1] === 'Бета', `запасный путь открыл не тот чат: ${env.clicks}`);
      check(
        times(env, 'open_direct') === 1 && times(env, 'back_home') === 1 && env.diags().includes('open_found') && !env.diags().includes('open_cancelled'),
        `счётчики: ${env.diags()}`,
      );
      check(env.listenerCount('pointerdown') === 0 && env.listenerCount('keydown') === 0, `после запасного пути слушатели отмены не сняты: ${env.listenerCount('pointerdown')}`);
    },
  ],
  [
    'действие пользователя в окне слежения отменяет запрос и запасный путь',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, '/ws:sess-a'), 'sess-a');
      const [home] = env.showPage('chat', ['.lucide-arrow-left']);
      fiberShell(env, { fail: 'quiet' });
      env.window.ZcodeShim.open({ key: '/ws:sess-b', title: 'Бета' });
      // Вендор ещё не переключил: первое действие пользователя отменяет запрос.
      env.fire('pointerdown');
      check(env.diags().includes('open_cancelled') && env.listenerCount('pointerdown') === 0, `нажатие не отменило запрос: ${env.diags()}, слушателей ${env.listenerCount('pointerdown')}`);
      // Запасный путь не запускается: по истечении окна страница не ушла к списку.
      await wait(3500);
      check(home.clicks === 0 && env.clicks.length === 1 && !env.diags().includes('open_found'), `запасный путь запущен после отмены: «домой» ${home.clicks}, счётчики ${env.diags()}`);
    },
  ],
  [
    'по названию ключ того же вида, что последняя строка',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      // Вид списка «по группам»: нажатая строка дала кодированный ключ.
      await enterChat(env, env.add('Альфа', false, false, groupedKey(TASKS[0])), 'sess-a');
      env.showPage('chat', ['.lucide-arrow-left']);
      fiberShell(env);
      env.window.ZcodeShim.open({ title: 'Бета' });
      const named = await waitFor(() => chatsOf(env).some((message) => message.title === 'Бета'), 800);
      check(named && paneOf(env) === 'sess-b', `страница не переключилась: панель ${paneOf(env)}, сообщения ${JSON.stringify(chatsOf(env))}`);
      const last = chatsOf(env).at(-1);
      // Ключа в запросе не было: шим называет чат ключом того же вида, что дала бы строка этого списка.
      check(last.key === groupedKey(TASKS[1]), `ключ не того вида, что строка списка: ${JSON.stringify(chatsOf(env))}`);
    },
  ],
  [
    'название с лишними пробелами находится и записывается нормализованно',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, '/ws:sess-a'), 'sess-a');
      const [home] = env.showPage('chat', ['.lucide-arrow-left']);
      // В дереве задачи название с переносами и двойными пробелами; строка списка показала бы его свёрнутым.
      const spaced = TASKS.concat([{ taskId: 'sess-d', title: '  Дельта\n  с   пробелами  ', workspacePath: '/ws', workspaceIdentity: '' }]);
      const fibers = fiberShell(env, { tasks: spaced });
      env.window.ZcodeShim.open({ title: 'Дельта с пробелами' });
      const named = await waitFor(() => chatsOf(env).some((message) => message.title === 'Дельта с пробелами'), 800);
      check(named && home.clicks === 0 && fibers.selected.length === 1 && fibers.selected[0][1] === 'sess-d', `нажата кнопка «домой»: ${home.clicks}, выбор ${JSON.stringify(fibers.selected)}, панель ${paneOf(env)}`);
      const last = chatsOf(env).at(-1);
      check(last.key === '/ws:sess-d' && last.title === 'Дельта с пробелами', `приложению назван не тот чат: ${JSON.stringify(chatsOf(env))}`);
    },
  ],
  [
    'после возврата к списку задача прямого переключения снимается',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, '/ws:sess-a'), 'sess-a');
      env.showPage('chat', ['.lucide-arrow-left']);
      fiberShell(env);
      env.window.ZcodeShim.open({ key: '/ws:sess-b', title: 'Бета' });
      const named = await waitFor(() => chatsOf(env).some((message) => message.title === 'Бета'), 800);
      check(named && paneOf(env) === 'sess-b', `страница не переключилась: панель ${paneOf(env)}, сообщения ${JSON.stringify(chatsOf(env))}`);
      // Пользователь вернулся к списку и открыл тот же чат нажатием строки — в виде «по группам».
      env.showPage('home');
      env.mutate();
      await waitFor(() => chatsOf(env)[chatsOf(env).length - 1].open === undefined, 800);
      await enterChat(env, env.add('Бета', false, false, groupedKey(TASKS[1])), 'sess-b');
      // Сообщения чата уже были: ждём прохода, на котором шим называет чат нажатой строки.
      await waitFor(() => chatsOf(env)[chatsOf(env).length - 1].open === 1, 800);
      const last = chatsOf(env)[chatsOf(env).length - 1];
      check(last.key === groupedKey(TASKS[1]), `нажатая строка не назвала чат: ${JSON.stringify(chatsOf(env))}`);
    },
  ],
  [
    'по названию ключ того же вида, что последняя строка, и при чате из черновика',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, groupedKey(TASKS[0])), 'sess-a');
      // Открытый чат родился из черновика: у него нет ключа строки, а последняя нажатая строка — вида «по группам».
      env.pane('draft');
      env.mutate();
      await waitFor(() => chatsOf(env).length > 1, 800);
      env.reactPage().set([session('sess-new', 'Новый чат')]);
      env.pane('sess-new');
      env.mutate();
      await wait(400);
      env.indexTick();
      fiberShell(env);
      env.window.ZcodeShim.open({ title: 'Бета' });
      const named = await waitFor(() => chatsOf(env).some((message) => message.title === 'Бета'), 800);
      check(named && paneOf(env) === 'sess-b', `страница не переключилась: панель ${paneOf(env)}, сообщения ${JSON.stringify(chatsOf(env))}`);
      const last = chatsOf(env).at(-1);
      check(last.key === groupedKey(TASKS[1]), `ключ не того вида, что строка списка: ${JSON.stringify(chatsOf(env))}`);
    },
  ],
  [
    'переключение без мутаций называет чат',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, '/ws:sess-a'), 'sess-a');
      env.showPage('chat', ['.lucide-arrow-left']);
      // Панель сменилась без мутаций списка детей: наблюдатель DOM такой перемены не видит — шим смотрит на панель сам.
      fiberShell(env);
      env.window.ZcodeShim.open({ key: '/ws:sess-b', title: 'Бета' });
      const named = await waitFor(() => chatsOf(env).some((message) => message.title === 'Бета'), 1500);
      check(named && paneOf(env) === 'sess-b', `без мутаций чат не назван: панель ${paneOf(env)}, ${JSON.stringify(chatsOf(env))}`);
    },
  ],
  [
    'задача без названия идёт прежним путём',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, '/ws:sess-a'), 'sess-a');
      const [home] = env.showPage('chat', ['.lucide-arrow-left']);
      // Чат без названия сообщением не называется (инвариант 25): прямой путь такую задачу не открывает.
      const untitled = TASKS.concat([{ taskId: 'sess-e', title: '   ', workspacePath: '/ws', workspaceIdentity: '' }]);
      const fibers = fiberShell(env, { tasks: untitled });
      env.window.ZcodeShim.open({ key: '/ws:sess-e' });
      check(
        fibers.selected.length === 0 && fibers.notified.length === 0 && !env.diags().includes('open_direct'),
        `задача без названия открыта напрямую: ${JSON.stringify(fibers.notified)}, ${env.diags()}`,
      );
      const left = await waitFor(() => home.clicks === 1, 1300);
      check(left, `прежний путь не пошёл: «домой» ${home.clicks}`);
    },
  ],
  // Другое рабочее пространство: шим повторяет ветку вендора из его функции открытия задачи — уведомление с флагом,
  // состояние переключения и переключатель с ключом пространства, задачей и намерением навигации «чат», — без
  // показа списка. Переключатель ждёт моста, затем вендор пересоздаёт приложение: страницу чата на время сменяет
  // экран загрузки, а чат называет ожидание — задача запроса.
  [
    'задача другого рабочего пространства открывается напрямую',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, '/ws:sess-a'), 'sess-a');
      const [home] = env.showPage('chat', ['.lucide-arrow-left']);
      const fibers = fiberShell(env);
      env.window.ZcodeShim.open({ key: groupedKey(TASKS[2]), title: 'Гамма', id: 'sess-c' });
      const named = await waitFor(() => chatsOf(env).some((message) => message.title === 'Гамма'), 800);
      check(
        named && paneOf(env) === 'sess-c',
        `чужое пространство не открыто напрямую: панель ${paneOf(env)}, сообщения ${JSON.stringify(chatsOf(env))}`,
      );
      // Вызовы — те же и в том же порядке, что делает вендор по клику по строке чужого пространства: уведомление с
      // флагом, состояние переключения, переключатель. У задачи нет хоста и отметки непрочитанного — аргументов два.
      check(fibers.order.join() === 'notice,switching,workspace', `вызовы вендора в ином порядке: ${JSON.stringify(fibers.order)}`);
      check(JSON.stringify(fibers.notified) === JSON.stringify([{ crossWorkspace: true }]), `уведомление вендора иное: ${JSON.stringify(fibers.notified)}`);
      check(
        fibers.switches.length === 1 && fibers.switches[0] === true,
        `состояние переключения иное: ${JSON.stringify(fibers.switches)}`,
      );
      check(
        fibers.workspaces.length === 1 &&
          fibers.workspaces[0][0] === 'other-host' &&
          JSON.stringify(fibers.workspaces[0][1]) === JSON.stringify({ taskId: 'sess-c', mobileNavigationIntent: 'chat' }),
        `переключатель вызван иначе: ${JSON.stringify(fibers.workspaces)}`,
      );
      const last = chatsOf(env).at(-1);
      // Строку никто не нажимал: чат назван ключом и названием запроса.
      check(last.key === groupedKey(TASKS[2]) && last.id === 'sess-c' && last.open === 1, `приложению назван не тот чат: ${JSON.stringify(chatsOf(env))}`);
      check(!chatsOf(env).some((message) => message.open === undefined), `приложению сообщён возврат к списку: ${JSON.stringify(chatsOf(env))}`);
      check(
        env.diags().includes('open_direct') && !env.diags().includes('back_home') && home.clicks === 0 && env.clicks.length === 1,
        `список показан: «домой» ${home.clicks}, кликов по строкам ${env.clicks.length}, счётчики ${env.diags()}`,
      );
      // После переключения слушатели отмены сняты: действие пользователя не отменяет законченный запрос.
      env.fire('pointerdown');
      check(
        !env.diags().includes('open_cancelled') && env.listenerCount('pointerdown') === 0 && env.listenerCount('keydown') === 0,
        `после переключения слушатели отмены остались: ${env.listenerCount('pointerdown')}, ${env.diags()}`,
      );
    },
  ],
  [
    'с черновика чужое пространство открывается напрямую',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, '/ws:sess-a'), 'sess-a');
      env.showPage('chat', ['.lucide-arrow-left']);
      env.pane('draft');
      env.mutate();
      await waitFor(() => chatsOf(env).length > 1, 800);
      const fibers = fiberShell(env);
      env.window.ZcodeShim.open({ key: 'other-host:sess-c', title: 'Гамма', id: 'sess-c' });
      const named = await waitFor(() => chatsOf(env).some((message) => message.title === 'Гамма'), 800);
      check(named && paneOf(env) === 'sess-c', `из черновика не переключено: панель ${paneOf(env)}, сообщения ${JSON.stringify(chatsOf(env))}`);
      const last = chatsOf(env).at(-1);
      check(last.key === 'other-host:sess-c' && last.id === 'sess-c', `из черновика назван не тот чат: ${JSON.stringify(chatsOf(env))}`);
      check(
        fibers.order.join() === 'notice,switching,workspace' && !env.diags().includes('back_home'),
        `вызовы ${JSON.stringify(fibers.order)}, счётчики ${env.diags()}`,
      );
    },
  ],
  [
    'аргументы переключателя — ключ пространства, хост задачи и отметка непрочитанного',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, '/ws:sess-a'), 'sess-a');
      env.showPage('chat', ['.lucide-arrow-left']);
      // Задача чужого пространства лежит на другом компьютере (hostId) и помечена компьютером непросмотренной.
      const remote = { taskId: 'sess-x', title: 'Кси', hostId: 'remote-1', workspacePath: '/other', workspaceIdentity: 'other-host', unreadAt: 456 };
      const fibers = fiberShell(env, { tasks: TASKS.concat([remote]) });
      env.window.ZcodeShim.open({ key: 'other-host:sess-x', title: 'Кси', id: 'sess-x' });
      const opened = await waitFor(() => paneOf(env) === 'sess-x', 800);
      // Как у вендора по клику по строке: задача, хост задачи, намерение навигации «чат», затем отметка — по ней мост
      // помечает задачу прочитанной. Задача открыта и аргументы те же.
      check(
        opened &&
          fibers.workspaces.length === 1 &&
          fibers.workspaces[0][0] === 'other-host' &&
          JSON.stringify(fibers.workspaces[0][1]) ===
            JSON.stringify({ taskId: 'sess-x', taskHostId: 'remote-1', mobileNavigationIntent: 'chat', markTaskReadExpectedUnreadAt: 456 }),
        `задача чужого пространства не открыта: панель ${paneOf(env)}; аргументы переключателя иные: ${JSON.stringify(fibers.workspaces)}`,
      );
    },
  ],
  [
    'пока грузится новое приложение, приложению не сообщён ни список, ни прежний чат',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, '/ws:sess-a'), 'sess-a');
      env.showPage('chat', ['.lucide-arrow-left']);
      // Новое приложение полсекунды рисует экран загрузки: страницы чата нет — это не возврат к списку.
      fiberShell(env, { load: 500 });
      env.window.ZcodeShim.open({ key: 'other-host:sess-c', title: 'Гамма', id: 'sess-c' });
      await waitFor(() => env.shell === null, 400);
      await wait(350);
      check(
        env.shell === null && !chatsOf(env).some((message) => message.title === 'Гамма'),
        `переключатель не ждал загрузки: страница ${env.shell && env.shell.page}, сообщения ${JSON.stringify(chatsOf(env))}`,
      );
      check(!chatsOf(env).some((message) => message.open === undefined), `во время загрузки приложению сообщён возврат к списку: ${JSON.stringify(chatsOf(env))}`);
      const named = await waitFor(() => chatsOf(env).some((message) => message.title === 'Гамма'), 1500);
      const last = chatsOf(env).at(-1);
      check(
        named && paneOf(env) === 'sess-c' && last.key === 'other-host:sess-c' && last.id === 'sess-c' && !chatsOf(env).some((message) => message.open === undefined),
        `после загрузки назван не тот чат или сообщён список: панель ${paneOf(env)}, сообщения ${JSON.stringify(chatsOf(env))}`,
      );
      check(!env.diags().includes('back_home'), `нажата кнопка «домой»: ${env.diags()}`);
    },
  ],
  [
    'медленный переключатель: запасный путь не нажимает «домой» посреди переключения',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, '/ws:sess-a'), 'sess-a');
      const [home] = env.showPage('chat', ['.lucide-arrow-left']);
      // Мост отвечает через 4 секунды — дольше окна слежения (3 секунды).
      fiberShell(env, { delay: 4000 });
      env.window.ZcodeShim.open({ key: 'other-host:sess-c', title: 'Гамма', id: 'sess-c' });
      await wait(3600);
      check(
        home.clicks === 0 && !env.diags().includes('back_home') && paneOf(env) === 'sess-a',
        `посреди переключения нажата кнопка «домой»: ${home.clicks}, панель ${paneOf(env)}, счётчики ${env.diags()}`,
      );
      const named = await waitFor(() => chatsOf(env).some((message) => message.title === 'Гамма'), 2000);
      const last = chatsOf(env).at(-1);
      check(
        named && paneOf(env) === 'sess-c' && last.key === 'other-host:sess-c' && !env.diags().includes('back_home'),
        `медленное переключение не окончилось чатом: панель ${paneOf(env)}, сообщения ${JSON.stringify(chatsOf(env))}, счётчики ${env.diags()}`,
      );
      await wait(700);
      check(env.listenerCount('pointerdown') === 0, `после переключения слушатели отмены остались: ${env.listenerCount('pointerdown')}`);
    },
  ],
  [
    'отказ переключателя отклонённым обещанием не рвёт страницу и снимает состояние',
    async (shim) => {
      const env = makeEnv(shim, undefined, { manualOpen: true, manualDirect: true });
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, '/ws:sess-a'), 'sess-a');
      const [home] = env.showPage('chat', ['.lucide-arrow-left']);
      const fibers = fiberShell(env, { other: 'reject' });
      // Отказ переключателя — внутреннее дело шима: необработанным он ушёл бы на страницу.
      const escaped = [];
      const fatal = process.listeners('unhandledRejection');
      process.removeAllListeners('unhandledRejection');
      process.on('unhandledRejection', (error) => escaped.push(error.message));
      env.window.ZcodeShim.open({ key: 'other-host:sess-c', title: 'Гамма', id: 'sess-c' });
      // Отказ приходит следующей задачей цикла; необработанным он ушёл бы событием процесса в том же обороте.
      // Дальше — окно слежения (десять шагов) и два шага запасного пути: их не должно быть.
      await wait(200);
      for (let step = 0; step < 10; step += 1) env.directStep();
      for (let step = 0; step < 2; step += 1) env.openStep();
      process.removeAllListeners('unhandledRejection');
      fatal.forEach((listener) => process.on('unhandledRejection', listener));
      check(escaped.length === 0, `отказ переключателя ушёл на страницу необработанным: ${JSON.stringify(escaped)}`);
      check(JSON.stringify(fibers.switches) === JSON.stringify([true, false]), `состояние переключения не снято: ${JSON.stringify(fibers.switches)}`);
      check(
        paneOf(env) === 'sess-a' && home.clicks === 0 && !env.diags().includes('back_home') && !env.diags().includes('open_found'),
        `после отказа страница ушла из чата: панель ${paneOf(env)}, «домой» ${home.clicks}, счётчики ${env.diags()}`,
      );
      check(!chatsOf(env).some((message) => message.id === 'sess-c'), `после отказа приложению назван неоткрытый чат: ${JSON.stringify(chatsOf(env))}`);
      check(env.listenerCount('pointerdown') === 0 && env.listenerCount('keydown') === 0, `после отказа слушатели отмены остались: ${env.listenerCount('pointerdown')}`);
      // Запрос окончен: возврат к списку снова сообщается приложению.
      env.showPage('home');
      env.mutate();
      const left = await waitFor(() => chatsOf(env).length > 0 && chatsOf(env).at(-1).open === undefined, 800);
      check(left, `после отказа возврат к списку не сообщён: ${JSON.stringify(chatsOf(env))}`);
    },
  ],
  [
    'отказ переключателя исключением при вызове не рвёт страницу',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, '/ws:sess-a'), 'sess-a');
      const [home] = env.showPage('chat', ['.lucide-arrow-left']);
      // Другая сборка вендора: переключатель не async и бросает при вызове.
      const fibers = fiberShell(env, { other: 'throw' });
      let thrown = null;
      try {
        env.window.ZcodeShim.open({ key: 'other-host:sess-c', title: 'Гамма', id: 'sess-c' });
      } catch (error) {
        thrown = error;
      }
      await wait(700);
      check(
        thrown === null && JSON.stringify(fibers.switches) === JSON.stringify([true, false]),
        `исключение переключателя ушло в приложение или состояние не снято: ${thrown}, ${JSON.stringify(fibers.switches)}`,
      );
      check(
        paneOf(env) === 'sess-a' && home.clicks === 0 && !env.diags().includes('back_home') && env.listenerCount('pointerdown') === 0,
        `после исключения страница ушла из чата: панель ${paneOf(env)}, «домой» ${home.clicks}, счётчики ${env.diags()}`,
      );
    },
  ],
  [
    'тихий отказ переключателя ведёт запасным путём',
    async (shim) => {
      const env = makeEnv(shim, undefined, { manualOpen: true, manualDirect: true });
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, '/ws:sess-a'), 'sess-a');
      const [home] = env.showPage('chat', ['.lucide-arrow-left']);
      // Переключатель ответил, а приложение не пересоздано: страница в прежнем чате.
      fiberShell(env, { other: 'quiet' });
      env.window.ZcodeShim.open({ key: 'other-host:sess-c', title: 'Гамма', id: 'sess-c' });
      env.mutate();
      // Переключатель отвечает следующей задачей цикла — слежение начинается заново; отложенный проход шима по
      // странице успевает, как и по времени. Затем восемь шагов слежения — 2,4 секунды из трёх.
      await wait(200);
      for (let step = 0; step < 8; step += 1) env.directStep();
      check(home.clicks === 0 && !chatsOf(env).some((message) => message.title === 'Гамма'), `в окне слежения нажата кнопка «домой»: ${home.clicks}, сообщения ${JSON.stringify(chatsOf(env))}`);
      // Ещё два шага — окно кончилось, запасный путь начался; первый шаг ожидания списка нажимает «домой».
      for (let step = 0; step < 2; step += 1) env.directStep();
      env.openStep();
      const left = home.clicks === 1;
      env.showPage('home');
      env.add('Гамма', false, false, 'other-host:sess-c');
      env.openStep();
      await waitFor(() => env.clicks.length === 2, 1300);
      // Строку нажал запасный путь: вендор открывает задачу — панель меняет страница.
      env.showPage('chat', ['.lucide-arrow-left']);
      env.pane('sess-c');
      env.mutate();
      const named = await waitFor(() => chatsOf(env).some((message) => message.title === 'Гамма'), 800);
      check(
        left && env.clicks[1] === 'Гамма' && env.diags().includes('open_found'),
        `запасный путь не открыл чужой чат: «домой» ${home.clicks}, ${env.clicks}, счётчики ${env.diags()}`,
      );
      const last = chatsOf(env).at(-1);
      check(named && last.key === 'other-host:sess-c' && last.id === 'sess-c', `запасным путём назван не тот чат: ${JSON.stringify(chatsOf(env))}`);
      check(times(env, 'open_direct') === 1 && times(env, 'back_home') === 1, `счётчики: ${env.diags()}`);
    },
  ],
  [
    'пересоздание без задачи ведёт запасным путём',
    async (shim) => {
      const env = makeEnv(shim, undefined, { manualOpen: true, manualDirect: true });
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, '/ws:sess-a'), 'sess-a');
      env.showPage('chat', ['.lucide-arrow-left']);
      // Приложение пересоздано без задачи: черновик нового пространства. Чата в нём нет — запасный путь: возврат к
      // списку и строка.
      fiberShell(env, { other: 'lost' });
      env.window.ZcodeShim.open({ key: 'other-host:sess-c', title: 'Гамма', id: 'sess-c' });
      const draft = await waitFor(() => paneOf(env) === 'draft', 400);
      env.mutate();
      // Отложенный проход шима по странице успевает, как и по времени; затем семь шагов слежения — 2,1 секунды
      // из трёх.
      await wait(200);
      for (let step = 0; step < 7; step += 1) env.directStep();
      const reported = chatsOf(env)[chatsOf(env).length - 1];
      check(draft && !env.diags().includes('back_home'), `пересоздание без задачи не показано: панель ${paneOf(env)}, счётчики ${env.diags()}`);
      // Приложению сообщено состояние страницы — черновик, а не прежний чат.
      check(
        reported && reported.open === 1 && reported.id === null,
        `на черновике приложению назван прежний чат: ${JSON.stringify(chatsOf(env))}`,
      );
      // Ещё три шага — окно кончилось, запасный путь начался; первый шаг ожидания списка нажимает «домой».
      for (let step = 0; step < 3; step += 1) env.directStep();
      env.openStep();
      const left = env.diags().includes('back_home');
      env.showPage('home');
      env.add('Гамма', false, false, 'other-host:sess-c');
      env.openStep();
      await waitFor(() => env.clicks.length === 2, 1300);
      env.showPage('chat', ['.lucide-arrow-left']);
      env.pane('sess-c');
      env.mutate();
      const named = await waitFor(() => chatsOf(env).some((message) => message.title === 'Гамма'), 800);
      check(
        left && env.clicks[1] === 'Гамма' && env.diags().includes('open_found') && named,
        `после пересоздания без задачи чат не открыт: ${env.clicks}, счётчики ${env.diags()}`,
      );
    },
  ],
  [
    'действие пользователя посреди переключения отменяет запрос, а чат после пересоздания назван верно',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, '/ws:sess-a'), 'sess-a');
      env.showPage('chat', ['.lucide-arrow-left']);
      fiberShell(env, { delay: 1200 });
      env.window.ZcodeShim.open({ key: 'other-host:sess-c', title: 'Гамма', id: 'sess-c' });
      // Вендор ждёт моста: первое действие пользователя отменяет запрос, а переключение не останавливает.
      env.fire('pointerdown');
      check(
        env.diags().includes('open_cancelled') && env.listenerCount('pointerdown') === 0,
        `нажатие не отменило запрос: ${env.diags()}, слушателей ${env.listenerCount('pointerdown')}`,
      );
      const named = await waitFor(() => chatsOf(env).some((message) => message.title === 'Гамма'), 2500);
      await wait(500);
      const last = chatsOf(env).at(-1);
      check(
        named && paneOf(env) === 'sess-c' && last.key === 'other-host:sess-c' && last.id === 'sess-c',
        `после отмены чат назван прежним или не назван: панель ${paneOf(env)}, сообщения ${JSON.stringify(chatsOf(env))}`,
      );
      check(!env.diags().includes('back_home') && !env.diags().includes('open_found'), `запасный путь запущен после отмены: ${env.diags()}`);
    },
  ],
  [
    'после отмены ответ переключателя не возрождает запасный путь',
    async (shim) => {
      const env = makeEnv(shim, undefined, { manualOpen: true, manualDirect: true });
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, '/ws:sess-a'), 'sess-a');
      env.showPage('chat', ['.lucide-arrow-left']);
      // Запрос отменён действием пользователя, а переключатель ответил после отмены — приложение пересоздано без
      // задачи: слежение не оживает, запасного пути нет.
      fiberShell(env, { other: 'lost', delay: 500 });
      env.window.ZcodeShim.open({ key: 'other-host:sess-c', title: 'Гамма', id: 'sess-c' });
      env.fire('pointerdown');
      const draft = await waitFor(() => paneOf(env) === 'draft', 800);
      env.mutate();
      // Переключатель заглушки ответил (он ждал по времени полсекунды — страница в черновике). Возрождённое окно
      // слежения (десять шагов) и два шага запасного пути прошли бы к этому времени.
      await wait(200);
      for (let step = 0; step < 10; step += 1) env.directStep();
      for (let step = 0; step < 2; step += 1) env.openStep();
      check(
        draft && !env.diags().includes('back_home') && !env.diags().includes('open_found') && paneOf(env) === 'draft',
        `после отмены запасный путь запущен: панель ${paneOf(env)}, счётчики ${env.diags()}`,
      );
    },
  ],
  [
    'новый запрос своего пространства посреди переключения: оба чата названы верно',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, '/ws:sess-a'), 'sess-a');
      env.showPage('chat', ['.lucide-arrow-left']);
      // Запрос моста новый запрос своего пространства не отменяет: чат B открывается выбором, затем вендор завершает
      // перекидывание — чат C.
      fiberShell(env, { delay: 1500 });
      env.window.ZcodeShim.open({ key: 'other-host:sess-c', title: 'Гамма', id: 'sess-c' });
      env.window.ZcodeShim.open({ key: '/ws:sess-b', title: 'Бета', id: 'sess-b' });
      const own = await waitFor(() => chatsOf(env).some((message) => message.title === 'Бета'), 800);
      await waitFor(() => paneOf(env) === 'sess-c', 2500);
      const crossed = await waitFor(() => chatsOf(env).some((message) => message.title === 'Гамма'), 800);
      await wait(600);
      const last = chatsOf(env).at(-1);
      check(
        own && paneOf(env) === 'sess-c' && crossed && last.key === 'other-host:sess-c' && last.id === 'sess-c',
        `после нового запроса чаты названы неверно: панель ${paneOf(env)}, сообщения ${JSON.stringify(chatsOf(env))}`,
      );
      check(
        !env.diags().includes('open_cancelled') && !env.diags().includes('back_home') && env.listenerCount('pointerdown') === 0,
        `слушатели отмены: ${env.listenerCount('pointerdown')}, счётчики ${env.diags()}`,
      );
    },
  ],
  [
    'два запроса чужого пространства подряд: ответ прежнего не трогает состояние нового',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, '/ws:sess-a'), 'sess-a');
      env.showPage('chat', ['.lucide-arrow-left']);
      // Второй запрос моста отменяет первый: тот отвечает отказом, пока идёт второй.
      const second = { taskId: 'sess-d', title: 'Дельта', workspacePath: '/other', workspaceIdentity: 'other-host' };
      const fibers = fiberShell(env, { tasks: TASKS.concat([second]) });
      env.window.ZcodeShim.open({ key: 'other-host:sess-c', title: 'Гамма', id: 'sess-c' });
      env.window.ZcodeShim.open({ key: 'other-host:sess-d', title: 'Дельта', id: 'sess-d' });
      const named = await waitFor(() => chatsOf(env).some((message) => message.title === 'Дельта'), 800);
      await wait(700);
      const last = chatsOf(env).at(-1);
      check(
        named && paneOf(env) === 'sess-d' && last.key === 'other-host:sess-d' && last.id === 'sess-d' && !chatsOf(env).some((message) => message.title === 'Гамма'),
        `второй запрос чужого пространства не выполнен: панель ${paneOf(env)}, сообщения ${JSON.stringify(chatsOf(env))}`,
      );
      check(
        fibers.workspaces.length === 2 && JSON.stringify(fibers.switches) === JSON.stringify([true, true]),
        `ответ прежнего переключения тронул состояние нового: ${JSON.stringify(fibers.switches)}`,
      );
      check(!env.diags().includes('back_home') && env.listenerCount('pointerdown') === 0, `счётчики ${env.diags()}, слушателей ${env.listenerCount('pointerdown')}`);
    },
  ],
  [
    'без переключателя у элемента чужое пространство идёт прежним путём',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, '/ws:sess-a'), 'sess-a');
      const [home] = env.showPage('chat', ['.lucide-arrow-left']);
      // Ручки переключателя нет — другая сборка вендора: прежний путь сразу, без окна слежения.
      const fibers = fiberShell(env, { switcher: false });
      env.window.ZcodeShim.open({ key: 'other-host:sess-c', title: 'Гамма', id: 'sess-c' });
      const left = await waitFor(() => home.clicks === 1, 1300);
      check(
        left && !env.diags().includes('open_direct') && fibers.notified.length === 0,
        `без переключателя: «домой» ${home.clicks}, счётчики ${env.diags()}, уведомления ${JSON.stringify(fibers.notified)}`,
      );
    },
  ],
  [
    'после открытого чата другого пространства возврат к списку сообщается приложению',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, '/ws:sess-a'), 'sess-a');
      env.showPage('chat', ['.lucide-arrow-left']);
      fiberShell(env);
      env.window.ZcodeShim.open({ key: 'other-host:sess-c', title: 'Гамма', id: 'sess-c' });
      const named = await waitFor(() => chatsOf(env).some((message) => message.title === 'Гамма'), 800);
      // Слежение окончено: прошло окно слежения.
      await wait(700);
      env.sent.length = 0;
      // Пользователь вернулся к списку кнопкой «домой».
      env.showPage('home');
      env.mutate();
      const left = await waitFor(() => chatsOf(env).length > 0 && chatsOf(env).at(-1).open === undefined, 800);
      check(
        named && paneOf(env) === 'sess-c' && left,
        `вокруг чата другого пространства: назван ${named}, панель ${paneOf(env)}, сообщения ${JSON.stringify(chatsOf(env))}`,
      );
    },
  ],
  [
    'чужое пространство по названию открывается напрямую с ключом строки обычного вида',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, '/ws:sess-a'), 'sess-a');
      env.showPage('chat', ['.lucide-arrow-left']);
      // Путь уведомлений: ключа у записи нет.
      const fibers = fiberShell(env);
      env.window.ZcodeShim.open({ title: 'Гамма' });
      const named = await waitFor(() => chatsOf(env).some((message) => message.title === 'Гамма'), 800);
      const last = chatsOf(env).at(-1);
      check(
        named && paneOf(env) === 'sess-c' && last.key === 'other-host:sess-c' && last.id === 'sess-c' && !env.diags().includes('back_home'),
        `по названию чужое пространство не открыто напрямую: панель ${paneOf(env)}, сообщения ${JSON.stringify(chatsOf(env))}`,
      );
      check(
        fibers.workspaces.length === 1 && fibers.workspaces[0][0] === 'other-host' && fibers.workspaces[0][1].taskId === 'sess-c',
        `переключатель вызван иначе: ${JSON.stringify(fibers.workspaces)}`,
      );
    },
  ],
  [
    'чужое пространство по идентификатору без ключа строки открывается напрямую',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, '/ws:sess-a'), 'sess-a');
      env.showPage('chat', ['.lucide-arrow-left']);
      // Список активных чатов открывает чат по названию и идентификатору сессии.
      fiberShell(env);
      env.window.ZcodeShim.open({ title: 'Гамма', id: 'sess-c' });
      const named = await waitFor(() => chatsOf(env).some((message) => message.title === 'Гамма'), 800);
      const last = chatsOf(env).at(-1);
      check(
        named && paneOf(env) === 'sess-c' && last.key === 'other-host:sess-c' && last.id === 'sess-c' && !env.diags().includes('back_home'),
        `по идентификатору чужое пространство не открыто напрямую: панель ${paneOf(env)}, сообщения ${JSON.stringify(chatsOf(env))}`,
      );
    },
  ],
  // Нажатая строка — ожидание: строка чужого пространства пересоздаёт приложение, и за время ожидания моста активная
  // строка списка (прежний чат) переписывала последний чат прежним. Переключение здесь делает страница.
  [
    'нажатая строка чужого пространства называет новый чат, а не активную строку',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', true, false, '/ws:sess-a'), 'sess-a');
      env.showPage('home');
      const foreign = env.add('Гамма', false, false, 'other-host:sess-c');
      env.mutate();
      await wait(300);
      // Пользователь нажал строку чужого пространства: вендор ждёт моста, список ещё показан — страница перерисовалась.
      foreign.click();
      env.mutate();
      await wait(300);
      // Мост ответил: приложение пересоздано с задачей.
      env.showPage('chat', ['.lucide-arrow-left']);
      env.pane('sess-c');
      env.mutate();
      const named = await waitFor(() => chatsOf(env).some((message) => message.id === 'sess-c'), 800);
      const last = chatsOf(env).at(-1);
      check(
        named && last.key === 'other-host:sess-c' && last.title === 'Гамма',
        `пересозданный чат назван прежним: ${JSON.stringify(chatsOf(env))}`,
      );
    },
  ],
  [
    'строка вида по группам тоже называет пересозданный чат',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', true, false, '/ws:sess-a'), 'sess-a');
      env.showPage('home');
      // Вид списка «по группам»: кодированный «<ключ проекта>\0<taskId>».
      const foreign = env.add('Гамма', false, false, groupedKey(TASKS[2]));
      env.mutate();
      await wait(300);
      foreign.click();
      env.mutate();
      await wait(300);
      env.showPage('chat', ['.lucide-arrow-left']);
      env.pane('sess-c');
      env.mutate();
      const named = await waitFor(() => chatsOf(env).some((message) => message.id === 'sess-c'), 800);
      const last = chatsOf(env).at(-1);
      check(
        named && last.key === groupedKey(TASKS[2]) && last.title === 'Гамма',
        `строка вида по группам не назвала чат: ${JSON.stringify(chatsOf(env))}`,
      );
    },
  ],
  [
    'страница ушла с чата во время слежения: запрос окончен без запасного пути',
    async (shim) => {
      const env = makeEnv(shim, undefined, { manualDirect: true });
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, '/ws:sess-a'), 'sess-a');
      env.showPage('chat', ['.lucide-arrow-left']);
      // Вендор принял вызов и не переключил, затем страница сама ушла к списку: запрос окончен без запасного пути.
      const fibers = fiberShell(env, { fail: 'quiet' });
      env.window.ZcodeShim.open({ key: '/ws:sess-b', title: 'Бета' });
      env.directStep();
      env.showPage('home');
      env.mutate();
      await wait(200);
      env.directStep();
      check(
        env.listenerCount('pointerdown') === 0 && env.listenerCount('keydown') === 0,
        `после ухода страницы слушатели отмены остались: ${env.listenerCount('pointerdown')}, счётчики ${env.diags()}`,
      );
      for (let step = 0; step < 10; step += 1) env.directStep();
      await wait(700);
      check(
        !env.diags().includes('open_found') && env.clicks.length === 1 && fibers.selected.length === 1,
        `уход страницы повёл запасным путём: клики ${env.clicks}, счётчики ${env.diags()}`,
      );
    },
  ],
  [
    'задача, открывшаяся на последнем шаге слежения, не ведёт запасным путём',
    async (shim) => {
      const env = makeEnv(shim, undefined, { manualDirect: true });
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, '/ws:sess-a'), 'sess-a');
      const [home] = env.showPage('chat', ['.lucide-arrow-left']);
      // Вендор принял вызов и медлит: девять шагов слежения панель показывает прежний чат.
      fiberShell(env, { fail: 'quiet' });
      env.window.ZcodeShim.open({ key: '/ws:sess-b', title: 'Бета' });
      for (let step = 0; step < 9; step += 1) env.directStep();
      // На десятом шаге задача открылась: чат назван, запасный путь не запускается.
      env.pane('sess-b');
      env.directStep();
      const named = await waitFor(() => chatsOf(env).some((message) => message.title === 'Бета'), 400);
      await wait(700);
      check(
        named && paneOf(env) === 'sess-b' && home.clicks === 0 && env.clicks.length === 1 && !env.diags().includes('open_found'),
        `задача последнего шага открыта запасным путём: «домой» ${home.clicks}, клики ${env.clicks}, счётчики ${env.diags()}`,
      );
      check(env.listenerCount('pointerdown') === 0, `слушатели отмены остались: ${env.listenerCount('pointerdown')}`);
    },
  ],
  [
    'системное «Назад» в окне слежения чужого пространства отменяет запрос',
    async (shim) => {
      const env = makeEnv(shim, undefined, { manualOpen: true, manualDirect: true });
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, '/ws:sess-a'), 'sess-a');
      env.showPage('chat', ['.lucide-arrow-left']);
      // Переключатель ответил, но приложение не пересоздано (тихий отказ): окно слежения идёт. Пользователь нажимает
      // системное «Назад»: кнопка «домой» нажимается синтетически, событий касания страница не получает.
      fiberShell(env, { other: 'quiet' });
      env.window.ZcodeShim.open({ key: 'other-host:sess-c', title: 'Гамма', id: 'sess-c' });
      const left = env.window.ZcodeShim.backHome();
      env.showPage('home');
      env.mutate();
      const reported = await waitFor(() => chatsOf(env).length > 0 && chatsOf(env).at(-1).open === undefined, 800);
      env.add('Гамма', false, false, 'other-host:sess-c');
      // Окно слежения и запасный путь прошли бы к этому времени.
      for (let step = 0; step < 10; step += 1) env.directStep();
      for (let step = 0; step < 2; step += 1) env.openStep();
      check(
        left && reported && env.diags().includes('open_cancelled'),
        `после «Назад» запрос не отменён: «назад» ${left}, список сообщён ${reported}, счётчики ${env.diags()}`,
      );
      check(env.clicks.length === 1 && !env.diags().includes('open_found'), `после «Назад» чат открыт сам: клики ${env.clicks}, счётчики ${env.diags()}`);
    },
  ],
  [
    'системное «Назад» отменяет ожидание строки',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, '/ws:sess-a'), 'sess-a');
      env.showPage('chat', ['.lucide-arrow-left']);
      // Задача без названия идёт прежним путём: «домой», затем строка. Пользователь нажимает системное «Назад».
      fiberShell(env, { tasks: [TASKS[0], { taskId: 'sess-b', title: '', workspacePath: '/ws', workspaceIdentity: '' }] });
      env.window.ZcodeShim.open({ key: '/ws:sess-b', title: 'Бета', id: 'sess-b' });
      const left = env.window.ZcodeShim.backHome();
      env.showPage('home');
      env.mutate();
      env.add('Бета', false, false, '/ws:sess-b');
      // Ожидание строки нашло бы строку к этому времени.
      await wait(1400);
      check(left && env.diags().includes('open_cancelled'), `после «Назад» ожидание строки не отменено: «назад» ${left}, счётчики ${env.diags()}`);
      check(env.clicks.length === 1 && !env.diags().includes('open_found'), `после «Назад» строка нажата: клики ${env.clicks}, счётчики ${env.diags()}`);
    },
  ],
  [
    'ответ переключения, сменённый новым запросом, не оживляет слежение',
    async (shim) => {
      const env = makeEnv(shim, undefined, { manualDirect: true });
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, '/ws:sess-a'), 'sess-a');
      env.showPage('chat', ['.lucide-arrow-left']);
      // Чужое пространство переключается медленно; новый запрос своего пространства вендор принял и не переключил:
      // его окно слежения идёт своим счётом.
      const fibers = fiberShell(env, { delay: 600, fail: 'quiet' });
      env.window.ZcodeShim.open({ key: 'other-host:sess-c', title: 'Гамма', id: 'sess-c' });
      env.window.ZcodeShim.open({ key: '/ws:sess-b', title: 'Бета' });
      for (let step = 0; step < 9; step += 1) env.directStep();
      // Переключатель прежнего запроса ответил: приложение пересоздано с его задачей.
      const recreated = await waitFor(() => paneOf(env) === 'sess-c', 800);
      await wait(250);
      // Десятый шаг окна нового запроса: окно не начиналось заново — идёт запасный путь.
      env.directStep();
      const left = await waitFor(() => env.diags().includes('back_home'), 1500);
      check(
        recreated && fibers.workspaces.length === 1 && fibers.selected.length === 1 && left,
        `окно нового запроса ожило ответом прежнего: пересоздано ${recreated}, вызовы ${JSON.stringify(fibers.order)}, счётчики ${env.diags()}`,
      );
    },
  ],
  [
    'рабочее пространство узнаётся по identity без краевых пробелов',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, '/ws:sess-a'), 'sess-a');
      env.showPage('chat', ['.lucide-arrow-left']);
      // Ключ пространства — identity без краевых пробелов, иначе путь: у задачи и у элемента сайдбара пути разные, identity один.
      const fibers = fiberShell(env, {
        tasks: [{ taskId: 'sess-x', title: 'Кси', workspacePath: '/elsewhere', workspaceIdentity: '  ws-host  ' }],
        workspace: { path: '/elsewhere-too', identity: 'ws-host' },
      });
      env.window.ZcodeShim.open({ title: 'Кси' });
      const named = await waitFor(() => chatsOf(env).some((message) => message.title === 'Кси'), 800);
      check(named && paneOf(env) === 'sess-x', `страница не переключилась: панель ${paneOf(env)}, сообщения ${JSON.stringify(chatsOf(env))}`);
      check(JSON.stringify(fibers.views) === JSON.stringify([['ws-host', 'sess-x']]), `состояние просмотра отдано не тому пространству: ${JSON.stringify(fibers.views)}`);
      const last = chatsOf(env).at(-1);
      check(last.key === 'ws-host:sess-x', `ключ строки построен не по identity: ${JSON.stringify(chatsOf(env))}`);
    },
  ],
  [
    'нет onSelectTask у элемента — путь прежний',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, '/ws:sess-a'), 'sess-a');
      const [home] = env.showPage('chat', ['.lucide-arrow-left']);
      // Ручки выбора нет — другая сборка вендора: прежний путь сразу, без окна слежения.
      const fibers = fiberShell(env, { select: false });
      env.window.ZcodeShim.open({ key: '/ws:sess-b', title: 'Бета' });
      const left = await waitFor(() => home.clicks === 1, 1300);
      check(left && !env.diags().includes('open_direct'), `нет выбора задачи, а «домой» ${home.clicks}, счётчики ${env.diags()}`);
      env.showPage('home');
      env.add('Бета', false, false, '/ws:sess-b');
      await waitFor(() => env.clicks.length === 2, 1300);
      check(env.clicks[1] === 'Бета' && fibers.notified.length === 0, `открыт не тот чат: ${env.clicks}, уведомления ${JSON.stringify(fibers.notified)}`);
    },
  ],
  [
    'без переключателя и уведомления переключение работает',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, '/ws:sess-a'), 'sess-a');
      env.showPage('chat', ['.lucide-arrow-left']);
      // Оба вызова необязательны: задачу выбирает один onSelectTask.
      const fibers = fiberShell(env, { switcher: false, notify: false });
      env.window.ZcodeShim.open({ key: '/ws:sess-b', title: 'Бета' });
      const named = await waitFor(() => chatsOf(env).some((message) => message.title === 'Бета'), 800);
      check(named && paneOf(env) === 'sess-b', `страница не переключилась: панель ${paneOf(env)}, сообщения ${JSON.stringify(chatsOf(env))}`);
      check(fibers.order.join() === 'select', `лишние вызовы вендора: ${JSON.stringify(fibers.order)}`);
    },
  ],
  [
    'широкое окно без оболочки — путь прежний',
    async (shim) => {
      const env = makeEnv(shim);
      env.showPage('home');
      const row = env.add('Запрошенный', false, false, '/ws:sess-b');
      fiberShell(env);
      // Окно шире 767 px: мобильной оболочки нет, прямому пути нет страницы чата.
      env.mobileViewport = false;
      env.shell = null;
      env.window.ZcodeShim.open({ key: '/ws:sess-b', title: 'Запрошенный' });
      await waitFor(() => env.clicks.length === 1, 1300);
      check(env.clicked[0] === row && !env.diags().includes('open_direct'), `широкое окно: ${env.clicks}, счётчики ${env.diags()}`);
    },
  ],
  [
    'новый запрос во время окна слежения заменяет прежний',
    async (shim) => {
      const env = makeEnv(shim, undefined, { manualOpen: true, manualDirect: true });
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, '/ws:sess-a'), 'sess-a');
      const [home] = env.showPage('chat', ['.lucide-arrow-left']);
      // Первый запрос вендор принял и не переключил; второй — задачи нет в дереве: прежний путь ждёт список.
      fiberShell(env, { fail: 'quiet' });
      env.window.ZcodeShim.open({ key: '/ws:sess-b', title: 'Бета' });
      env.window.ZcodeShim.open({ key: 'ws:no-such', title: 'Запрошенный' });
      // Первый шаг ожидания списка: из чата — возврат к списку кнопкой «домой».
      env.openStep();
      const left = home.clicks === 1;
      env.showPage('home');
      // Строки запрошенного в списке нет: прежний путь ждёт её дольше окна слежения первого запроса.
      for (let step = 0; step < 10; step += 1) env.directStep();
      for (let step = 0; step < 6; step += 1) env.openStep();
      check(
        left && env.listenerCount('pointerdown') === 1 && env.listenerCount('keydown') === 1,
        `окно слежения прежнего запроса сняло слушатели нового: ${env.listenerCount('pointerdown')}, ${env.listenerCount('keydown')}, ${env.diags()}`,
      );
      env.fire('pointerdown');
      check(
        env.diags().includes('open_cancelled') && env.listenerCount('pointerdown') === 0 && home.clicks === 1,
        `действие пользователя не отменило ожидание: ${env.diags()}, «домой» ${home.clicks}`,
      );
    },
  ],
  [
    'запрос текущего чата снимает окно слежения прямого переключения',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, '/ws:sess-a'), 'sess-a');
      const [home] = env.showPage('chat', ['.lucide-arrow-left']);
      // Вендор принял первый запрос и не переключил; затем приложению понадобился чат, который уже открыт.
      fiberShell(env, { fail: 'quiet' });
      env.window.ZcodeShim.open({ key: '/ws:sess-b', title: 'Бета' });
      env.window.ZcodeShim.open({ key: '/ws:sess-a', title: 'Альфа' });
      check(
        env.diags().includes('open_same') && env.listenerCount('pointerdown') === 0 && env.listenerCount('keydown') === 0,
        `запрос текущего чата оставил окно слежения: слушателей ${env.listenerCount('pointerdown')}, ${env.listenerCount('keydown')}, ${env.diags()}`,
      );
      // По истечении окна прежнего запроса страница не ушла к списку и не открыла другой чат.
      await wait(3500);
      check(
        home.clicks === 0 && env.clicks.length === 1 && paneOf(env) === 'sess-a' && !env.diags().includes('open_found'),
        `прежний запрос открыл другой чат: «домой» ${home.clicks}, панель ${paneOf(env)}, ${env.diags()}`,
      );
    },
  ],
  // Значки для интерфейса приложения: шим читает их из страницы — контуры из главного модуля, цвет по классу.
  [
    'значок берётся из главного модуля страницы',
    async (shim) => {
      const env = makeEnv(shim);
      iconPage(env);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      check(await iconsDone(env), `шим не ответил о значках: ${JSON.stringify(env.diags())}`);
      check(env.diags().includes('icons_ready'), `значок не найден в модуле страницы: ${JSON.stringify(env.diags())}`);
      const sent = iconsOf(env);
      check(
        sent.length === 8 && sent[0].name === 'smartphone' && JSON.stringify(sent[0].nodes) === JSON.stringify(PHONE_NODES),
        `контуры не те, что у компонента страницы: ${JSON.stringify(sent)}`,
      );
      // Шесть значков — из главного модуля, два — из его чанков, по очереди.
      check(
        sent.map((message) => message.name).join(',') ===
          'smartphone,message-circle-question-mark,shield-question-mark,clock-alert,hourglass,pin,loader-circle,triangle-alert',
        `значки ушли не в том составе или порядке: ${JSON.stringify(sent.map((message) => message.name))}`,
      );
    },
  ],
  // Песочных часов в главном модуле может не быть: остальные значки уходят, итог — icons_missing.
  [
    'главный модуль без песочных часов не даёт готовности значков',
    async (shim) => {
      const env = makeEnv(shim);
      const main = mainScript('noHourglass', 'index-AbCd1234.js', { chunks: true });
      env.mainScripts.push(main);
      env.preloads.push(...main.chunks);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      check(await iconsDone(env), `шим не ответил о значках: ${JSON.stringify(env.diags())}`);
      check(
        env.diags().includes('icons_missing') && !env.diags().includes('icons_ready'),
        `отсутствие песочных часов не названо потерей: ${JSON.stringify(env.diags())}`,
      );
      const names = iconsOf(env).filter((message) => message.nodes).map((message) => message.name).join(',');
      check(
        names === 'smartphone,message-circle-question-mark,shield-question-mark,clock-alert,pin,loader-circle,triangle-alert',
        `значки без песочных часов: ${names}`,
      );
    },
  ],
  [
    'цвет роли читается по классу страницы',
    async (shim) => {
      const env = makeEnv(shim);
      env.mainScripts.push(mainScript('ready'));
      // Цвет успеха страница задаёт классом; вычисленный стиль приходил бы oklch, в заглушке — rgb того же цвета.
      env.styles['text-success'] = { color: 'rgb(22, 163, 74)' };
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await iconsDone(env);
      const colors = iconsOf(env).filter((message) => message.color);
      check(
        colors.length === 1 && colors[0].name === 'success' && colors[0].color === '#16a34a',
        `цвет роли не прочитан: ${JSON.stringify(iconsOf(env))}`,
      );
      // Пробы цвета не остаются на странице.
      check(env.document.body.children.length === 0, `пробы цвета остались на странице: ${env.document.body.children.length}`);
    },
  ],
  [
    'цвет вопроса читается по классу страницы',
    async (shim) => {
      const env = makeEnv(shim);
      env.mainScripts.push(mainScript('ready'));
      // Жёлтый вопроса страница задаёт классом text-yellow-500: в заглушке — rgb того же цвета.
      env.styles['text-yellow-500'] = { color: 'rgb(240, 177, 0)' };
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await iconsDone(env);
      const colors = iconsOf(env).filter((message) => message.color);
      check(
        colors.length === 1 && colors[0].name === 'question' && colors[0].color === '#f0b100',
        `цвет вопроса не прочитан: ${JSON.stringify(iconsOf(env))}`,
      );
      // Пробы цвета не остаются на странице.
      check(env.document.body.children.length === 0, `пробы цвета остались на странице: ${env.document.body.children.length}`);
    },
  ],
  [
    'повторная настройка не грузит значки заново',
    async (shim) => {
      const env = makeEnv(shim);
      iconPage(env);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      env.window.ZcodeShim.configure({ bypass: false, reopen: false, allChats: true });
      await iconsDone(env);
      check(globalThis.__zcodeMainLoads === 1, `модуль страницы вычислен ${globalThis.__zcodeMainLoads} раз`);
      check(
        iconsOf(env).filter((message) => message.nodes).length === 8,
        `контуры ушли повторно: ${JSON.stringify(iconsOf(env))}`,
      );
      check(times(env, 'icons_ready') === 1, `счётчик icons_ready ушёл ${times(env, 'icons_ready')} раз`);
    },
  ],
  [
    'без тега главного модуля значки отсутствуют',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      check(env.diags().includes('icons_missing'), `нет счётчика icons_missing: ${JSON.stringify(env.diags())}`);
      check(iconsOf(env).length === 0, `без модуля ушло сообщение о значке: ${JSON.stringify(iconsOf(env))}`);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      check(times(env, 'icons_missing') === 1, `счётчик icons_missing ушёл ${times(env, 'icons_missing')} раз`);
    },
  ],
  // Ссылка на модуль с чужого origin пропускается: значок даёт своя ссылка, стоящая после чужой.
  [
    'чужой origin главного модуля не импортируется',
    async (shim) => {
      const ready = mainScript('ready', 'index-AbCd1234.js', { chunks: true });
      const env = makeEnv(shim);
      // Адрес страницы — тот же файловый origin, что и у фиктива: иначе своя ссылка тоже чужая.
      env.window.location = { href: pathToFileURL(join(ensureChunkRoot(), 'page.html')).href };
      env.mainScripts.push({ src: 'https://evil.example/remote/v4/assets/index-AbCd1234.js' }, ready);
      env.preloads.push(...ready.chunks);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await iconsDone(env);
      check(globalThis.__zcodeMainLoads === 1, `вычислено модулей страницы: ${globalThis.__zcodeMainLoads}`);
      check(env.diags().includes('icons_ready'), `свой модуль не прочитан после чужого: ${JSON.stringify(env.diags())}`);
    },
  ],
  [
    'путь не того вида не импортируется',
    async (shim) => {
      // Чанк с другим именем и адрес с запросом не годятся: у обоих нет значка, у настоящего модуля он есть.
      const chunk = mainScript('decoy', 'chunk-Other9999.js');
      const queried = mainScript('decoy', 'index-DeCoY000.js');
      const ready = mainScript('ready', 'index-AbCd1234.js', { chunks: true });
      const env = makeEnv(shim);
      env.mainScripts.push(chunk, { src: `${queried.src}?x=1` }, ready);
      env.preloads.push(...ready.chunks);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await iconsDone(env);
      check(globalThis.__zcodeMainLoads === 1, `вычислено модулей страницы: ${globalThis.__zcodeMainLoads}`);
      check(env.diags().includes('icons_ready'), `главным модулем выбран не тот адрес: ${JSON.stringify(env.diags())}`);
    },
  ],
  [
    'похожий displayName не подходит',
    async (shim) => {
      const env = makeEnv(shim);
      env.mainScripts.push(mainScript('decoy'));
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await iconsDone(env);
      check(globalThis.__zcodeMainLoads === 1, `модуль страницы не вычислен: ${globalThis.__zcodeMainLoads}`);
      check(
        env.diags().includes('icons_missing') && !env.diags().includes('icons_ready'),
        `похожий компонент принят за значок: ${JSON.stringify(env.diags())}`,
      );
      check(iconsOf(env).length === 0, `ушло сообщение о значке: ${JSON.stringify(iconsOf(env))}`);
    },
  ],
  [
    'битые узлы не уходят в мост',
    async (shim) => {
      const env = makeEnv(shim);
      env.mainScripts.push(mainScript('invalid'));
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await iconsDone(env);
      check(env.diags().includes('icons_missing'), `компонент с битыми узлами признан значком: ${JSON.stringify(env.diags())}`);
      check(iconsOf(env).length === 0, `битые узлы ушли в мост: ${JSON.stringify(iconsOf(env))}`);
    },
  ],
  // Сбой значка не мешает странице: уведомления и опрос индекса работают как прежде.
  [
    'ошибка компонента не мешает странице',
    async (shim) => {
      const env = makeEnv(shim);
      env.mainScripts.push(mainScript('broken'));
      env.window.ZcodeShim.configure({ bypass: false, reopen: false, allChats: true });
      await iconsDone(env);
      check(env.diags().includes('icons_missing'), `сбой компонента не назван отсутствием значков: ${JSON.stringify(env.diags())}`);
      expectFallback(env, 'после сбоя значка');
      check(typeof env.indexTick === 'function', 'опрос индекса не запущен');
    },
  ],
  [
    'ошибка импорта не уходит на страницу',
    async (shim) => {
      const env = makeEnv(shim);
      // Ссылка на модуль есть, самого файла нет.
      env.mainScripts.push(mainScript('failed'));
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await iconsDone(env);
      check(env.diags().includes('icons_missing'), `сбой импорта не назван отсутствием значков: ${JSON.stringify(env.diags())}`);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      expectFallback(env, 'после сбоя импорта');
    },
  ],
  [
    'класс без своего цвета не даёт цвета',
    async (shim) => {
      const env = makeEnv(shim);
      env.mainScripts.push(mainScript('ready'));
      // Класс на странице есть, своего цвета у него нет: проба без класса даёт тот же.
      env.styles['text-success'] = { color: 'rgb(26, 26, 26)' };
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await iconsDone(env);
      const sent = iconsOf(env);
      check(
        sent.length === 6 && sent.every((message) => Boolean(message.nodes)),
        `цвет по классу без своего цвета: ${JSON.stringify(sent)}`,
      );
    },
  ],
  [
    'недействительный цвет отбрасывается',
    async (shim) => {
      const env = makeEnv(shim);
      env.mainScripts.push(mainScript('ready'));
      env.styles['text-success'] = { color: 'not-a-color' };
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await iconsDone(env);
      const sent = iconsOf(env);
      check(
        sent.length === 6 && sent.every((message) => Boolean(message.nodes)),
        `недействительный цвет ушёл в мост: ${JSON.stringify(sent)}`,
      );
    },
  ],
  [
    'сбой чтения цвета не мешает значку',
    async (shim) => {
      const env = makeEnv(shim);
      iconPage(env);
      // Вычисленный стиль страницы падает — как бывает при нестандартном элементе пробы.
      env.window.getComputedStyle = () => {
        throw new Error('стиль недоступен');
      };
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await iconsDone(env);
      check(env.diags().includes('icons_ready'), `сбой цвета помешал значку: ${JSON.stringify(env.diags())}`);
      const sent = iconsOf(env);
      check(
        sent.length === 8 && sent.every((message) => Boolean(message.nodes)),
        `после сбоя цвета: ${JSON.stringify(sent)}`,
      );
    },
  ],
  // Сбой отправки не рвёт страницу: колбэк импорта — не обработчик события, исключение из него никто не поймает.
  [
    'сбой отправки значка не рвёт страницу',
    async (shim) => {
      const env = makeEnv(shim);
      iconPage(env);
      env.styles['text-success'] = { color: 'rgb(22, 163, 74)' };
      // Мост принимает сообщение и отказывает: так бывает, когда страница уходит, а колбэк импорта ещё пришёл.
      env.window.ZcodeNative.postMessage = (raw) => {
        env.sent.push(JSON.parse(raw));
        throw new Error('мост закрыт');
      };
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      check(await iconsDone(env), `шим не ответил о значках при отказе моста: ${JSON.stringify(env.diags())}`);
      check(
        JSON.stringify(iconsOf(env)) === JSON.stringify(ICON_MESSAGES),
        `при отказе моста ушли не те сообщения значка: ${JSON.stringify(iconsOf(env))}`,
      );
      check(
        times(env, 'icons_ready') === 1 && !env.diags().includes('icons_missing'),
        `счётчик готовности не ушёл: ${JSON.stringify(env.diags())}`,
      );
    },
  ],
  // Вторая проба цвета не встала: первая всё равно снимается, хотя снимается и не вставшая.
  [
    'сбой на второй пробе цвета не оставляет первую',
    async (shim) => {
      const env = makeEnv(shim);
      iconPage(env);
      env.styles['text-success'] = { color: 'rgb(22, 163, 74)' };
      // Тело страницы отказывает на втором значке-пробе: в DOM снятие не вставшего узла тоже бросает.
      const body = env.document.body;
      const append = body.appendChild;
      let spans = 0;
      body.appendChild = function (node) {
        if (node.tag === 'span' && (spans += 1) > 1) throw new Error('тело недоступно');
        return append.call(this, node);
      };
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await iconsDone(env);
      check(body.children.length === 0, `первая проба осталась на странице: ${body.children.length}`);
      const sent = iconsOf(env);
      check(
        sent.length === 8 && sent.every((message) => Boolean(message.nodes)),
        `после сбоя пробы ушло иное: ${JSON.stringify(sent)}`,
      );
      check(env.diags().includes('icons_ready'), `сбой пробы помешал значку: ${JSON.stringify(env.diags())}`);
    },
  ],
  // Договор с мостом: сообщения за готовый значок дословно равны образцу icon-messages.json — его же читает
  // юнит-тест моста. Так шим и мост не расходятся в виде узлов.
  [
    'сообщение значка совпадает с договором моста',
    async (shim) => {
      const env = makeEnv(shim);
      iconPage(env);
      env.styles['text-success'] = { color: 'rgb(22, 163, 74)' };
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      check(await iconsDone(env), `шим не ответил о значках: ${JSON.stringify(env.diags())}`);
      check(
        JSON.stringify(iconsOf(env)) === JSON.stringify(ICON_MESSAGES),
        `сообщения значка разошлись с образцом: ${JSON.stringify(iconsOf(env))}`,
      );
    },
  ],
  // Сценарий перенесён из середины списка: сообщение о чате из черновика несёт идентификатор появившейся сессии.
  [
    'чат из черновика назван приложению',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, 'k-a'), 'sess-a');
      env.pane('draft');
      env.mutate();
      await waitFor(() => chatsOf(env).length > 1, 800);
      env.reactPage().set([session('sess-new', 'Новый чат')]);
      env.pane('sess-new');
      env.mutate();
      await wait(400);
      env.indexTick();
      const last = chatsOf(env).at(-1);
      check(
        JSON.stringify(last) === JSON.stringify({ m: 'chat', open: 1, key: null, title: 'Новый чат', id: 'sess-new' }),
        `чат из черновика не назван или назван чужим чатом: ${JSON.stringify(chatsOf(env))}`,
      );
    },
  ],
  // Названия известных приложению чатов следуют дереву задач, запасно индексу сессий: шим сверяет список
  // слежения на каждом шаге опроса и шлёт отчёт об изменившемся названии или о новом идентификаторе сессии.
  [
    'переименование чата из списка слежения уходит отчётом',
    async (shim) => {
      const env = await indexPage(shim, 'ready', { sessions: [session('sess-a', 'Старое название')] });
      env.window.ZcodeShim.watchChats([{ key: '/ws:sess-a', title: 'Старое название', id: 'sess-a' }]);
      check(titlesOf(env).length === 0, `при сходящихся названиях ушёл отчёт: ${JSON.stringify(titlesOf(env))}`);
      env.reactPage().set([session('sess-a', 'Новое название')]);
      env.indexTick();
      const reports = titlesOf(env);
      check(
        reports.length === 1 &&
          JSON.stringify(reports[0]) ===
            JSON.stringify({ m: 'title', key: '/ws:sess-a', from: 'Старое название', id: 'sess-a', title: 'Новое название' }),
        `отчёт о переименовании не тот: ${JSON.stringify(reports)}`,
      );
      check(times(env, 'title_report') === 1, `счётчик title_report ушёл ${times(env, 'title_report')} раз`);
      // Отчёт уходит один раз на изменение: повтор придёт с новым списком слежения.
      env.indexTick();
      env.indexTick();
      check(titlesOf(env).length === 1, `отчёт повторяется на следующих шагах: ${JSON.stringify(titlesOf(env))}`);
      env.window.ZcodeShim.watchChats([{ key: '/ws:sess-a', title: 'Новое название', id: 'sess-a' }]);
      env.indexTick();
      check(titlesOf(env).length === 1, `после обновлённого списка ушёл ещё отчёт: ${JSON.stringify(titlesOf(env))}`);
    },
  ],
  [
    'ключ вида по группам узнаётся по идентификатору сессии',
    async (shim) => {
      const env = await indexPage(shim, 'ready', { sessions: [session('sess-a', 'Новое название')] });
      // Кодированный ключ вида «по группам»: идентификатор стоит после кода NUL.
      env.window.ZcodeShim.watchChats([{ key: '%2Fws%00sess-a', title: 'Старое название', id: 'sess-a' }]);
      const reports = titlesOf(env);
      check(
        reports.length === 1 && reports[0].key === '%2Fws%00sess-a' && reports[0].id === 'sess-a' && reports[0].title === 'Новое название',
        `кодированный ключ не узнан: ${JSON.stringify(reports)}`,
      );
    },
  ],
  [
    'запись без идентификатора получает его одним отчётом',
    async (shim) => {
      const env = await indexPage(shim, 'ready', { sessions: [session('sess-a', 'Отчёт')] });
      // Запись прежнего вида: ключ и название есть, идентификатора нет.
      env.window.ZcodeShim.watchChats([{ key: '/ws:sess-a', title: 'Отчёт', id: null }]);
      const reports = titlesOf(env);
      check(
        reports.length === 1 && reports[0].id === 'sess-a' && reports[0].from === 'Отчёт' && reports[0].title === 'Отчёт',
        `идентификатор не ушёл отчётом: ${JSON.stringify(reports)}`,
      );
      env.indexTick();
      check(titlesOf(env).length === 1, `отчёт об идентификаторе повторяется: ${JSON.stringify(titlesOf(env))}`);
    },
  ],
  [
    'запись без ключа узнаётся по названию и затем по идентификатору',
    async (shim) => {
      const env = await indexPage(shim, 'ready', {
        sessions: [session('sess-a', 'Черновик'), session('sess-b', 'Другой')],
      });
      env.window.ZcodeShim.watchChats([{ key: null, title: 'Черновик' }]);
      check(
        titlesOf(env).length === 1 &&
          JSON.stringify(titlesOf(env)[0]) ===
            JSON.stringify({ m: 'title', key: null, from: 'Черновик', id: 'sess-a', title: 'Черновик' }),
        `запись без ключа не узнана по единственному названию: ${JSON.stringify(titlesOf(env))}`,
      );
      // Идентификатор вернее названия: другой чат с тем же названием отчёта не вызывает.
      env.reactPage().set([session('sess-a', 'Черновик'), session('sess-b', 'Черновик')]);
      env.window.ZcodeShim.watchChats([{ key: null, title: 'Черновик', id: 'sess-a' }]);
      check(titlesOf(env).length === 1, `при двух одноимённых чатах записи с идентификатором ушёл отчёт: ${JSON.stringify(titlesOf(env))}`);
      env.window.ZcodeShim.watchChats([{ key: null, title: 'Черновик' }]);
      env.indexTick();
      check(titlesOf(env).length === 1, `одноимённых чатов два — запись без идентификатора узнаётся: ${JSON.stringify(titlesOf(env))}`);
      env.reactPage().set([session('sess-a', 'Новое'), session('sess-b', 'Черновик')]);
      env.window.ZcodeShim.watchChats([{ key: null, title: 'Черновик', id: 'sess-a' }]);
      const renamed = titlesOf(env).at(-1);
      check(
        titlesOf(env).length === 2 && renamed.id === 'sess-a' && renamed.title === 'Новое',
        `переименование узнаётся не по идентификатору: ${JSON.stringify(titlesOf(env))}`,
      );
    },
  ],
  // Индекс не живой, а дерево задач знает чат: название читает дерево — оно не зависит от соединения индекса.
  [
    'индекс не живой, дерево знает задачу — отчёт уходит',
    async (shim) => {
      const env = await indexPage(shim, 'ready', {
        sessions: [session('sess-a', 'Старое название')],
        status: 'connecting',
        tree: [task('sess-a', 'Новое название')],
      });
      env.window.ZcodeShim.watchChats([{ key: '/ws:sess-a', title: 'Старое название', id: 'sess-a' }]);
      env.indexTick();
      check(
        titlesOf(env).length === 1 &&
          JSON.stringify(titlesOf(env)[0]) ===
            JSON.stringify({ m: 'title', key: '/ws:sess-a', from: 'Старое название', id: 'sess-a', title: 'Новое название' }),
        `по дереву отчёт не ушёл: ${JSON.stringify(titlesOf(env))}`,
      );
      // Индекс соединился и знает то же название: повтора нет.
      env.reactPage().set([session('sess-a', 'Новое название')], 'live');
      env.indexTick();
      check(titlesOf(env).length === 1, `с возвратом индекса отчёт повторён: ${JSON.stringify(titlesOf(env))}`);
    },
  ],
  [
    'без дерева и без живого индекса отчёта нет',
    async (shim) => {
      const env = await indexPage(shim, 'ready', { sessions: [session('sess-a', 'Новое название')], status: 'connecting' });
      env.window.ZcodeShim.watchChats([{ key: '/ws:sess-a', title: 'Старое название', id: 'sess-a' }]);
      env.indexTick();
      check(titlesOf(env).length === 0, `без дерева и живого индекса ушёл отчёт: ${JSON.stringify(titlesOf(env))}`);
      env.reactPage().set([session('sess-a', 'Новое название')], 'live');
      env.indexTick();
      check(titlesOf(env).length === 1, `по живому индексу отчёта нет: ${JSON.stringify(titlesOf(env))}`);
    },
  ],
  [
    'чата нет ни в дереве, ни в индексе, ключ чужой или название пустое — отчёта нет; чат одного дерева называет дерево, длинное название обрезано',
    async (shim) => {
      const long = 'Длинное '.repeat(40);
      const env = await indexPage(shim, 'ready', {
        sessions: [session('sess-b', 'Есть'), session('sess-c', '   '), session('sess-d', long)],
        tree: [task('sess-b', 'Есть'), task('sess-c', '   '), task('sess-d', long), task('sess-tree', 'Только дерево')],
      });
      // Постороннее название записи не подходит: ключ должен кончаться идентификатором после «:» или кода NUL.
      env.window.ZcodeShim.watchChats([
        { key: '/ws/sess-a', title: 'Прежнее', id: 'sess-a' },
        { key: '/ws=sess-b', title: 'Прежнее' },
        { key: '/ws:sess-c', title: 'Прежнее', id: 'sess-c' },
      ]);
      env.indexTick();
      check(titlesOf(env).length === 0, `по отсутствующему, чужому или безымянному чату ушёл отчёт: ${JSON.stringify(titlesOf(env))}`);
      // Чата нет в индексе, а дерево его знает: название читает дерево.
      env.window.ZcodeShim.watchChats([{ key: '/ws:sess-tree', title: 'Прежнее', id: 'sess-tree' }]);
      const named = titlesOf(env);
      check(named.length === 1 && named[0].title === 'Только дерево', `по чату одного дерева отчёта нет: ${JSON.stringify(named)}`);
      env.window.ZcodeShim.watchChats([{ key: '/ws:sess-d', title: 'Прежнее', id: 'sess-d' }]);
      const reports = titlesOf(env);
      check(
        reports.length === 2 && reports[1].title === long.slice(0, 256),
        `длинное название не обрезано: ${JSON.stringify(reports.map((report) => report.title.length))}`,
      );
    },
  ],
  [
    'список слежения ограничен и отбирает записи',
    async (shim) => {
      const sessions = Array.from({ length: 70 }, (unused, at) => session(`sess-${at}`, `Новое ${at}`));
      const env = await indexPage(shim, 'ready', { sessions });
      const list = sessions.map((item, at) => ({ key: `/ws:sess-${at}`, title: `Старое ${at}`, id: `sess-${at}` }));
      // Нечитаемые записи пропускаются и места в списке не занимают.
      list.unshift(null, 'строка', 5, {}, { title: '   ' });
      env.window.ZcodeShim.watchChats(list);
      const reports = titlesOf(env);
      check(reports.length === 64, `отчётов ${reports.length}, ожидается предел списка`);
      check(reports.every((report) => Number(report.id.slice(5)) < 64), `в список попали записи за пределом: ${JSON.stringify(reports.at(-1))}`);
      env.indexTick();
      check(titlesOf(env).length === 64, `отчёты повторяются: ${titlesOf(env).length}`);
    },
  ],
  [
    'сообщение чата несёт идентификатор сессии панели',
    async (shim) => {
      const env = makeEnv(shim, 'ready');
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, '/ws:sess-a'), 'sess-a');
      const last = chatsOf(env).at(-1);
      check(last.id === 'sess-a', `в сообщении чата нет идентификатора сессии: ${JSON.stringify(last)}`);
      // Черновик — не сессия: идентификатора нет.
      env.pane('draft');
      env.mutate();
      await waitFor(() => chatsOf(env).at(-1).title === '', 800);
      check(!chatsOf(env).at(-1).id, `черновик назван идентификатором: ${JSON.stringify(chatsOf(env).at(-1))}`);
    },
  ],
  [
    'список слежения сверяется сразу, до шага опроса',
    async (shim) => {
      const env = makeEnv(shim, 'ready');
      env.lang = 'ru-RU';
      env.reactPage().set([session('sess-a', 'Новое название')]);
      // Список приходит при готовности страницы, а сверка не ждёт первого шага опроса.
      env.window.ZcodeShim.watchChats([{ key: '/ws:sess-a', title: 'Старое название', id: 'sess-a' }]);
      check(titlesOf(env).length === 1, `список не сверен сразу: ${JSON.stringify(titlesOf(env))}`);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      env.indexTick();
      check(titlesOf(env).length === 1, `после настройки страницы отчёт повторён: ${JSON.stringify(titlesOf(env))}`);
    },
  ],
  [
    'пустой список снимает слежение',
    async (shim) => {
      const env = await indexPage(shim, 'ready', { sessions: [session('sess-a', 'Новое название')] });
      env.window.ZcodeShim.watchChats([{ key: '/ws:sess-a', title: 'Старое название', id: 'sess-a' }]);
      env.window.ZcodeShim.watchChats([]);
      env.reactPage().set([session('sess-a', 'Ещё новее')]);
      env.indexTick();
      check(titlesOf(env).length === 1, `после пустого списка ушёл отчёт: ${JSON.stringify(titlesOf(env))}`);
      // Список не того вида не мешает странице: слежения нет, опрос идёт.
      env.window.ZcodeShim.watchChats('не список');
      env.indexTick();
      check(titlesOf(env).length === 1 && typeof env.indexTick === 'function', `список не того вида сломал шим: ${JSON.stringify(titlesOf(env))}`);
    },
  ],
  // Отчёт мог прийти раньше, чем приложение прочитало хранилище избранного: запись с прежним названием приходит
  // позже в новом списке — сверка повторяется, а не глохнет по прежней паре «ключ, название».
  [
    'новый список сверяет записи заново',
    async (shim) => {
      const env = await indexPage(shim, 'ready', { sessions: [session('sess-a', 'Прежнее')] });
      env.window.ZcodeShim.watchChats([{ key: '/ws:sess-a', title: 'Прежнее', id: 'sess-a' }]);
      // Индекс узнал новое название: отчёт ушёл, а запись в хранилище приложения ещё прежняя.
      env.reactPage().set([session('sess-a', 'Новое')]);
      env.indexTick();
      check(titlesOf(env).length === 1, `отчётов после переименования: ${titlesOf(env).length}`);
      env.window.ZcodeShim.watchChats([{ key: '/ws:sess-a', title: 'Прежнее', id: 'sess-a' }]);
      check(titlesOf(env).length === 2, `новый список не сверил запись заново: ${titlesOf(env).length}`);
      check(titlesOf(env)[1].title === 'Новое', `не тот отчёт: ${JSON.stringify(titlesOf(env))}`);
    },
  ],
  // Названия читает дерево задач: в нём чаты всех проектов компьютера и «Задачи» вне проектов, какое бы рабочее
  // пространство ни было открыто. Индекс знает только открытое пространство.
  [
    'переименование чата другого проекта уходит отчётом при открытом другом проекте',
    async (shim) => {
      const projects = [PROJECT, { id: 'site', hostId: 'local', name: 'Сайт' }];
      const env = await indexPage(shim, 'ready', {
        sessions: [session('sess-a', 'Отчёт')],
        tree: [task('sess-a', 'Отчёт'), task('sess-b', 'Прежнее', { project: 'site' })],
        projects,
      });
      // Запись слежения с тем же названием: расхождений нет, отчёта нет.
      env.window.ZcodeShim.watchChats([{ key: '/ws/site:sess-b', title: 'Прежнее', id: 'sess-b', project: 'Сайт' }]);
      check(titlesOf(env).length === 0, `при сходящемся названии ушёл отчёт: ${JSON.stringify(titlesOf(env))}`);
      env.reactPage().setTree([task('sess-a', 'Отчёт'), task('sess-b', 'Новое', { project: 'site' })], projects);
      env.indexTick();
      check(
        titlesOf(env).length === 1 &&
          JSON.stringify(titlesOf(env)[0]) ===
            JSON.stringify({ m: 'title', key: '/ws/site:sess-b', from: 'Прежнее', id: 'sess-b', title: 'Новое', project: 'Сайт' }),
        `переименование чата другого проекта не ушло отчётом: ${JSON.stringify(titlesOf(env))}`,
      );
      check(times(env, 'title_report') === 1, `счётчик title_report ушёл ${times(env, 'title_report')} раз`);
      // Отчёт уходит один раз на изменение; после обновлённой записи новых отчётов нет.
      env.indexTick();
      env.window.ZcodeShim.watchChats([{ key: '/ws/site:sess-b', title: 'Новое', id: 'sess-b', project: 'Сайт' }]);
      env.indexTick();
      check(titlesOf(env).length === 1, `отчёт повторяется: ${JSON.stringify(titlesOf(env))}`);
      // Смена открытого проекта и переподключение: индекс знает другой проект, дерево то же — отчёта нет.
      env.reactPage().set([session('sess-c', 'Иной')], 'connecting');
      env.indexTick();
      env.reactPage().set([session('sess-c', 'Иной')], 'live');
      env.indexTick();
      check(titlesOf(env).length === 1, `после смены проекта и переподключения отчёт повторён: ${JSON.stringify(titlesOf(env))}`);
    },
  ],
  [
    'переименование чата вне проектов уходит отчётом',
    async (shim) => {
      const env = await indexPage(shim, 'ready', {
        tree: [task('sess-x', 'Новое', { project: null })],
      });
      // Старое избранное имени проекта не имеет: один отчёт приносит название и пустое имя — чат вне проектов.
      env.window.ZcodeShim.watchChats([{ key: null, title: 'Прежнее', id: 'sess-x' }]);
      check(
        titlesOf(env).length === 1 &&
          JSON.stringify(titlesOf(env)[0]) ===
            JSON.stringify({ m: 'title', key: null, from: 'Прежнее', id: 'sess-x', title: 'Новое', project: '' }),
        `переименование чата вне проектов не ушло отчётом: ${JSON.stringify(titlesOf(env))}`,
      );
    },
  ],
  // Чат из черновика: строку не нажимали, дерево узнаёт задачу позже страницы — его называет запасной путь по индексу.
  [
    'чата нет в дереве, индекс знает его — отчёт по индексу',
    async (shim) => {
      const env = await indexPage(shim, 'ready', {
        sessions: [session('sess-a', 'Новое название')],
        tree: [task('sess-b', 'Другой')],
      });
      env.window.ZcodeShim.watchChats([{ key: '/ws:sess-a', title: 'Старое название', id: 'sess-a' }]);
      check(
        titlesOf(env).length === 1 &&
          JSON.stringify(titlesOf(env)[0]) ===
            JSON.stringify({ m: 'title', key: '/ws:sess-a', from: 'Старое название', id: 'sess-a', title: 'Новое название' }),
        `по индексу отчёта нет: ${JSON.stringify(titlesOf(env))}`,
      );
    },
  ],
  [
    'задача в дереве без названия, индекс знает название — отчёт по индексу',
    async (shim) => {
      const env = await indexPage(shim, 'ready', {
        sessions: [session('sess-a', 'Новое название')],
        tree: [task('sess-a', '')],
      });
      // Пустое название дерева не затирает запись: название даёт индекс.
      env.window.ZcodeShim.watchChats([{ key: '/ws:sess-a', title: 'Старое название', id: 'sess-a' }]);
      check(
        titlesOf(env).length === 1 &&
          JSON.stringify(titlesOf(env)[0]) ===
            JSON.stringify({ m: 'title', key: '/ws:sess-a', from: 'Старое название', id: 'sess-a', title: 'Новое название' }),
        `пустое название дерева закрыло отчёт: ${JSON.stringify(titlesOf(env))}`,
      );
    },
  ],
  // Запись без идентификатора узнаётся в дереве так же, как в индексе: по ключу строки обоих видов, затем по
  // единственному совпадению названия — во всех проектах дерева.
  [
    'запись без идентификатора узнаётся в дереве по ключу строки обоих видов, затем по названию',
    async (shim) => {
      const projects = [PROJECT, { id: 'site', hostId: 'local' }];
      // Кодированный ключ вида «по группам»: между пространством и задачей стоит код NUL.
      const grouped = encodeURIComponent('/ws/site\u0000sess-b');
      const env = await indexPage(shim, 'ready', {
        tree: [task('sess-a', 'Обычный'), task('sess-b', 'По группам', { project: 'site' })],
        projects,
      });
      const line = (report) => [String(report.key), report.id, report.title].join('|');
      env.window.ZcodeShim.watchChats([
        { key: '/ws:sess-a', title: 'Прежнее' },
        { key: grouped, title: 'Прежнее' },
      ]);
      let reports = titlesOf(env);
      check(
        reports.length === 2 && reports.map(line).join() === `/ws:sess-a|sess-a|Обычный,${grouped}|sess-b|По группам`,
        `записи без идентификатора не узнаны по ключам: ${JSON.stringify(reports)}`,
      );
      // Без ключа — по единственному названию.
      env.window.ZcodeShim.watchChats([{ key: null, title: 'Обычный' }]);
      reports = titlesOf(env);
      check(
        reports.length === 3 && line(reports[2]) === 'null|sess-a|Обычный',
        `запись без ключа не узнана по названию: ${JSON.stringify(reports)}`,
      );
      // Одноимённых чатов два, в разных проектах: запись без идентификатора и ключа не узнаётся.
      env.reactPage().setTree([task('sess-a', 'Тёзка'), task('sess-b', 'Тёзка', { project: 'site' })], projects);
      env.window.ZcodeShim.watchChats([{ key: null, title: 'Тёзка' }]);
      check(
        titlesOf(env).length === 3,
        `при двух одноимённых чатах запись без идентификатора узналась: ${JSON.stringify(titlesOf(env))}`,
      );
    },
  ],
  // Два одноимённых чата в дереве — в разных проектах: записи без идентификатора и ключа они не дают узнать
  // чат и по индексу, хотя индекс знает лишь один из них.
  [
    'при двух одноимённых чатах в дереве запись без идентификатора не узнаётся и по индексу',
    async (shim) => {
      const projects = [PROJECT, { id: 'site', hostId: 'local', name: 'Сайт' }];
      const env = await indexPage(shim, 'ready', {
        sessions: [session('sess-a', 'Тёзка')],
        tree: [task('sess-a', 'Тёзка'), task('sess-b', 'Тёзка', { project: 'site' })],
        projects,
      });
      env.window.ZcodeShim.watchChats([{ key: null, title: 'Тёзка' }]);
      env.indexTick();
      check(titlesOf(env).length === 0, `при двух одноимённых чатах запись без идентификатора узналась: ${JSON.stringify(titlesOf(env))}`);
      // С идентификатором чат узнаётся и при тёзке — тот, которого индекс не знает.
      env.window.ZcodeShim.watchChats([{ key: null, title: 'Чужое', id: 'sess-b' }]);
      const reports = titlesOf(env);
      check(
        reports.length === 1 && reports[0].id === 'sess-b' && reports[0].title === 'Тёзка' && reports[0].project === 'Сайт',
        `чат с идентификатором не узнан при тёзке: ${JSON.stringify(reports)}`,
      );
    },
  ],
  // Список слежения сверяется сразу и деревом: иначе первое сообщение ждало бы следующего шага опроса.
  [
    'сверка по дереву идёт сразу со списком слежения',
    async (shim) => {
      const env = makeEnv(shim, 'ready');
      env.lang = 'ru-RU';
      env.reactPage().set([]);
      env.reactPage().setTree([task('sess-a', 'Новое название')]);
      env.window.ZcodeShim.watchChats([{ key: '/ws:sess-a', title: 'Старое название', id: 'sess-a' }]);
      check(titlesOf(env).length === 1, `по дереву список не сверен сразу: ${JSON.stringify(titlesOf(env))}`);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      env.indexTick();
      check(titlesOf(env).length === 1, `после настройки страницы отчёт повторён: ${JSON.stringify(titlesOf(env))}`);
    },
  ],
  // Сверка списка читает проект записи, узнанной только по индексу, из того же дерева, что и задачу, —
  // свежего снимка, а не прочитанного прошлым шагом опроса: задача могла уйти из дерева между шагом и списком.
  [
    'запасной путь списка читает проект из свежего дерева, а не из снимка прошлого шага',
    async (shim) => {
      const projects = [PROJECT, { id: 'site', hostId: 'local', name: 'Сайт' }];
      const env = await indexPage(shim, 'ready', {
        sessions: [session('sess-b', 'Новое')],
        tree: [task('sess-b', 'Прежнее', { project: 'site' })],
        projects,
      });
      // Прошлый шаг опроса запомнил дерево с задачей; затем задача ушла из дерева — нового шага не было.
      env.indexTick();
      env.reactPage().setTree([], projects);
      env.window.ZcodeShim.watchChats([{ key: null, title: 'Прежнее', id: 'sess-b' }]);
      const reports = titlesOf(env);
      check(
        reports.length === 1 &&
          reports[0].id === 'sess-b' &&
          reports[0].title === 'Новое' &&
          !('project' in reports[0]),
        `проект записи по индексу прочитан из устаревшего дерева: ${JSON.stringify(reports)}`,
      );
    },
  ],
  // Свежего дерева нет вовсе (провайдер временно отсутствует — findTree() даёт null): это не «дерево не
  // передано» — запасной путь и тогда не читает проект из снимка прошлого шага опроса.
  [
    'без свежего дерева запасной путь не читает проект из снимка прошлого шага',
    async (shim) => {
      const projects = [PROJECT, { id: 'site', hostId: 'local', name: 'Сайт' }];
      const env = await indexPage(shim, 'ready', {
        sessions: [session('sess-b', 'Новое')],
        tree: [task('sess-b', 'Прежнее', { project: 'site' })],
        projects,
      });
      // Прошлый шаг опроса запомнил дерево с задачей; затем провайдер дерева исчез — нового шага не было.
      env.indexTick();
      env.reactPage().dropTree();
      env.window.ZcodeShim.watchChats([{ key: null, title: 'Прежнее', id: 'sess-b' }]);
      const reports = titlesOf(env);
      check(
        reports.length === 1 &&
          reports[0].id === 'sess-b' &&
          reports[0].title === 'Новое' &&
          !('project' in reports[0]),
        `без свежего дерева проект записи по индексу прочитан из прошлого снимка: ${JSON.stringify(reports)}`,
      );
    },
  ],
  // Открытие по идентификатору сессии: строка с ключом другого вида и запись без ключа узнаются по нему. Шаг
  // ожидания открытия в этих сценариях ручной (manualOpen): интервал 500 мс не идёт по времени.
  [
    'открытие по идентификатору находит строку с ключом другого вида',
    async (shim) => {
      const env = makeEnv(shim, undefined, { manualOpen: true });
      env.shell('home', []);
      env.add('Альфа', false, false, '/ws:sess-a');
      const beta = env.add('Бета', false, false, '/ws:sess-b');
      // Избранное хранит ключ вида «по группам», список нарисован в обычном виде; название записи устарело.
      env.window.ZcodeShim.open({ key: groupedKey(TASKS[1]), title: 'Другое название', id: 'sess-b' });
      for (let step = 0; step < 3; step += 1) env.openStep();
      check(env.clicked.length === 1 && env.clicked[0] === beta, `открыт не тот чат: ${JSON.stringify(env.clicked)}`);
      check(env.diags().includes('open_found'), `нет счётчика open_found: ${env.diags()}`);
      check(!env.diags().includes('open_reveal'), `без кнопки список «раскрыт»: ${env.diags()}`);
    },
  ],
  [
    'запрос только с идентификатором открывает чат',
    async (shim) => {
      const env = makeEnv(shim, undefined, { manualOpen: true });
      env.shell('home', []);
      env.add('Альфа', false, false, '/ws:sess-a');
      const beta = env.add('Бета', false, false, groupedKey(TASKS[1]));
      env.window.ZcodeShim.open({ id: 'sess-b' });
      for (let step = 0; step < 3; step += 1) env.openStep();
      check(env.clicked.length === 1 && env.clicked[0] === beta, `открыт не тот чат: ${JSON.stringify(env.clicked)}`);
      check(env.diags().includes('open_found'), `нет счётчика open_found: ${env.diags()}`);
      check(env.listenerCount('pointerdown') === 0, 'слушатели ожидания не сняты после открытия');
    },
  ],
  [
    'идентификатор важнее названия при открытии',
    async (shim) => {
      const env = makeEnv(shim, undefined, { manualOpen: true });
      env.shell('home', []);
      env.add('Альфа', false, false, '/ws:sess-a');
      const namesake = env.add('Альфа', false, false, '/ws:sess-x');
      env.window.ZcodeShim.open({ title: 'Альфа', id: 'sess-x' });
      for (let step = 0; step < 3; step += 1) env.openStep();
      check(env.clicked.length === 1 && env.clicked[0] === namesake, `открыт не тот чат: ${JSON.stringify(env.clicked)}`);
    },
  ],
  // Идентификатора в списке нет (чат другого проекта): остаётся прежний запасной путь по названию.
  [
    'чужой идентификатор не закрывает запасное название',
    async (shim) => {
      const env = makeEnv(shim, undefined, { manualOpen: true });
      env.shell('home', []);
      const alpha = env.add('Альфа', false, false, '/ws:sess-a');
      env.window.ZcodeShim.open({ title: 'Альфа', id: 'sess-x' });
      for (let step = 0; step < 3; step += 1) env.openStep();
      check(env.clicked.length === 1 && env.clicked[0] === alpha, `открыт не тот чат: ${JSON.stringify(env.clicked)}`);
    },
  ],
  [
    'повторный запрос открытого чата узнаётся по идентификатору',
    async (shim) => {
      const env = makeEnv(shim, undefined, { manualOpen: true });
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, '/ws:sess-a'), 'sess-a');
      const [home] = env.showPage('chat', ['.lucide-arrow-left']);
      // Запись — ключ другого вида и устаревшее название; идентификатор тот же, чат уже открыт.
      env.window.ZcodeShim.open({ key: groupedKey(TASKS[0]), title: 'Другое название', id: 'sess-a' });
      env.openStep();
      check(env.diags().includes('open_same'), `открытый чат не узнаён по идентификатору: ${env.diags()}`);
      check(
        env.clicks.length === 1 && home.clicks === 0 && env.listenerCount('pointerdown') === 0,
        `открытый чат перезагружен: «домой» ${home.clicks}, слушателей ${env.listenerCount('pointerdown')}`,
      );
    },
  ],
  [
    'открытый чат с другим идентификатором не считается тем же',
    async (shim) => {
      const env = makeEnv(shim, undefined, { manualOpen: true });
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      env.showPage('home', []);
      const first = env.add('Альфа', false, false, '/ws:sess-a');
      const namesake = env.add('Альфа', false, false, '/ws:sess-x');
      // Открыт первый из двух одноимённых чатов.
      await enterChat(env, first, 'sess-a');
      const [home] = env.showPage('chat', ['.lucide-arrow-left']);
      // Дерева задач у предков нет — прямого пути тоже; остаётся «домой → строка».
      fiberShell(env, { provider: false });
      // Уведомление о чате-тёзке: названия совпадают, идентификатор другой.
      env.window.ZcodeShim.open({ title: 'Альфа', id: 'sess-x' });
      env.openStep();
      check(home.clicks === 1, `открытый чат не оставлен: нажатий «домой» ${home.clicks}, счётчики ${env.diags()}`);
      check(env.clicked.length === 2 && env.clicked[1] === namesake, `открыт не тот чат: ${JSON.stringify(env.clicked)}`);
      check(env.diags().includes('open_found'), `нет счётчика open_found: ${env.diags()}`);
    },
  ],
  [
    'прямое переключение по идентификатору',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, '/ws:sess-a'), 'sess-a');
      env.showPage('chat', ['.lucide-arrow-left']);
      const fibers = fiberShell(env);
      // Запись без ключа и с устаревшим названием: остаётся идентификатор.
      env.window.ZcodeShim.open({ id: 'sess-b' });
      const named = await waitFor(() => chatsOf(env).some((message) => message.title === 'Бета'), 800);
      check(named && paneOf(env) === 'sess-b', `страница не переключилась: панель ${paneOf(env)}, сообщения ${JSON.stringify(chatsOf(env))}`);
      check(
        JSON.stringify(fibers.selected) === JSON.stringify([['/ws', 'sess-b', '  ']]),
        `выбор задачи вендора иной: ${JSON.stringify(fibers.selected)}`,
      );
      const last = chatsOf(env)[chatsOf(env).length - 1];
      // Ключа в запросе не было: чат назван ключом того же вида, что последняя нажатая строка.
      check(last.key === '/ws:sess-b' && last.id === 'sess-b', `приложению назван не тот чат: ${JSON.stringify(chatsOf(env))}`);
    },
  ],
  [
    'в дереве задача находится по идентификатору раньше названия',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, '/ws:sess-a'), 'sess-a');
      env.showPage('chat', ['.lucide-arrow-left']);
      const fibers = fiberShell(env);
      // Ключ чужой, название — другого чата: задача узнаётся по идентификатору.
      env.window.ZcodeShim.open({ key: 'ws:no-such', title: 'Гамма', id: 'sess-b' });
      const named = await waitFor(() => chatsOf(env).some((message) => message.title === 'Бета'), 800);
      check(named && paneOf(env) === 'sess-b', `страница не переключилась: панель ${paneOf(env)}, сообщения ${JSON.stringify(chatsOf(env))}`);
    },
  ],
  // «Показать ещё»: список рисует первые строки проекта, нужная строка появляется после нажатия кнопки.
  [
    'Показать ещё раскрывает список до нужной строки',
    async (shim) => {
      const env = makeEnv(shim, undefined, { manualOpen: true });
      env.shell('home', []);
      env.add('Альфа', false, false, '/ws:sess-a');
      env.add('Бета', false, false, '/ws:sess-b');
      env.add('Гамма', false, false, '/ws:sess-c');
      env.add('Дельта', false, false, '/ws:sess-d');
      env.add('Эпсилон', false, false, '/ws:sess-e');
      const button = env.showMore([['Запрошенный', '/ws:sess-q']]);
      env.window.ZcodeShim.open({ key: '/ws:sess-q', title: 'Запрошенный', id: 'sess-q' });
      env.openStep();
      check(button.clicks === 1, `кнопка «Показать ещё» не нажата: ${button.clicks}`);
      check(env.clicks.length === 0, `клик по строке раньше раскрытия списка: ${env.clicks}`);
      env.openStep();
      check(env.clicks.join() === 'Запрошенный', `после раскрытия открыт не тот чат: ${env.clicks}`);
      check(env.diags().includes('open_found'), `нет счётчика open_found: ${env.diags()}`);
      check(times(env, 'open_reveal') === 1, `счётчиков open_reveal: ${times(env, 'open_reveal')}`);
      // Кнопка снята: строка найдена, повторных нажатий нет.
      check(env.moreButtons.length === 0, `кнопка осталась в списке: ${env.moreButtons.length}`);
    },
  ],
  [
    'кнопка закреплённых нажимается один раз',
    async (shim) => {
      const env = makeEnv(shim, undefined, { manualOpen: true });
      env.shell('home', []);
      env.add('Альфа', false, false, '/ws:sess-a');
      // Кнопка закреплённых после нажатия сворачивает список обратно и остаётся в документе; кнопка проекта
      // раскрывает чужие строки и уходит.
      const pinned = env.showMore([], { pinned: true, stays: true });
      const first = env.showMore([['Чужая', '/ws:sess-z']]);
      env.window.ZcodeShim.open({ title: 'Запрошенный', id: 'sess-q' });
      env.openStep();
      // Кнопка второго проекта появляется в списке позже.
      const second = env.showMore([['Запрошенный', '/ws:sess-q']]);
      for (let step = 0; step < 3; step += 1) env.openStep();
      check(first.clicks === 1 && second.clicks === 1, `кнопки «Показать ещё» нажаты иначе: ${first.clicks} и ${second.clicks}`);
      check(pinned.clicks === 1, `кнопка закреплённых нажата иначе: ${pinned.clicks}`);
      check(env.clicks.join() === 'Запрошенный', `открыт не тот чат: ${env.clicks}`);
      check(times(env, 'open_reveal') === 3, `счётчиков open_reveal: ${times(env, 'open_reveal')}`);
    },
  ],
  [
    'предел нажатий — 40',
    async (shim) => {
      const env = makeEnv(shim, undefined, { manualOpen: true });
      env.shell('home', []);
      env.add('Альфа', false, false, '/ws:sess-a');
      // Кнопка не уходит и строку не даёт: как список, который раскрывается порциями.
      const button = env.showMore([], { stays: true });
      env.window.ZcodeShim.open({ title: 'Запрошенный' });
      for (let step = 0; step < 200; step += 1) env.openStep();
      check(button.clicks === 40, `нажатий за запрос: ${button.clicks}`);
      check(times(env, 'open_reveal') === 40, `счётчиков open_reveal: ${times(env, 'open_reveal')}`);
      check(env.diags().includes('open_missing'), `нет счётчика open_missing: ${env.diags()}`);
      check(env.clicks.length === 0, `открыт чужой чат: ${env.clicks}`);
      check(env.listenerCount('pointerdown') === 0, 'слушатели ожидания не сняты');
    },
  ],
  // Кнопки в списке нет: ожидание кончается отсутствием строки, список не тронут.
  [
    'кнопки нет — open_missing',
    async (shim) => {
      const env = makeEnv(shim, undefined, { manualOpen: true });
      env.shell('home', []);
      env.add('Альфа', false, false, '/ws:sess-a');
      env.window.ZcodeShim.open({ title: 'Запрошенный' });
      for (let step = 0; step < 200; step += 1) env.openStep();
      check(env.diags().includes('open_missing'), `нет счётчика open_missing: ${env.diags()}`);
      check(!env.diags().includes('open_reveal'), `счётчик open_reveal без кнопки: ${env.diags()}`);
      check(env.clicks.length === 0 && env.listenerCount('pointerdown') === 0, `список не остался прежним: ${env.clicks}`);
    },
  ],
  [
    'сбой кнопки не мешает ожиданию',
    async (shim) => {
      const env = makeEnv(shim, undefined, { manualOpen: true });
      env.shell('home', []);
      env.add('Альфа', false, false, '/ws:sess-a');
      // Первая кнопка бросает и исчезает, вторая раскрывает нужную строку.
      const broken = env.showMore([], { broken: true });
      const plain = env.showMore([['Запрошенный', '/ws:sess-q']]);
      env.window.ZcodeShim.open({ title: 'Запрошенный' });
      for (let step = 0; step < 4; step += 1) env.openStep();
      check(broken.clicks === 1 && plain.clicks === 1, `нажатий кнопок: ${broken.clicks} и ${plain.clicks}`);
      check(env.clicks.join() === 'Запрошенный', `после сбоя кнопки открыт не тот чат: ${env.clicks}`);
      check(env.diags().includes('open_found'), `нет счётчика open_found: ${env.diags()}`);
    },
  ],
  [
    'действие пользователя останавливает раскрытие списка',
    async (shim) => {
      const env = makeEnv(shim, undefined, { manualOpen: true });
      env.shell('home', []);
      env.add('Альфа', false, false, '/ws:sess-a');
      const button = env.showMore([], { stays: true });
      env.window.ZcodeShim.open({ title: 'Запрошенный' });
      env.openStep();
      env.fire('pointerdown');
      check(env.diags().includes('open_cancelled'), `действие пользователя не отменило открытие: ${env.diags()}`);
      for (let step = 0; step < 3; step += 1) env.openStep();
      check(button.clicks === 1, `после отмены кнопка нажата ещё раз: ${button.clicks}`);
    },
  ],
  [
    'новый запрос считает нажатия заново',
    async (shim) => {
      const env = makeEnv(shim, undefined, { manualOpen: true });
      env.shell('home', []);
      env.add('Альфа', false, false, '/ws:sess-a');
      // Первый запрос упирается в предел: кнопка не уходит и строку не даёт.
      const stuck = env.showMore([], { stays: true });
      env.window.ZcodeShim.open({ title: 'Прежний' });
      for (let step = 0; step < 200; step += 1) env.openStep();
      check(stuck.clicks === 40 && env.diags().includes('open_missing'), `первый запрос: нажатий ${stuck.clicks}, счётчики ${env.diags()}`);
      // Второй запрос на той же странице: строку даёт другая кнопка.
      env.showMore([['Запрошенный', '/ws:sess-q']]);
      env.window.ZcodeShim.open({ title: 'Запрошенный' });
      for (let step = 0; step < 4; step += 1) env.openStep();
      check(env.clicks.join() === 'Запрошенный', `второй запрос не открыл чат: ${env.clicks}`);
      check(stuck.clicks === 41, `нажатий первой кнопки: ${stuck.clicks}`);
    },
  ],
  [
    'из чата без дерева задач список раскрывается после возврата',
    async (shim) => {
      const env = makeEnv(shim, undefined, { manualOpen: true });
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(env, env.add('Альфа', false, false, '/ws:sess-a'), 'sess-a');
      const [home] = env.showPage('chat', ['.lucide-arrow-left']);
      // Прямому пути нечего открыть: дерева задач у предков нет, остаётся «домой → строка».
      fiberShell(env, { provider: false });
      env.window.ZcodeShim.open({ title: 'Запрошенный' });
      env.openStep();
      check(home.clicks === 1, `из открытого чата нет возврата к списку: нажатий «домой» ${home.clicks}`);
      // Список появился: прежние строки и кнопка проекта.
      env.showPage('home');
      const button = env.showMore([['Запрошенный', '/ws:sess-q']]);
      for (let step = 0; step < 3; step += 1) env.openStep();
      check(button.clicks === 1 && env.clicks.at(-1) === 'Запрошенный', `список не раскрыт: нажатий ${button.clicks}, клики ${env.clicks}`);
      check(times(env, 'open_reveal') === 1 && home.clicks === 1, `счётчики: ${env.diags()}, «домой» ${home.clicks}`);
    },
  ],
  // Экран неудачи подключения: корень React рисует компонент со свойством failure вместо приложения. Новый
  // документ первым шагом сообщает состояние всегда (первый шаг опроса делает сам configure в indexPage):
  // иначе причина прежней страницы оставалась бы в приложении после загрузки новой ссылки или перезагрузки.
  [
    'первый шаг нового документа сообщает без экрана',
    async (shim) => {
      const env = await indexPage(shim, 'ready');
      for (let step = 0; step < 4; step += 1) env.indexTick();
      check(
        JSON.stringify(failsOf(env)) === JSON.stringify([null]),
        `без экрана неудачи ушли сообщения: ${JSON.stringify(failsOf(env))}`,
      );
    },
  ],
  [
    'экран неудачи уходит причиной',
    async (shim) => {
      const env = await indexPage(shim, 'ready');
      env.showFailure('session-not-found');
      env.indexTick();
      for (let step = 0; step < 3; step += 1) env.indexTick();
      check(
        JSON.stringify(failsOf(env)) === JSON.stringify([null, 'session-not-found']),
        `причина не ушла или ушла повторно: ${JSON.stringify(failsOf(env))}`,
      );
    },
  ],
  [
    'ушедший экран неудачи снимает причину',
    async (shim) => {
      const env = await indexPage(shim, 'ready');
      env.showFailure('session-expired');
      env.indexTick();
      env.showFailure(null);
      env.indexTick();
      check(
        JSON.stringify(failsOf(env)) === JSON.stringify([null, 'session-expired', null]),
        `снятие причины не ушло: ${JSON.stringify(failsOf(env))}`,
      );
    },
  ],
  [
    'неизвестная причина приходит как other',
    async (shim) => {
      const env = await indexPage(shim, 'ready');
      env.showFailure('brand-new-reason');
      env.indexTick();
      check(
        JSON.stringify(failsOf(env)) === JSON.stringify([null, 'other']),
        `неизвестная причина ушла как есть: ${JSON.stringify(failsOf(env))}`,
      );
    },
  ],
  [
    'повторный экран неудачи уходит заново',
    async (shim) => {
      const env = await indexPage(shim, 'ready');
      env.showFailure('session-not-found');
      env.indexTick();
      env.showFailure(null);
      env.indexTick();
      env.showFailure('session-not-found');
      env.indexTick();
      check(
        JSON.stringify(failsOf(env)) === JSON.stringify([null, 'session-not-found', null, 'session-not-found']),
        `сообщения не те: ${JSON.stringify(failsOf(env))}`,
      );
    },
  ],
  [
    'сбой чтения экрана неудачи молчит',
    async (shim) => {
      const env = await indexPage(shim, 'ready');
      env.showFailure('session-not-found', { broken: true });
      env.indexTick();
      env.indexTick();
      check(failsOf(env).length === 1, `после сбоя чтения ушла причина: ${JSON.stringify(failsOf(env))}`);
      env.showFailure('session-not-found');
      env.indexTick();
      check(
        JSON.stringify(failsOf(env)) === JSON.stringify([null, 'session-not-found']),
        `после сбоя причина не читается: ${JSON.stringify(failsOf(env))}`,
      );
    },
  ],
  // Два сценария зелёные и в красной фазе: причина вне корневого компонента не читается, без экрана — кроме
  // первого пустого сообщения причин нет.
  [
    'причина вне корневого компонента не читается',
    async (shim) => {
      const env = await indexPage(shim, 'ready');
      env.showFailure('session-not-found', { deep: true });
      for (let step = 0; step < 2; step += 1) env.indexTick();
      check(
        !failsOf(env).some((reason) => reason !== null),
        `свойство вне корня принято: ${JSON.stringify(failsOf(env))}`,
      );
    },
  ],
  [
    'без экрана неудачи причин нет',
    async (shim) => {
      const env = await indexPage(shim, 'ready');
      for (let step = 0; step < 6; step += 1) env.indexTick();
      check(
        !failsOf(env).some((reason) => reason !== null),
        `без экрана неудачи ушла причина: ${JSON.stringify(failsOf(env))}`,
      );
    },
  ],
  // Цвета состояний — классы страницы: ошибки и предупреждения красят текст, точка непрочитанного — фон.
  [
    'цвета состояний читаются по классам страницы',
    async (shim) => {
      const env = makeEnv(shim);
      env.mainScripts.push(mainScript('ready'));
      env.styles['text-destructive'] = { color: 'rgb(231, 0, 11)' };
      env.styles['text-warning'] = { color: 'rgb(208, 135, 0)' };
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await iconsDone(env);
      const colors = Object.fromEntries(iconsOf(env).filter((message) => message.color).map((message) => [message.name, message.color]));
      check(
        JSON.stringify(colors) === JSON.stringify({ destructive: '#e7000b', warning: '#d08700' }),
        `цвета состояний: ${JSON.stringify(colors)}`,
      );
    },
  ],
  [
    'точка непрочитанного берёт цвет фона страницы',
    async (shim) => {
      const env = makeEnv(shim);
      env.mainScripts.push(mainScript('ready'));
      // Класс фона красит элемент цветом фона; цвет текста у него как у элемента без класса.
      env.styles['bg-icon-blue'] = { backgroundColor: 'rgb(0, 166, 244)' };
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await iconsDone(env);
      const colors = iconsOf(env).filter((message) => message.color);
      check(
        colors.length === 1 && colors[0].name === 'unread' && colors[0].color === '#00a6f4',
        `цвет точки: ${JSON.stringify(colors)}`,
      );
    },
  ],
  // Чанков у страницы может не быть — другая сборка вендора: найденные значки уходят, счётчик называет потерю.
  [
    'потеря чанков не оставляет приложение без значков главного модуля',
    async (shim) => {
      const env = makeEnv(shim);
      env.mainScripts.push(mainScript('ready'));
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      check(await iconsDone(env), `шим не ответил о значках: ${JSON.stringify(env.diags())}`);
      check(
        env.diags().includes('icons_missing') && !env.diags().includes('icons_ready'),
        `счётчики без чанков: ${JSON.stringify(env.diags())}`,
      );
      const names = iconsOf(env).map((message) => message.name).join(',');
      check(
        names === 'smartphone,message-circle-question-mark,shield-question-mark,clock-alert,hourglass,pin',
        `значки без чанков: ${names}`,
      );
    },
  ],
  // Сбой одного чанка не мешает странице и остальным значкам: шим идёт к следующему.
  [
    'сбой импорта чанка не мешает странице',
    async (shim) => {
      const env = makeEnv(shim);
      // Ссылка на чанк есть, самого файла нет.
      const main = mainScript('ready', 'index-AbCd1234.js', { chunks: true });
      rmSync(fileURLToPath(main.chunks[1].href));
      env.mainScripts.push(main);
      env.preloads.push(...main.chunks);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false, allChats: true });
      check(await iconsDone(env), `шим не ответил о значках при сбое чанка: ${JSON.stringify(env.diags())}`);
      check(env.diags().includes('icons_missing'), `сбой чанка не назван отсутствием значков: ${JSON.stringify(env.diags())}`);
      const shapes = iconsOf(env).filter((message) => message.nodes);
      check(
        shapes.length === 7 && shapes.at(-1).name === 'loader-circle',
        `значки после сбоя чанка: ${JSON.stringify(shapes.map((message) => message.name))}`,
      );
      expectFallback(env, 'после сбоя чанка');
      check(typeof env.indexTick === 'function', 'опрос индекса не запущен');
    },
  ],
  [
    'сбой главного модуля не оставляет без чанковых значков',
    async (shim) => {
      const env = makeEnv(shim);
      // Ссылка на главный модуль есть, самого файла нет; чанки значков на месте.
      const main = mainScript('failed', 'index-AbCd1234.js', { chunks: true });
      env.mainScripts.push(main);
      env.preloads.push(...main.chunks);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      check(await iconsDone(env), `шим не ответил о значках при сбое главного модуля: ${JSON.stringify(env.diags())}`);
      check(env.diags().includes('icons_missing') && !env.diags().includes('icons_ready'), `счётчики при сбое главного модуля: ${JSON.stringify(env.diags())}`);
      const names = iconsOf(env).filter((message) => message.nodes).map((message) => message.name).join(',');
      check(names === 'loader-circle,triangle-alert', `чанковые значки при сбое главного модуля: ${names}`);
    },
  ],
  [
    'без тега главного модуля чанковые значки загружаются',
    async (shim) => {
      const env = makeEnv(shim);
      // Тега главного модуля на странице нет — только ссылки на чанки значков.
      const main = mainScript('ready', 'index-AbCd1234.js', { chunks: true });
      env.preloads.push(...main.chunks);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      check(await iconsDone(env), `шим не ответил о значках без главного модуля: ${JSON.stringify(env.diags())}`);
      check(env.diags().includes('icons_missing') && !env.diags().includes('icons_ready'), `счётчики без главного модуля: ${JSON.stringify(env.diags())}`);
      const names = iconsOf(env).filter((message) => message.nodes).map((message) => message.name).join(',');
      check(names === 'loader-circle,triangle-alert', `чанковые значки без главного модуля: ${names}`);
    },
  ],
  // Охраняющие: обёртка чанка первой в документе отдаёт тот же значок, двойник сверен с образцом сообщений.
  [
    'обёртка чанка первой в документе отдаёт тот же значок',
    async (shim) => {
      const env = makeEnv(shim);
      const main = mainScript('ready', 'index-AbCd1234.js', { chunks: 'wrapped' });
      env.mainScripts.push(main);
      env.preloads.push(...main.chunks);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      check(await iconsDone(env), `шим не ответил о значках с обёртками чанков: ${JSON.stringify(env.diags())}`);
      check(env.diags().includes('icons_ready') && !env.diags().includes('icons_missing'), `счётчики с обёртками: ${JSON.stringify(env.diags())}`);
      const shapes = iconsOf(env).filter((message) => message.nodes);
      check(
        shapes.map((message) => message.name).join() ===
          'smartphone,message-circle-question-mark,shield-question-mark,clock-alert,hourglass,pin,loader-circle,triangle-alert' &&
          shapes.slice(6).every((message, at) => JSON.stringify(message.nodes) === JSON.stringify(BUNDLE_ICON_NODES[ICON_CHUNK_NAMES[at]])),
        `значки с обёртками чанков: ${JSON.stringify(shapes.map((message) => message.name))}`,
      );
    },
  ],
  [
    'двойник значков сверен с образцом сообщений',
    async () => {
      // Узлы значков лежат в трёх копиях: двойник харнесса, запасной набор приложения (его сверяет тест) и образец.
      for (const [name, nodes] of Object.entries(BUNDLE_ICON_NODES)) {
        const sample = ICON_MESSAGES.find((message) => message.name === name && message.nodes);
        check(sample && JSON.stringify(sample.nodes) === JSON.stringify(nodes), `контуры «${name}» в двойнике отличаются от образца`);
      }
    },
  ],
  // Список активных чатов — по дереву задач страницы (пункт 7.34): в нём чаты всех проектов компьютера и «Задачи»
  // вне проектов, какое бы рабочее пространство ни было открыто; активность к задачам приклеил вендор. Индекс
  // открытого проекта нужен списку лишь для отложенного вопроса. Сценарии списка стоят в конце: прежние переведены
  // с индекса на дерево здесь, а не на прежних местах.
  [
    'чат без проекта в работе показан при открытом другом проекте',
    async (shim) => {
      // Открыт проект «Готовки»: индекс перечисляет только его сессии. В дереве — ещё выполняющийся чат другого
      // проекта и чат вне проектов.
      const cooking = task('sess-a', 'Сборка', { phase: 'running', project: 'cook' });
      const checking = task('sess-b', 'Проверка', { phase: 'running', project: 'site', at: 200 });
      const noting = task('sess-c', 'Заметка', { phase: 'running', project: null });
      const projects = [PROJECT, { id: 'cook', hostId: 'local' }, { id: 'site', hostId: 'local' }];
      const env = await indexPage(shim, 'ready', { sessions: [session('sess-a', 'Сборка')], tree: [cooking, checking, noting], projects });
      check(
        statusesOf(env).join() === 'running:Сборка;running:Проверка;running:Заметка',
        `список при открытом другом проекте: ${JSON.stringify(statusesOf(env))}`,
      );
      // Открыли другой проект: индекс сменился целиком, список прежний.
      env.reactPage().set([session('sess-b', 'Проверка')]);
      env.indexTick();
      check(statusesOf(env).length === 1, `смена проекта сменила список: ${JSON.stringify(statusesOf(env))}`);
      // Оба окончены, их никто не открыл: остались в списке непросмотренными завершениями.
      env.reactPage().setTree(
        [
          cooking,
          task('sess-b', 'Проверка', { unreadAt: 900, project: 'site' }),
          task('sess-c', 'Заметка', { unreadAt: 800, project: null }),
        ],
        projects,
      );
      env.indexTick();
      check(
        statusesOf(env).join() === 'running:Сборка;running:Проверка;running:Заметка,running:Сборка;unread:Проверка;unread:Заметка',
        `список после конца работы: ${JSON.stringify(statusesOf(env))}`,
      );
    },
  ],
  [
    'список активных чатов уходит первым шагом в порядке страницы',
    async (shim) => {
      // Чат без состояния и без названия в список не входит.
      const env = await indexPage(shim, 'ready', {
        tree: [
          task('sess-d', 'Готово'),
          task('sess-c', 'Сборка', { phase: 'running' }),
          task('sess-e', '   ', { phase: 'running' }),
          task('sess-g', 'Отчёт', { phase: 'error' }),
          task('sess-f', 'Плагин', { permissions: 1 }),
          task('sess-b', 'Сборка', { phase: 'prewarming' }),
          task('sess-h', 'Хуки', { phase: 'running' }),
        ],
      });
      check(
        statusesOf(env).join() === 'running:Хуки;running:Сборка;running:Сборка;error:Отчёт;permission:Плагин',
        `список первого шага: ${JSON.stringify(statusesOf(env))}`,
      );
    },
  ],
  [
    'список активных чатов уходит по изменению и молчит без него',
    async (shim) => {
      const env = await indexPage(shim, 'ready', {
        tree: [task('sess-a', 'Отчёт', { phase: 'running' }), task('sess-b', 'Сборка', { phase: 'running' })],
      });
      for (let step = 0; step < 3; step += 1) env.indexTick();
      check(statusesOf(env).join() === 'running:Сборка;running:Отчёт', `список без изменений: ${JSON.stringify(statusesOf(env))}`);
      // Один чат завершился непросмотренным, другой ждёт ответа, третий появился.
      env.reactPage().setTree([
        task('sess-a', 'Отчёт', { unreadAt: 500 }),
        task('sess-b', 'Сборка', { inputs: 1 }),
        task('sess-c', 'План', { phase: 'running' }),
      ]);
      env.indexTick();
      check(
        statusesOf(env).join() === 'running:Сборка;running:Отчёт,running:План;input:Сборка;unread:Отчёт',
        `список после изменений: ${JSON.stringify(statusesOf(env))}`,
      );
      env.indexTick();
      check(statusesOf(env).length === 2, `список без изменений ушёл повторно: ${JSON.stringify(statusesOf(env))}`);
    },
  ],
  [
    'пустой список уходит первым шагом и когда последний чат закончился',
    async (shim) => {
      const env = await indexPage(shim, 'ready', { tree: [task('sess-a', 'Готово')] });
      check(statusesOf(env).join() === '', `пустой список первым шагом: ${JSON.stringify(statusesOf(env))}`);
      env.reactPage().setTree([task('sess-a', 'Готово', { phase: 'running' })]);
      env.indexTick();
      // Чат открыт: его завершение просмотрено — в списке ничего нет.
      env.pane('sess-a');
      env.reactPage().setTree([task('sess-a', 'Готово')]);
      env.indexTick();
      check(statusesOf(env).join() === ',running:Готово,', `список после конца работы: ${JSON.stringify(statusesOf(env))}`);
    },
  ],
  [
    'название в списке свёрнуто по пробелам и обрезано до 80 символов',
    async (shim) => {
      const long = 'я'.repeat(79) + '\uD83D\uDE00' + 'хвост';
      const env = await indexPage(shim, 'ready', {
        tree: [task('sess-a', '  Отчёт \n  о  работе  ', { phase: 'running' }), task('sess-b', long, { phase: 'running' })],
      });
      const items = (env.sent.filter((message) => message.m === 'status').at(-1) || { items: [] }).items;
      const report = items.find((item) => item.id === 'sess-a');
      const longItem = items.find((item) => item.id === 'sess-b');
      check(report?.title === 'Отчёт о работе', `название не свёрнуто по пробелам: ${JSON.stringify(items)}`);
      // Суррогатная пара на границе не разрезается: 79 букв и значок целиком.
      check(longItem?.title === 'я'.repeat(79) + '\uD83D\uDE00', `название обрезано не по символам: ${JSON.stringify(longItem)}`);
    },
  ],
  // Мост принимает сообщение до 4096 символов: список держится в 24 чатах и 3600 символах — лишнее уходит с конца.
  [
    'список ограничен 24 чатами и пределом длины',
    async (shim) => {
      const make = (phase, count, name) =>
        Array.from({ length: count }, (item, at) => task(`${name}-${at}`, `Чат ${at}`, { phase }));
      const env = await indexPage(shim, 'ready', { tree: [...make('running', 20, 'work'), ...make('error', 10, 'fail')] });
      // Порядок страницы: активные раньше, в предел вошли все двадцать работающих и четыре из десяти упавших.
      const codes = (env.sent.filter((message) => message.m === 'status').at(-1) || { items: [] }).items.map((item) => item.code);
      check(
        codes.length === 24 && codes.filter((code) => code === 'running').length === 20 &&
          codes.filter((code) => code === 'error').length === 4,
        `состав списка у предела: ${codes.join(',')}`,
      );
      const wide = Array.from(
        { length: 20 },
        (item, at) => task(`${'x'.repeat(120)}${at}`.slice(0, 128), 'Н'.repeat(80), { phase: 'error' }),
      );
      const second = await indexPage(shim, 'ready', { tree: wide });
      const message = second.sent.filter((item) => item.m === 'status').at(-1) || { items: [] };
      const whole = wide.map((item) => ({ id: item.taskId, title: item.title, code: 'error' }));
      check(JSON.stringify(message).length <= 3600, `сообщение длиннее предела: ${JSON.stringify(message).length}`);
      check(
        JSON.stringify({ m: 'status', items: whole.slice(0, message.items.length + 1) }).length > 3600,
        `список обрезан раньше предела: ${message.items.length} чатов`,
      );
    },
  ],
  // Дерева нет (страница грузится, провайдер не найден) — состояния чатов неизвестны: список остаётся прежним,
  // что бы ни говорил индекс.
  [
    'без дерева задач список не меняется',
    async (shim) => {
      const env = await indexPage(shim, 'ready', { sessions: [session('sess-a', 'Отчёт')] });
      for (let step = 0; step < 3; step += 1) env.indexTick();
      check(statusesOf(env).length === 0, `список без дерева: ${JSON.stringify(statusesOf(env))}`);
      // Дерево появилось — список ушёл; пропало и индекс изменился — прежний список остаётся.
      env.reactPage().setTree([task('sess-a', 'Отчёт', { phase: 'running' })]);
      env.indexTick();
      check(statusesOf(env).join() === 'running:Отчёт', `список живого дерева: ${JSON.stringify(statusesOf(env))}`);
      env.reactPage().dropTree();
      env.reactPage().set([finished('sess-a', 'Отчёт')]);
      env.indexTick();
      check(statusesOf(env).length === 1, `список изменился без дерева: ${JSON.stringify(statusesOf(env))}`);
      // Страница без дерева React — как прежде.
      const plain = makeEnv(shim, 'ready');
      plain.window.ZcodeShim.configure({ bypass: false, reopen: false });
      plain.indexTick();
      check(statusesOf(plain).length === 0, `страница без дерева React прислала список: ${JSON.stringify(plain.sent)}`);
    },
  ],
  [
    'план — вопрос, отложенный вопрос — отдельное состояние',
    async (shim) => {
      // Отложенный вопрос дерево не различает: подробностей ожидания у него нет, только счётчики.
      const timer = { ...pending('userInput', 'ask-2'), autoResolution: { state: 'scheduled' } };
      const snoozed = { ...pending('userInput', 'ask-4'), autoResolution: { state: 'snoozed' } };
      const env = await indexPage(shim, 'ready', {
        sessions: [session('sess-d', 'Таймер', timer), session('sess-b', 'Позже', snoozed)],
        tree: [
          task('sess-c', 'Плагин', { permissions: 1 }),
          task('sess-d', 'Таймер', { inputs: 1 }),
          task('sess-a', 'План', { inputs: 1 }),
          task('sess-b', 'Позже', { inputs: 1 }),
          task('sess-e', 'Разрешение', { permissions: 1 }),
        ],
      });
      check(
        statusesOf(env).join() === 'permission:Разрешение;input:Таймер;permission:Плагин;snoozed:Позже;input:План',
        `состояния ожидания: ${JSON.stringify(statusesOf(env))}`,
      );
      // Индекс больше не отвечает: тот же вопрос — обычное ожидание ответа.
      env.reactPage().set([session('sess-d', 'Таймер', timer)], 'connecting');
      env.indexTick();
      check(
        statusesOf(env).join() ===
          'permission:Разрешение;input:Таймер;permission:Плагин;snoozed:Позже;input:План,permission:Разрешение;input:Таймер;permission:Плагин;input:Позже;input:План',
        `состояния без живого индекса: ${JSON.stringify(statusesOf(env))}`,
      );
    },
  ],
  [
    'ошибка важнее ожидания и непросмотренного завершения',
    async (shim) => {
      const env = await indexPage(shim, 'ready', {
        tree: [task('sess-a', 'Сборка', { phase: 'running' }), task('sess-b', 'Отчёт', { phase: 'running' })],
      });
      env.reactPage().setTree([
        task('sess-a', 'Сборка', { phase: 'error', permissions: 1 }),
        task('sess-b', 'Отчёт', { phase: 'error', unreadAt: 700 }),
      ]);
      env.indexTick();
      check(
        statusesOf(env).join() === 'running:Отчёт;running:Сборка,error:Отчёт;error:Сборка',
        `состояния упавших чатов: ${JSON.stringify(statusesOf(env))}`,
      );
    },
  ],
  [
    'открытый чат остаётся в списке на общих основаниях',
    async (shim) => {
      const env = await indexPage(shim, 'ready', {
        pane: 'sess-a',
        tree: [task('sess-a', 'Отчёт', { inputs: 1 }), task('sess-b', 'Сборка', { phase: 'running' })],
      });
      // Телефон вместо состояния открытому чату ставит приложение.
      check(statusesOf(env).join() === 'running:Сборка;input:Отчёт', `список с открытым чатом: ${JSON.stringify(statusesOf(env))}`);
    },
  ],
  [
    'задача с идентификатором вне шаблона моста не бьёт список активных чатов',
    async (shim) => {
      // Мост бьёт сообщение целиком, если хоть один идентификатор не прошёл его шаблон: такая задача в список не входит.
      const env = await indexPage(shim, 'ready', {
        tree: [
          task('sess-a', 'Отчёт', { phase: 'running' }),
          task('сессия с пробелом', 'Бета', { permissions: 1 }),
          task('x'.repeat(129), 'Гамма', { phase: 'running' }),
          task('sess.b_c-1', 'Дельта', { phase: 'running' }),
        ],
      });
      check(statusesOf(env).join() === 'running:Дельта;running:Отчёт', `список с негодным идентификатором: ${JSON.stringify(statusesOf(env))}`);
    },
  ],
  // Правки по ревью шага A пункта 7.18: список не бьётся о негодный идентификатор и переживает сбой моста.
  [
    'счётчик ожидания дерева даёт состояние ответа',
    async (shim) => {
      // У дерева нет ни вида ожидания, ни его подробностей — только счётчики: вопрос без фазы хода ждёт ответа,
      // чат со счётчиками и выполняющимся ходом — тоже.
      const env = await indexPage(shim, 'ready', {
        tree: [task('sess-a', 'Отчёт', { inputs: 1 }), task('sess-b', 'Хуки', { phase: 'running', inputs: 0 })],
      });
      check(statusesOf(env).join() === 'running:Хуки;input:Отчёт', `счётчики ожидания: ${JSON.stringify(statusesOf(env))}`);
    },
  ],
  [
    'сбой отправки списка повторяет его на следующем шаге',
    async (shim) => {
      const env = await indexPage(shim, 'ready', { tree: [task('sess-a', 'Отчёт', { phase: 'running' })] });
      // Мост закрылся ровно на изменении списка: сообщение считается ушедшим только после отправки.
      let closed = true;
      const post = env.window.ZcodeNative.postMessage;
      env.window.ZcodeNative.postMessage = (raw) => {
        if (closed && JSON.parse(raw).m === 'status') {
          closed = false;
          throw new Error('мост закрыт');
        }
        post(raw);
      };
      env.reactPage().setTree([task('sess-a', 'Отчёт', { phase: 'running' }), task('sess-b', 'Сборка', { phase: 'running' })]);
      env.indexTick();
      env.indexTick();
      check(statusesOf(env).join() === 'running:Отчёт,running:Сборка;running:Отчёт', `список после сбоя моста: ${JSON.stringify(statusesOf(env))}`);
    },
  ],
  // Чат с фоновой работой (пункт 7.28, раздел 4.5 его спецификации): ход окончен, работает запущенное им фоновое.
  // В списке активных чатов он активный, а не непросмотренное завершение: код running с признаком bg.
  [
    'чат с фоновой работой активен и несёт признак фона',
    async (shim) => {
      // Страница ставит такой чат в начало списка; для приложения он не «завершён».
      const env = await indexPage(shim, 'ready', {
        tree: [task('sess-a', 'Отчёт', { phase: 'completedSuccess', background: true })],
      });
      const items = env.sent.filter((message) => message.m === 'status').at(-1).items;
      check(
        items.length === 1 && items[0].code === 'running' && items[0].bg === 1,
        `чат с фоновой работой: ${JSON.stringify(items)}`,
      );
    },
  ],
  // Охраняющие: ошибка и ожидание при фоновой работе — прежние состояния без признака; работающий ход — без признака.
  [
    'ошибка с фоновой работой — ошибка без признака фона',
    async (shim) => {
      // Упавший сеанс требует внимания, как и раньше: фоновая работа ошибку не отменяет.
      const env = await indexPage(shim, 'ready', {
        tree: [task('sess-a', 'Отчёт', { phase: 'error', background: true })],
      });
      const items = env.sent.filter((message) => message.m === 'status').at(-1).items;
      check(
        items[0]?.code === 'error' && items[0].bg === undefined,
        `ошибка с фоновой работой: ${JSON.stringify(items)}`,
      );
    },
  ],
  [
    'ожидание при фоновой работе — вопрос без признака фона',
    async (shim) => {
      const env = await indexPage(shim, 'ready', {
        tree: [task('sess-a', 'Отчёт', { background: true, inputs: 1 })],
      });
      const items = env.sent.filter((message) => message.m === 'status').at(-1).items;
      check(
        items[0]?.code === 'input' && items[0].bg === undefined,
        `ожидание при фоновой работе: ${JSON.stringify(items)}`,
      );
    },
  ],
  [
    'работающий ход не несёт признака фона',
    async (shim) => {
      const env = await indexPage(shim, 'ready', {
        tree: [task('sess-a', 'Отчёт', { phase: 'running' }), task('sess-b', 'Сборка', { phase: 'running', background: true })],
      });
      const items = env.sent.filter((message) => message.m === 'status').at(-1).items;
      check(
        items.length === 2 && items.every((item) => item.bg === undefined),
        `признак фона у работающего хода: ${JSON.stringify(items)}`,
      );
    },
  ],
  // Чат с оконченным ходом и фоновой работой активен и в списке (running с признаком фона), и в числах уведомления
  // сессии: оба читаются из дерева задач одним читателем состояний (пункт 7.34, шаг 2). Ошибка при фоновой работе
  // остаётся требующей внимания.
  [
    'фоновый чат активен в списке и в числах уведомления',
    async (shim) => {
      const env = await indexPage(shim, 'ready', { tree: [task('sess-a', 'Отчёт', { phase: 'running' })] });
      // Ход окончен, а фоновая работа идёт.
      env.reactPage().setTree([task('sess-a', 'Отчёт', { phase: 'completedSuccess', background: true })]);
      env.indexTick();
      const items = env.sent.filter((message) => message.m === 'status').at(-1).items;
      check(
        items.length === 1 && items[0].code === 'running' && items[0].bg === 1,
        `список после конца хода: ${JSON.stringify(items)}`,
      );
      // Чат оставался активным: числа не менялись и повторно не уходили.
      check(statsOf(env).join() === '1/0', `числа после конца хода: ${JSON.stringify(statsOf(env))}`);
      // Тот же ход с новым требующим внимания чатом: фоновый чат входит в активные — 1/1, а не 0/1.
      env.reactPage().setTree([
        task('sess-a', 'Отчёт', { phase: 'completedSuccess', background: true }),
        task('sess-b', 'Сборка', { unreadAt: 500 }),
      ]);
      env.indexTick();
      check(statsOf(env).join() === '1/0,1/1', `числа фонового и непросмотренного: ${JSON.stringify(statsOf(env))}`);
      env.reactPage().setTree([task('sess-a', 'Отчёт', { phase: 'error', background: true })]);
      env.indexTick();
      check(statsOf(env).join() === '1/0,1/1,0/1', `числа упавшего фонового чата: ${JSON.stringify(statsOf(env))}`);
    },
  ],
  [
    'оконченный непросмотренный чат остаётся в списке до открытия',
    async (shim) => {
      // Чат окончен, пока его проект не был открыт: страница не видела его выполняющимся. Список держит отметка
      // компьютера (unreadAt) — она у задачи дерева и перезагрузку страницы переживает.
      const tree = [task('sess-a', 'Отчёт', { project: 'site', unreadAt: 400 })];
      const projects = [PROJECT, { id: 'site', hostId: 'local' }];
      const env = await indexPage(shim, 'ready', { tree, projects });
      check(statusesOf(env).join() === 'unread:Отчёт', `непросмотренное завершение: ${JSON.stringify(statusesOf(env))}`);
      const reloaded = await indexPage(shim, 'ready', { tree, projects });
      check(statusesOf(reloaded).join() === 'unread:Отчёт', `после перезагрузки страницы: ${JSON.stringify(statusesOf(reloaded))}`);
      // Чат открыт: непросмотренным он не считается, даже пока компьютер не снял отметку, — из списка выбыл.
      env.pane('sess-a');
      env.indexTick();
      check(statusesOf(env).join() === 'unread:Отчёт,', `список после открытия чата: ${JSON.stringify(statusesOf(env))}`);
    },
  ],
  [
    'архивная задача и задача удалённого проекта не входят, пустое дерево не шлёт список',
    async (shim) => {
      // Пустое дерево — данных нет: сообщение не уходит, приложение держит прежний список.
      const env = await indexPage(shim, 'ready', { tree: [], projects: [] });
      for (let step = 0; step < 3; step += 1) env.indexTick();
      check(statusesOf(env).length === 0, `пустое дерево прислало список: ${JSON.stringify(statusesOf(env))}`);
      // Провайдер без factTree рядом с деревом — не дерево задач.
      env.react.context.memoizedProps = { value: { tree: { tasks: [task('sess-x', 'Чужое', { phase: 'running' })], projects: [] } } };
      env.indexTick();
      check(statusesOf(env).length === 0, `провайдер без factTree принят за дерево: ${JSON.stringify(statusesOf(env))}`);
      env.reactPage().setTree(
        [
          task('sess-a', 'Отчёт', { phase: 'running' }),
          task('sess-b', 'Старое', { phase: 'running', archived: true }),
          task('sess-c', 'Удалённое', { phase: 'running', project: 'gone' }),
          task('sess-d', 'Тихий'),
        ],
        [PROJECT, { id: 'gone', hostId: 'local', deleted: true }],
      );
      env.indexTick();
      check(statusesOf(env).join() === 'running:Отчёт', `архив и удалённый проект в списке: ${JSON.stringify(statusesOf(env))}`);
    },
  ],
  [
    'на широком окне без страницы оболочки список уходит',
    async (shim) => {
      // Альбомная ориентация или планшет: мобильной оболочки вендора нет, дерево задач — есть.
      const env = await indexPage(shim, 'ready', { tree: [task('sess-a', 'Отчёт', { phase: 'running' })] });
      check(typeof env.shell === 'function', 'на широком окне нарисована страница оболочки');
      check(statusesOf(env).join() === 'running:Отчёт', `список без оболочки: ${JSON.stringify(statusesOf(env))}`);
    },
  ],
  // Диагностика источника: сколько в дереве задач, сколько с активностью и сколько активных вне открытого
  // рабочего пространства. Числа идут в имени счётчика: сообщение diag моста несёт только имя.
  [
    'счётчик status_tree уходит один раз, когда открытое пространство известно',
    async (shim) => {
      // Открыт проект proj-main; «Проверка» — в другом проекте, «Тихий» — без активности.
      const tasks = [
        task('sess-a', 'Отчёт', { phase: 'running' }),
        task('sess-b', 'Проверка', { phase: 'running', project: 'site' }),
        task('sess-c', 'Тихий'),
      ];
      const projects = [PROJECT, { id: 'site', hostId: 'local' }];
      const env = await indexPage(shim, 'ready', { tree: tasks, projects });
      const counters = () => env.diags().filter((name) => name.startsWith('status_tree'));
      // Широкое окно: мобильной оболочки нет, ключ открытого пространства шиму неизвестен — счётчик ждёт.
      check(counters().length === 0, `счётчик дерева ушёл без открытого пространства: ${env.diags()}`);
      env.showPage('home');
      fiberShell(env, { tasks, projects, workspace: { path: '/ws/proj-main', identity: '' } });
      env.indexTick();
      env.indexTick();
      check(counters().join() === 'status_tree_3_2_1', `счётчик дерева: ${counters()}`);
    },
  ],
  [
    'внутри состояния свежие чаты раньше',
    async (shim) => {
      const env = await indexPage(shim, 'ready', {
        tree: [
          task('sess-a', 'Старая', { phase: 'running', at: 100 }),
          task('sess-b', 'Новая', { phase: 'running', at: 900 }),
          task('sess-c', 'Прочитанная раньше', { unreadAt: 200 }),
          task('sess-d', 'Прочитанная позже', { unreadAt: 800 }),
        ],
      });
      check(
        statusesOf(env).join() === 'running:Новая;running:Старая;unread:Прочитанная позже;unread:Прочитанная раньше',
        `порядок внутри состояния: ${JSON.stringify(statusesOf(env))}`,
      );
    },
  ],
  // Диагностика источника уходит следом за первым доставленным списком: сбой моста на сообщении списка не
  // защёлкивает счётчик. Числа счётчика — задачи дерева после фильтров (архив и удалённые проекты не входят) и
  // активные из них.
  [
    'счётчик дерева уходит следом за доставленным списком',
    async (shim) => {
      const tasks = [task('sess-a', 'Отчёт', { phase: 'running' })];
      const projects = [PROJECT];
      const env = makeEnv(shim, 'ready');
      env.lang = 'ru-RU';
      env.reactPage().set([]);
      env.showPage('home');
      fiberShell(env, { tasks, projects, workspace: { path: '/ws/proj-main', identity: '' } });
      const counters = () => env.diags().filter((name) => name.startsWith('status_tree'));
      // Мост закрылся ровно на первом сообщении списка — оно уходит первым же шагом опроса, при configure:
      // ничего не доставлено.
      let closed = true;
      const post = env.window.ZcodeNative.postMessage;
      env.window.ZcodeNative.postMessage = (raw) => {
        if (closed && JSON.parse(raw).m === 'status') {
          closed = false;
          throw new Error('мост закрыт');
        }
        post(raw);
      };
      env.window.ZcodeShim.configure({ bypass: false, reopen: false, allChats: true });
      check(
        statusesOf(env).length === 0 && counters().length === 0,
        `до доставленного списка ушли: ${JSON.stringify([statusesOf(env), counters()])}`,
      );
      env.indexTick();
      check(
        statusesOf(env).join() === 'running:Отчёт' && counters().join() === 'status_tree_1_1_0',
        `после доставки списка: ${JSON.stringify([statusesOf(env), counters()])}`,
      );
    },
  ],
  [
    'числа счётчика дерева — задачи после фильтров и активные из них',
    async (shim) => {
      // Архивная задача и задача удалённого проекта в число задач дерева не входят: активные — из них.
      const projects = [PROJECT, { id: 'gone', hostId: 'local', deleted: true }];
      const tasks = [
        task('sess-a', 'Отчёт', { phase: 'running' }),
        task('sess-b', 'Старое', { phase: 'running', archived: true }),
        task('sess-c', 'Удалённое', { phase: 'running', project: 'gone' }),
        task('sess-d', 'Тихий'),
      ];
      const env = await indexPage(shim, 'ready', { tree: tasks, projects });
      env.showPage('home');
      fiberShell(env, { tasks, projects, workspace: { path: '/ws/proj-main', identity: '' } });
      env.indexTick();
      const counters = env.diags().filter((name) => name.startsWith('status_tree'));
      check(counters.join() === 'status_tree_2_1_0', `числа счётчика дерева: ${counters}`);
    },
  ],
  // Перерисовка провайдера: у прежнего волокна остаётся прежнее значение, current — новое дерево волокон. Шим
  // читает current (stateNode.current корня): обход от устаревшего корня давал бы прежний список.
  [
    'после перерисовки провайдера список читается по актуальному дереву',
    async (shim) => {
      const env = await indexPage(shim, 'ready', { tree: [task('sess-a', 'Прежняя', { phase: 'running' })] });
      env.showPage('home');
      fiberShell(env, { stale: true, tasks: [task('sess-b', 'Новая', { phase: 'running' })], projects: [PROJECT] });
      env.indexTick();
      check(
        statusesOf(env).join() === 'running:Прежняя,running:Новая',
        `список после перерисовки провайдера: ${JSON.stringify(statusesOf(env))}`,
      );
    },
  ],
  // Имя проекта чата — из дерева задач: у задачи projectId и hostId, у проекта id, hostId и name. Чат вне проектов
  // несёт пустое имя (подпись подставляет приложение), неизвестный проект — имени не несёт.
  [
    'список активных чатов несёт имя проекта',
    async (shim) => {
      // Два проекта с одним идентификатором на разных хостах: задача узнаёт свой по хосту.
      const projects = [
        { id: 'dup', hostId: 'remote', name: 'Другой хост' },
        { ...PROJECT, name: 'Проект' },
        { id: 'site', hostId: 'local', name: '  Сайт   версии 2 ' },
        { id: 'long', hostId: 'local', name: 'Д'.repeat(150) },
        { id: 'blank', hostId: 'local', name: '  ' },
        { id: 'dup', hostId: 'local', name: 'Свой хост' },
      ];
      const env = await indexPage(shim, 'ready', {
        tree: [
          task('sess-a', 'Отчёт', { phase: 'running' }),
          task('sess-b', 'Сборка', { phase: 'running', project: 'site' }),
          task('sess-c', 'Заметка', { phase: 'running', project: null }),
          task('sess-d', 'Длинный', { phase: 'running', project: 'long' }),
          task('sess-e', 'Безымянный', { phase: 'running', project: 'blank' }),
          task('sess-f', 'Чужой', { phase: 'running', project: 'dup', hostId: 'remote' }),
          task('sess-g', 'Свой', { phase: 'running', project: 'dup' }),
        ],
        projects,
      });
      const list = env.sent.filter((message) => message.m === 'status').at(-1);
      const names = (list ? list.items : []).map((item) => item.project);
      check(
        JSON.stringify(names) === JSON.stringify(['Другой хост', 'Проект', 'Сайт версии 2', 'Д'.repeat(128), null, 'Свой хост', '']),
        `имена проектов в списке: ${JSON.stringify(names)}`,
      );
    },
  ],
  [
    'сообщение chat называет проект открытого чата',
    async (shim) => {
      const env = await indexPage(shim, 'ready', {
        tree: [task('sess-a', 'Отчёт', { phase: 'running' }), task('sess-b', 'Заметка', { phase: 'running', project: null })],
        projects: [{ ...PROJECT, name: 'Проект' }],
      });
      await enterChat(env, env.add('Отчёт', false, false, 'k-a'), 'sess-a');
      check(
        JSON.stringify(chatsOf(env).at(-1)) ===
          JSON.stringify({ m: 'chat', open: 1, key: 'k-a', title: 'Отчёт', id: 'sess-a', project: 'Проект' }),
        `сообщение чата без имени проекта: ${JSON.stringify(chatsOf(env))}`,
      );
      // Чат вне проектов назван пустым именем: подпись подставит приложение. Сообщение чата приходит в отложенном
      // проходе спустя 150 мс — второй чат ждёт своего сообщения.
      const before = chatsOf(env).length;
      await enterChat(env, env.add('Заметка', false, false, 'k-b'), 'sess-b');
      await waitFor(() => chatsOf(env).length > before, 800);
      check(
        JSON.stringify(chatsOf(env).at(-1)) ===
          JSON.stringify({ m: 'chat', open: 1, key: 'k-b', title: 'Заметка', id: 'sess-b', project: '' }),
        `чат вне проекта назван не пустым именем: ${JSON.stringify(chatsOf(env))}`,
      );
    },
  ],
  // Проект открытого после перезагрузки чата — из записи открытого или последнего чата, пока дерево его не знает;
  // дерево вернее записи.
  [
    'неизвестный проект не затирает сохранённый',
    async (shim) => {
      const expected = { m: 'chat', open: 1, key: 'k-a', title: 'Отчёт', id: 'sess-a', project: 'Проект' };
      const record = { key: 'k-a', title: 'Отчёт', session: 'sess-a', project: 'Проект' };
      const env = await indexPage(shim, 'ready', { store: { [OPEN_KEY]: JSON.stringify(record) } });
      env.showPage('chat', ['.lucide-arrow-left', '.lucide-sun']);
      env.pane('sess-a');
      env.mutate();
      await waitFor(() => chatsOf(env).length > 0, 800);
      check(
        JSON.stringify(chatsOf(env).at(-1)) === JSON.stringify(expected),
        `проект не взят из записи открытого чата: ${JSON.stringify(chatsOf(env))}`,
      );
      // Дерево узнало задачу под другим именем — проект переименован: сообщение называет имя дерева, запись не трогает.
      env.reactPage().setTree([task('sess-a', 'Отчёт', { project: 'site' })], [PROJECT, { id: 'site', hostId: 'local', name: 'Сайт' }]);
      env.indexTick();
      env.mutate();
      await wait(400);
      check(
        JSON.stringify(chatsOf(env).at(-1)) === JSON.stringify({ ...expected, project: 'Сайт' }),
        `имя дерева не заменило имя записи: ${JSON.stringify(chatsOf(env))}`,
      );
      check(openChatOf(env).project === 'Проект', `запись открытого чата перезаписана: ${env.store[OPEN_KEY]}`);
      // Записи открытого чата нет — приложение закрыли на списке, страница сама вернулась в чат: имя из записи последнего чата.
      const last = await indexPage(shim, 'ready', {
        store: { [LAST_KEY]: JSON.stringify({ key: 'k-a', title: 'Отчёт', project: 'Проект' }) },
      });
      last.showPage('chat', ['.lucide-arrow-left', '.lucide-sun']);
      last.pane('sess-a');
      last.mutate();
      await waitFor(() => chatsOf(last).length > 0, 800);
      check(
        JSON.stringify(chatsOf(last).at(-1)) === JSON.stringify(expected),
        `проект не взят из записи последнего чата: ${JSON.stringify(chatsOf(last))}`,
      );
    },
  ],
  // Запасной путь без дерева — блок проекта списка: имя читает нажатие строки, его хранят запись последнего чата
  // и запись открытого чата; строка без блока сохранённого имени не затирает, чужому чату оно не достаётся.
  [
    'нажатие строки читает имя проекта блока списка',
    async (shim) => {
      const env = await indexPage(shim, 'ready');
      const row = env.add('Отчёт', true, false, 'k-a');
      env.inBlock(row, '  Проект   сайта ');
      env.mutate();
      await wait(400);
      const last = JSON.stringify({ key: 'k-a', title: 'Отчёт', project: 'Проект сайта' });
      check(env.store[LAST_KEY] === last, `запись последнего чата без имени проекта: ${env.store[LAST_KEY]}`);
      await enterChat(env, row, 'sess-a');
      check(
        JSON.stringify(openChatOf(env)) === JSON.stringify({ key: 'k-a', title: 'Отчёт', session: 'sess-a', project: 'Проект сайта' }),
        `запись открытого чата без имени проекта: ${JSON.stringify(openChatOf(env))}`,
      );
      check(
        JSON.stringify(chatsOf(env).at(-1)) ===
          JSON.stringify({ m: 'chat', open: 1, key: 'k-a', title: 'Отчёт', id: 'sess-a', project: 'Проект сайта' }),
        `сообщение чата без имени проекта из списка: ${JSON.stringify(chatsOf(env))}`,
      );
      // Тот же чат строкой вне блока (другой вид списка): имя остаётся из записи.
      env.showPage('home');
      row.active = false;
      env.add('Отчёт', true, false, 'k-a');
      env.mutate();
      await wait(400);
      check(env.store[LAST_KEY] === last, `имя проекта затёрто: ${env.store[LAST_KEY]}`);
      // Другой чат вне блока имени не наследует.
      env.rows.at(-1).active = false;
      env.add('Сборка', true, false, 'k-b');
      env.mutate();
      await wait(400);
      check(
        env.store[LAST_KEY] === JSON.stringify({ key: 'k-b', title: 'Сборка' }),
        `чужое имя проекта унаследовано: ${env.store[LAST_KEY]}`,
      );
    },
  ],
  // Сверка названий (пункт 7.20) следит и за именем проекта: дерево узнаёт переименование проекта раньше
  // приложения — отчёт уходит с прежним названием чата и новым именем проекта.
  [
    'переименование проекта уходит отчётом',
    async (shim) => {
      const env = await indexPage(shim, 'ready', {
        sessions: [session('sess-a', 'Отчёт')],
        tree: [task('sess-a', 'Отчёт')],
        projects: [{ ...PROJECT, name: 'Проект' }],
      });
      // Запись слежения с тем же именем проекта: расхождений нет, отчёта нет.
      env.window.ZcodeShim.watchChats([{ key: '/ws:sess-a', title: 'Отчёт', id: 'sess-a', project: 'Проект' }]);
      check(titlesOf(env).length === 0, `при сходящемся имени проекта ушёл отчёт: ${JSON.stringify(titlesOf(env))}`);
      env.reactPage().setTree([task('sess-a', 'Отчёт')], [{ ...PROJECT, name: 'Новое имя' }]);
      env.indexTick();
      check(
        titlesOf(env).length === 1 &&
          JSON.stringify(titlesOf(env)[0]) ===
            JSON.stringify({ m: 'title', key: '/ws:sess-a', from: 'Отчёт', id: 'sess-a', title: 'Отчёт', project: 'Новое имя' }),
        `отчёт о переименовании проекта не тот: ${JSON.stringify(titlesOf(env))}`,
      );
      // Отчёт уходит один раз на изменение.
      env.indexTick();
      check(titlesOf(env).length === 1, `отчёт повторяется на следующем шаге: ${JSON.stringify(titlesOf(env))}`);
      // Приложение обновило запись и прислало список: повторов нет.
      env.window.ZcodeShim.watchChats([{ key: '/ws:sess-a', title: 'Отчёт', id: 'sess-a', project: 'Новое имя' }]);
      env.indexTick();
      check(titlesOf(env).length === 1, `после обновлённого списка ушёл ещё отчёт: ${JSON.stringify(titlesOf(env))}`);
      // Проект переименован ещё дважды, прежде чем приложение прислало обновлённую запись: уходит отчёт о каждом
      // изменении — повтор отличает от нового изменения имя проекта в запомненном отчёте.
      env.reactPage().setTree([task('sess-a', 'Отчёт')], [{ ...PROJECT, name: 'Проект' }]);
      env.indexTick();
      env.reactPage().setTree([task('sess-a', 'Отчёт')], [{ ...PROJECT, name: 'Третье имя' }]);
      env.indexTick();
      check(
        titlesOf(env).slice(1).map((report) => report.project).join() === 'Проект,Третье имя',
        `переименования до обновлённой записи ушли не все: ${JSON.stringify(titlesOf(env))}`,
      );
      // Запись снова актуальна: следующих отчётов нет.
      env.window.ZcodeShim.watchChats([{ key: '/ws:sess-a', title: 'Отчёт', id: 'sess-a', project: 'Третье имя' }]);
      env.indexTick();
      check(titlesOf(env).length === 3, `после актуальной записи ушёл ещё отчёт: ${JSON.stringify(titlesOf(env))}`);
    },
  ],
  [
    'сверка подписывает чат вне проекта пустым именем',
    async (shim) => {
      const env = await indexPage(shim, 'ready', {
        sessions: [session('sess-a', 'Заметка')],
        tree: [task('sess-a', 'Заметка', { project: null })],
        projects: [PROJECT],
      });
      // Старое избранное имени проекта не имеет: один отчёт приносит пустое имя — чат вне проектов.
      env.window.ZcodeShim.watchChats([{ key: null, title: 'Заметка', id: 'sess-a' }]);
      check(
        titlesOf(env).length === 1 &&
          JSON.stringify(titlesOf(env)[0]) ===
            JSON.stringify({ m: 'title', key: null, from: 'Заметка', id: 'sess-a', title: 'Заметка', project: '' }),
        `отчёт о чате вне проекта не тот: ${JSON.stringify(titlesOf(env))}`,
      );
      // Запись обновилась: следующих отчётов нет.
      env.window.ZcodeShim.watchChats([{ key: null, title: 'Заметка', id: 'sess-a', project: '' }]);
      env.indexTick();
      check(titlesOf(env).length === 1, `отчёт о чате вне проекта повторяется: ${JSON.stringify(titlesOf(env))}`);
    },
  ],
  // Без дерева (страница его ещё не построила) имени проекта нет: отчёта о проекте не уходило и прежде.
  [
    'без дерева отчёт о проекте не уходит',
    async (shim) => {
      const env = await indexPage(shim, 'ready', {
        sessions: [session('sess-a', 'Отчёт'), session('sess-b', 'Заметка')],
      });
      env.window.ZcodeShim.watchChats([
        { key: '/ws:sess-a', title: 'Отчёт', id: 'sess-a', project: 'Проект' },
        { key: null, title: 'Заметка', id: 'sess-b' },
      ]);
      env.indexTick();
      check(titlesOf(env).length === 0, `без дерева ушли отчёты: ${JSON.stringify(titlesOf(env))}`);
    },
  ],
  // Чат из черновика: строку не нажимали, дерево узнаёт задачу позже страницы — имя проекта приходит тем же
  // сообщением, что и название, как только дерево задачу знает.
  [
    'чат из черновика получает имя проекта вместе с названием',
    async (shim) => {
      const projects = [{ ...PROJECT, name: 'Проект' }];
      const env = await indexPage(shim, 'ready', {
        sessions: [session('sess-a', 'Альфа')],
        tree: [task('sess-a', 'Альфа')],
        projects,
      });
      await enterChat(env, env.add('Альфа', false, false, 'k-a'), 'sess-a');
      env.pane('draft');
      env.mutate();
      await waitFor(() => chatsOf(env).length > 1, 800);
      env.reactPage().set([session('sess-a', 'Альфа'), session('sess-new', 'Новый чат')]);
      env.pane('sess-new');
      env.mutate();
      await wait(400);
      env.indexTick();
      check(
        JSON.stringify(chatsOf(env).at(-1)) ===
          JSON.stringify({ m: 'chat', open: 1, key: null, title: 'Новый чат', id: 'sess-new' }),
        `чат из черновика назван с проектом, которого дерево не знает: ${JSON.stringify(chatsOf(env))}`,
      );
      // Дерево узнало задачу — чат вне проектов: сообщение повторяется с пустым именем.
      env.reactPage().setTree([task('sess-a', 'Альфа'), task('sess-new', 'Новый чат', { project: null })], projects);
      env.indexTick();
      check(
        JSON.stringify(chatsOf(env).at(-1)) ===
          JSON.stringify({ m: 'chat', open: 1, key: null, title: 'Новый чат', id: 'sess-new', project: '' }),
        `чат из черновика не получил имя проекта: ${JSON.stringify(chatsOf(env))}`,
      );
    },
  ],
  // Дерево узнаёт задачу позже страницы, строка чата нажата (черновиком чат уже не считается): сообщение
  // повторяется на шаге опроса — изменений DOM для этого не нужно.
  [
    'имя проекта, узнанное позже, уходит сообщением чата',
    async (shim) => {
      const env = await indexPage(shim, 'ready');
      await enterChat(env, env.add('Отчёт', false, false, 'k-a'), 'sess-a');
      check(
        JSON.stringify(chatsOf(env).at(-1)) === JSON.stringify({ m: 'chat', open: 1, key: 'k-a', title: 'Отчёт', id: 'sess-a' }),
        `без дерева сообщение чата несёт проект: ${JSON.stringify(chatsOf(env))}`,
      );
      env.reactPage().setTree([task('sess-a', 'Отчёт')], [{ ...PROJECT, name: 'Проект' }]);
      env.indexTick();
      check(
        JSON.stringify(chatsOf(env).at(-1)) ===
          JSON.stringify({ m: 'chat', open: 1, key: 'k-a', title: 'Отчёт', id: 'sess-a', project: 'Проект' }),
        `узнанное имя проекта не ушло сообщением чата: ${JSON.stringify(chatsOf(env))}`,
      );
      // Имя известно и не меняется: сообщений больше нет.
      const count = chatsOf(env).length;
      env.indexTick();
      env.indexTick();
      check(chatsOf(env).length === count, `сообщения чата повторяются: ${JSON.stringify(chatsOf(env))}`);
    },
  ],

  // Стиль страницы для списков приложения: шим читает вычисленные значения переменных темы и отдаёт их
  // сообщением style — первый отчёт в configure, дальше по изменению корневого элемента.
  [
    'стиль страницы: после configure одно сообщение style и счётчик style_ready',
    async (shim) => {
      const env = makeEnv(shim);
      const roots = env.document.documentElement.children.length;
      env.pageStyle(DARK_STYLE);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      check(
        sameStyles(env, [DARK_SENT]),
        `сообщение style не ушло или ушло не таким: ${JSON.stringify(stylesOf(env))}`,
      );
      check(times(env, 'style_ready') === 1, `счётчик style_ready ушёл ${times(env, 'style_ready')} раз, ожидается один`);
      check(!env.diags().includes('style_missing'), `стиль прочитан, а счётчик отсутствия ушёл: ${env.diags()}`);
      // Проба снята по чтении: корневой элемент после неё пуст, как до неё.
      check(
        env.document.documentElement.children.length === roots,
        `проба стиля осталась в корне: детей ${env.document.documentElement.children.length}, было ${roots}`,
      );
      // Мутация корня без смены темы сообщение не повторяет.
      env.mutate();
      await wait(40);
      check(sameStyles(env, [DARK_SENT]), `сообщение style повторилось без смены темы: ${JSON.stringify(stylesOf(env))}`);
    },
  ],
  [
    'стиль страницы не читается: сообщения нет, счётчик style_missing уходит один раз',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      check(stylesOf(env).length === 0, `без стиля страницы ушли сообщения: ${JSON.stringify(stylesOf(env))}`);
      check(times(env, 'style_missing') === 1, `счётчик style_missing ушёл ${times(env, 'style_missing')} раз, ожидается один`);
      check(!env.diags().includes('style_ready'), `стиля нет, а счётчик готовности ушёл: ${env.diags()}`);
      // Повторная настройка и мутации корня счётчик не повторяют.
      env.window.ZcodeShim.configure({ bypass: true, reopen: false });
      env.mutate();
      await wait(40);
      check(times(env, 'style_missing') === 1, `счётчик style_missing повторился: ушёл ${times(env, 'style_missing')} раз`);
      // Тема появилась позже: сообщение уходит, счётчик готовности — тот же один за страницу.
      env.pageStyle(DARK_STYLE);
      env.mutate();
      await wait(40);
      check(sameStyles(env, [DARK_SENT]), `поздняя тема не ушла сообщением: ${JSON.stringify(stylesOf(env))}`);
      check(times(env, 'style_ready') === 1, `счётчик style_ready ушёл ${times(env, 'style_ready')} раз, ожидается один`);
    },
  ],
  [
    'стиль страницы: смена темы даёт одно новое сообщение, без изменения — ничего',
    async (shim) => {
      const env = makeEnv(shim);
      env.pageStyle(DARK_STYLE);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      // Та же тема: мутация корня (классы и inline-стиль меняются, значения — нет) сообщения не даёт.
      env.mutate();
      await wait(40);
      check(sameStyles(env, [DARK_SENT]), `без смены темы ушли сообщения: ${JSON.stringify(stylesOf(env))}`);
      // Светлая тема: одно новое сообщение с её палитрой.
      env.pageStyle(LIGHT_STYLE);
      env.mutate();
      await wait(40);
      check(
        sameStyles(env, [DARK_SENT, LIGHT_SENT]),
        `смена темы не дала одного нового сообщения: ${JSON.stringify(stylesOf(env))}`,
      );
      // Цвет темы не разбирается: сообщения нет, проба снята — приложению остаётся последний отчёт.
      const roots = env.document.documentElement.children.length;
      env.pageStyle({ ...LIGHT_STYLE, '--color-popover': 'не цвет' });
      env.mutate();
      await wait(40);
      check(sameStyles(env, [DARK_SENT, LIGHT_SENT]), `неверный цвет темы ушёл сообщением: ${JSON.stringify(stylesOf(env))}`);
      check(
        env.document.documentElement.children.length === roots,
        `проба стиля осталась в корне после сбоя чтения: детей ${env.document.documentElement.children.length}, было ${roots}`,
      );
      // Счётчики — по одному за страницу: готовость и первый отказ; повторный отказ счётчик не повторяет.
      env.pageStyle({ ...LIGHT_STYLE, '--color-foreground': 'тоже не цвет' });
      env.mutate();
      await wait(40);
      check(times(env, 'style_ready') === 1, `счётчик style_ready ушёл ${times(env, 'style_ready')} раз, ожидается один`);
      check(times(env, 'style_missing') === 1, `счётчик style_missing ушёл ${times(env, 'style_missing')} раз, ожидается один`);
    },
  ],
  [
    'стиль страницы: три мутации корня подряд — одно чтение и одно сообщение',
    async (shim) => {
      const env = makeEnv(shim);
      env.pageStyle(DARK_STYLE);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      const probes = countProbes(env);
      // Тема сменилась, корень изменился три раза подряд: наблюдатель склеивает мутации в один отчёт.
      env.pageStyle(LIGHT_STYLE);
      env.mutate();
      env.mutate();
      env.mutate();
      await wait(40);
      check(probes() === 1, `три мутации подряд дали чтений стиля: ${probes()}`);
      check(
        sameStyles(env, [DARK_SENT, LIGHT_SENT]),
        `три мутации подряд не дали одного нового сообщения: ${JSON.stringify(stylesOf(env))}`,
      );
      // Новый шаг мутаций — новое чтение и, с новой темой, новое сообщение.
      env.pageStyle(DARK_STYLE);
      env.mutate();
      await wait(40);
      check(probes() === 2, `после нового шага мутаций чтений стиля: ${probes()}`);
      check(
        sameStyles(env, [DARK_SENT, LIGHT_SENT, DARK_SENT]),
        `новый шаг мутаций не дал одного нового сообщения: ${JSON.stringify(stylesOf(env))}`,
      );
    },
  ],
  [
    'стиль страницы: размер шрифта страницы — новое сообщение с новыми base и small',
    async (shim) => {
      const env = makeEnv(shim);
      env.pageStyle(DARK_STYLE);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      // Настройка страницы 18 px: базовый текст 18, малый — на два меньше.
      const large = { ...DARK_SENT, base: 18, small: 16 };
      env.pageStyle({ ...DARK_STYLE, '--text-ui-base': '18px', '--text-ui-sm': '16px' });
      env.mutate();
      await wait(40);
      check(
        sameStyles(env, [DARK_SENT, large]),
        `размер шрифта страницы не ушёл новым сообщением: ${JSON.stringify(stylesOf(env))}`,
      );
      // 12 px: 12 и 10; цвета темы те же — отчёт сравнивается целиком.
      const small = { ...DARK_SENT, base: 12, small: 10 };
      env.pageStyle({ ...DARK_STYLE, '--text-ui-base': '12px', '--text-ui-sm': '10px' });
      env.mutate();
      await wait(40);
      check(
        sameStyles(env, [DARK_SENT, large, small]),
        `малый шрифт страницы не ушёл новым сообщением: ${JSON.stringify(stylesOf(env))}`,
      );
      // Размер вне предела страницы — стиль не читается: сообщения нет, списки остаются с последним отчётом.
      for (const pair of [['7px', '5px'], ['41px', '39px']]) {
        env.pageStyle({ ...DARK_STYLE, '--text-ui-base': pair[0], '--text-ui-sm': pair[1] });
        env.mutate();
        await wait(40);
        check(
          sameStyles(env, [DARK_SENT, large, small]),
          `размер шрифта вне 8..40 ушёл сообщением: ${JSON.stringify(stylesOf(env))}`,
        );
      }
    },
  ],
  [
    'стиль страницы: повторный configure не повторяет ни сообщение, ни наблюдателя',
    async (shim) => {
      const env = makeEnv(shim);
      env.pageStyle(DARK_STYLE);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      const observers = env.observerCount();
      // Смена настроек приложения: шим настраивается заново, стиль страницы тот же.
      env.window.ZcodeShim.configure({ bypass: true, reopen: true, allChats: false });
      env.window.ZcodeShim.configure({ bypass: true, reopen: true, allChats: true });
      check(
        sameStyles(env, [DARK_SENT]),
        `повторная настройка повторила сообщение style: ${JSON.stringify(stylesOf(env))}`,
      );
      check(times(env, 'style_ready') === 1, `счётчик style_ready ушёл ${times(env, 'style_ready')} раз, ожидается один`);
      check(
        env.observerCount() === observers,
        `повторная настройка поставила наблюдателей: ${env.observerCount() - observers}`,
      );
    },
  ],
  // --- 7.30: идентификатор сессии в notify — связь уведомления с чатом (снятие по открытию, объединение). ---
  // Сессию уведомлению шима о вопросе передаёт точка показа: у одноимённых соседних чатов поиск по названию
  // бессилен, а идентификатор точный.
  [
    'уведомление шима о вопросе несёт идентификатор сессии',
    async (shim) => {
      const env = await indexPage(shim, 'ready', {
        sessions: [session('sess-a', 'Отчёт', pending('userInput', 'i-1')), session('sess-b', 'Отчёт')],
        pane: 'sess-open',
      });
      env.indexTick();
      const [message] = notifiesOf(env);
      check(message && message.sid === 'sess-a', `sid уведомления шима: ${JSON.stringify(message)}`);
    },
  ],
  // Чат другого пространства индекс не знает — сессию передаёт проход по дереву.
  [
    'уведомление по дереву несёт идентификатор сессии',
    async (shim) => {
      const tasks = [task('sess-a', 'Отчёт'), task('sess-b', 'Проверка', { inputs: 1, project: 'site' })];
      const projects = [PROJECT, { id: 'site', hostId: 'local' }];
      const env = await indexPage(shim, 'ready', { tree: tasks, projects });
      openShell(env, tasks, projects);
      env.indexTick();
      const [message] = notifiesOf(env);
      check(
        message && message.tag && message.tag.startsWith('sess-b:') && message.sid === 'sess-b',
        `sid уведомления по дереву: ${JSON.stringify(message)}`,
      );
    },
  ],
  // Уведомление страницы о завершении знает только название: сессия — единственная в живом индексе.
  [
    'уведомление страницы о завершении связано по названию',
    async (shim) => {
      const env = await indexPage(shim, 'ready', {
        sessions: [session('sess-a', 'Отчёт  за  год'), session('sess-b', 'Альфа')],
      });
      const done = notify(env, 'Задача завершена', { body: 'Задача: Отчёт за год', tag: 'task-1' });
      check(done.task === 'Отчёт за год', `название задачи: ${JSON.stringify(done)}`);
      check(done.sid === 'sess-a', `sid по названию: ${JSON.stringify(done)}`);
    },
  ],
  [
    'одноимённые сессии не связывают по идентификатору',
    async (shim) => {
      const env = await indexPage(shim, 'ready', {
        sessions: [session('sess-a', 'Отчёт'), session('sess-b', 'Отчёт')],
      });
      const done = notify(env, 'Задача завершена', { body: 'Задача: Отчёт', tag: 'task-1' });
      check(done.sid === '', `одноимённые сессии связали уведомление: ${JSON.stringify(done)}`);
      // Одноимённые сеансы и признак фоновой работы не различает: уведомление остаётся без признака.
      check(done.bg === undefined, `одноимённые сеансы дали признак: ${JSON.stringify(done)}`);
      check(times(env, 'done_unmatched') === 1, `счётчик одноимённых: ${times(env, 'done_unmatched')}`);
    },
  ],
  // Уведомление страницы о вопросе строится только для открытого чата: сессия — панель.
  [
    'уведомление страницы о вопросе связано с открытым чатом',
    async (shim) => {
      const env = await indexPage(shim, 'ready', { pane: 'sess-x' });
      const question = notify(env, 'Требуется ваш ответ', { body: 'Нужен ваш ответ', tag: 'q-1' });
      check(question.id === 'notification.inputRequired', `id вопроса: ${JSON.stringify(question)}`);
      check(question.sid === 'sess-x', `sid по панели открытого чата: ${JSON.stringify(question)}`);
      env.pane(null);
      const listed = notify(env, 'Требуется ваш ответ', { body: 'Нужен ваш ответ', tag: 'q-2' });
      check(listed.sid === '', `на списке уведомлению приписан sid: ${JSON.stringify(listed)}`);
    },
  ],
  [
    'без живого индекса идентификатора нет',
    async (shim) => {
      const env = await indexPage(shim, 'ready', { sessions: [session('sess-a', 'Отчёт')], status: 'stale' });
      const done = notify(env, 'Задача завершена', { body: 'Задача: Отчёт', tag: 'task-1' });
      check(done.sid === '', `индекс не живой, а sid приписан: ${JSON.stringify(done)}`);
    },
  ],
  // Панель открытого чата — источник только для вопроса: завершение другого чата она не связывает.
  [
    'уведомление о завершении не связывается панелью открытого чата',
    async (shim) => {
      const env = await indexPage(shim, 'ready', { pane: 'sess-x' });
      const done = notify(env, 'Задача завершена', { body: 'Задача: Отчёт', tag: 'task-1' });
      check(done.sid === '', `уведомлению о завершении приписана панель открытого чата: ${JSON.stringify(done)}`);
    },
  ],
  // Уведомление страницы о вопросе называет открытый чат (пункт 7.43): страница кладёт в текст запрос без
  // названия — шим ставит первой строкой название открытого чата, второй — запрос.
  [
    'уведомление страницы о вопросе называет открытый чат',
    async (shim) => {
      const ask = (env, title, body) => notify(env, title, { body });
      // Чат открыт нажатием строки; название знают индекс и дерево.
      const clicked = await indexPage(shim, 'ready', {
        sessions: [session('sess-a', 'Рефакторинг моста')],
        tree: [task('sess-a', 'Рефакторинг моста')],
      });
      await enterChat(clicked, clicked.add('Рефакторинг моста', false, false, 'k-a'), 'sess-a');
      clicked.indexTick();
      const request = ask(clicked, 'Требуется ваше подтверждение', 'Запустить: npm test');
      check(
        request.id === 'notification.permissionRequired' && request.title === 'Требуется ваше подтверждение',
        `вид уведомления: ${JSON.stringify(request)}`,
      );
      check(
        request.body === 'Рефакторинг моста\nЗапустить: npm test',
        `текст уведомления: ${JSON.stringify(request)}`,
      );
      check(!request.task && request.tag === '', `название и тег: ${JSON.stringify(request)}`);
      // Страница подставила название вместо запроса: остаётся название без префикса.
      const named = ask(clicked, 'Требуется ваше подтверждение', 'Задача: Рефакторинг моста');
      check(
        named.body === 'Рефакторинг моста' && named.task === 'Рефакторинг моста',
        `название вместо запроса: ${JSON.stringify(named)}`,
      );
      const question = ask(clicked, 'Требуется ваш ответ', 'Какой вариант выбрать?');
      check(
        question.body === 'Рефакторинг моста\nКакой вариант выбрать?',
        `вопрос: ${JSON.stringify(question)}`,
      );
      const plan = ask(clicked, 'План ожидает одобрения', 'Просмотрите план, чтобы продолжить.');
      check(
        plan.id === 'notification.planApprovalRequired' &&
          plan.body === 'Рефакторинг моста\nПросмотрите план, чтобы продолжить.',
        `план: ${JSON.stringify(plan)}`,
      );
      check(
        !clicked.diags().includes('question_unnamed'),
        `счётчик без названия при найденном названии: ${clicked.diags()}`,
      );
      // Название в тексте страницы не совпало с найденным (чат переименовали): две строки названий.
      const stale = ask(clicked, 'Требуется ваше подтверждение', 'Задача: Старое название');
      check(
        stale.body === 'Рефакторинг моста\nЗадача: Старое название' && stale.task === 'Старое название',
        `переименованный чат: ${JSON.stringify(stale)}`,
      );
      // После перезагрузки страницу чата вернула сама оболочка: название — в дереве и записи открытого чата.
      const store = { [OPEN_KEY]: JSON.stringify({ key: 'k-a', title: 'Рефакторинг моста', session: 'sess-a' }) };
      const restored = await indexPage(shim, 'ready', {
        sessions: [session('sess-a', 'Рефакторинг моста')],
        tree: [task('sess-a', 'Рефакторинг моста')],
        store,
      });
      restored.showPage('chat', ['.lucide-arrow-left']);
      restored.pane('sess-a');
      restored.mutate();
      await waitFor(() => chatsOf(restored).length > 0, 800);
      restored.indexTick();
      const after = ask(restored, 'Требуется ваше подтверждение', 'Запустить: npm test');
      check(
        after.body === 'Рефакторинг моста\nЗапустить: npm test',
        `запись после перезагрузки: ${JSON.stringify(after)}`,
      );
      // Чат из черновика: строку не нажимали, дерева нет — название даёт индекс.
      const fresh = await indexPage(shim, 'ready', { sessions: [session('sess-n', 'Новый из черновика')] });
      fresh.showPage('chat', ['.lucide-arrow-left']);
      fresh.pane('sess-n');
      fresh.mutate();
      await waitFor(() => chatsOf(fresh).length > 0, 800);
      fresh.indexTick();
      const born = ask(fresh, 'Требуется ваше подтверждение', 'Запустить: npm test');
      check(born.body === 'Новый из черновика\nЗапустить: npm test', `чат из черновика: ${JSON.stringify(born)}`);
      // Таблицы переводов нет: вопрос узнаёт встроенный список заголовков.
      const bare = makeEnv(shim);
      bare.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await enterChat(bare, bare.add('Рефакторинг моста', false, false, 'k-a'), 'sess-a');
      const plain = ask(bare, 'Требуется ваше подтверждение', 'Запустить: npm test');
      check(plain.body === 'Рефакторинг моста\nЗапустить: npm test', `без таблицы переводов: ${JSON.stringify(plain)}`);
    },
  ],
  // Названия открытого чата шим не нашёл: текст остаётся каким прислала страница, в diag — счётчик.
  [
    'названия открытого чата нет — текст страницы и счётчик',
    async (shim) => {
      const env = await indexPage(shim, 'ready', { status: 'idle', pane: 'sess-x' });
      const message = notify(env, 'Требуется ваше подтверждение', { body: 'Запустить: npm test' });
      check(message.body === 'Запустить: npm test', `текст страницы изменён: ${JSON.stringify(message)}`);
      check(env.diags().includes('question_unnamed'), `нет счётчика question_unnamed: ${env.diags()}`);
      // Страница подставила название сама — названия открытого чата искать не нужно, счётчика нет.
      const before = env.diags().filter((name) => name === 'question_unnamed').length;
      const named = notify(env, 'Требуется ваше подтверждение', { body: 'Задача: Отчёт' });
      check(named.body === 'Отчёт' && named.task === 'Отчёт', `название вместо запроса: ${JSON.stringify(named)}`);
      check(
        env.diags().filter((name) => name === 'question_unnamed').length === before,
        `счётчик ушёл при названии из текста: ${env.diags()}`,
      );
      // Уведомление шима о неоткрытом чате счётчика не даёт: его чат закрыт, названия открытого не нужно.
      const own = await indexPage(shim, 'ready', {
        sessions: [session('sess-b', 'Соседний', pending('permission', 'i-2', 'Bash'))],
        pane: 'sess-open',
      });
      own.indexTick();
      check(
        notifiesOf(own).length === 1 && !own.diags().includes('question_unnamed'),
        `уведомление шима: ${JSON.stringify(notifiesOf(own))}, счётчики ${own.diags()}`,
      );
    },
  ],
  // Уведомление шима о вопросе неоткрытого чата: текст «Задача: название» строится по-прежнему — название
  // читается из него в task, а префикс снимает конструктор. Нажатие, тег и поле task — как до пункта.
  [
    'уведомление шима о неоткрытом чате без префикса и с названием в task',
    async (shim) => {
      // Индекс открытого пространства.
      const byIndex = await indexPage(shim, 'ready', {
        sessions: [
          session('sess-open', 'Текущий'),
          session('sess-b', 'Соседний', pending('permission', 'i-2', 'Bash')),
        ],
        tree: [task('sess-open', 'Текущий'), task('sess-b', 'Соседний', { permissions: 1 })],
        pane: 'sess-open',
      });
      byIndex.indexTick();
      const [first] = notifiesOf(byIndex);
      check(
        notifiesOf(byIndex).length === 1 && first.body === 'Соседний' && first.task === 'Соседний',
        `текст без префикса и название: ${JSON.stringify(notifiesOf(byIndex))}`,
      );
      check(
        first.tag === 'sess-b:i-2' && first.id === 'notification.permissionRequired' && first.sid === 'sess-b',
        `тег, вид и сессия: ${JSON.stringify(first)}`,
      );
      // Дерево задач: вопрос в чате, которого нет в живом индексе.
      const byTree = await indexPage(shim, 'ready', {
        sessions: [session('sess-open', 'Текущий')],
        tree: [task('sess-open', 'Текущий'), task('sess-c', 'В другом пространстве', { inputs: 1 })],
        pane: 'sess-open',
      });
      byTree.indexTick();
      const [second] = notifiesOf(byTree);
      check(
        notifiesOf(byTree).length === 1 &&
          second.body === 'В другом пространстве' &&
          second.task === 'В другом пространстве',
        `дерево: ${JSON.stringify(notifiesOf(byTree))}`,
      );
      check(/^sess-c:0\/1:\d+$/.test(second.tag), `тег по дереву: ${JSON.stringify(second)}`);
      // Чат вне проектов — по дереву, текст без префикса.
      const looseTasks = [task('sess-a', 'Заметка', { inputs: 1, project: null })];
      const looseProjects = [PROJECT];
      const loose = await indexPage(shim, 'ready', { tree: looseTasks, projects: looseProjects });
      openShell(loose, looseTasks, looseProjects);
      loose.indexTick();
      const [note] = notifiesOf(loose);
      check(note.body === 'Заметка' && note.task === 'Заметка', `вне проектов: ${JSON.stringify(notifiesOf(loose))}`);
      // Виды взаимодействия: вопрос и разрешение — название без префикса; план — текст таблицы без названия; плагин —
      // не вопрос, текст с префиксом. Длинное название в тексте обрезано как task.
      const kinds = await indexPage(shim, 'ready', {
        sessions: [
          session('sess-perm', 'Сборка', pending('permission', 'i-1')),
          session('sess-plan', 'План', pending('userInput', 'i-2', 'ExitPlanMode')),
          session('sess-new', 'Незнакомый', pending('mystery', 'i-3')),
          session('sess-plugin', 'Плагин', pending('pluginInstall', 'i-4')),
          session('sess-long', 'y'.repeat(255) + '\uD83D\uDE00' + 'z'.repeat(20), pending('userInput', 'i-5')),
        ],
      });
      kinds.indexTick();
      const byTag = Object.fromEntries(notifiesOf(kinds).map((item) => [item.tag, item]));
      const text = (tag) => [byTag[tag].body, byTag[tag].task].join('|');
      check(text('sess-perm:i-1') === 'Сборка|Сборка', `разрешение: ${JSON.stringify(byTag['sess-perm:i-1'])}`);
      check(
        text('sess-plan:i-2') === 'Просмотрите план, чтобы продолжить.|',
        `план: ${JSON.stringify(byTag['sess-plan:i-2'])}`,
      );
      check(text('sess-new:i-3') === 'Незнакомый|Незнакомый', `незнакомый вид: ${JSON.stringify(byTag['sess-new:i-3'])}`);
      check(text('sess-plugin:i-4') === 'Задача: Плагин|Плагин', `плагин: ${JSON.stringify(byTag['sess-plugin:i-4'])}`);
      check(
        text('sess-long:i-5') === 'y'.repeat(255) + '|' + 'y'.repeat(255),
        `длинное название: ${JSON.stringify(byTag['sess-long:i-5'])}`,
      );
    },
  ],
  // Флаги «при открытом приложении — только если чат не открыт» (пункт 7.31): на странице чата списка в DOM
  // нет, открытый чат узнаётся по панели с сессией. Уведомление открытого чата — по идентификатору сессии.
  [
    'на странице чата уведомление открытого чата — открытое',
    async (shim) => {
      const env = await indexPage(shim, 'ready', { sessions: [session('sess-x', 'Отчёт')], pane: 'sess-x' });
      const done = notify(env, 'Задача завершена', { body: 'Задача: Отчёт' });
      check(done.open === 1, `признак на странице чата: ${JSON.stringify(done)}`);
      const failed = notify(env, 'Ошибка в задаче', { body: 'Задача: Отчёт' });
      check(failed.open === 1, `ошибка открытого чата: ${JSON.stringify(failed)}`);
    },
  ],
  [
    'на странице чата уведомление другого чата — не открытое',
    async (shim) => {
      const env = await indexPage(shim, 'ready', {
        sessions: [session('sess-x', 'Отчёт'), session('sess-y', 'Альфа')],
        pane: 'sess-x',
      });
      const other = notify(env, 'Задача завершена', { body: 'Задача: Альфа' });
      check(other.open === 0, `признак чужого уведомления: ${JSON.stringify(other)}`);
      // Вопрос в неоткрытом чате при открытой странице другого чата — шим знает сессию точно.
      const asked = await indexPage(shim, 'ready', {
        sessions: [session('sess-x', 'Отчёт'), session('sess-y', 'Альфа', pending('userInput', 'i-1'))],
        pane: 'sess-x',
      });
      asked.indexTick();
      const [message] = notifiesOf(asked);
      check(
        notifiesOf(asked).length === 1 && message.open === 0,
        `уведомление шима о неоткрытом чате: ${JSON.stringify(notifiesOf(asked))}`,
      );
    },
  ],
  [
    'на странице чата вопрос открытого чата — открытый',
    async (shim) => {
      const env = await indexPage(shim, 'ready', { sessions: [session('sess-x', 'Отчёт')], pane: 'sess-x' });
      const question = notify(env, 'Требуется ваш ответ', { body: 'Какой вариант выбрать?' });
      check(question.open === 1, `вопрос открытого чата: ${JSON.stringify(question)}`);
      check(question.sid === 'sess-x', `сессия панели: ${JSON.stringify(question)}`);
    },
  ],
  // Без названия и идентификатора чат не считается открытым: без доказательства событие показывается.
  [
    'на странице чата уведомление без названия и идентификатора — не открытое',
    async (shim) => {
      const env = await indexPage(shim, 'ready', { pane: 'sess-x' });
      const unknown = notify(env, 'Требует внимания', { body: 'Что-то случилось' });
      check(unknown.open === 0, `признак неизвестен: ${JSON.stringify(unknown)}`);
    },
  ],
  // Черновик нового чата панелью не считается: чат не открыт, событие показывается.
  [
    'у черновика чат не считается открытым',
    async (shim) => {
      const env = await indexPage(shim, 'ready', { pane: 'draft' });
      env.add('Отчёт', true);
      const done = notify(env, 'Задача завершена', { body: 'Задача: Отчёт' });
      check(done.open === 0, `черновик признал чат открытым: ${JSON.stringify(done)}`);
      env.add('Альфа', false);
      const other = notify(env, 'Задача завершена', { body: 'Задача: Альфа' });
      check(other.open === 0, `чужая строка у черновика: ${JSON.stringify(other)}`);
    },
  ],
  // Уведомление шима о чате без названия при открытом другом чате: чужое название не подставляется.
  [
    'чат без названия не получает название открытого чата',
    async (shim) => {
      const env = await indexPage(shim, 'ready', {
        sessions: [session('sess-open', 'Текущий'), session('sess-b', '', pending('permission', 'i-3'))],
        tree: [task('sess-open', 'Текущий')],
        pane: 'sess-open',
      });
      env.indexTick();
      const [message] = notifiesOf(env);
      check(
        notifiesOf(env).length === 1 && message.body === '' && message.task === '' && message.tag === 'sess-b:i-3',
        `уведомление шима о чате без названия: ${JSON.stringify(notifiesOf(env))}`,
      );
      check(!env.diags().includes('question_unnamed'), `счётчик без названия у уведомления шима: ${env.diags()}`);
    },
  ],
  // «Задача завершена» и «Ошибка в задаче» текст не меняют: название остаётся с префиксом.
  [
    'завершение и ошибка — текст с префиксом',
    async (shim) => {
      const env = await indexPage(shim, 'ready', {
        sessions: [session('sess-a', 'Рефакторинг моста')],
        tree: [task('sess-a', 'Рефакторинг моста')],
        pane: 'sess-a',
      });
      const done = notify(env, 'Задача завершена', { body: 'Задача: Рефакторинг моста', tag: 'task-1' });
      check(
        done.body === 'Задача: Рефакторинг моста' && done.task === 'Рефакторинг моста' && done.tag === 'task-1',
        `завершение: ${JSON.stringify(done)}`,
      );
      const failed = notify(env, 'Ошибка в задаче', { body: 'Задача: Рефакторинг моста' });
      check(
        failed.body === 'Задача: Рефакторинг моста' && failed.id === 'notification.error',
        `ошибка: ${JSON.stringify(failed)}`,
      );
      check(!env.diags().includes('question_unnamed'), `счётчик вопроса у завершения: ${env.diags()}`);
    },
  ],
  // На списке панели с сессией нет: название открытого чата не ищется, даже когда известен последний чат, —
  // текст уведомления о вопросе как прислала страница.
  [
    'на списке уведомление о вопросе — текст страницы',
    async (shim) => {
      const env = await indexPage(shim, 'ready', { store: { [LAST_KEY]: JSON.stringify({ title: 'Отчёт' }) } });
      const message = notify(env, 'Требуется ваш ответ', { body: 'Вопрос' });
      check(message.body === 'Вопрос', `текст на списке: ${JSON.stringify(message)}`);
    },
  ],
  // Название открытого чата шим берёт из трёх источников; каждое приводится к виду текста страницы — с
  // пробелами, сведёнными к одному, — иначе название из текста не совпало бы с найденным и уведомление получило
  // две строки названий. Пустое название (и из одних пробелов) не считается: ищется следующий источник.
  [
    'название открытого чата из каждого источника приводится к сравнимому виду',
    async (shim) => {
      // Чат из черновика: название знает только индекс — с двойным пробелом.
      const fresh = await indexPage(shim, 'ready', { sessions: [session('sess-n', 'Новый  из черновика')] });
      fresh.showPage('chat', ['.lucide-arrow-left']);
      fresh.pane('sess-n');
      fresh.mutate();
      await waitFor(() => chatsOf(fresh).length > 0, 800);
      fresh.indexTick();
      const request = notify(fresh, 'Требуется ваше подтверждение', { body: 'Запустить: npm test' });
      check(
        request.body === 'Новый из черновика\nЗапустить: npm test',
        `название из индекса: ${JSON.stringify(request)}`,
      );
      const named = notify(fresh, 'Требуется ваше подтверждение', { body: 'Задача: Новый из черновика' });
      check(
        named.body === 'Новый из черновика' && named.task === 'Новый из черновика',
        `название из текста против индекса: ${JSON.stringify(named)}`,
      );
      // Текст страницы с двойным пробелом в названии: сравнение в questionBody сводит пробелы,
      // уведомление — одна строка названия, как его назвала страница.
      const namedSpaced = notify(fresh, 'Требуется ваше подтверждение', { body: 'Задача: Новый  из черновика' });
      check(
        namedSpaced.body === 'Новый  из черновика' && namedSpaced.task === 'Новый  из черновика',
        `название из текста с двойным пробелом: ${JSON.stringify(namedSpaced)}`,
      );
      // Дерево называет задачу одними пробелами: название ищется дальше — в индексе.
      const blank = await indexPage(shim, 'ready', {
        sessions: [session('sess-b', 'Отчёт')],
        tree: [task('sess-b', '   ')],
        pane: 'sess-b',
      });
      blank.indexTick();
      const fromIndex = notify(blank, 'Требуется ваш ответ', { body: 'Какой вариант выбрать?' });
      check(
        fromIndex.body === 'Отчёт\nКакой вариант выбрать?' && !blank.diags().includes('question_unnamed'),
        `пробельное название дерева: ${JSON.stringify(fromIndex)}, счётчики ${blank.diags()}`,
      );
      // Дерево — с двойным пробелом: в уведомлении название такое, как в тексте страницы.
      const spaced = await indexPage(shim, 'ready', {
        sessions: [session('sess-a', 'Рефакторинг моста')],
        tree: [task('sess-a', 'Рефакторинг  моста')],
        pane: 'sess-a',
      });
      const request2 = notify(spaced, 'Требуется ваше подтверждение', { body: 'Запустить: npm test' });
      check(
        request2.body === 'Рефакторинг моста\nЗапустить: npm test',
        `название из дерева: ${JSON.stringify(request2)}`,
      );
      const renamed = notify(spaced, 'Требуется ваше подтверждение', { body: 'Задача: Рефакторинг моста' });
      check(
        renamed.body === 'Рефакторинг моста' && renamed.task === 'Рефакторинг моста',
        `название из текста против дерева: ${JSON.stringify(renamed)}`,
      );
      // После перезагрузки название знает только запись открытого чата — с двойным пробелом; индекс не живой.
      const store = { [OPEN_KEY]: JSON.stringify({ key: 'k-b', title: 'Отчёт  за год', session: 'sess-b' }) };
      const restored = await indexPage(shim, 'ready', { status: 'idle', store, pane: 'sess-b' });
      const fromRecord = notify(restored, 'Требуется ваш ответ', { body: 'Какой вариант выбрать?' });
      check(
        fromRecord.body === 'Отчёт за год\nКакой вариант выбрать?',
        `название из записи: ${JSON.stringify(fromRecord)}`,
      );
    },
  ],
  // Открыт чат другого рабочего пространства, а в живом индексе открытого пространства — его тёзка. Вопрос
  // страницы строит панель открытого чата: сессия уведомления — панели, не тёзки, иначе признак «чат открыт» по
  // идентификатору говорил бы «не открыт», а уведомление связывалось с чужим чатом. Завершение по-прежнему ищет
  // сессию в индексе по названию.
  [
    'тёзка из индекса не выдаёт себя за открытый чат',
    async (shim) => {
      const store = { [OPEN_KEY]: JSON.stringify({ key: 'k-x', title: 'Отчёт', session: 'sess-x' }) };
      const env = await indexPage(shim, 'ready', {
        sessions: [session('sess-y', 'Отчёт')],
        store,
        pane: 'sess-x',
      });
      const named = notify(env, 'Требуется ваше подтверждение', { body: 'Задача: Отчёт' });
      check(named.sid === 'sess-x' && named.open === 1, `вопрос открытого чата: ${JSON.stringify(named)}`);
      check(named.body === 'Отчёт' && named.task === 'Отчёт', `название открытого чата: ${JSON.stringify(named)}`);
      const plain = notify(env, 'Требуется ваш ответ', { body: 'Какой вариант выбрать?' });
      check(plain.sid === 'sess-x' && plain.open === 1, `вопрос без названия в тексте: ${JSON.stringify(plain)}`);
      const done = notify(env, 'Задача завершена', { body: 'Задача: Отчёт' });
      check(done.sid === 'sess-y' && done.open === 0, `завершение тёзки: ${JSON.stringify(done)}`);
    },
  ],
  // Замечание пользователя 2026-12-14: «показывать при открытом приложении, только если чат не открыт»
  // подавляет события открытого чата, но не прочих. На списке открытого чата нет — активная строка лишь
  // последний чат, событие любого чата показывается.
  [
    'активная строка списка не признаёт чат открытым',
    async (shim) => {
      const env = await indexPage(shim, 'ready', { sessions: [session('sess-a', 'Отчёт')] });
      env.add('Отчёт', true, true);
      env.add('Альфа', true);
      const done = notify(env, 'Задача завершена', { body: 'Задача: Отчёт', tag: 'task-1' });
      check(done.open === 0, `активная строка признала чат открытым: ${JSON.stringify(done)}`);
      const question = notify(env, 'Требуется ваш ответ', { body: 'Вопрос' });
      check(question.open === 0, `вопрос на списке признан открытым чатом: ${JSON.stringify(question)}`);
    },
  ],
  // На странице чата без идентификатора сессии подавление не действует: совпадение названия записи — лишь
  // тёзка, доказательства нет, событие показывается (замечание пользователя 2026-12-14).
  [
    'на странице чата без идентификатора чат не считается открытым',
    async (shim) => {
      const store = { [OPEN_KEY]: JSON.stringify({ key: 'k-x', title: 'Отчёт', session: 'sess-x' }) };
      const env = await indexPage(shim, 'ready', { store, pane: 'sess-x' });
      const own = notify(env, 'Задача завершена', { body: 'Задача: Отчёт' });
      check(own.open === 0 && own.sid === '', `название записи признало чат открытым: ${JSON.stringify(own)}`);
    },
  ],
  // Тело уведомления не ограничено, а мост не берёт сообщений длиннее 4096 символов: шим режет тело на размер
  // переполнения, сообщение остаётся годным (потеря без записи в diag — шаг S-048).
  [
    'тело уведомления длиннее предела моста обрезается',
    (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      const done = notify(env, 'Задача завершена', { body: 'Задача: ' + 'x'.repeat(6000), tag: 'task-1' });
      check(
        JSON.stringify(done).length <= 4096,
        `сообщение о завершении длиннее предела моста: ${JSON.stringify(done).length}`,
      );
      check(done.body.length > 0, `тело завершения обрезано в пустоту: ${JSON.stringify(done)}`);
      const asked = notify(env, 'Требуется ваш ответ', { body: 'y'.repeat(6000) });
      check(
        JSON.stringify(asked).length <= 4096,
        `сообщение о вопросе длиннее предела моста: ${JSON.stringify(asked).length}`,
      );
      check(asked.body.length > 0, `тело вопроса обрезано в пустоту: ${JSON.stringify(asked)}`);
    },
  ],
  // Обход волокон React за сессией уведомления может упасть на неожиданном состоянии страницы, и вендор
  // глотает исключение — событие терялось без следа. Чтение ограждено: уведомление уходит без сессии.
  [
    'сбой чтения индекса не глотает уведомление',
    async (shim) => {
      const poisoned = { toString() { throw new Error('index state boom'); } };
      const env = await indexPage(shim, 'ready', { sessions: [session('sess-a', poisoned)] });
      const done = notify(env, 'Задача завершена', { body: 'Задача: Отчёт' });
      check(done.open === 0 && done.sid === '', `уведомление потеряно в чтении индекса: ${JSON.stringify(done)}`);
    },
  ],
  // Тело короче цели усечения уходит целиком: обычные уведомления шим не режет.
  [
    'обычное уведомление уходит без усечения',
    (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      const done = notify(env, 'Задача завершена', { body: 'Задача: ' + 'x'.repeat(3000), tag: 'task-1' });
      check(done.body === 'Задача: ' + 'x'.repeat(3000), `тело обрезано без нужды: ${done.body.length}`);
    },
  ],
  // Пункт 7.28: «Задача завершена» при живой фоновой работе — «Новое сообщение в чате». Сеанс ищется
  // в живом индексе по названию, как sid: единственное совпадение; признак уходит только завершению.
  [
    'фоновая работа: завершение — новое сообщение',
    async (shim) => {
      const env = await indexPage(shim, 'ready', {
        sessions: [finished('sess-a', 'Отчёт', 'completedSuccess', true), session('sess-b', 'Сосед')],
      });
      const done = notify(env, 'Задача завершена', { body: 'Задача: Отчёт', tag: 'task-1' });
      check(done.bg === 1, `признак фоновой работы: ${JSON.stringify(done)}`);
      check(times(env, 'done_busy') === 1, `счётчик фоновой работы: ${times(env, 'done_busy')}`);
      check(times(env, 'done_unmatched') === 0, `счётчик неопознанных: ${times(env, 'done_unmatched')}`);
    },
  ],
  [
    'фоновой работы нет: признак не уходит',
    async (shim) => {
      const env = await indexPage(shim, 'ready', {
        sessions: [finished('sess-a', 'Отчёт')],
      });
      const done = notify(env, 'Задача завершена', { body: 'Задача: Отчёт', tag: 'task-1' });
      check(done.bg === undefined, `признак у завершения без фоновой работы: ${JSON.stringify(done)}`);
      check(times(env, 'done_busy') === 0 && times(env, 'done_unmatched') === 0, `счётчики: ${env.diags()}`);
    },
  ],
  // Одноимённые сеансы не различить: признак не уходит, причину показывает счётчик done_unmatched.
  [
    'одноимённые сессии не дают признака завершения',
    async (shim) => {
      const env = await indexPage(shim, 'ready', {
        sessions: [finished('sess-a', 'Отчёт', 'completedSuccess', true), session('sess-b', 'Отчёт')],
      });
      const done = notify(env, 'Задача завершена', { body: 'Задача: Отчёт', tag: 'task-1' });
      check(done.bg === undefined, `признак у одноимённых сеансов: ${JSON.stringify(done)}`);
      check(times(env, 'done_unmatched') === 1, `счётчик одноимённых: ${times(env, 'done_unmatched')}`);
    },
  ],
  [
    'сеанс завершения не найден',
    async (shim) => {
      const env = await indexPage(shim, 'ready', { sessions: [session('sess-b', 'Альфа')] });
      const done = notify(env, 'Задача завершена', { body: 'Задача: Отчёт', tag: 'task-1' });
      check(done.bg === undefined, `признак у незнакомого названия: ${JSON.stringify(done)}`);
      check(times(env, 'done_unmatched') === 1, `счётчик незнакомых: ${times(env, 'done_unmatched')}`);
    },
  ],
  // Безымянный чат не опознаётся: названия в тексте нет, признак не проверяется, счётчиков нет.
  [
    'чат без названия не опознаётся для завершения',
    async (shim) => {
      const env = await indexPage(shim, 'ready', {
        sessions: [finished('sess-a', '', 'completedSuccess', true)],
      });
      const done = notify(env, 'Задача завершена', { body: 'Задача: ', tag: 'task-1' });
      check(done.bg === undefined, `признак у безымянного чата: ${JSON.stringify(done)}`);
      check(times(env, 'done_busy') === 0 && times(env, 'done_unmatched') === 0, `счётчики: ${env.diags()}`);
    },
  ],
  // Неживой индекс сеанс не подтверждает: признак не проверяется, счётчиков нет.
  [
    'индекс не живой: признак не проверяется',
    async (shim) => {
      const env = await indexPage(shim, 'ready', {
        sessions: [finished('sess-a', 'Отчёт', 'completedSuccess', true)],
        status: 'connecting',
      });
      const done = notify(env, 'Задача завершена', { body: 'Задача: Отчёт', tag: 'task-1' });
      check(done.bg === undefined, `признак при неживом индексе: ${JSON.stringify(done)}`);
      check(times(env, 'done_busy') === 0 && times(env, 'done_unmatched') === 0, `счётчики: ${env.diags()}`);
    },
  ],
  // Без таблицы переводов тип уведомления пуст: признак не проверяется, счётчиков нет.
  [
    'нет таблицы переводов: признак не проверяется',
    async (shim) => {
      const env = makeEnv(shim);
      env.lang = 'ru-RU';
      env.reactPage().set([finished('sess-a', 'Отчёт', 'completedSuccess', true)], 'live');
      env.window.ZcodeShim.configure({ bypass: false, reopen: false, allChats: true });
      const done = notify(env, 'Задача завершена', { body: 'Задача: Отчёт', tag: 'task-1' });
      check(!done.id, `уведомлению приписан id: ${JSON.stringify(done)}`);
      check(done.bg === undefined, `признак без таблицы: ${JSON.stringify(done)}`);
      check(times(env, 'done_busy') === 0 && times(env, 'done_unmatched') === 0, `счётчики: ${env.diags()}`);
    },
  ],
  // Прерванный ход — тоже завершение: признак фоновой работы уходит.
  [
    'прерванный ход с фоновой работой отмечается',
    async (shim) => {
      const env = await indexPage(shim, 'ready', {
        sessions: [finished('sess-a', 'Отчёт', 'completedInterrupted', true)],
      });
      const done = notify(env, 'Задача завершена', { body: 'Задача: Отчёт', tag: 'task-1' });
      check(done.bg === 1, `признак у прерванного хода: ${JSON.stringify(done)}`);
    },
  ],
  // Упавший сеанс к завершению не относится: у ошибки своё уведомление, признак не уходит.
  [
    'упавший одноимённый сеанс не считается завершением',
    async (shim) => {
      const env = await indexPage(shim, 'ready', {
        sessions: [finished('sess-a', 'Отчёт', 'error', true)],
      });
      const done = notify(env, 'Задача завершена', { body: 'Задача: Отчёт', tag: 'task-1' });
      check(done.bg === undefined, `признак у упавшего сеанса: ${JSON.stringify(done)}`);
      check(times(env, 'done_unmatched') === 1, `счётчик упавших: ${times(env, 'done_unmatched')}`);
    },
  ],
  // Между концом фоновой работы и следующим ходом чтение может увидеть сеанс без признака — уведомление прежнее.
  [
    'сеанс снова выполняется: признака нет',
    async (shim) => {
      const env = await indexPage(shim, 'ready', {
        sessions: [session('sess-a', 'Отчёт')],
      });
      const done = notify(env, 'Задача завершена', { body: 'Задача: Отчёт', tag: 'task-1' });
      check(done.bg === undefined, `признак у вновь работающего сеанса: ${JSON.stringify(done)}`);
      check(times(env, 'done_busy') === 0 && times(env, 'done_unmatched') === 0, `счётчики: ${env.diags()}`);
    },
  ],
  // Признак уходит только завершению: вопрос и ошибка его не несут, счётчик не растёт.
  [
    'вопрос и ошибка признака не несут',
    async (shim) => {
      const env = await indexPage(shim, 'ready', {
        sessions: [finished('sess-a', 'Отчёт', 'completedSuccess', true)],
      });
      const question = notify(env, 'Требуется ваш ответ', { body: 'Вопрос' });
      check(question.bg === undefined, `вопрос получил признак: ${JSON.stringify(question)}`);
      const failed = notify(env, 'Ошибка в задаче', { body: 'Задача: Отчёт' });
      check(failed.bg === undefined, `ошибка получила признак: ${JSON.stringify(failed)}`);
      check(times(env, 'done_busy') === 0, `счётчик у чужих типов: ${times(env, 'done_busy')}`);
    },
  ],
  // Пункт 7.29: автоматическая прокрутка длинных названий. Строкам на экране шим посылает события
  // вендора (mouseenter с задержкой 1 с), скоростью идущих анимаций управляет playbackRate; едет только
  // то, что на экране, и только при приложении на переднем плане.
  [
    'включённая настройка запускает строки на экране',
    async (shim) => {
      const env = await indexPage(shim, 'ready', { config: { autoScroll: true } });
      const on = env.marqueeRow('Очень длинное название чата, которое не помещается в строку списка');
      const partial = env.marqueeRow('Наполовину видимое длинное название', { top: -20, bottom: 20 });
      const below = env.marqueeRow('Название за нижним краем экрана', { top: 900, bottom: 940 });
      const above = env.marqueeRow('Название над экраном', { top: -60, bottom: -20 });
      const short = env.add('Короткое', false);
      env.indexTick();
      check(on.enters === 1, `строка на экране не запущена: ${on.enters}`);
      check(partial.enters === 1, `частично видимая строка не запущена: ${partial.enters}`);
      check(below.enters === 0 && above.enters === 0, `строки за экраном запущены: ${below.enters}/${above.enters}`);
      check(!short.box, `короткой строке досталась рамка бегущей строки`);
      env.vendorWait();
      check(on.box.getAnimations().length === 2, `у строки не две анимации вендора: ${on.box.getAnimations().length}`);
    },
  ],
  [
    'шаги опроса не повторяют запуск строки',
    async (shim) => {
      const env = await indexPage(shim, 'ready', { config: { autoScroll: true } });
      const row = env.marqueeRow('Длинное название');
      env.indexTick();
      check(row.enters === 1, `строка не запущена: ${row.enters}`);
      for (let step = 0; step < 3; step++) env.indexTick();
      check(row.enters === 1, `повтор до запуска вендора: ${row.enters}`);
      env.vendorWait();
      for (let step = 0; step < 3; step++) env.indexTick();
      check(row.enters === 1, `повтор при едущей строке: ${row.enters}`);
      // Срок повтора истёк, а строка всё ещё едет: повтор держит идущая анимация, а не срок.
      env.clock(2300);
      env.indexTick();
      check(row.enters === 1, `повтор по истечении срока при едущей строке: ${row.enters}`);
      check(row.leaves === 0, `остановка без причины: ${row.leaves}`);
    },
  ],
  [
    'выключенная настройка останавливает строки',
    async (shim) => {
      const env = await indexPage(shim, 'ready', { config: { autoScroll: true } });
      const first = env.marqueeRow('Первое длинное название');
      const second = env.marqueeRow('Второе длинное название');
      env.indexTick();
      check(first.enters === 1 && second.enters === 1, `строки не запущены: ${first.enters}/${second.enters}`);
      env.window.ZcodeShim.configure({ autoScroll: false });
      check(first.leaves === 1 && second.leaves === 1, `строки не остановлены: ${first.leaves}/${second.leaves}`);
      env.indexTick();
      env.indexTick();
      check(first.enters === 1 && second.enters === 1, `выключенная настройка запускает строки: ${first.enters}`);
    },
  ],
  [
    'строка уходит с экрана и возвращается',
    async (shim) => {
      const env = await indexPage(shim, 'ready', { config: { autoScroll: true } });
      const row = env.marqueeRow('Длинное название');
      env.indexTick();
      check(row.enters === 1, `строка не запущена: ${row.enters}`);
      row.rect = { top: 900, bottom: 940 };
      env.indexTick();
      check(row.leaves === 1, `ушедшая строка не остановлена: ${row.leaves}`);
      row.rect = { top: 10, bottom: 50 };
      env.indexTick();
      check(row.enters === 2, `вернувшаяся строка не запущена: ${row.enters}`);
    },
  ],
  [
    'скрытая страница останавливает строки',
    async (shim) => {
      const env = await indexPage(shim, 'ready', { config: { autoScroll: true } });
      const row = env.marqueeRow('Длинное название');
      env.indexTick();
      check(row.enters === 1, `строка не запущена: ${row.enters}`);
      env.setHidden(true);
      check(row.leaves === 1, `скрытая страница не остановила строку: ${row.leaves}`);
      env.indexTick();
      check(row.enters === 1, `скрытая страница запускает строку: ${row.enters}`);
      env.setHidden(false);
      check(row.enters === 2, `возврат страницы не запустил строку: ${row.enters}`);
    },
  ],
  [
    'фон приложения останавливает строки',
    async (shim) => {
      const env = await indexPage(shim, 'ready', { config: { autoScroll: true, foreground: true } });
      const row = env.marqueeRow('Длинное название');
      env.indexTick();
      check(row.enters === 1, `строка не запущена: ${row.enters}`);
      env.window.ZcodeShim.configure({ foreground: false });
      check(row.leaves === 1, `фон не остановил строку: ${row.leaves}`);
      env.window.ZcodeShim.configure({ foreground: true });
      check(row.enters === 2, `возврат из фона не запустил строку: ${row.enters}`);
    },
  ],
  // Настоящие события строки идут и вендору, и слушателям шима: вендор сам перезапускает строку своей
  // задержкой, шим лишь не сбивает её; остановленная пользователем строка запускается следующим шагом.
  [
    'настоящие события строки не сбивают автозапуск',
    async (shim) => {
      const env = await indexPage(shim, 'ready', { config: { autoScroll: true } });
      const row = env.marqueeRow('Длинное название');
      env.indexTick();
      check(row.enters === 1, `строка не запущена: ${row.enters}`);
      row.dispatchEvent({ type: 'mouseenter' });
      check(row.enters === 2, `настоящее наведение не дошло до вендора: ${row.enters}`);
      env.indexTick();
      check(row.enters === 2, `настоящее наведение сбито шагом опроса: ${row.enters}`);
      row.dispatchEvent({ type: 'mouseleave' });
      check(row.leaves === 1, `настоящий уход не дошёл до вендора: ${row.leaves}`);
      env.indexTick();
      check(row.enters === 3, `остановленная пользователем строка не запущена: ${row.enters}`);
      // Уход с рамки названия — ребёнка строки — слушателю вендора не виден: строка продолжает ехать.
      env.fire('mouseleave', row.box);
      env.indexTick();
      check(row.enters === 3 && row.leaves === 1, `событие рамки тронуло строку: ${row.enters}/${row.leaves}`);
    },
  ],
  // Вендор мог остановить строку без mouseleave — после смены названия или ширины: шим перезапускает её
  // после срока повтора, но не чаще.
  [
    'остановленная вендором строка запускается снова',
    async (shim) => {
      const env = await indexPage(shim, 'ready', { config: { autoScroll: true } });
      const row = env.marqueeRow('Длинное название');
      env.indexTick();
      check(row.enters === 1, `строка не запущена: ${row.enters}`);
      env.vendorWait();
      env.stopVendor(row);
      env.indexTick();
      check(row.enters === 1, `остановленная строка перезапущена до срока: ${row.enters}`);
      env.clock(2300);
      env.indexTick();
      check(row.enters === 2, `остановленная строка не перезапущена после срока: ${row.enters}`);
      env.indexTick();
      check(row.enters === 2, `перезапуск повторяется: ${row.enters}`);
    },
  ],
  [
    'множитель меняет скорость анимаций',
    async (shim) => {
      const env = await indexPage(shim, 'ready', { config: { autoScroll: true, scrollRate: 4 } });
      const row = env.marqueeRow('Длинное название');
      env.indexTick();
      check(row.enters === 1, `строка не запущена: ${row.enters}`);
      env.vendorWait();
      const animations = row.box.getAnimations();
      check(animations.length === 2, `у строки не две анимации вендора: ${animations.length}`);
      check(animations.every((animation) => animation.playbackRate === 4), `анимации созданы не со скоростью 4: ${animations.map((a) => a.playbackRate)}`);
      // Прочие анимации страницы множитель не трогает: спиннер состояния живёт на строке, не в рамке.
      const spinner = env.animate.call(row, 'спиннер');
      check(spinner.playbackRate === 1, `чужая анимация ускорена: ${spinner.playbackRate}`);
      // Смена множителя идёт и уже запущенным строкам; выключение возвращает скорость страницы. Конфиг полный —
      // как у приложения: shimConfig всегда несёт все поля, в том числе множитель при выключенной настройке.
      env.window.ZcodeShim.configure({ scrollRate: 0.5 });
      check(animations.every((animation) => animation.playbackRate === 0.5), `идущие анимации не замедлены: ${animations.map((a) => a.playbackRate)}`);
      env.window.ZcodeShim.configure({ autoScroll: false, scrollRate: 4 });
      check(animations.every((animation) => animation.playbackRate === 1), `выключение не вернуло скорость страницы: ${animations.map((a) => a.playbackRate)}`);
    },
  ],
  // Уменьшение анимации останавливает прокрутку — и не запускает её вовсе; родной запрос движения остаётся
  // родным и при включённом индикаторе статуса (обёртка производительности подменяет только своё значение).
  [
    'уменьшение анимации останавливает строки',
    async (shim) => {
      const env = await indexPage(shim, 'ready');
      env.setReduceMotion(true);
      env.window.ZcodeShim.configure({ autoScroll: true });
      const row = env.marqueeRow('Длинное название');
      env.indexTick();
      check(row.enters === 0, `уменьшение анимации не остановило запуск: ${row.enters}`);
      env.setReduceMotion(false);
      env.indexTick();
      check(row.enters === 1, `после снятия строка не запущена: ${row.enters}`);
      env.setReduceMotion(true);
      env.indexTick();
      check(row.leaves === 1, `едущие строки не остановлены: ${row.leaves}`);
      env.setReduceMotion(false);
      // Выборка кружков: обёртка производительности примет следующий запрос matchMedia за запрос
      // индикатора и ответит подменённым значением. Автопрокрутка читает движение родным запросом —
      // включённый индикатор не останавливает её: configure сразу ведёт строку после остановки.
      env.circles();
      env.window.ZcodeShim.configure({ staticIndicator: true });
      check(row.enters === 2, `индикатор статуса закрыл автозапуск: ${row.enters}`);
      env.window.ZcodeShim.configure({ staticIndicator: false });
    },
  ],
  [
    'счётчики scroll_on и scroll_off',
    async (shim) => {
      const env = await indexPage(shim, 'ready');
      check(times(env, 'scroll_on') === 0, `счётчик без настройки: ${env.diags()}`);
      env.window.ZcodeShim.configure({ autoScroll: true });
      check(times(env, 'scroll_on') === 1, `счётчик включения: ${env.diags()}`);
      env.window.ZcodeShim.configure({ autoScroll: true });
      env.window.ZcodeShim.configure({ scrollRate: 2 });
      check(times(env, 'scroll_on') === 1, `повторное включение считает: ${env.diags()}`);
      env.window.ZcodeShim.configure({ foreground: false });
      check(times(env, 'scroll_off') === 0, `смена фона дала счётчик: ${env.diags()}`);
      env.window.ZcodeShim.configure({ autoScroll: false });
      check(times(env, 'scroll_off') === 1, `счётчик выключения: ${env.diags()}`);
    },
  ],
  // Спиннер состояния живёт на строке, а не в рамке названия: анимация строки не значит едущее название.
  [
    'спиннер в строке не считается прокруткой',
    async (shim) => {
      const env = await indexPage(shim, 'ready', { config: { autoScroll: true } });
      const row = env.marqueeRow('Длинное название');
      env.indexTick();
      check(row.enters === 1, `строка не запущена: ${row.enters}`);
      env.vendorWait();
      env.stopVendor(row);
      env.animate.call(row, 'спиннер');
      check(row.getAnimations().length === 1, `спиннер не на строке: ${row.getAnimations().length}`);
      check(row.box.getAnimations().length === 0, `рамка названия несёт анимации: ${row.box.getAnimations().length}`);
      env.clock(2300);
      env.indexTick();
      check(row.enters === 2, `строка со спиннером не перезапущена: ${row.enters}`);
    },
  ],
  // Без настройки строки не запускаются вовсе; обёртка animate возвращает родную скорость.
  [
    'без настройки строки не запускаются',
    async (shim) => {
      const env = await indexPage(shim, 'ready');
      const row = env.marqueeRow('Длинное название');
      env.indexTick();
      env.indexTick();
      check(row.enters === 0, `без настройки строка запущена: ${row.enters}`);
      const animation = env.animate.call(row.box.track, 'сдвиг');
      check(animation.playbackRate === 1, `обёртка тронула скорость: ${animation.playbackRate}`);
    },
  ],
  // Некорректный множитель даёт скорость страницы: строка и прочее не число.
  [
    'некорректный множитель даёт скорость страницы',
    async (shim) => {
      const env = await indexPage(shim, 'ready');
      for (const rate of ['fast', 0, NaN, 100, undefined]) {
        env.window.ZcodeShim.configure({ autoScroll: true, scrollRate: rate });
        const row = env.marqueeRow('Название со множителем ' + String(rate));
        row.dispatchEvent({ type: 'mouseenter' });
        env.vendorWait();
        const animations = row.box.getAnimations();
        check(animations.length === 2, `у строки не две анимации: ${animations.length}`);
        check(animations.every((animation) => animation.playbackRate === 1), `множитель ${String(rate)} применён: ${animations.map((a) => a.playbackRate)}`);
      }
      env.window.ZcodeShim.configure({ autoScroll: false });
    },
  ],
  [
    'страница без строк не ошибается',
    async (shim) => {
      const env = await indexPage(shim, 'ready', { config: { autoScroll: true, scrollRate: 2 } });
      env.indexTick();
      env.setHidden(true);
      env.setHidden(false);
      check(env.rows.length === 0, `на пустой странице есть строки: ${env.rows.length}`);
      check(env.sent.every((message) => message.m !== 'notify'), `лишние уведомления: ${env.sent.length}`);
    },
  ],
  // Заглушка без Element: обёртке animate взяться не из чего — configure не бросает, шим работает.
  [
    'окружение без animate не мешает шиму',
    async (shim) => {
      const env = makeEnv(shim, null, { bare: true });
      env.window.ZcodeShim.configure({
        bypass: false,
        reopen: false,
        autoScroll: true,
        scrollRate: 4,
      });
      await expectFallback(env, 'без Element и matchMedia');
    },
  ],
  [
    'строка удалена из документа',
    async (shim) => {
      const env = await indexPage(shim, 'ready', { config: { autoScroll: true } });
      const row = env.marqueeRow('Длинное название');
      env.rows.splice(env.rows.indexOf(row), 1);
      env.indexTick();
      env.indexTick();
      check(row.enters === 0 && row.leaves === 0, `удалённой строке посланы события: ${row.enters}/${row.leaves}`);
    },
  ],
  // Обёртка animate ставится один раз на старте документа, настройка её не переустанавливает.
  [
    'обёртка animate не переустанавливается настройкой',
    async (shim) => {
      const env = await indexPage(shim, 'ready');
      const wrapper = env.animate;
      env.window.ZcodeShim.configure({ autoScroll: true, scrollRate: 3 });
      env.window.ZcodeShim.configure({ autoScroll: false });
      env.window.ZcodeShim.configure({ staticIndicator: true });
      check(env.animate === wrapper, `настройка переустановила обёртку animate`);
    },
  ],
  // Автоодобрение (пункт 7.45): вид запроса решает чистая таблица, переключатели независимы.
  [
    'автоодобрение: таблица решения',
    async (shim) => {
      const cases = [
        { note: 'запуск рабочего процесса', card: { requestId: 'wf', kind: 'CreateWorkflow' }, config: { workflow: true }, expected: ['allowOnce'] },
        { note: 'правка рабочего процесса', card: { requestId: 'amend', kind: 'AmendWorkflow' }, config: { workflow: true }, expected: ['allowOnce'] },
        { note: 'отверстие рабочего процесса', card: { requestId: 'hole', kind: 'FillWorkflowHole' }, config: { workflow: true }, expected: ['allowOnce'] },
        { note: 'запрос субагента', card: { requestId: 'sub', kind: 'Bash', origin: { kind: 'subagent' } }, config: { subagents: true }, expected: ['allowOnce'] },
        {
          note: 'субагент важнее вида рабочего процесса',
          card: { requestId: 'subwf', kind: 'CreateWorkflow', origin: { kind: 'subagent' } },
          config: { workflow: true, subagents: true },
          expected: ['allowOnce'],
        },
        {
          note: 'полный доступ',
          card: { requestId: 'fa', kind: 'Bash', modeSwitch: 'fullAccessOnly' },
          config: { fullAccess: true, confirm: true },
          expected: ['fullAccess'],
        },
        {
          note: 'обычный инструмент без полного доступа',
          card: { requestId: 'plain', kind: 'Bash' },
          config: { fullAccess: true, workflow: true, subagents: true },
          expected: [],
        },
        {
          note: 'modeSwitch без опции полного доступа',
          card: { requestId: 'noopt', kind: 'Bash', modeSwitch: 'choose', fullAccess: false },
          config: { fullAccess: true, confirm: true },
          expected: [],
        },
      ];
      for (const item of cases) {
        const { options } = await autoOutcome(shim, item.card, autoConfig(item.config));
        check(
          JSON.stringify(options) === JSON.stringify(item.expected),
          `${item.note}: ответы ${JSON.stringify(options)}, ожидались ${JSON.stringify(item.expected)}`,
        );
      }
    },
  ],
  // До двух секунд после появления карточки шим не действует; действие — на границе паузы.
  [
    'автоодобрение: пауза перед действием',
    async (shim) => {
      const env = await autoPage(shim, { config: autoConfig({ workflow: true }) });
      env.permissionCard({ requestId: 'wait', kind: 'CreateWorkflow' });
      env.indexTick();
      env.clock(1999);
      env.indexTick();
      check(env.responses.length === 0, `действие раньше двух секунд: ${JSON.stringify(env.responses)}`);
      env.clock(1);
      env.indexTick();
      check(env.responses.length === 1, `действия на границе паузы нет: ${JSON.stringify(env.responses)}`);
    },
  ],
  // fullAccessOnly: выбора режима нет — шим сразу жмёт опцию полного доступа, затем подтверждает окно.
  [
    'автоодобрение: полный доступ без выбора режима',
    async (shim) => {
      const env = await autoPage(shim, { config: autoConfig({ fullAccess: true, confirm: true }) });
      const card = env.permissionCard({ requestId: 'fa-only', kind: 'Bash', modeSwitch: 'fullAccessOnly' });
      autoRun(env);
      const options = env.responses.map((response) => response.optionId);
      check(JSON.stringify(options) === '["fullAccess"]', `ответы: ${JSON.stringify(options)}`);
      check(card.allowClicks === 1, `нажатий опции полного доступа: ${card.allowClicks}`);
      check(env.keydowns.length === 0, `нажатия клавиш без выбора режима: ${env.keydowns.length}`);
      check(env.card === null, 'карточка не закрылась после ответа');
      const kinds = autoDiags(env).map((message) => message.kind);
      check(
        JSON.stringify(kinds) === '["full_access","full_access_confirm"]',
        `события auto_approve: ${JSON.stringify(autoDiags(env))}`,
      );
    },
  ],
  // choose: сначала «Полный доступ» в списке режимов (ArrowDown и пункт), затем опция карточки.
  [
    'автоодобрение: выбор режима при choose',
    async (shim) => {
      const env = await autoPage(shim, { config: autoConfig({ fullAccess: true, confirm: true }) });
      const card = env.permissionCard({ requestId: 'fa-choose', kind: 'Bash', modeSwitch: 'choose', picker: true, mode: 'guarded' });
      autoRun(env);
      const options = env.responses.map((response) => response.optionId);
      check(JSON.stringify(options) === '["fullAccess"]', `ответы: ${JSON.stringify(options)}`);
      check(env.keydowns.some((event) => event.key === 'ArrowDown'), 'нет ArrowDown на выборе режима');
      check(card.yoloClicks === 1, `нажатий пункта полного доступа: ${card.yoloClicks}`);
      check(card.pickerMode === 'yolo', `режим после выбора: ${card.pickerMode}`);
      check(card.allowClicks === 1, `нажатий опции полного доступа: ${card.allowClicks}`);
    },
  ],
  // Пикер уже в режиме yolo: выбор режима не повторяется, сразу нажимается опция полного доступа.
  [
    'автоодобрение: пикер уже в режиме полного доступа',
    async (shim) => {
      const env = await autoPage(shim, { config: autoConfig({ fullAccess: true, confirm: false }) });
      const card = env.permissionCard({
        requestId: 'fa-yolo',
        kind: 'Bash',
        modeSwitch: 'choose',
        picker: true,
        mode: 'yolo',
      });
      autoRun(env);
      check(env.keydowns.length === 0, `ArrowDown при готовом режиме: ${env.keydowns.length}`);
      check(card.yoloClicks === 0, `нажатий пункта режима: ${card.yoloClicks}`);
      check(card.allowClicks === 1, `нажатий опции полного доступа: ${card.allowClicks}`);
      check(card.pickerMode === 'yolo', `режим после действия: ${card.pickerMode}`);
    },
  ],
  // Рабочий процесс: переключатель workflow нажимает «Разрешить» на карточке.
  [
    'автоодобрение: рабочий процесс',
    async (shim) => {
      const env = await autoPage(shim, { config: autoConfig({ workflow: true }) });
      const card = env.permissionCard({ requestId: 'wf-only', kind: 'CreateWorkflow' });
      autoRun(env);
      const options = env.responses.map((response) => response.optionId);
      check(JSON.stringify(options) === '["allowOnce"]', `ответы: ${JSON.stringify(options)}`);
      check(card.optionClicks === 1, `нажатий «Разрешить»: ${card.optionClicks}`);
      check(autoDiags(env).length === 1, `события auto_approve: ${JSON.stringify(autoDiags(env))}`);
    },
  ],
  // Запрос субагента: свой переключатель, полного доступа на карточке нет.
  [
    'автоодобрение: запрос субагента',
    async (shim) => {
      const env = await autoPage(shim, { config: autoConfig({ subagents: true }) });
      const card = env.permissionCard({ requestId: 'sub-only', kind: 'Bash', origin: { kind: 'subagent' }, fullAccess: false });
      autoRun(env);
      const options = env.responses.map((response) => response.optionId);
      check(JSON.stringify(options) === '["allowOnce"]', `ответы: ${JSON.stringify(options)}`);
      check(card.optionClicks === 1, `нажатий «Разрешить»: ${card.optionClicks}`);
      check(env.keydowns.length === 0, `нажатия клавиш на карточке субагента: ${env.keydowns.length}`);
    },
  ],
  // Проект открытого чата не отмечен: шим не ищет действия и не нажимает.
  [
    'автоодобрение: проект вне списка',
    async (shim) => {
      // Контроль: тот же чат в проекте из списка одобряется.
      const allowed = await autoPage(shim, { config: autoConfig({ fullAccess: true, confirm: true }) });
      allowed.permissionCard({ requestId: 'inside', kind: 'Bash', modeSwitch: 'fullAccessOnly' });
      autoRun(allowed);
      check(allowed.responses.length === 1, `контроль не одобрен: ${JSON.stringify(allowed.responses)}`);

      const env = await autoPage(shim, {
        tree: [task('sess-a', 'Отчёт', { project: 'site' })],
        projects: [PROJECT, { id: 'site', hostId: 'local' }],
        config: autoConfig({ fullAccess: true, confirm: true, workflow: true, subagents: true, projects: [AUTO_PROJECT_KEY] }),
      });
      env.permissionCard({ requestId: 'outside', kind: 'Bash', modeSwitch: 'fullAccessOnly' });
      autoRun(env);
      check(env.responses.length === 0, `ответы в чужом проекте: ${JSON.stringify(env.responses)}`);
    },
  ],
  // Чат без проекта («Задачи») действует только при отмеченной пустой строке в списке.
  [
    'автоодобрение: задачи без проекта',
    async (shim) => {
      const tree = [task('sess-a', 'Заметка', { project: null })];
      const marked = await autoPage(shim, {
        tree,
        config: autoConfig({ fullAccess: true, confirm: true, projects: [''] }),
      });
      marked.permissionCard({ requestId: 'tasks', kind: 'Bash', modeSwitch: 'fullAccessOnly' });
      autoRun(marked);
      const options = marked.responses.map((response) => response.optionId);
      check(JSON.stringify(options) === '["fullAccess"]', `ответы при отмеченных «Задачах»: ${JSON.stringify(options)}`);

      const unmarked = await autoPage(shim, {
        tree,
        config: autoConfig({ fullAccess: true, confirm: true, projects: [AUTO_PROJECT_KEY] }),
      });
      unmarked.permissionCard({ requestId: 'tasks-off', kind: 'Bash', modeSwitch: 'fullAccessOnly' });
      autoRun(unmarked);
      check(unmarked.responses.length === 0, `ответы без отметки «Задач»: ${JSON.stringify(unmarked.responses)}`);
    },
  ],
  // Выключенные переключатели и пустой список проектов: работы нет.
  [
    'автоодобрение: переключатели выключены',
    async (shim) => {
      // Контроль: включённый переключатель того же запроса действует.
      const on = await autoPage(shim, { config: autoConfig({ fullAccess: true, confirm: true }) });
      on.permissionCard({ requestId: 'on', kind: 'Bash', modeSwitch: 'fullAccessOnly' });
      autoRun(on);
      check(on.responses.length === 1, `контроль не одобрен: ${JSON.stringify(on.responses)}`);

      const env = await autoPage(shim, { config: autoConfig({}) });
      env.permissionCard({ requestId: 'off', kind: 'Bash', modeSwitch: 'fullAccessOnly' });
      autoRun(env);
      check(env.responses.length === 0, `ответы при выключенных переключателях: ${JSON.stringify(env.responses)}`);

      const empty = await autoPage(shim, {
        config: autoConfig({ fullAccess: true, confirm: true, workflow: true, subagents: true, projects: [] }),
      });
      empty.permissionCard({ requestId: 'empty', kind: 'Bash', modeSwitch: 'fullAccessOnly' });
      autoRun(empty);
      check(empty.responses.length === 0, `ответы при пустом списке проектов: ${JSON.stringify(empty.responses)}`);
    },
  ],
  // Нажатие, клавиша или фокус пользователя на карточке оставляют запрос ему.
  [
    'автоодобрение: захват пользователем',
    async (shim) => {
      // Контроль: без действия пользователя тот же запрос одобряется.
      const control = await autoPage(shim, { config: autoConfig({ fullAccess: true, confirm: true }) });
      control.permissionCard({ requestId: 'user-control', kind: 'Bash', modeSwitch: 'fullAccessOnly' });
      autoRun(control);
      check(control.responses.length === 1, `контроль не одобрен: ${JSON.stringify(control.responses)}`);

      for (const type of ['pointerdown', 'keydown', 'focusin']) {
        const env = await autoPage(shim, { config: autoConfig({ fullAccess: true, confirm: true }) });
        const card = env.permissionCard({ requestId: `user-${type}`, kind: 'Bash', modeSwitch: 'fullAccessOnly' });
        // Клавиша может прийти с опции полного доступа — она тоже внутри карточки.
        env.fire(type, type === 'keydown' ? card.allowSwitch : card.allowOnce);
        autoRun(env);
        check(env.responses.length === 0, `${type}: запрос забран у пользователя: ${JSON.stringify(env.responses)}`);
      }
    },
  ],
  // Действие пользователя внутри окна полного доступа оставляет окно ему: шим его не подтверждает.
  [
    'автоодобрение: захват пользователем в окне',
    async (shim) => {
      for (const type of ['pointerdown', 'keydown', 'focusin']) {
        const env = await autoPage(shim, { config: autoConfig({ fullAccess: false, confirm: true }) });
        const dialog = env.openYoloConfirm(() => {});
        // Первый проход шим видит окно, но подтвердить не может: кнопка заблокирована. Дальше её разблокируют,
        // и только захват пользователя мешает подтверждению.
        Object.defineProperty(dialog.confirm, 'disabled', { get: () => true, configurable: true });
        autoRun(env, 1);
        check(dialog.risk.clicks === 1, `${type}: отметка о риске не поставлена: ${dialog.risk.clicks}`);
        Object.defineProperty(dialog.confirm, 'disabled', {
          get: () => !dialog.state.checked,
          configurable: true,
        });
        env.fire(type, dialog.risk);
        autoRun(env);
        check(
          dialog.confirm.clicks === 0,
          `${type}: шим подтвердил окно после действия пользователя: ${dialog.confirm.clicks}`,
        );
      }
    },
  ],
  // Один запрос — один раз: память процесса и localStorage переживают перезагрузку страницы.
  [
    'автоодобрение: один раз на запрос после перезагрузки',
    async (shim) => {
      const store = {};
      const first = await autoPage(shim, {
        store,
        config: autoConfig({ fullAccess: true, confirm: true }),
      });
      first.permissionCard({ requestId: 'same', kind: 'Bash', modeSwitch: 'fullAccessOnly' });
      autoRun(first);
      check(first.responses.length === 1, `первая страница: ${JSON.stringify(first.responses)}`);
      check(
        typeof store['zcodeAgent:autoApproved:v1'] === 'string',
        `память запросов не записана: ${Object.keys(store)}`,
      );

      const second = await autoPage(shim, {
        store,
        config: autoConfig({ fullAccess: true, confirm: true }),
      });
      second.permissionCard({ requestId: 'same', kind: 'Bash', modeSwitch: 'fullAccessOnly' });
      autoRun(second);
      check(second.responses.length === 0, `после перезагрузки запрос одобрен снова: ${JSON.stringify(second.responses)}`);
    },
  ],
  // Вытеснение памяти — по порядку появления, а не по порядку ключей объекта: числовые id перечисляются
  // по возрастанию, и «самым старым» оказывался бы не тот идентификатор.
  [
    'автоодобрение: память вытесняет старейший идентификатор',
    async (shim) => {
      const order = [
        ...Array.from({ length: 50 }, (_, at) => String(50 + at)),
        ...Array.from({ length: 50 }, (_, at) => String(at)),
      ];
      const store = { 'zcodeAgent:autoApproved:v1': JSON.stringify(order) };
      const env = await autoPage(shim, { store, config: autoConfig({ workflow: true }) });
      env.permissionCard({ requestId: 'new-id', kind: 'CreateWorkflow' });
      autoRun(env);
      const saved = JSON.parse(store['zcodeAgent:autoApproved:v1']);
      check(saved.length === 100, `размер памяти: ${saved.length}`);
      check(!saved.includes('50'), `вытеснен не старейший идентификатор: ${saved.slice(0, 3)}`);
      check(saved.includes('0'), 'числовой ключ вытеснен по порядку Object.keys');
      check(saved[0] === '51' && saved.at(-1) === 'new-id', `порядок памяти: ${saved.slice(0, 3)} … ${saved.at(-1)}`);

      // Карта в памяти должна совпадать с порядком: вытесненный '50' забыт, оставшийся '0' помнится. Иначе
      // localStorage сходится, а повтор запроса расходится с ним — мутация delete ids[Object.keys(ids)[0]]
      // при сохранённом approvedOrder.shift().
      env.permissionCard({ requestId: '50', kind: 'CreateWorkflow' });
      autoRun(env);
      check(
        env.responses.length === 2 && env.responses.at(-1).requestId === '50',
        `вытесненный идентификатор остался в памяти: ${JSON.stringify(env.responses)}`,
      );
      env.permissionCard({ requestId: '0', kind: 'CreateWorkflow' });
      autoRun(env);
      check(
        env.responses.length === 2,
        `оставшийся идентификатор забыт картой памяти: ${JSON.stringify(env.responses)}`,
      );
    },
  ],
  // Оставшаяся после ответа карточка: не более трёх повторов, не чаще раза в 2 секунды.
  [
    'автоодобрение: предел повторов',
    async (shim) => {
      const env = await autoPage(shim, { config: autoConfig({ fullAccess: true, confirm: true }) });
      env.permissionCard({ requestId: 'stuck', kind: 'Bash', modeSwitch: 'fullAccessOnly', stuck: true });
      autoRun(env, 12);
      const responses = env.responses;
      check(responses.length >= 2, `повторов не было: ${responses.length}`);
      check(responses.length <= 4, `больше трёх повторов: ${responses.length}`);
      for (let at = 1; at < responses.length; at += 1) {
        const gap = responses[at].at - responses[at - 1].at;
        check(gap >= 2000, `повтор раньше двух секунд: ${gap}`);
      }
    },
  ],
  // Выбор режима не применился: не больше трёх повторов, не чаще раза в 2 секунды, затем шим отступает.
  [
    'автоодобрение: предел повторов выбора режима',
    async (shim) => {
      const env = await autoPage(shim, { config: autoConfig({ fullAccess: true, confirm: false }) });
      const card = env.permissionCard({
        requestId: 'stuck-picker',
        kind: 'Bash',
        modeSwitch: 'choose',
        picker: true,
        mode: 'guarded',
      });
      // Вендор не переключает режим: пункт списка не срабатывает.
      card.yolo.click = () => {};
      autoRun(env, 12);
      const downs = env.keydowns.filter((event) => event.key === 'ArrowDown');
      check(downs.length === 4, `ArrowDown за прогон: ${downs.length}`);
      for (let at = 1; at < downs.length; at += 1) {
        const gap = downs[at].at - downs[at - 1].at;
        check(gap >= 2000, `повтор выбора режима раньше двух секунд: ${gap}`);
      }
      check(card.allowClicks === 0, `опция полного доступа нажата без режима: ${card.allowClicks}`);
    },
  ],
  // Пока страница отвечает (responding), шим не действует; после ответа — действует.
  [
    'автоодобрение: ответ страницы',
    async (shim) => {
      const env = await autoPage(shim, { config: autoConfig({ workflow: true }) });
      const card = env.permissionCard({ requestId: 'responding', kind: 'CreateWorkflow', responding: true });
      autoRun(env, 3);
      check(env.responses.length === 0, `действие при responding: ${JSON.stringify(env.responses)}`);
      card.responding = false;
      autoRun(env, 3);
      check(env.responses.length === 1, `после ответа страницы действия нет: ${JSON.stringify(env.responses)}`);
    },
  ],
  // Подтверждение полного доступа работает и без переключателя выбора полного доступа: окно от ручной смены режима.
  [
    'автоодобрение: подтверждение при выключенном полном доступе',
    async (shim) => {
      const env = await autoPage(shim, { config: autoConfig({ fullAccess: false, confirm: true }) });
      let confirmed = 0;
      const dialog = env.openYoloConfirm(() => {
        confirmed += 1;
      });
      autoRun(env);
      check(dialog.risk.clicks === 1, `нажатий отметки о риске: ${dialog.risk.clicks}`);
      check(dialog.state.checked === true, 'отметка о риске не поставлена');
      check(dialog.confirm.clicks === 1, `нажатий подтверждения: ${dialog.confirm.clicks}`);
      check(confirmed === 1, `окно не подтверждено: ${confirmed}`);
      check(env.responses.length === 0, `карточки не было, а ответ отправлен: ${JSON.stringify(env.responses)}`);
    },
  ],
  // Изменение DOM запускает проверку, не дожидаясь шага опроса.
  [
    'автоодобрение: мутации вызывают проверку',
    async (shim) => {
      const env = await autoPage(shim, { config: autoConfig({ fullAccess: true, confirm: true }) });
      env.permissionCard({ requestId: 'mutation', kind: 'Bash', modeSwitch: 'fullAccessOnly' });
      // Каждый проход — проверка по мутации: первый видит карточку, второй выбирает полный доступ, третий
      // подтверждает окно.
      for (let round = 0; round < 4; round += 1) {
        env.clock(2100);
        env.mutate();
        await wait(250);
      }
      const options = env.responses.map((response) => response.optionId);
      check(JSON.stringify(options) === '["fullAccess"]', `ответы после мутаций: ${JSON.stringify(options)}`);
      const kinds = autoDiags(env).map((message) => message.kind);
      check(
        JSON.stringify(kinds) === '["full_access","full_access_confirm"]',
        `события auto_approve: ${JSON.stringify(autoDiags(env))}`,
      );
    },
  ],
  // Проекты дерева уходят сообщением projects при первом готовом дереве и по изменению набора.
  [
    'автоодобрение: проекты страницы сообщаются по изменению',
    async (shim) => {
      const firstProjects = [
        { id: 'proj-main', hostId: 'local', name: 'Проект' },
        { id: 'site', hostId: 'remote', name: 'Сайт' },
      ];
      const env = await indexPage(shim, 'ready', {
        tree: [task('sess-a', 'Отчёт')],
        projects: firstProjects,
        config: autoConfig({ fullAccess: true }),
      });
      env.indexTick();
      const reports = () => env.sent.filter((message) => message.m === 'projects');
      check(reports().length >= 1, `сообщений projects нет: ${JSON.stringify(env.sent)}`);
      const items = reports()[0].items;
      check(
        JSON.stringify(items) ===
          JSON.stringify([
            { key: 'local::proj-main', name: 'Проект' },
            { key: 'remote::site', name: 'Сайт' },
          ]),
        `проекты: ${JSON.stringify(items)}`,
      );
      const before = reports().length;
      env.indexTick();
      check(reports().length === before, `повтор без изменения набора: ${reports().length - before}`);
      env.reactPage().setTree(
        [task('sess-a', 'Отчёт')],
        [firstProjects[0], { ...firstProjects[1], deleted: true }],
      );
      env.indexTick();
      check(reports().length === before + 1, `сообщение после изменения набора: ${reports().length - before}`);
      check(
        JSON.stringify(reports().at(-1).items) === JSON.stringify([{ key: 'local::proj-main', name: 'Проект' }]),
        `проекты после удаления: ${JSON.stringify(reports().at(-1).items)}`,
      );
    },
  ],
// Сообщение projects не превышает предел моста: не больше 64 записей и не длиннее 4096 символов.
  [
    'автоодобрение: предел сообщения projects',
    async (shim) => {
      const many = Array.from({ length: 70 }, (_, at) => ({ id: `p${at}`, hostId: 'local', name: `Проект ${at}` }));
      const short = await indexPage(shim, 'ready', {
        tree: [task('sess-a', 'Отчёт')],
        projects: many,
        config: autoConfig({ fullAccess: true }),
      });
      short.indexTick();
      const shortReports = short.sent.filter((message) => message.m === 'projects');
      const shortItems = shortReports.at(-1).items;
      check(shortItems.length === 64, `записей при 70 проектах: ${shortItems.length}`);
      check(
        shortItems[0].key === 'local::p0' && shortItems[63].key === 'local::p63',
        `границы списка: ${shortItems[0].key} … ${shortItems.at(-1).key}`,
      );

      const long = await indexPage(shim, 'ready', {
        tree: [task('sess-a', 'Отчёт')],
        projects: Array.from({ length: 70 }, (_, at) => ({
          id: 'k'.repeat(249),
          hostId: `h${at}`,
          name: 'Н'.repeat(128),
        })),
        config: autoConfig({ fullAccess: true }),
      });
      long.indexTick();
      const longReports = long.sent.filter((message) => message.m === 'projects');
      const message = longReports.at(-1);
      const length = JSON.stringify(message).length;
      check(length <= 4096, `длина сообщения projects: ${length}`);
      check(message.items.length > 0, 'список проектов обрезан до пустого');
      check(message.items.length < 64, `длинные записи не обрезаны: ${message.items.length}`);
    },
  ],
  // Автоодобрение неоткрытых чатов (пункт 7.46): заглядывание в слой данных страницы без смены экрана.
  [
    'автоодобрение elsewhere: контекст найден',
    async (shim) => {
      const store = { 'zcode-v4-client-id:v1': 'client-1' };
      const { env, ctx } = await elsewherePage(shim, { store });
      env.reactPage().set(
        [session('sess-a', 'Отчёт'), session('sess-b', 'Соседний', pending('permission', 'i-1', 'Bash'))],
        'live',
      );
      env.reactPage().setTree(
        [task('sess-a', 'Отчёт'), task('sess-b', 'Соседний', { permissions: 1 })],
        AUTO_PROJECTS,
      );
      ctx.set(
        'sess-b',
        peekState('sess-b', [peekRecord('i-1', autoPayload({ modeSwitch: 'fullAccessOnly' }))]),
      );
      env.indexTick();
      const sent = await waitFor(() => env.commands.length > 0, 1000);
      check(sent, `команда не отправлена: ${JSON.stringify(env.sent)}`);
      check(env.peeks.length === 1, `заглядываний: ${env.peeks.length}`);
      check(env.peeks[0].sessionId === 'sess-b', `заглядывание в ${env.peeks[0].sessionId}`);
      const released = await waitFor(() => env.peeks[0].released === true, 1000);
      check(released, 'заглядывание не освобождено');
      const command = env.commands[0];
      check(command.type === 'resolveInteraction', `тип команды: ${command.type}`);
      check(command.sessionId === 'sess-b', `сессия команды: ${command.sessionId}`);
      check(
        typeof command.commandId === 'string' && command.commandId.length > 0,
        `commandId: ${command.commandId}`,
      );
      check(command.clientId === 'client-1', `clientId: ${command.clientId}`);
      check(
        command.payload && command.payload.interactionId === 'i-1',
        `interactionId: ${JSON.stringify(command.payload)}`,
      );
      check(
        command.payload && command.payload.answer && command.payload.answer.optionId === 'fullAccess',
        `optionId: ${JSON.stringify(command.payload)}`,
      );
      const approved = env.sent.filter((message) => message.m === 'approved');
      check(approved.length === 1, `сообщений approved: ${approved.length}`);
      check(
        approved[0].action === 'full_access' && approved[0].title === 'Соседний' && approved[0].project === 'Проект',
        `approved: ${JSON.stringify(approved[0])}`,
      );
      const diags = autoDiags(env);
      check(
        diags.length === 1 && diags[0].kind === 'full_access' && diags[0].elsewhere === 1,
        `diag: ${JSON.stringify(diags)}`,
      );
    },
  ],
  [
    'автоодобрение elsewhere: контекст не найден',
    async (shim) => {
      // Контроль: с контекстом тот же запрос одобряется без переключения экрана.
      const control = await elsewherePage(shim);
      control.env.reactPage().set(
        [session('sess-a', 'Отчёт'), session('sess-b', 'Соседний', pending('permission', 'i-1', 'Bash'))],
        'live',
      );
      control.env.reactPage().setTree(
        [task('sess-a', 'Отчёт'), task('sess-b', 'Соседний', { permissions: 1 })],
        AUTO_PROJECTS,
      );
      control.ctx.set(
        'sess-b',
        peekState('sess-b', [peekRecord('i-1', autoPayload({ modeSwitch: 'fullAccessOnly' }))]),
      );
      control.env.indexTick();
      const approved = await waitFor(() => control.env.commands.length > 0, 1000);
      check(approved, 'контроль: команда с контекстом не отправлена');

      const { env } = await elsewherePage(shim, { context: false });
      env.reactPage().set(
        [session('sess-a', 'Отчёт'), session('sess-b', 'Соседний', pending('permission', 'i-1', 'Bash'))],
        'live',
      );
      env.reactPage().setTree(
        [task('sess-a', 'Отчёт'), task('sess-b', 'Соседний', { permissions: 1 })],
        AUTO_PROJECTS,
      );
      env.indexTick();
      const notified = await waitFor(() => notifiesOf(env).some((note) => note.tag === 'sess-b:i-1'), 1500);
      check(notified, `уведомление не оставлено: ${JSON.stringify(env.sent)}`);
      check(env.peeks.length === 0, `заглядываний без контекста: ${env.peeks.length}`);
      check(env.commands.length === 0, `команд без контекста: ${env.commands.length}`);
    },
  ],
  [
    'автоодобрение elsewhere: решение по payload',
    async (shim) => {
      const cases = [
        {
          note: 'полный доступ',
          config: { fullAccess: true },
          payload: autoPayload({ modeSwitch: 'fullAccessOnly' }),
          option: 'fullAccess',
        },
        {
          note: 'полный доступ без списка опций в снимке',
          config: { fullAccess: true },
          payload: { kind: 'permission', toolName: 'Bash', modeSwitch: 'fullAccessOnly' },
          option: 'fullAccess',
        },
        {
          note: 'рабочий процесс',
          config: { workflow: true },
          payload: autoPayload({ toolName: 'CreateWorkflow', fullAccess: false }),
          option: 'allowOnce',
        },
        {
          note: 'субагент',
          config: { subagents: true },
          payload: autoPayload({ toolName: 'Bash', origin: { kind: 'subagent' }, fullAccess: false }),
          option: 'allowOnce',
        },
        {
          note: 'полный доступ выключен',
          config: { fullAccess: false },
          payload: autoPayload({ modeSwitch: 'fullAccessOnly' }),
          option: null,
        },
        {
          note: 'обычный инструмент',
          config: { fullAccess: true, workflow: true, subagents: true },
          payload: autoPayload({ toolName: 'Bash', fullAccess: false }),
          option: null,
        },
      ];
      for (const item of cases) {
        const { env, ctx } = await elsewherePage(shim, { config: autoConfig(item.config) });
        env.reactPage().set(
          [session('sess-a', 'Отчёт'), session('sess-b', 'Соседний', pending('permission', 'i-1', 'Bash'))],
          'live',
        );
        env.reactPage().setTree(
          [task('sess-a', 'Отчёт'), task('sess-b', 'Соседний', { permissions: 1 })],
          AUTO_PROJECTS,
        );
        ctx.set('sess-b', peekState('sess-b', [peekRecord('i-1', item.payload)]));
        env.indexTick();
        if (item.option) {
          const sent = await waitFor(() => env.commands.length > 0, 1000);
          check(sent, `${item.note}: команда не отправлена`);
          check(
            env.commands[0].payload.answer.optionId === item.option,
            `${item.note}: optionId ${JSON.stringify(env.commands[0].payload)}`,
          );
        } else {
          await wait(80);
          check(env.commands.length === 0, `${item.note}: команда отправлена ${JSON.stringify(env.commands)}`);
        }
      }
    },
  ],
  [
    'автоодобрение elsewhere: статусы ответа',
    async (shim) => {
      for (const status of ['accepted', 'duplicate', 'noop', 'rejected']) {
        const { env, ctx } = await elsewherePage(shim, {
          reply: { status, accepted: status === 'accepted' },
        });
        env.reactPage().set(
          [session('sess-a', 'Отчёт'), session('sess-b', 'Соседний', pending('permission', 'i-1', 'Bash'))],
          'live',
        );
        env.reactPage().setTree(
          [task('sess-a', 'Отчёт'), task('sess-b', 'Соседний', { permissions: 1 })],
          AUTO_PROJECTS,
        );
        ctx.set(
          'sess-b',
          peekState('sess-b', [peekRecord('i-1', autoPayload({ modeSwitch: 'fullAccessOnly' }))]),
        );
        env.indexTick();
        const sent = await waitFor(() => env.commands.length > 0, 1000);
        check(sent, `${status}: команда не отправлена`);
        if (status === 'rejected') {
          const notified = await tickUntil(env, () => notifiesOf(env).some((note) => note.tag === 'sess-b:i-1'));
          check(notified, `${status}: уведомление не оставлено`);
          check(
            env.sent.filter((message) => message.m === 'approved').length === 0,
            `${status}: сообщение approved отправлено`,
          );
        } else {
          const approved = await waitFor(() => env.sent.some((message) => message.m === 'approved'), 1000);
          check(approved, `${status}: сообщения approved нет`);
          for (let step = 0; step < 3; step += 1) {
            env.clock(100);
            env.indexTick();
          }
          await wait(50);
          check(
            !notifiesOf(env).some((note) => note.tag === 'sess-b:i-1'),
            `${status}: уведомление не снято`,
          );
        }
      }
    },
  ],
  [
    'автоодобрение elsewhere: одна попытка на запрос',
    async (shim) => {
      const first = await elsewherePage(shim);
      first.env.reactPage().set(
        [session('sess-a', 'Отчёт'), session('sess-b', 'Соседний', pending('permission', 'i-1', 'Bash'))],
        'live',
      );
      first.env.reactPage().setTree(
        [task('sess-a', 'Отчёт'), task('sess-b', 'Соседний', { permissions: 1 })],
        AUTO_PROJECTS,
      );
      first.ctx.set(
        'sess-b',
        peekState('sess-b', [peekRecord('i-1', autoPayload({ modeSwitch: 'fullAccessOnly' }))]),
      );
      first.env.indexTick();
      const sent = await waitFor(() => first.env.commands.length > 0, 1000);
      check(sent, 'первая страница: команда не отправлена');
      for (let step = 0; step < 4; step += 1) {
        first.env.clock(200);
        first.env.indexTick();
      }
      await wait(50);
      check(first.env.commands.length === 1, `повторных команд: ${first.env.commands.length - 1}`);
      check(
        typeof first.env.store['zcodeAgent:autoApproved:v1'] === 'string',
        `память запросов не записана: ${Object.keys(first.env.store)}`,
      );

      const second = await elsewherePage(shim, { store: first.env.store });
      second.env.reactPage().set(
        [session('sess-a', 'Отчёт'), session('sess-b', 'Соседний', pending('permission', 'i-1', 'Bash'))],
        'live',
      );
      second.env.reactPage().setTree(
        [task('sess-a', 'Отчёт'), task('sess-b', 'Соседний', { permissions: 1 })],
        AUTO_PROJECTS,
      );
      second.ctx.set(
        'sess-b',
        peekState('sess-b', [peekRecord('i-1', autoPayload({ modeSwitch: 'fullAccessOnly' }))]),
      );
      second.env.indexTick();
      await wait(120);
      check(
        second.env.commands.length === 0,
        `после перезагрузки запрос одобрен снова: ${JSON.stringify(second.env.commands)}`,
      );
    },
  ],
  [
    'автоодобрение elsewhere: уведомление снято',
    async (shim) => {
      const { env, ctx } = await elsewherePage(shim);
      env.reactPage().set(
        [session('sess-a', 'Отчёт'), session('sess-b', 'Соседний', pending('permission', 'i-1', 'Bash'))],
        'live',
      );
      env.reactPage().setTree(
        [task('sess-a', 'Отчёт'), task('sess-b', 'Соседний', { permissions: 1 })],
        AUTO_PROJECTS,
      );
      ctx.set(
        'sess-b',
        peekState('sess-b', [peekRecord('i-1', autoPayload({ modeSwitch: 'fullAccessOnly' }))]),
      );
      env.indexTick();
      const approved = await waitFor(() => env.sent.some((message) => message.m === 'approved'), 1000);
      check(approved, 'одобрение не отправлено');
      for (let step = 0; step < 4; step += 1) {
        env.clock(200);
        env.indexTick();
      }
      await wait(50);
      check(
        !notifiesOf(env).some((note) => note.tag === 'sess-b:i-1'),
        `уведомление одобренного запроса показано: ${JSON.stringify(notifiesOf(env))}`,
      );
    },
  ],
  [
    'автоодобрение elsewhere: уведомление оставлено',
    async (shim) => {
      const { env, ctx } = await elsewherePage(shim, { reply: { status: 'rejected', accepted: false } });
      env.reactPage().set(
        [session('sess-a', 'Отчёт'), session('sess-b', 'Соседний', pending('permission', 'i-1', 'Bash'))],
        'live',
      );
      env.reactPage().setTree(
        [task('sess-a', 'Отчёт'), task('sess-b', 'Соседний', { permissions: 1 })],
        AUTO_PROJECTS,
      );
      ctx.set(
        'sess-b',
        peekState('sess-b', [peekRecord('i-1', autoPayload({ modeSwitch: 'fullAccessOnly' }))]),
      );
      env.indexTick();
      const sent = await waitFor(() => env.commands.length > 0, 1000);
      check(sent, 'команда не отправлена');
      const notified = await tickUntil(env, () => notifiesOf(env).some((note) => note.tag === 'sess-b:i-1'));
      check(notified, `уведомление не оставлено: ${JSON.stringify(env.sent)}`);
      check(
        env.sent.filter((message) => message.m === 'approved').length === 0,
        'отказ команды дал сообщение approved',
      );
    },
  ],
  [
    'автоодобрение elsewhere: кандидаты из индекса',
    async (shim) => {
      const { env, ctx } = await elsewherePage(shim);
      env.reactPage().set(
        [session('sess-a', 'Отчёт'), session('sess-b', 'Соседний', pending('permission', 'i-1', 'Bash'))],
        'live',
      );
      // В дереве у задачи нет ожиданий: кандидат известен только индексу.
      env.reactPage().setTree([task('sess-a', 'Отчёт'), task('sess-b', 'Соседний')], AUTO_PROJECTS);
      ctx.set(
        'sess-b',
        peekState('sess-b', [peekRecord('i-1', autoPayload({ toolName: 'CreateWorkflow', fullAccess: false }))]),
      );
      env.indexTick();
      const sent = await waitFor(() => env.commands.length > 0, 1000);
      check(sent, `кандидат индекса не одобрен: ${JSON.stringify(env.sent)}`);
      check(env.commands[0].sessionId === 'sess-b', `сессия: ${env.commands[0].sessionId}`);
      check(
        env.commands[0].payload.answer.optionId === 'allowOnce',
        `optionId: ${JSON.stringify(env.commands[0].payload)}`,
      );
    },
  ],
  [
    'автоодобрение elsewhere: кандидаты из дерева',
    async (shim) => {
      const { env, ctx } = await elsewherePage(shim);
      env.reactPage().set([session('sess-a', 'Отчёт')], 'live');
      env.reactPage().setTree(
        [task('sess-a', 'Отчёт'), task('sess-t', 'Дерево', { permissions: 1 })],
        AUTO_PROJECTS,
      );
      ctx.set(
        'sess-t',
        peekState('sess-t', [
          peekRecord('tree-i-1', autoPayload({ toolName: 'CreateWorkflow', fullAccess: false })),
        ]),
      );
      env.indexTick();
      const sent = await waitFor(() => env.commands.length > 0, 1000);
      check(sent, `кандидат дерева не одобрен: ${JSON.stringify(env.sent)}`);
      check(env.commands[0].sessionId === 'sess-t', `сессия: ${env.commands[0].sessionId}`);
      check(
        env.commands[0].payload.interactionId === 'tree-i-1',
        `interactionId: ${JSON.stringify(env.commands[0].payload)}`,
      );
      const approvedReady = await waitFor(() => env.sent.some((message) => message.m === 'approved'), 1000);
      check(approvedReady, 'сообщение approved не отправлено');
      const approved = env.sent.filter((message) => message.m === 'approved');
      check(approved.length === 1, `сообщений approved: ${approved.length}`);
      check(
        approved[0].action === 'workflow' && approved[0].title === 'Дерево' && approved[0].project === 'Проект',
        `approved: ${JSON.stringify(approved[0])}`,
      );
      for (let step = 0; step < 3; step += 1) {
        env.clock(100);
        env.indexTick();
      }
      await wait(50);
      check(
        !notifiesOf(env).some((note) => note.sid === 'sess-t'),
        `уведомление одобренного деревом запроса показано: ${JSON.stringify(notifiesOf(env))}`,
      );
    },
  ],
  [
    'автоодобрение elsewhere: задачи без проекта',
    async (shim) => {
      const { env, ctx } = await elsewherePage(shim, {
        config: autoConfig({ fullAccess: true, confirm: true, projects: [''] }),
      });
      env.reactPage().set(
        [session('sess-a', 'Отчёт'), session('sess-b', 'Соседний', pending('permission', 'i-1', 'Bash'))],
        'live',
      );
      env.reactPage().setTree(
        [
          task('sess-a', 'Заметка', { project: null }),
          task('sess-b', 'Соседний', { project: null, permissions: 1 }),
        ],
        AUTO_PROJECTS,
      );
      ctx.set(
        'sess-b',
        peekState('sess-b', [peekRecord('i-1', autoPayload({ modeSwitch: 'fullAccessOnly' }))]),
      );
      env.indexTick();
      const sent = await waitFor(() => env.commands.length > 0, 1000);
      check(sent, `задача без проекта не одобрена: ${JSON.stringify(env.sent)}`);
      const approvedReady = await waitFor(
        () => env.sent.some((message) => message.m === 'approved'),
        1000,
      );
      check(approvedReady, `сообщение approved не отправлено: ${JSON.stringify(env.sent)}`);
      const approved = env.sent.filter((message) => message.m === 'approved');
      check(approved.length === 1, `сообщений approved: ${approved.length}`);
      check(
        approved[0].project === '',
        `проект задачи без проекта: ${JSON.stringify(approved[0])}`,
      );
    },
  ],
  [
    'автоодобрение elsewhere: очередь по одному',
    async (shim) => {
      const { env, ctx } = await elsewherePage(shim);
      env.reactPage().set(
        [
          session('sess-a', 'Отчёт'),
          session('sess-b', 'Соседний', pending('permission', 'i-b', 'Bash')),
          session('sess-c', 'Третий', pending('permission', 'i-c', 'Bash')),
        ],
        'live',
      );
      env.reactPage().setTree(
        [
          task('sess-a', 'Отчёт'),
          task('sess-b', 'Соседний', { permissions: 1 }),
          task('sess-c', 'Третий', { permissions: 1 }),
        ],
        AUTO_PROJECTS,
      );
      // Первое заглядывание ждёт снимка: второе не начинается, пока первое не освобождено.
      ctx.set('sess-b', { status: 'connecting', snapshot: null });
      ctx.set(
        'sess-c',
        peekState('sess-c', [peekRecord('i-c', autoPayload({ toolName: 'CreateWorkflow', fullAccess: false }))]),
      );
      env.indexTick();
      const first = await waitFor(() => env.peeks.length > 0, 1000);
      check(first, 'первое заглядывание не начато');
      await wait(50);
      check(env.peeks.length === 1, `заглядываний одновременно: ${env.peeks.length}`);
      check(env.peeks[0].sessionId === 'sess-b', `первый чат: ${env.peeks[0].sessionId}`);
      check(env.maxPeeks === 1, `одновременных заглядываний: ${env.maxPeeks}`);
      ctx.set(
        'sess-b',
        peekState('sess-b', [peekRecord('i-b', autoPayload({ toolName: 'CreateWorkflow', fullAccess: false }))]),
      );
      const both = await tickUntil(env, () => env.commands.length >= 2, { steps: 8 });
      check(both, `обработаны не оба кандидата: команд ${env.commands.length}`);
      check(
        env.peeks.map((peek) => peek.sessionId).join(',') === 'sess-b,sess-c',
        `порядок заглядываний: ${env.peeks.map((peek) => peek.sessionId).join(',')}`,
      );
      check(
        env.commands.map((command) => command.sessionId).join(',') === 'sess-b,sess-c',
        `порядок команд: ${env.commands.map((command) => command.sessionId).join(',')}`,
      );
      check(env.maxPeeks === 1, `заглядывания шли параллельно: ${env.maxPeeks}`);
    },
  ],
  [
    'автоодобрение elsewhere: заглядывание таймаут',
    async (shim) => {
      const { env, ctx } = await elsewherePage(shim);
      env.reactPage().set(
        [session('sess-a', 'Отчёт'), session('sess-b', 'Соседний', pending('permission', 'i-1', 'Bash'))],
        'live',
      );
      env.reactPage().setTree(
        [task('sess-a', 'Отчёт'), task('sess-b', 'Соседний', { permissions: 1 })],
        AUTO_PROJECTS,
      );
      ctx.set('sess-b', { status: 'connecting', snapshot: null });
      env.indexTick();
      const peeked = await waitFor(() => env.peeks.length === 1, 1000);
      check(peeked, 'заглядывание не начато');
      const released = await waitFor(() => env.peeks[0].released === true, 6500);
      check(released, 'заглядывание не освобождено по таймауту');
      check(env.commands.length === 0, `команда после таймаута: ${JSON.stringify(env.commands)}`);
    },
  ],
  [
    'автоодобрение elsewhere: чужая сессия в снимке',
    async (shim) => {
      const { env, ctx } = await elsewherePage(shim);
      env.reactPage().set(
        [session('sess-a', 'Отчёт'), session('sess-b', 'Соседний', pending('permission', 'i-1', 'Bash'))],
        'live',
      );
      env.reactPage().setTree(
        [task('sess-a', 'Отчёт'), task('sess-b', 'Соседний', { permissions: 1 })],
        AUTO_PROJECTS,
      );
      ctx.set(
        'sess-b',
        peekState('sess-other', [peekRecord('i-other', autoPayload({ modeSwitch: 'fullAccessOnly' }))]),
      );
      env.indexTick();
      const peeked = await waitFor(() => env.peeks.length === 1, 1000);
      check(peeked, 'заглядывание не начато');
      const released = await waitFor(() => env.peeks[0].released === true, 6500);
      check(released, 'заглядывание в чужую сессию не освобождено');
      check(env.commands.length === 0, `команда по чужому снимку: ${JSON.stringify(env.commands)}`);
    },
  ],
  [
    'автоодобрение elsewhere: не больше двух заглядываний в минуту',
    async (shim) => {
      // Отказ команды не помечает запрос обработанным: кандидат возвращается с новым interactionId, но
      // заглядываний на сессию не больше двух в минуту.
      const { env, ctx } = await elsewherePage(shim, { reply: { status: 'rejected', accepted: false } });
      for (let attempt = 1; attempt <= 4; attempt += 1) {
        env.reactPage().set(
          [
            session('sess-a', 'Отчёт'),
            session('sess-b', 'Соседний', pending('permission', `i-${attempt}`, 'Bash')),
          ],
          'live',
        );
        env.reactPage().setTree(
          [task('sess-a', 'Отчёт'), task('sess-b', 'Соседний', { permissions: 1 })],
          AUTO_PROJECTS,
        );
        ctx.set(
          'sess-b',
          peekState('sess-b', [
            peekRecord(`i-${attempt}`, autoPayload({ modeSwitch: 'fullAccessOnly' })),
          ]),
        );
        env.indexTick();
        await wait(60);
        env.clock(100);
      }
      check(env.peeks.length === 2, `заглядываний за минуту: ${env.peeks.length}`);
      check(env.commands.length === 2, `команд за минуту: ${env.commands.length}`);
    },
  ],
  [
    'автоодобрение elsewhere: контекст исчез по дороге',
    async (shim) => {
      const { env, ctx } = await elsewherePage(shim);
      env.reactPage().set(
        [session('sess-a', 'Отчёт'), session('sess-b', 'Соседний', pending('permission', 'i-1', 'Bash'))],
        'live',
      );
      env.reactPage().setTree(
        [task('sess-a', 'Отчёт'), task('sess-b', 'Соседний', { permissions: 1 })],
        AUTO_PROJECTS,
      );
      ctx.set('sess-b', { status: 'connecting', snapshot: null });
      env.indexTick();
      const peeked = await waitFor(() => env.peeks.length === 1, 1000);
      check(peeked, 'заглядывание не начато');
      env.pane(null);
      env.indexTick();
      await wait(80);
      check(env.commands.length === 0, `команда после потери контекста: ${JSON.stringify(env.commands)}`);
      check(env.peeks[0].released === true, 'заглядывание не освобождено при потере контекста');
    },
  ],
  // Проект открытого чата неизвестен (черновик или задачи нет в дереве): заглядывание в слой не тратится,
  // запрос сразу уходит пути с заставкой.
  [
    'автоодобрение заставка: неизвестный проект открытого чата без заглядывания',
    async (shim) => {
      for (const mode of ['draft', 'chat']) {
        const { env, ctx } = await elsewherePage(shim, {
          config: approvalConfig({ fullAccess: false, confirm: false, workflow: true }),
        });
        env.pane(mode === 'draft' ? 'draft' : 'sess-a');
        ctx.attach();
        env.reactPage().set(
          [session('sess-b', 'Соседний', pending('permission', 'i-1', 'CreateWorkflow'))],
          'live',
        );
        env.reactPage().setTree(
          [task('sess-b', 'Соседний', { permissions: 1 })],
          AUTO_PROJECTS,
        );
        ctx.set('sess-b', { status: 'connecting', snapshot: null });
        env.indexTick();
        await waitApprovingOn(env);
        check(env.peeks.length === 0, `${mode}: заглядываний в слой: ${env.peeks.length}`);
      }
    },
  ],
  // Автоодобрение с заставкой (пункт 7.47): список, возврат на прежний экран и предохранители.
  [
    'автоодобрение заставка: успех и возврат к списку',
    async (shim) => {
      const env = await approvalListPage(shim, {
        config: approvalConfig({ fullAccess: false, confirm: false, workflow: true }),
      });
      armListTarget(env, { toolName: 'CreateWorkflow' });
      const started = await waitApprovingOn(env);
      check(
        started[0].title === 'Соседний' && started[0].project === 'Проект',
        `первое сообщение заставки: ${JSON.stringify(started[0])}`,
      );

      // Запрос открывает чат через список: строка, затем страница с панелью цели.
      env.openStep();
      check(
        env.clicked.some((row) => row.title === 'Соседний'),
        `строка цели не нажата: ${env.clicks}`,
      );
      const [home] = env.showPage('chat', ['.lucide-arrow-left']);
      env.pane('sess-b');
      const card = env.permissionCard({ requestId: 'i-1', kind: 'CreateWorkflow', fullAccess: false });
      env.mutate();
      await settleApproving(env);

      const options = env.responses.map((response) => response.optionId);
      check(JSON.stringify(options) === '["allowOnce"]', `ответы: ${JSON.stringify(options)}`);
      check(card.optionClicks === 1, `нажатий «Разрешить»: ${card.optionClicks}`);
      const messages = approvingOf(env);
      check(
        messages.some((message) => message.on === 1 && message.action === 'workflow'),
        `действие заставки не уточнено: ${JSON.stringify(messages)}`,
      );
      const switched = await waitFor(() => home.clicks === 1, 1000);
      check(switched, `возврат к списку не нажал «домой»: ${home.clicks}`);

      env.showPage('home');
      env.pane(null);
      env.mutate();
      await settleApproving(env);
      const last = approvingOf(env).at(-1);
      check(last && last.on === 0, `заставка не снята: ${JSON.stringify(approvingOf(env))}`);
      check(env.diags().includes('back_home'), `возврат без back_home: ${env.diags()}`);
      const diags = autoDiags(env);
      check(
        diags.filter((message) => message.kind === 'workflow').length === 1 &&
          diags.some((message) => message.kind === 'workflow' && message.elsewhere === 1),
        `diag автоодобрения: ${JSON.stringify(diags)}`,
      );
      const switches = switchDiags(env);
      check(
        switches.length === 2 && switches[0].on === 1 && switches[1].on === 0,
        `diag заставки: ${JSON.stringify(switches)}`,
      );
    },
  ],
  [
    'автоодобрение заставка: чат не открылся',
    async (shim) => {
      const env = await approvalListPage(shim);
      armListTarget(env);
      await waitApprovingOn(env);
      const during = notifiesOf(env).length;
      check(during === 0, `уведомление цели показано во время заставки: ${JSON.stringify(notifiesOf(env))}`);

      // Запрос открыт в ручном ожидании строки: страница не меняется — за 10 секунд чат не открылся.
      env.clock(10_001);
      env.indexTick();
      await wait(80);
      const last = approvingOf(env).at(-1);
      check(last && last.on === 0, `заставка не снята по таймауту чата: ${JSON.stringify(approvingOf(env))}`);
      check(env.clicked.length === 0, `строка нажата после таймаута: ${env.clicks}`);

      env.clock(1_000);
      env.indexTick();
      const notified = await waitFor(() => notifiesOf(env).length > during, 1000);
      check(notified, `уведомление не оставлено после неудачи: ${JSON.stringify(env.sent)}`);
    },
  ],
  [
    'автоодобрение заставка: один повтор после неудачи',
    async (shim) => {
      const env = await approvalListPage(shim);
      armListTarget(env);
      await waitApprovingOn(env);

      // Первая неудача: чат не открылся за 10 секунд.
      env.clock(10_001);
      env.indexTick();
      await wait(80);
      check(
        approvingOf(env).at(-1)?.on === 0,
        `заставка не снята после первой неудачи: ${JSON.stringify(approvingOf(env))}`,
      );

      // Один повтор разрешён: заставка показывается второй раз.
      env.indexTick();
      await wait(80);
      const starts = () => approvingOf(env).filter((message) => message.on === 1).length;
      check(starts() === 2, `повтор заставки не запущен: ${starts()}`);

      // Вторая неудача повторов не оставляет.
      env.clock(10_001);
      env.indexTick();
      await wait(80);
      check(
        approvingOf(env).at(-1)?.on === 0,
        `заставка не снята после второй неудачи: ${JSON.stringify(approvingOf(env))}`,
      );
      env.indexTick();
      await wait(80);
      check(starts() === 2, `третья попытка заставки: ${starts()}`);
    },
  ],
  [
    'автоодобрение заставка: карточка не появилась',
    async (shim) => {
      const { env } = await approvalChatPage(shim, {
        config: approvalConfig({ fullAccess: false, confirm: false, workflow: true }),
      });
      armChatTarget(env, { toolName: 'CreateWorkflow' });
      await waitApprovingOn(env);
      const opened = await waitFor(() => paneOf(env) === 'sess-b', 1000);
      check(opened, `чат цели не открыт: панель ${paneOf(env)}`);

      env.clock(15_001);
      env.indexTick();
      await wait(80);
      const last = approvingOf(env).at(-1);
      check(last && last.on === 0, `заставка не снята по общему сроку: ${JSON.stringify(approvingOf(env))}`);
      check(env.responses.length === 0, `ответ без карточки: ${JSON.stringify(env.responses)}`);

      env.clock(1_000);
      env.indexTick();
      // Чат цели открыт, поэтому синтетическое уведомление индекса молчит: «как раньше» здесь — уведомление
      // самой страницы, и после снятия заставки оно больше не подавляется.
      const before = notifiesOf(env).length;
      new env.window.Notification('Требуется ваше подтверждение', {
        body: 'Задача: Соседний',
        tag: 'sess-b:i-1',
      });
      const notified = await waitFor(() => notifiesOf(env).length > before, 1000);
      check(notified, `уведомление страницы подавлено после таймаута: ${JSON.stringify(env.sent)}`);
    },
  ],
  [
    'автоодобрение заставка: окно подтверждения остаётся пользователю',
    async (shim) => {
      const env = await approvalListPage(shim, {
        config: approvalConfig({ fullAccess: true, confirm: false }),
      });
      armListTarget(env);
      await waitApprovingOn(env);
      env.openStep();
      const [home] = env.showPage('chat', ['.lucide-arrow-left']);
      env.pane('sess-b');
      const card = env.permissionCard({ requestId: 'i-1', kind: 'Bash', modeSwitch: 'fullAccessOnly' });
      env.mutate();
      await settleApproving(env);

      check(card.allowClicks === 1, `полный доступ не выбран: ${card.allowClicks}`);
      check(env.card === card && card.dialog && card.dialog.open, 'окно подтверждения не осталось на экране');
      check(env.responses.length === 0, `запрос подтверждён без переключателя: ${JSON.stringify(env.responses)}`);
      check(paneOf(env) === 'sess-b', `шим ушёл из чата: панель ${paneOf(env)}`);
      check(home.clicks === 0 && !env.diags().includes('back_home'), 'шим вернулся к прежнему экрану');
      check(autoDiags(env).length === 0, `diag одобрения без ответа: ${JSON.stringify(autoDiags(env))}`);
      const last = approvingOf(env).at(-1);
      check(last && last.on === 0, `заставка не снята: ${JSON.stringify(approvingOf(env))}`);
    },
  ],
  [
    'автоодобрение заставка: выбор режима не считается одобрением',
    async (shim) => {
      const env = await approvalListPage(shim, {
        config: approvalConfig({ fullAccess: true, confirm: true }),
      });
      armListTarget(env);
      await waitApprovingOn(env);
      env.openStep();
      env.showPage('chat', ['.lucide-arrow-left']);
      env.pane('sess-b');
      const card = env.permissionCard({
        requestId: 'i-1',
        kind: 'Bash',
        modeSwitch: 'choose',
        picker: true,
        mode: 'guarded',
      });
      env.mutate();
      // Один шаг: шим только выбрал режим стрелкой, опция полного доступа ещё не нажата.
      env.clock(100);
      env.indexTick();
      await wait(40);
      check(card.pickerMode === 'yolo', `режим не выбран: ${card.pickerMode}`);
      check(card.allowClicks === 0, `опция полного доступа нажата раньше времени: ${card.allowClicks}`);

      card.close();
      env.clock(100);
      env.indexTick();
      await wait(40);
      check(
        approvingOf(env).at(-1)?.on === 1,
        `заставка снята как успешная без ответа: ${JSON.stringify(approvingOf(env))}`,
      );
      check(autoDiags(env).length === 0, `diag одобрения без ответа: ${JSON.stringify(autoDiags(env))}`);

      env.clock(15_001);
      env.indexTick();
      await wait(80);
      check(approvingOf(env).at(-1)?.on === 0, 'заставка не снята по общему сроку');
      check(autoDiags(env).length === 0, `diag после неудачи: ${JSON.stringify(autoDiags(env))}`);
    },
  ],
  [
    'автоодобрение заставка: возврат в чат',
    async (shim) => {
      const { env } = await approvalChatPage(shim, {
        config: approvalConfig({ fullAccess: false, confirm: false, workflow: true }),
      });
      armChatTarget(env, { toolName: 'CreateWorkflow' });
      await waitApprovingOn(env);
      const opened = await waitFor(() => paneOf(env) === 'sess-b', 1000);
      check(opened, `чат цели не открыт: панель ${paneOf(env)}`);

      env.permissionCard({ requestId: 'i-1', kind: 'CreateWorkflow', fullAccess: false });
      env.mutate();
      await settleApproving(env);
      const returned = await waitFor(() => paneOf(env) === 'sess-a', 1200);
      check(returned, `шим не вернулся в прежний чат: панель ${paneOf(env)}`);
      await settleApproving(env);

      const options = env.responses.map((response) => response.optionId);
      check(JSON.stringify(options) === '["allowOnce"]', `ответы: ${JSON.stringify(options)}`);
      check(!env.diags().includes('back_home'), `возврат в чат пошёл через список: ${env.diags()}`);
      const last = approvingOf(env).at(-1);
      check(last && last.on === 0, `заставка не снята после возврата: ${JSON.stringify(approvingOf(env))}`);
    },
  ],
  [
    'автоодобрение заставка: возврат в черновик',
    async (shim) => {
      const { env, fibers } = await approvalChatPage(shim, {
        pane: 'draft',
        openTask: false,
        newTask: 'ok',
        config: approvalConfig({ fullAccess: false, confirm: false, workflow: true }),
      });
      armChatTarget(env, { openTask: false, toolName: 'CreateWorkflow' });
      await waitApprovingOn(env);
      const opened = await waitFor(() => paneOf(env) === 'sess-b', 1000);
      check(opened, `чат цели не открыт: панель ${paneOf(env)}`);

      env.permissionCard({ requestId: 'i-1', kind: 'CreateWorkflow', fullAccess: false });
      env.mutate();
      await settleApproving(env);
      const returned = await waitFor(() => paneOf(env) === 'draft', 1200);
      check(returned, `шим не вернулся в черновик: панель ${paneOf(env)}`);
      await settleApproving(env);

      check(fibers.created.length === 1, `обращений onCreateTask: ${fibers.created.length}`);
      check(!env.diags().includes('back_home'), `возврат в черновик пошёл через список: ${env.diags()}`);
      const last = approvingOf(env).at(-1);
      check(last && last.on === 0, `заставка не снята после возврата: ${JSON.stringify(approvingOf(env))}`);
    },
  ],
  [
    'автоодобрение заставка: выключение переключателя прерывает',
    async (shim) => {
      const env = await approvalListPage(shim);
      armListTarget(env);
      await waitApprovingOn(env);

      env.window.ZcodeShim.configure({
        autoApprove: {
          fullAccess: false,
          confirm: false,
          workflow: false,
          subagents: false,
          projects: [],
        },
      });
      env.indexTick();
      await wait(80);
      const last = approvingOf(env).at(-1);
      check(last && last.on === 0, `заставка не снята при выключении: ${JSON.stringify(approvingOf(env))}`);
      env.openStep();
      check(env.clicked.length === 0, `прерванная последовательность нажала строку: ${env.clicks}`);
    },
  ],
  [
    'автоодобрение заставка: уведомление цели подавлено',
    async (shim) => {
      const env = await approvalListPage(shim, {
        config: approvalConfig({ fullAccess: false, confirm: false, workflow: true }),
      });
      armListTarget(env, { toolName: 'CreateWorkflow' });
      await waitApprovingOn(env);
      const before = notifiesOf(env).length;
      check(before === 0, `уведомление цели показано до проверки: ${JSON.stringify(notifiesOf(env))}`);

      new env.window.Notification('Требуется ваше подтверждение', {
        body: 'Задача: Соседний',
        tag: 'sess-b:i-1',
      });
      check(
        notifiesOf(env).length === before,
        `уведомление цели не подавлено заставкой: ${JSON.stringify(notifiesOf(env))}`,
      );
    },
  ],
  // Задача без проекта («Задачи») в пути с заставкой: проект берётся из дерева, пустая строка — в сообщении.
  [
    'автоодобрение заставка: задачи без проекта',
    async (shim) => {
      const env = await approvalListPage(shim, {
        config: approvalConfig({ fullAccess: false, confirm: false, workflow: true, projects: [''] }),
      });
      env.reactPage().set(
        [session('sess-b', 'Соседний', pending('permission', 'i-1', 'CreateWorkflow'))],
        'live',
      );
      env.reactPage().setTree(
        [task('sess-b', 'Соседний', { project: null, permissions: 1 })],
        AUTO_PROJECTS,
      );
      env.indexTick();
      const started = await waitApprovingOn(env);
      check(started[0].project === '', `проект заставки: ${JSON.stringify(started[0])}`);

      env.openStep();
      env.showPage('chat', ['.lucide-arrow-left']);
      env.pane('sess-b');
      const card = env.permissionCard({ requestId: 'i-1', kind: 'CreateWorkflow', fullAccess: false });
      env.mutate();
      await settleApproving(env);
      check(card.optionClicks === 1, `нажатий «Разрешить»: ${card.optionClicks}`);
      const diags = autoDiags(env);
      check(
        diags.length === 1 && diags[0].kind === 'workflow' && diags[0].elsewhere === 1,
        `diag: ${JSON.stringify(diags)}`,
      );
      check(approvingOf(env).at(-1)?.on === 0, `заставка не снята: ${JSON.stringify(approvingOf(env))}`);
    },
  ],
  // Чат проекта вне списка не открывается путём с заставкой.
  [
    'автоодобрение заставка: проект вне списка',
    async (shim) => {
      const setup = async (config) => {
        const env = await approvalListPage(shim, { config });
        env.reactPage().set(
          [session('sess-b', 'Соседний', pending('permission', 'i-1', 'Bash'))],
          'live',
        );
        env.reactPage().setTree(
          [task('sess-b', 'Соседний', { project: 'site', permissions: 1 })],
          [PROJECT, { id: 'site', hostId: 'local', name: 'Сайт' }],
        );
        return env;
      };
      const outside = await setup(approvalConfig({ fullAccess: true, confirm: true }));
      outside.indexTick();
      await wait(120);
      check(approvingOf(outside).length === 0, `заставка для чужого проекта: ${JSON.stringify(approvingOf(outside))}`);
      check(outside.clicked.length === 0, `чат чужого проекта открыт: ${outside.clicks}`);

      const inside = await setup(
        approvalConfig({ fullAccess: true, confirm: true, projects: ['local::site'] }),
      );
      inside.indexTick();
      await waitApprovingOn(inside);
    },
  ],
  // Минимальный open({draft:1}) для возврата заставки (R-031, сценарии 7–11 и 14).
  [
    'автоодобрение: черновик запрос на странице чата',
    async (shim) => {
      const env = makeEnv(shim, 'ready', { manualOpen: true, manualDirect: true });
      const tasks = [task('sess-a', 'Отчёт')];
      env.reactPage().set([session('sess-a', 'Отчёт')], 'live');
      env.reactPage().setTree(tasks, AUTO_PROJECTS);
      env.showPage('chat', ['.lucide-arrow-left']);
      env.pane('sess-a');
      const fibers = fiberShell(env, {
        tasks,
        projects: AUTO_PROJECTS,
        workspace: { path: '/ws/proj-main', identity: '' },
      });
      env.draft('текст черновика');
      const draftWrites = env.storeWrites.filter((key) => key === DRAFT_PROJECT_KEY).length;
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await waitStrings(env);
      await wait(200);

      env.window.ZcodeShim.open({ draft: 1 });
      env.directStep();
      env.mutate();
      await wait(220);

      check(paneOf(env) === 'draft', `панель не стала черновиком: ${paneOf(env)}`);
      check(fibers.created.length === 1, `обращений onCreateTask: ${fibers.created.length}`);
      check(env.diags().includes('open_direct'), `нет прямого пути: ${env.diags()}`);
      check(
        !env.diags().includes('back_home') && !env.diags().includes('open_found'),
        `прямой путь ушёл через список: ${env.diags()}`,
      );
      const last = chatsOf(env).at(-1);
      check(last && last.open === 1 && last.id === null, `сообщение страницы: ${JSON.stringify(last)}`);
      const stored = JSON.parse(env.store[DRAFT_PROJECT_KEY] || 'null');
      check(
        stored && stored.scopes && stored.scopes.__draft__ && stored.scopes.__draft__.text === 'текст черновика',
        `текст черновика потерян: ${env.store[DRAFT_PROJECT_KEY]}`,
      );
      // Проверка не вакуумная: шим не должен писать в ключ черновика вендора. Если он начнёт это делать,
      // счётчик записей изменится, даже когда итоговый текст случайно совпадёт.
      check(
        env.storeWrites.filter((key) => key === DRAFT_PROJECT_KEY).length === draftWrites,
        `шим писал в хранилище черновика: ${env.storeWrites.filter((key) => key === DRAFT_PROJECT_KEY).length - draftWrites}`,
      );
    },
  ],
  [
    'автоодобрение: черновик запрос при тихом отказе ведёт через список',
    async (shim) => {
      const { env, fibers, home } = await approvalChatPage(shim, { newTask: 'quiet' });
      env.window.ZcodeShim.open({ draft: 1 });
      // Окно слежения черновика — 30 шагов по 300 мс: тихий отказ вендора ведёт запасным путём.
      for (let step = 0; step < 30; step += 1) env.directStep();

      env.openStep();
      check(home.clicks === 1, `запасный путь не нажал «домой»: ${home.clicks}`);
      env.showPage('home');
      const button = env.taskNewButton();
      env.openStep();
      await wait(220);

      check(fibers.created.length === 1, `обращений onCreateTask: ${fibers.created.length}`);
      check(button.clicks === 1, `кнопка «Новый чат» не нажата: ${button.clicks}`);
      check(paneOf(env) === 'draft', `панель не стала черновиком: ${paneOf(env)}`);
      check(env.diags().includes('open_direct'), `нет прямого пути: ${env.diags()}`);
      check(env.diags().includes('back_home'), `нет возврата к списку: ${env.diags()}`);
    },
  ],
  [
    'автоодобрение: черновик запрос на черновике даёт open_same',
    async (shim) => {
      const { env, fibers } = await approvalChatPage(shim, { pane: 'draft', openTask: false });
      env.window.ZcodeShim.open({ draft: 1 });
      env.directStep();
      env.mutate();
      await wait(220);

      check(env.diags().includes('open_same'), `нет open_same: ${env.diags()}`);
      check(fibers.created.length === 0, `черновик открыт повторно: ${fibers.created.length}`);
      check(paneOf(env) === 'draft', `страница изменилась: панель ${paneOf(env)}`);
      check(!env.diags().includes('back_home'), `лишний возврат к списку: ${env.diags()}`);
    },
  ],
  [
    'автоодобрение: черновик запрос на списке нажимает новый чат',
    async (shim) => {
      const env = makeEnv(shim, 'ready', { manualOpen: true });
      env.showPage('home');
      env.pane(null);
      const button = env.taskNewButton();
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await waitStrings(env);

      env.window.ZcodeShim.open({ draft: 1 });
      env.openStep();
      await wait(220);

      check(button.clicks === 1, `кнопка «Новый чат» не нажата: ${button.clicks}`);
      check(paneOf(env) === 'draft', `панель не стала черновиком: ${paneOf(env)}`);
      check(!env.diags().includes('back_home'), `на списке нажата «домой»: ${env.diags()}`);
    },
  ],
  [
    'автоодобрение: черновик запрос отменяется действием пользователя',
    async (shim) => {
      const { env, fibers } = await approvalChatPage(shim, { newTask: 'ok' });
      env.window.ZcodeShim.open({ draft: 1 });
      env.fire('pointerdown');
      check(env.diags().includes('open_cancelled'), `запрос не отменён: ${env.diags()}`);

      for (let step = 0; step < 10; step += 1) env.directStep();
      for (let step = 0; step < 2; step += 1) env.openStep();
      env.mutate();
      await wait(220);

      check(env.diags().includes('open_direct'), `нет прямого пути: ${env.diags()}`);
      check(fibers.created.length === 1, `обращений onCreateTask: ${fibers.created.length}`);
      check(
        !env.diags().includes('back_home') && !env.diags().includes('open_found'),
        `после отмены запущен запасный путь: ${env.diags()}`,
      );
      check(paneOf(env) === 'draft', `панель не стала черновиком: ${paneOf(env)}`);
    },
  ],
  [
    'автоодобрение: черновик запрос отменяет восстановление при запуске',
    async (shim) => {
      const store = {
        [OPEN_KEY]: JSON.stringify({ key: '/ws/proj-main:sess-a', title: 'Отчёт', session: 'sess-a' }),
      };
      const env = makeEnv(shim, 'ready', { manualOpen: true, manualDirect: true, store });
      const tasks = [task('sess-a', 'Отчёт')];
      env.reactPage().set([session('sess-a', 'Отчёт')], 'live');
      env.reactPage().setTree(tasks, AUTO_PROJECTS);
      env.showPage('chat', ['.lucide-arrow-left']);
      env.pane('sess-a');
      const fibers = fiberShell(env, {
        tasks,
        projects: AUTO_PROJECTS,
        workspace: { path: '/ws/proj-main', identity: '' },
      });
      env.window.ZcodeShim.configure({ bypass: false, reopen: true });
      await waitStrings(env);

      env.window.ZcodeShim.open({ draft: 1 });
      check(env.diags().includes('restore_cancelled'), `восстановление не отменено: ${env.diags()}`);
      env.directStep();
      env.mutate();
      await wait(220);

      check(env.diags().includes('open_direct'), `нет прямого пути: ${env.diags()}`);
      check(fibers.created.length === 1, `обращений onCreateTask: ${fibers.created.length}`);
      check(paneOf(env) === 'draft', `панель не стала черновиком: ${paneOf(env)}`);
    },
  ],
  // Заголовок ввода новой локали без таблицы страницы: списки из ресурсов приложения знают его, как русский.
  [
    'заголовок ввода локали 4.2.0 без таблицы страницы',
    async (shim) => {
      const env = makeEnv(shim);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      env.pane('sess-a');
      const titles = ['Se necesita tu respuesta', 'Sua confirmação é necessária', 'Yanıtınız gerekiyor'];
      // Вопрос узнаётся без таблицы страницы: сессия панели даёт признак открытого чата. Незнакомый заголовок
      // вопросом не считается — сессии у него нет.
      for (const title of titles) {
        const message = notify(env, title, { body: 'Вопрос' });
        check(!message.id, `без таблицы страницы у заголовка «${title}» есть id: ${JSON.stringify(message)}`);
        check(
          message.open === 1,
          `заголовок «${title}» не признан вопросом без таблицы: ${JSON.stringify(message)}`,
        );
      }
      const unknown = notify(env, 'Неизвестный заголовок', { body: 'Вопрос' });
      check(unknown.open === 0, `незнакомый заголовок признан вопросом: ${JSON.stringify(unknown)}`);
    },
  ],
  // Таблиц шима нет: уведомление уходит без типа, названия и чата, тихо; таблица страницы возвращает всё.
  [
    'без таблиц шима запасной путь молчит',
    async (shim) => {
      const env = makeEnv(shim, undefined, { noTables: true });
      env.add('Отчёт', true);
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      const done = notify(env, 'Задача завершена', { body: 'Задача: Отчёт' });
      check(!done.id, `без таблиц шима уведомлению приписан id: ${JSON.stringify(done)}`);
      check(
        !done.task && done.open === 0,
        `без таблиц шима название или чат всё равно узнаны: ${JSON.stringify(done)}`,
      );
      const loaded = makeEnv(shim, 'ready', { noTables: true });
      loaded.add('Отчёт', true);
      loaded.window.ZcodeShim.configure({ bypass: false, reopen: false });
      await waitFor(() => loaded.diags().includes('strings_ready'), LOAD_TIMEOUT_MS);
      const withTable = notify(loaded, 'Задача завершена', { body: 'Задача: Отчёт' });
      check(
        withTable.id === 'notification.completed' && withTable.task === 'Отчёт' && withTable.open === 0,
        `без таблиц шима, но с таблицей страницы: ${JSON.stringify(withTable)}`,
      );
    },
  ],
  // В таблицах шима строки чужого типа отсеиваются: числовой и пустой элементы не ломают запасной путь.
  [
    'строки чужого типа в таблицах шима отсеиваются',
    async (shim) => {
      const env = makeEnv(shim, undefined, {
        tables: { input: [null, 7, 'Требуется ваш ответ'], prefixes: ['Задача: ', '', false] },
      });
      env.add('Альфа', true, true);
      env.pane('sess-a');
      env.window.ZcodeShim.configure({ bypass: false, reopen: false });
      const done = notify(env, 'Задача завершена', { body: 'Задача: Отчёт' });
      check(done.task === 'Отчёт', `название не из строкового префикса: ${JSON.stringify(done)}`);
      const input = notify(env, 'Требуется ваш ответ', { body: 'Вопрос' });
      check(input.open === 1, `открытый чат с отметкой не распознан: ${JSON.stringify(input)}`);
    },
  ],
  // --- S-047: порядок страницы, сообщение order и pin. ---
  [
    'S-047 порядок страницы: закреплённые, проекты по position, разделы',
    async (shim) => {
      const projects = [
        { id: 'pinned', hostId: 'local', name: 'Закреплённый проект', pinned: true, position: 5 },
        { id: 'a', hostId: 'local', name: 'A', position: 2 },
        { id: 'b', hostId: 'local', name: 'B', position: 1 },
      ];
      const tasks = [
        task('t-pinned', 'Закреплённая', { project: 'a', pinned: true, createdAt: 10 }),
        task('t-a', 'A', { project: 'a', createdAt: 20 }),
        task('t-b', 'B', { project: 'b', createdAt: 30 }),
        task('t-p', 'P', { project: 'pinned', createdAt: 40 }),
        task('t-c', 'C', { project: null, createdAt: 50 }),
      ];
      const env = await indexPage(shim, 'ready', { tree: tasks, projects });
      watchTasks(env, tasks);
      env.indexTick();
      check(
        JSON.stringify(pageOrderOf(env)) === JSON.stringify(['t-pinned', 't-p', 't-b', 't-a', 't-c']),
        `порядок страницы: ${JSON.stringify(ordersOf(env))}`,
      );
      const items = (ordersOf(env).at(-1) || { items: [] }).items;
      check(items.find((item) => item.id === 't-pinned')?.pin === 1, `pin закреплённой задачи: ${JSON.stringify(items)}`);
      check(
        items.filter((item) => item.pin !== undefined).length === 1,
        `pin только у закреплённой задачи: ${JSON.stringify(items)}`,
      );
    },
  ],
  [
    'S-047 компаратор: активные раньше по createdAt, прочие по lastActivityAt и updatedAt',
    async (shim) => {
      const projects = [{ id: 'p', hostId: 'local', name: 'P', position: 1 }];
      const tasks = [
        task('t-run-old', 'Активный старый', { project: 'p', phase: 'running', createdAt: 100 }),
        task('t-run-new', 'Активный новый', { project: 'p', phase: 'running', createdAt: 200 }),
        task('t-bg', 'Фоновый', { project: 'p', background: true, createdAt: 50 }),
        task('t-up500', 'Обновлён 500', { project: 'p', updatedAt: 500, createdAt: 1 }),
        task('t-up900', 'Активность 900', { project: 'p', updatedAt: 100, at: 900, createdAt: 1 }),
        task('t-new', 'Создан позже', { project: 'p', updatedAt: 900, createdAt: 20 }),
        task('t-old', 'Создан раньше', { project: 'p', updatedAt: 900, createdAt: 10 }),
        task('t-x', 'Икс', { project: 'p', updatedAt: 900, createdAt: 10 }),
        task('t-y', 'Игрек', { project: 'p', updatedAt: 900, createdAt: 10 }),
      ];
      const env = await indexPage(shim, 'ready', { tree: tasks, projects });
      watchTasks(env, tasks);
      env.indexTick();
      check(
        JSON.stringify(pageOrderOf(env)) ===
          JSON.stringify(['t-run-new', 't-run-old', 't-bg', 't-new', 't-y', 't-x', 't-old', 't-up900', 't-up500']),
        `порядок компаратора: ${JSON.stringify(ordersOf(env))}`,
      );
    },
  ],
  [
    'S-047 порядок разделов projects/conversations читается из localStorage',
    async (shim) => {
      const key = 'zcode-sidebar-purpose-section-preferences';
      const projects = [{ id: 'p', hostId: 'local', name: 'P', position: 1 }];
      const tasks = [
        task('t-p', 'Проектная', { project: 'p' }),
        task('t-c', 'Свободная', { project: null }),
      ];
      const conversationsFirst = await indexPage(shim, 'ready', {
        store: { [key]: JSON.stringify({ sectionOrder: ['conversations', 'projects'] }) },
        tree: tasks,
        projects,
      });
      watchTasks(conversationsFirst, tasks);
      conversationsFirst.indexTick();
      check(
        JSON.stringify(pageOrderOf(conversationsFirst)) === JSON.stringify(['t-c', 't-p']),
        `разделы conversations/projects: ${JSON.stringify(ordersOf(conversationsFirst))}`,
      );
      // Битая запись — порядок по умолчанию: projects раньше conversations.
      const fallback = await indexPage(shim, 'ready', {
        store: { [key]: '{не JSON' },
        tree: tasks,
        projects,
      });
      watchTasks(fallback, tasks);
      fallback.indexTick();
      check(
        JSON.stringify(pageOrderOf(fallback)) === JSON.stringify(['t-p', 't-c']),
        `разделы по умолчанию: ${JSON.stringify(ordersOf(fallback))}`,
      );
    },
  ],
  [
    'S-047 status упорядочен по рангу страницы и несёт pin',
    async (shim) => {
      const projects = [
        { id: 'a', hostId: 'local', name: 'A', position: 1 },
        { id: 'b', hostId: 'local', name: 'B', position: 2 },
      ];
      const env = await indexPage(shim, 'ready', {
        tree: [
          task('t-run', 'Работа', { project: 'a', phase: 'running' }),
          task('t-err', 'Ошибка', { project: 'b', phase: 'error' }),
          task('t-pin', 'Закреплённая', { project: 'b', pinned: true, permissions: 1 }),
        ],
        projects,
      });
      check(
        statusesOf(env).join() === 'permission:Закреплённая;running:Работа;error:Ошибка',
        `порядок status: ${JSON.stringify(statusesOf(env))}`,
      );
      const items = statusItemsOf(env);
      check(
        JSON.stringify(items.map((item) => item.pin ?? 0)) === JSON.stringify([1, 0, 0]),
        `pin в status: ${JSON.stringify(items)}`,
      );
    },
  ],
  [
    'S-047 order уходит для списка слежения, повторяется только при смене',
    async (shim) => {
      const projects = [
        { id: 'a', hostId: 'local', name: 'A', position: 1 },
        { id: 'b', hostId: 'local', name: 'B', position: 2 },
      ];
      const tasks = [
        task('t-a', 'A', { project: 'a' }),
        task('t-b', 'B', { project: 'b' }),
        task('t-c', 'Не следим', { project: 'a' }),
      ];
      const env = await indexPage(shim, 'ready', { tree: tasks, projects });
      // Первый шаг опроса мог уйти с пустым списком слежения: дальше считаем только сообщения после него.
      const initial = ordersOf(env).length;
      env.window.ZcodeShim.watchChats([
        { id: 't-a', title: 'A' },
        { id: 't-missing', title: 'Нет в дереве' },
        { key: '/ws:t-b', title: 'B' },
      ]);
      env.indexTick();
      check(ordersOf(env).length === initial + 1, `сообщений order: ${JSON.stringify(ordersOf(env))}`);
      check(
        JSON.stringify(pageOrderOf(env)) === JSON.stringify(['t-a', 't-b']),
        `состав order: ${JSON.stringify(ordersOf(env))}`,
      );
      for (let step = 0; step < 3; step += 1) env.indexTick();
      check(ordersOf(env).length === initial + 1, `повтор без изменений: ${JSON.stringify(ordersOf(env))}`);
      // Сменился порядок страницы — ушло новое сообщение.
      env.reactPage().setTree(tasks, [
        { id: 'a', hostId: 'local', name: 'A', position: 3 },
        { id: 'b', hostId: 'local', name: 'B', position: 1 },
      ]);
      env.indexTick();
      check(ordersOf(env).length === initial + 2, `смена ранга не ушла: ${JSON.stringify(ordersOf(env))}`);
      check(
        JSON.stringify(pageOrderOf(env)) === JSON.stringify(['t-b', 't-a']),
        `порядок после смены: ${JSON.stringify(ordersOf(env))}`,
      );
      // Дерева нет — сообщение не уходит, прежний порядок остаётся приложению.
      env.reactPage().dropTree();
      env.indexTick();
      check(ordersOf(env).length === initial + 2, `order без дерева: ${JSON.stringify(ordersOf(env))}`);
    },
  ],
  [
    'S-047 order ограничен 64 записями списка слежения',
    async (shim) => {
      const projects = [{ id: 'p', hostId: 'local', name: 'P', position: 1 }];
      const tasks = Array.from({ length: 70 }, (unused, at) => task(`t-${at}`, `Чат ${at}`, { project: 'p' }));
      const env = await indexPage(shim, 'ready', { tree: tasks, projects });
      watchTasks(env, tasks);
      env.indexTick();
      const message = ordersOf(env).at(-1);
      check(!!message, `сообщение order не ушло: ${JSON.stringify(ordersOf(env))}`);
      check(message.items.length === 64, `элементов order: ${message.items.length}`);
      const ranks = message.items.map((item) => item.r);
      check(
        ranks.length === 64 && new Set(ranks).size === 64 && ranks.every((rank) => rank >= 0 && rank < 70),
        `ранги не уникальны или вне 0..69: ${JSON.stringify(message.items.slice(0, 3))}`,
      );
    },
  ],
  [
    'S-047 order укладывается в предел моста: длинные идентификаторы режутся с конца',
    async (shim) => {
      const projects = [{ id: 'p', hostId: 'local', name: 'P', position: 1 }];
      const idAt = (at) => `sess-${String(at).padStart(2, '0')}-${'x'.repeat(120)}`;
      const tasks = Array.from({ length: 64 }, (unused, at) => task(idAt(at), `Чат ${at}`, { project: 'p' }));
      const env = await indexPage(shim, 'ready', { tree: tasks, projects });
      watchTasks(env, tasks);
      env.indexTick();
      const message = ordersOf(env).at(-1);
      check(!!message, `сообщение order не ушло: ${JSON.stringify(ordersOf(env))}`);
      const text = JSON.stringify(message);
      check(text.length <= 4096, `длина order ${text.length}: ${text.slice(0, 120)}…`);
      check(
        message.items.length > 0 && message.items.length < 64,
        `записи не урезаны: ${message.items.length}`,
      );
      // Режется хвост списка слежения: избранное в его начале остаётся. Проверяем, что остался префикс.
      const kept = message.items.map((item) => item.id);
      const expected = tasks.slice(0, kept.length).map((item) => item.taskId);
      check(
        JSON.stringify(kept) === JSON.stringify(expected),
        `урезан не хвост: ${JSON.stringify(kept.slice(0, 3))}…`,
      );
      const count = ordersOf(env).length;
      env.indexTick();
      check(ordersOf(env).length === count, `повтор без изменений: ${JSON.stringify(ordersOf(env))}`);
    },
  ],
  [
    'S-047 order с длинными идентификаторами и pin укладывается в предел моста',
    async (shim) => {
      const projects = [{ id: 'p', hostId: 'local', name: 'P', position: 1 }];
      const idAt = (at) => `sess-${at}`.padEnd(47, 'x');
      const tasks = Array.from(
        { length: 64 },
        (unused, at) => task(idAt(at), `Чат ${at}`, { project: 'p', pinned: true }),
      );
      const env = await indexPage(shim, 'ready', { tree: tasks, projects });
      watchTasks(env, tasks);
      env.indexTick();
      const message = ordersOf(env).at(-1);
      check(!!message, `сообщение order не ушло: ${JSON.stringify(ordersOf(env))}`);
      const text = JSON.stringify(message);
      check(text.length <= 4096, `длина order ${text.length}: ${text.slice(0, 120)}…`);
      check(
        message.items.length > 0 && message.items.length < 64,
        `записи не урезаны: ${message.items.length}`,
      );
      check(
        message.items.every((item) => item.pin === 1),
        `pin потерян при обрезке: ${JSON.stringify(message.items.slice(0, 3))}`,
      );
    },
  ],
  // --- 7.41: отсылки к другим чатам (часть B — поиск, показ, нажатие). ---
  ...refSearchScenarios(),
  ...refShowScenarios,
  ...refClickScenarios,
];

process.on('uncaughtException', (error) => {
  console.error(`FAIL ${current}: исключение в обработчике шима: ${error && error.message}`);
  process.exit(1);
});

setTimeout(() => {
  console.error(`FAIL ${current}: сценарий не завершился за ${WATCHDOG_SECONDS} секунд`);
  process.exit(1);
}, WATCHDOG_SECONDS * 1000);

let shim;
try {
  shim = extractShim(readFileSync(SHIM_SOURCE, 'utf8'));
} catch (error) {
  check(false, `шим не прочитан: ${error.message}`);
}
// Аргументы. Позиционный — подстрока имени: остаются только совпадающие сценарии, так изолируют падение.
// --parallel [N] — полный прогон N процессами (по умолчанию четыре, не больше восьми): каждый берёт свою долю
// (--shard i/N), родитель ждёт все доли и печатает общее число сценариев. Доли чередуются, порядок внутри доли
// прежний; упавшая доля останавливает остальные. Красная фаза с правками шима считает прошедших до первого
// нового сценария и остаётся последовательной — без --parallel; без правок шима ей считать нечего, и она идёт
// долями.
// --timing — длительность сценариев: десять самых медленных в конце, в stderr (доли родителя шлют ему строки
// «ВРЕМЯ» флагом --timing-report — он внутренний, вручную его не задают).
const argv = process.argv.slice(2);
// Подстрока имени стоит первой, до флагов: число после --parallel — тоже значение, не имя.
const flag = (name) => {
  const at = argv.indexOf(name);
  if (at < 0) return false;
  argv.splice(at, 1);
  return true;
};
const option = (name) => {
  const at = argv.indexOf(name);
  if (at < 0) return undefined;
  const value = argv[at + 1];
  if (value !== undefined && !value.startsWith('--')) {
    argv.splice(at, 2);
    return value;
  }
  argv.splice(at, 1);
  return true;
};
const timing = flag('--timing') || (flag('--timing-report') ? 'report' : false);
const parallel = option('--parallel');
const shard = option('--shard');
const filter = argv[0];
const matching = filter ? scenarios.filter(([name]) => name.includes(filter)) : scenarios;
check(matching.length > 0 || shard, `нет сценариев с «${filter}» в имени`);
let selected = matching;
if (shard) {
  const [index, count] = String(shard).split('/').map(Number);
  check(
    Number.isInteger(index) && Number.isInteger(count) && 0 <= index && index < count,
    `доля «${shard}» не вида i/N`,
  );
  selected = matching.filter((_, at) => at % count === index);
}
const durations = [];
const reportDurations = (items) => {
  const total = items.reduce((sum, [ms]) => sum + ms, 0);
  console.error(`время сценариев: ${items.length} шт., ${total} мс`);
  for (const [ms, name] of [...items].sort((a, b) => b[0] - a[0]).slice(0, 10)) {
    console.error(`  ${String(ms).padStart(5)} мс  ${name}`);
  }
};

if (parallel) {
  // Родитель сценарии не выполняет: читает строки долей, строки длительности забирает себе.
  // Число процессов — --parallel N; без числа (флаг без значения — true) их четыре.
  const count = Math.max(1, Math.min(8, parallel === true ? 4 : Number(parallel) || 4));
  const self = fileURLToPath(import.meta.url);
  let total = 0;
  let failed = false;
  const workers = Array.from({ length: count }, (_, index) => {
    const child = spawn(
      process.execPath,
      [
        self,
        ...(filter ? [filter] : []),
        '--shard',
        `${index}/${count}`,
        ...(timing ? ['--timing-report'] : []),
      ],
      { stdio: ['ignore', 'pipe', 'pipe'] },
    );
    const collect = (stream, target) => {
      let pending = '';
      stream.setEncoding('utf8');
      stream.on('data', (chunk) => {
        pending += chunk;
        const lines = pending.split('\n');
        pending = lines.pop();
        for (const line of lines) {
          if (timing && line.startsWith('ВРЕМЯ\t')) {
            const [ms, name] = line.slice(6).split('\t');
            durations.push([Number(ms), name]);
            continue;
          }
          // Итог доли родитель не печатает: в выводе один итог — общий.
          const passed = /^PASS: (\d+) сценариев$/.exec(line);
          if (passed) {
            total += Number(passed[1]);
            continue;
          }
          target.write(`${line}\n`);
        }
      });
    };
    collect(child.stdout, process.stdout);
    collect(child.stderr, process.stderr);
    return new Promise((resolve) =>
      child.on('exit', (code) => resolve({ code, child })),
    );
  });
  await Promise.all(
    workers.map(async (worker) => {
      const { code, child } = await worker;
      if (code === 0 || failed) return;
      // Упавшая доль останавливает остальные: последовательный прогон на этом месте кончился бы.
      failed = true;
      for (const other of workers) other.then(({ child: sibling }) => sibling.kill());
      void child;
    }),
  );
  if (timing) reportDurations(durations);
  if (failed) process.exit(1);
  console.log(`PASS: ${total} сценариев`);
  process.exit(0);
}

for (const [name, body] of selected) {
  current = name;
  const startedAt = Date.now();
  try {
    await body(shim);
  } catch (error) {
    check(false, `исключение: ${error && error.message ? error.message : error}`);
  }
  if (timing) {
    const ms = Date.now() - startedAt;
    if (timing === 'report') console.error(`ВРЕМЯ\t${ms}\t${name}`);
    else durations.push([ms, name]);
  }
  console.log(`ok ${name}`);
}
if (timing && timing !== 'report') reportDurations(durations);
console.log(`PASS: ${selected.length} сценариев`);
process.exit(0);
