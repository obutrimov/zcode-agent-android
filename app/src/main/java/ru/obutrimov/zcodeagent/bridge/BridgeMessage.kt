package ru.obutrimov.zcodeagent.bridge

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import ru.obutrimov.zcodeagent.chat.ActiveChat
import ru.obutrimov.zcodeagent.chat.ChatRef
import ru.obutrimov.zcodeagent.chat.MAX_PROJECT_LENGTH
import ru.obutrimov.zcodeagent.chat.StatusKind
import ru.obutrimov.zcodeagent.chat.cutToPoints
import ru.obutrimov.zcodeagent.contract.ZcodeContract
import ru.obutrimov.zcodeagent.settings.AppSettings

/** Сообщение JS-моста. */
sealed interface BridgeMessage {
    data class Notify(
        val title: String,
        val body: String,
        val tag: String,
        val originOpen: Boolean?,
        /** Ключ переводов заголовка, узнанный шимом по таблице страницы; null — таблицы нет или id не прошёл проверку. */
        val id: String? = null,
        /** Название задачи из текста уведомления по префиксу таблицы страницы; null — не распознано. */
        val taskTitle: String? = null,
    ) : BridgeMessage

    data class WebSocketState(val state: String) : BridgeMessage

    data class Counter(val name: String) : BridgeMessage

    /**
     * Открытая страница чата называет текущий чат ключом строки [key], названием [title] и идентификатором сессии
     * [id]; список и черновик приходят без чата. [project] — имя проекта чата: пустое — чат вне проектов, null —
     * дереву задач страницы он не известен.
     */
    data class Chat(val open: Boolean, val key: String?, val title: String, val id: String? = null, val project: String? = null) : BridgeMessage {
        /**
         * Чат, о котором говорит сообщение; null — список, черновик или шим не знает названия. Чат без названия
         * не называется: по нему нельзя открыться запасным путём и показать его в списке избранного.
         */
        val chat: ChatRef?
            get() = if (open && title.isNotBlank()) ChatRef(key, title, id, project) else null
    }

    /** Числа уведомления сессии: [active] задач выполняются, [attention] чатов требуют внимания. */
    data class Stats(val active: Int, val attention: Int) : BridgeMessage

    /** Соединение страницы есть ([on]): нарисован список или чат и нет плашки переподключения. */
    data class Link(val on: Boolean) : BridgeMessage

    /** Узел значка страницы: [tag] — тег SVG-элемента, [attrs] — его атрибуты строками; в сообщении узел — пара `[тег, атрибуты]`. */
    data class IconNode(val tag: String, val attrs: Map<String, String>)

    /**
     * Значок страницы по имени: [nodes] — контуры либо [color] — цвет роли в ARGB; заполнен ровно один,
     * иначе сообщение битое.
     */
    data class Icon(val name: String, val nodes: List<IconNode>?, val color: Int?) : BridgeMessage

    /**
     * Отчёт шима о названии чата: запись с ключом строки [key] и названием [from] получила идентификатор сессии
     * [id] и название [title] из индекса сессий, а также имя проекта [project], когда дерево задач страницы его
     * знает; null — имени в отчёте нет, сохранённое остаётся.
     */
    data class Title(val key: String?, val from: String, val id: String, val title: String, val project: String? = null) : BridgeMessage

    /**
     * Страница показывает экран неудачи подключения с причиной [reason] (например, `session-not-found`);
     * null — экран ушёл. Неизвестная странице причина приходит как `other`.
     */
    data class PageFailure(val reason: String?) : BridgeMessage

    /**
     * Чаты в работе и требующие внимания — список активных чатов целиком, каким его собрал шим из индекса
     * сессий: важные раньше. Пустой список означает, что таких чатов нет.
     */
    data class Statuses(val items: List<ActiveChat>) : BridgeMessage

    /**
     * Стиль страницы для списков чатов: [text], [surface] и [muted] — цвета ARGB, [base] и [small] — размеры текста
     * в sp (пиксель шрифта страницы равен sp). [muted] — цвет приглушённого текста; null — страница его не дала.
     */
    data class Style(val text: Long, val surface: Long, val base: Int, val small: Int, val muted: Long? = null) : BridgeMessage
}

/** Протокол обмена шима и нативного моста. */
object BridgeProtocol {

    const val JS_OBJECT = "ZcodeNative"

    /**
     * Разбор сообщения шима; неизвестный тип, битый JSON и сообщение длиннее предела дают null.
     * Поля уведомления обрезаются; состояние соединения, флаг соединения страницы, имя счётчика, id сообщения и
     * отчёт о стиле страницы пропускаются только известные.
     */
    fun parse(raw: String): BridgeMessage? {
        if (raw.length > MAX_MESSAGE_LENGTH) return null
        return try {
            messageOf(JSONObject(raw))
        } catch (_: JSONException) {
            null
        } catch (_: StackOverflowError) {
            // Глубина вложенности JSON не ограничена: рекурсивный разбор падает на вложенных массивах.
            null
        }
    }

    /** Сообщение принимается только с основного фрейма origin вендора. */
    fun isTrusted(sourceOrigin: String?, isMainFrame: Boolean): Boolean =
        isMainFrame && sourceOrigin == ZcodeContract.ORIGIN

    /** Конфигурация шима: обход проверки фокуса, восстановление последнего чата, правила производительности, опрос индекса сессий. */
    fun shimConfig(settings: AppSettings): String = JSONObject()
        .put("bypass", !settings.suppressWhenActive)
        .put("reopen", settings.openLastChatOnStart)
        .put("staticIndicator", settings.staticStatusIndicator)
        .put("staticStatusText", settings.staticStatusText)
        .put("noBlur", settings.noBackdropBlur)
        .put("allChats", settings.notifyAllChats)
        .toString()

    /**
     * JS-вызов открытия чата: [key] — ключ строки списка, [sessionId] — идентификатор сессии (шим ищет строку по
     * ключу, затем по нему), [taskTitle] — запасной поиск по названию; без всех трёх — переход к единственному
     * ожидающему чату.
     */
    fun openTaskScript(key: String?, taskTitle: String?, sessionId: String? = null): String {
        val request = JSONObject()
        if (key != null) request.put("key", key)
        if (taskTitle != null) request.put("title", taskTitle)
        if (sessionId != null) request.put("id", sessionId)
        if (key == null && taskTitle == null && sessionId == null) request.put("pending", true)
        return "window.ZcodeShim && window.ZcodeShim.open($request)"
    }

    /**
     * JS-вызов списка слежения — избранные, недавние и текущие чаты приложения: шим сверяет их названия и имена
     * проектов с индексом сессий и деревом задач страницы и сообщением title шлёт об изменившемся.
     */
    fun watchChatsScript(chats: List<ChatRef>): String {
        val list = JSONArray()
        chats.forEach { ref ->
            val item = JSONObject().put("title", ref.title)
            ref.key?.let { item.put("key", it) }
            ref.id?.let { item.put("id", it) }
            ref.project?.let { item.put("project", it) }
            list.put(item)
        }
        return "window.ZcodeShim && window.ZcodeShim.watchChats($list)"
    }

    private fun messageOf(json: JSONObject): BridgeMessage? = when (json.optString("m")) {
        "notify" -> BridgeMessage.Notify(
            title = json.optString("title").cutTo(MAX_TITLE_LENGTH),
            body = json.optString("body").cutTo(MAX_BODY_LENGTH),
            tag = json.optString("tag").cutTo(MAX_TAG_LENGTH),
            originOpen = when (json.optInt("open", OPEN_UNKNOWN)) {
                OPEN_YES -> true
                OPEN_NO -> false
                else -> null
            },
            id = json.opt("id").shimId(),
            taskTitle = (json.opt("task") as? String)?.takeIf { it.isNotBlank() }?.cutTo(MAX_TITLE_LENGTH),
        )
        "ws" -> json.optString("state").takeIf { it in WS_STATES }?.let { BridgeMessage.WebSocketState(it) }
        "diag" -> json.optString("k").takeIf { COUNTER_NAME.matches(it) }?.let { BridgeMessage.Counter(it) }
        "chat" -> BridgeMessage.Chat(
            open = json.optInt("open", 0) == OPEN_YES,
            key = json.opt("key").chatKey(),
            title = json.optString("title").cutTo(MAX_TITLE_LENGTH),
            id = json.opt("id").sessionId(),
            project = json.opt("project").projectName(),
        )
        "stats" -> BridgeMessage.Stats(active = json.stat("active"), attention = json.stat("attention"))
        "link" -> when (json.optInt("on", OPEN_UNKNOWN)) {
            OPEN_YES -> BridgeMessage.Link(true)
            OPEN_NO -> BridgeMessage.Link(false)
            else -> null
        }
        "title" -> json.opt("id").sessionId()?.let { id ->
            BridgeMessage.Title(
                key = json.opt("key").chatKey(),
                from = json.optString("from").cutTo(MAX_TITLE_LENGTH),
                id = id,
                title = json.optString("title").cutTo(MAX_TITLE_LENGTH),
                project = json.opt("project").projectName(),
            ).takeIf { it.title.isNotBlank() }
        }
        "icon" -> json.icon()
        "fail" -> BridgeMessage.PageFailure(json.opt("reason").failureReason())
        "status" -> json.optJSONArray("items")?.activeChats()?.let { BridgeMessage.Statuses(it) }
        "style" -> json.optString("text").argb()?.let { text ->
            BridgeMessage.Style(
                text = text,
                surface = json.optString("surface").argb() ?: return null,
                base = json.fontPx("base") ?: return null,
                small = json.fontPx("small") ?: return null,
                muted = json.optString("muted").argb(),
            )
        }
        else -> null
    }

    /** Первые [limit] символов; суррогатная пара на границе не разрезается. */
    private fun String.cutTo(limit: Int): String {
        val cut = take(limit)
        return if (cut.lastOrNull()?.isHighSurrogate() == true) cut.dropLast(1) else cut
    }

    /** id сообщения страницы — ключ переводов вроде notification.completed; не-строка и прочий вид дают null. */
    private fun Any?.shimId(): String? = (this as? String)?.takeIf { SHIM_ID.matches(it) }

    /** Ключ строки списка — закодированный атрибут data-task-item-key: печатный ASCII без пробелов; прочий вид даёт null. */
    private fun Any?.chatKey(): String? = (this as? String)?.takeIf { CHAT_KEY.matches(it) }

    /** Идентификатор сессии — тот же, что в хвосте ключа строки; прочий вид даёт null. */
    private fun Any?.sessionId(): String? = (this as? String)?.takeIf { SESSION_ID.matches(it) }

    /** Причина экрана неудачи — имя вроде session-not-found; не-строка и прочий вид дают null (экрана нет). */
    private fun Any?.failureReason(): String? = (this as? String)?.takeIf { FAILURE_REASON.matches(it) }

    /** Имя проекта из сообщения шима — строка; пустое — чат вне проектов, пробельное и прочий вид — проекта нет. */
    private fun Any?.projectName(): String? =
        (this as? String)?.takeIf { it.isEmpty() || it.isNotBlank() }?.cutToPoints(MAX_PROJECT_LENGTH)

    /** Цвет из сообщения шима — восемь шестнадцатеричных цифр AARRGGBB; прочий вид даёт null. */
    private fun Any?.argb(): Long? = (this as? String)?.takeIf { ARGB.matches(it) }?.removePrefix("#")?.toLongOrNull(16)

    /** Размер шрифта страницы в CSS-пикселях: только число в пределах 8..40, прочее даёт null. */
    private fun JSONObject.fontPx(name: String): Int? = (opt(name) as? Number)?.toDouble()?.takeIf { it in 8.0..40.0 }?.toInt()

    /** Сообщение icon: ровно один полезный груз — контуры или цвет; иначе сообщение битое. */
    private fun JSONObject.icon(): BridgeMessage.Icon? {
        val name = optString("name")
        if (!ICON_NAME.matches(name)) return null
        val nodes = if (has("nodes")) optJSONArray("nodes")?.iconNodes() ?: return null else null
        val color = if (has("color")) optString("color").takeIf { ICON_COLOR.matches(it) }?.colorArgb() ?: return null else null
        if ((nodes == null) == (color == null)) return null
        return BridgeMessage.Icon(name, nodes, color)
    }

    /** Узлы значка: от 1 до 16, каждый — пара [тег, атрибуты] с известным тегом; непрошедший узел бьёт сообщение целиком. */
    private fun JSONArray.iconNodes(): List<BridgeMessage.IconNode>? {
        if (length() !in 1..MAX_ICON_NODES) return null
        val nodes = (0 until length()).map { optJSONArray(it)?.iconNode() }
        return nodes.filterNotNull().takeIf { it.size == length() }
    }

    /** Атрибуты контура проверены по пределам; прочие ключи (например, React-овский key) не переносятся. */
    private fun JSONArray.iconNode(): BridgeMessage.IconNode? {
        // Узел приходит парой [тег, атрибуты], как у lucide: страница его не преобразует.
        if (length() != 2) return null
        val tag = opt(0) as? String ?: return null
        if (tag !in ICON_TAGS) return null
        val source = optJSONObject(1) ?: return null
        val attrs = LinkedHashMap<String, String>()
        val keys = source.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val value = source.optString(key)
            val valid = when (key) {
                "d" -> value.length <= MAX_ICON_PATH_LENGTH && ICON_PATH.matches(value)
                "points" -> value.length <= MAX_ICON_PATH_LENGTH && ICON_POINTS.matches(value)
                in ICON_NUMBER_KEYS -> ICON_NUMBER.matches(value)
                // Прочий ключ не переносится: значку он не нужен.
                else -> continue
            }
            if (!valid) return null
            attrs[key] = value
        }
        return BridgeMessage.IconNode(tag, attrs)
    }

    private fun String.colorArgb(): Int = 0xFF000000.toInt() or substring(1).toLong(16).toInt()

    /** Список активных чатов: до [MAX_STATUS_ITEMS] элементов; непрошедший элемент бьёт сообщение целиком. */
    private fun JSONArray.activeChats(): List<ActiveChat>? {
        if (length() > MAX_STATUS_ITEMS) return null
        val items = (0 until length()).map { optJSONObject(it)?.activeChat() }
        return items.filterNotNull().takeIf { it.size == length() }
    }

    /**
     * Чат списка: идентификатор сессии, непустое название и известный код состояния. Признак фоновой работы
     * (`bg`) читается только у работающего чата и только числом, равным 1: отсутствующее, нецелое и прочие
     * значения дают «нет», сообщение остаётся годным — это подсказка для показа. Имя проекта (`project`) читается
     * так же, как у сообщения chat.
     */
    private fun JSONObject.activeChat(): ActiveChat? {
        val id = opt("id").sessionId() ?: return null
        val title = optString("title").cutTo(MAX_TITLE_LENGTH).takeIf { it.isNotBlank() } ?: return null
        return StatusKind.of(optString("code"))?.let {
            val background = it == StatusKind.RUNNING && (opt("bg") as? Number)?.toDouble() == BACKGROUND_YES
            ActiveChat(id, title, it, background, opt("project").projectName())
        }
    }

    /** Число из сообщения шима: отрицательное и отсутствующее дают ноль, сверху — [MAX_STAT]. */
    private fun JSONObject.stat(name: String): Int = optInt(name).coerceIn(0, MAX_STAT)

    // Значения поля open сообщения notify; всё прочее, включая отсутствие поля, — неизвестно.
    private const val OPEN_YES = 1
    private const val OPEN_NO = 0
    private const val OPEN_UNKNOWN = -1

    /** Признак фоновой работы элемента списка: число, равное 1; нецелое и прочие значения дают «нет». */
    private const val BACKGROUND_YES = 1.0

    /** Предел числа в сообщении stats: уведомление показывает счёт, а не произвольное значение страницы. */
    const val MAX_STAT = 9999

    /** Предел списка активных чатов: сообщение с ним не длиннее предела моста. */
    const val MAX_STATUS_ITEMS = 24

    // Страница может прислать что угодно: длинное сообщение не разбирается, поля уведомления обрезаются.
    private const val MAX_MESSAGE_LENGTH = 4096
    private const val MAX_TITLE_LENGTH = 256
    private const val MAX_BODY_LENGTH = 2048
    private const val MAX_TAG_LENGTH = 128

    // Значок страницы: имя и атрибуты контура проверены по пределам — сообщение с ними не раздувается и не уносит прочий код.
    private const val MAX_ICON_NODES = 16
    private const val MAX_ICON_PATH_LENGTH = 512
    private val ICON_NAME = Regex("[a-z][a-z0-9-]{0,31}")
    private val ICON_COLOR = Regex("#[0-9a-f]{6}")
    private val ARGB = Regex("#[0-9A-Fa-f]{8}")
    private val ICON_PATH = Regex("[MmZzLlHhVvCcSsQqTtAa0-9.,\\-\\s]+")
    private val ICON_POINTS = Regex("[0-9.,\\-\\s]+")
    private val ICON_NUMBER = Regex("-?(\\d{1,3}(\\.\\d{1,3})?|\\.\\d{1,3})")
    private val ICON_NUMBER_KEYS = setOf("width", "height", "x", "y", "x1", "y1", "x2", "y2", "cx", "cy", "r", "rx", "ry")
    private val ICON_TAGS = setOf("path", "rect", "circle", "ellipse", "line", "polyline", "polygon")
    private val WS_STATES = setOf("open", "close")
    private val COUNTER_NAME = Regex("[a-z0-9_]{1,40}")
    private val SHIM_ID = Regex("[a-z][A-Za-z0-9_.]{0,63}")
    private val CHAT_KEY = Regex("[\\x21-\\x7E]{1,512}")
    internal val SESSION_ID = Regex("[A-Za-z0-9_.-]{1,128}")
    private val FAILURE_REASON = Regex("[a-z-]{1,40}")
}
