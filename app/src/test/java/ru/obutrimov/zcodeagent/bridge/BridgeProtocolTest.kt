package ru.obutrimov.zcodeagent.bridge

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.obutrimov.zcodeagent.chat.ActiveChat
import ru.obutrimov.zcodeagent.chat.ChatRef
import ru.obutrimov.zcodeagent.chat.StatusKind
import ru.obutrimov.zcodeagent.settings.AppSettings

class BridgeProtocolTest {

    private val openPrefix = "window.ZcodeShim && window.ZcodeShim.open("

    private fun payloadOf(script: String): String {
        assertTrue("скрипт не начинается с вызова шима: $script", script.startsWith(openPrefix))
        assertTrue("скрипт не заканчивается вызовом: $script", script.endsWith(")"))
        return script.removePrefix(openPrefix).removeSuffix(")")
    }

    private fun notifyOf(json: String): BridgeMessage.Notify {
        val message = BridgeProtocol.parse(json)
        assertTrue("сообщение notify не разобралось", message is BridgeMessage.Notify)
        return message as BridgeMessage.Notify
    }

    /** Сообщение notify с полями шима; остальные поля — событие завершённой задачи. */
    private fun shimNotify(id: Any, task: Any): BridgeMessage.Notify = notifyOf(
        JSONObject()
            .put("m", "notify")
            .put("id", id)
            .put("title", "Task completed")
            .put("body", "Task: Отчёт")
            .put("tag", "tag-1")
            .put("task", task)
            .put("open", 1)
            .toString(),
    )

    /** Ожидаемое сообщение завершённой задачи с заданными полями шима. */
    private fun completedEvent(id: String?, taskTitle: String?) =
        BridgeMessage.Notify("Task completed", "Task: Отчёт", "tag-1", true, id, taskTitle)

    @Test
    fun parsesNotify() {
        assertEquals(
            BridgeMessage.Notify("Task completed", "Task: Отчёт", "tag-1", true),
            BridgeProtocol.parse("""{"m":"notify","title":"Task completed","body":"Task: Отчёт","tag":"tag-1","open":1}"""),
        )
        assertEquals(
            BridgeMessage.Notify("T", "B", "tag-2", false),
            BridgeProtocol.parse("""{"m":"notify","title":"T","body":"B","tag":"tag-2","open":0}"""),
        )
        assertEquals(
            BridgeMessage.Notify("T", "B", "", null),
            BridgeProtocol.parse("""{"m":"notify","title":"T","body":"B","open":-1}"""),
        )
        assertEquals(
            BridgeMessage.Notify("Требуется ваш ответ", "Какой вариант?", "", null),
            BridgeProtocol.parse("""{"m":"notify","title":"Требуется ваш ответ","body":"Какой вариант?"}"""),
        )
    }

    @Test
    fun parsesWsAndCounter() {
        assertEquals(
            BridgeMessage.WebSocketState("open"),
            BridgeProtocol.parse("""{"m":"ws","state":"open"}"""),
        )
        assertEquals(
            BridgeMessage.WebSocketState("close"),
            BridgeProtocol.parse("""{"m":"ws","state":"close"}"""),
        )
        assertEquals(
            BridgeMessage.Counter("shim_installed"),
            BridgeProtocol.parse("""{"m":"diag","k":"shim_installed"}"""),
        )
    }

    @Test
    fun unknownMessageIsNull() {
        assertNull(BridgeProtocol.parse("""{"m":"unknown","title":"T"}"""))
        assertNull(BridgeProtocol.parse("""{"title":"T"}"""))
    }

    @Test
    fun malformedJsonIsNull() {
        assertNull(BridgeProtocol.parse("{"))
        assertNull(BridgeProtocol.parse("not json"))
        assertNull(BridgeProtocol.parse(""))
    }

    @Test
    fun trustsOnlyVendorMainFrame() {
        assertTrue(BridgeProtocol.isTrusted("https://zcode.z.ai", true))
        assertFalse(BridgeProtocol.isTrusted("https://zcode.z.ai", false))
        assertFalse(BridgeProtocol.isTrusted("https://evil.example", true))
        assertFalse(BridgeProtocol.isTrusted("http://zcode.z.ai", true))
        assertFalse(BridgeProtocol.isTrusted(null, true))
        assertFalse(BridgeProtocol.isTrusted("", true))
    }

    @Test
    fun shimConfigFollowsSuppression() {
        val bypassOn = JSONObject(BridgeProtocol.shimConfig(AppSettings(suppressWhenActive = false))).optBoolean("bypass", false)
        val bypassOff = JSONObject(BridgeProtocol.shimConfig(AppSettings(suppressWhenActive = true))).optBoolean("bypass", false)
        assertTrue("при выключенном подавлении шим обходит проверку фокуса", bypassOn)
        assertFalse("при включённом подавлении шим не обходит проверку фокуса", bypassOff)
    }

    @Test
    fun shimConfigCarriesReopen() {
        val reopenOn = JSONObject(BridgeProtocol.shimConfig(AppSettings(openLastChatOnStart = true)))
        val reopenOff = JSONObject(BridgeProtocol.shimConfig(AppSettings(openLastChatOnStart = false)))
        assertTrue("в конфиге нет поля bypass", reopenOn.has("bypass"))
        assertTrue("в конфиге нет поля reopen", reopenOn.has("reopen"))
        // Значение по умолчанию противоположно ожидаемому: отсутствие поля падает по ассерту, а не по исключению.
        assertTrue("включённый openLastChatOnStart не передан шиму", reopenOn.optBoolean("reopen", false))
        assertFalse(
            "выключенный openLastChatOnStart не должен включать восстановление чата",
            reopenOff.optBoolean("reopen", true),
        )
    }

    @Test
    fun shimConfigCarriesPerformance() {
        val on = JSONObject(
            BridgeProtocol.shimConfig(
                AppSettings(staticStatusIndicator = true, staticStatusText = true, noBackdropBlur = true),
            ),
        )
        val off = JSONObject(
            BridgeProtocol.shimConfig(
                AppSettings(staticStatusIndicator = false, staticStatusText = false, noBackdropBlur = false),
            ),
        )
        // Значение по умолчанию противоположно ожидаемому: отсутствие поля падает по ассерту, а не по исключению.
        assertTrue("включённый staticStatusIndicator не передан шиму", on.optBoolean("staticIndicator", false))
        assertTrue("включённый staticStatusText не передан шиму", on.optBoolean("staticStatusText", false))
        assertTrue("включённый noBackdropBlur не передан шиму", on.optBoolean("noBlur", false))
        assertFalse("выключенный staticStatusIndicator передан шиму включённым", off.optBoolean("staticIndicator", true))
        assertFalse("выключенный staticStatusText передан шиму включённым", off.optBoolean("staticStatusText", true))
        assertFalse("выключенный noBackdropBlur передан шиму включённым", off.optBoolean("noBlur", true))
    }

    @Test
    fun shimConfigCarriesAllChats() {
        val on = JSONObject(BridgeProtocol.shimConfig(AppSettings(notifyAllChats = true)))
        val off = JSONObject(BridgeProtocol.shimConfig(AppSettings(notifyAllChats = false)))
        // Значение по умолчанию противоположно ожидаемому: отсутствие поля падает по ассерту, а не по исключению.
        assertTrue("включённый notifyAllChats не передан шиму", on.optBoolean("allChats", false))
        assertFalse("выключенный notifyAllChats передан шиму включённым", off.optBoolean("allChats", true))
    }

    @Test
    fun openTaskScriptEscapesTitle() {
        val title = "Отчёт \"важный\"\nвторая строка"
        val json = JSONObject(payloadOf(BridgeProtocol.openTaskScript(null, title)))
        assertEquals(title, json.getString("title"))
        assertFalse(json.has("pending"))
    }

    @Test
    fun openTaskScriptPendingWithoutTitle() {
        val json = JSONObject(payloadOf(BridgeProtocol.openTaskScript(null, null)))
        assertTrue(json.getBoolean("pending"))
        assertFalse(json.has("title"))
    }

    @Test
    fun openTaskScriptPrefersKey() {
        val json = JSONObject(payloadOf(BridgeProtocol.openTaskScript("proj%3A%3Asess-a", "Альфа")))
        assertTrue("ключ не передан шиму", json.has("key"))
        assertEquals("proj%3A%3Asess-a", json.getString("key"))
        assertEquals("Альфа", json.getString("title"))
        assertFalse(json.has("pending"))
    }

    @Test
    fun openTaskScriptByKeyOnly() {
        val json = JSONObject(payloadOf(BridgeProtocol.openTaskScript("k-a", null)))
        assertTrue("ключ не передан шиму", json.has("key"))
        assertEquals("k-a", json.getString("key"))
        assertFalse(json.has("title"))
        assertFalse(json.has("pending"))
    }

    @Test
    fun openTaskScriptCarriesSessionId() {
        val json = JSONObject(payloadOf(BridgeProtocol.openTaskScript("k-a", "Альфа", "sess-a")))
        // Значение по умолчанию противоположно ожидаемому: отсутствие поля падает по ассерту, а не по исключению.
        assertTrue("идентификатор сессии не передан шиму", json.has("id"))
        assertEquals("sess-a", json.getString("id"))
        assertEquals("k-a", json.getString("key"))
        assertEquals("Альфа", json.getString("title"))
        assertFalse(json.has("pending"))
    }

    @Test
    fun openTaskScriptByIdOnly() {
        val json = JSONObject(payloadOf(BridgeProtocol.openTaskScript(null, null, "sess-a")))
        assertTrue("идентификатор сессии не передан шиму", json.has("id"))
        assertEquals("sess-a", json.getString("id"))
        assertFalse(json.has("key"))
        assertFalse(json.has("title"))
        // Одного идентификатора довольно: запрос не становится переходом к единственному ожидающему чату.
        assertFalse(json.has("pending"))
    }

    @Test
    fun watchChatsScriptEscapesJson() {
        val script = BridgeProtocol.watchChatsScript(
            listOf(ChatRef("/ws:sess-a", "Отчёт \"важный\"\nвторая строка", "sess-a"), ChatRef(null, "Без ключа")),
        )
        val prefix = "window.ZcodeShim && window.ZcodeShim.watchChats("
        assertTrue("скрипт не начинается с вызова шима: $script", script.startsWith(prefix))
        assertTrue("скрипт не заканчивается вызовом: $script", script.endsWith(")"))
        val list = JSONArray(script.removePrefix(prefix).removeSuffix(")"))
        assertEquals(2, list.length())
        assertEquals("Отчёт \"важный\"\nвторая строка", list.getJSONObject(0).getString("title"))
        assertEquals("/ws:sess-a", list.getJSONObject(0).getString("key"))
        assertEquals("sess-a", list.getJSONObject(0).getString("id"))
        assertTrue("запись без ключа ушла с полем key", !list.getJSONObject(1).has("key"))
        assertTrue("запись без идентификатора ушла с полем id", !list.getJSONObject(1).has("id"))
    }

    @Test
    fun parsesChatOpenWithKeyAndTitle() {
        val message = BridgeProtocol.parse("""{"m":"chat","open":1,"key":"proj%3A%3Asess-a","title":"Альфа"}""")
        assertTrue("сообщение chat не разобралось", message is BridgeMessage.Chat)
        message as BridgeMessage.Chat
        assertTrue(message.open)
        assertEquals("proj%3A%3Asess-a", message.key)
        assertEquals("Альфа", message.title)
        assertEquals(ChatRef("proj%3A%3Asess-a", "Альфа"), message.chat)
    }

    @Test
    fun chatCarriesSessionId() {
        fun chatOf(json: String): BridgeMessage.Chat? = BridgeProtocol.parse(json) as? BridgeMessage.Chat

        assertEquals(ChatRef("k-a", "Альфа", "sess-a"), chatOf("""{"m":"chat","open":1,"key":"k-a","title":"Альфа","id":"sess-a"}""")?.chat)
        // Идентификатора нет — как у черновика: записи он не нужен.
        assertEquals(ChatRef("k-a", "Альфа"), chatOf("""{"m":"chat","open":1,"key":"k-a","title":"Альфа"}""")?.chat)
        for (id in listOf("", "sess a", "сессия", "a".repeat(129))) {
            assertNull("принят идентификатор «$id»", chatOf("""{"m":"chat","open":1,"key":"k-a","title":"Альфа","id":"$id"}""")?.chat?.id)
        }
        assertNull("принят идентификатор числом", chatOf("""{"m":"chat","open":1,"key":"k-a","title":"Альфа","id":7}""")?.chat?.id)
    }

    @Test
    fun chatCarriesProject() {
        fun chatOf(json: String): BridgeMessage.Chat? = BridgeProtocol.parse(json) as? BridgeMessage.Chat

        val named = chatOf("""{"m":"chat","open":1,"key":"k-a","title":"Альфа","id":"sess-a","project":"Проект"}""")
        assertEquals("Проект", named?.project)
        assertEquals(ChatRef("k-a", "Альфа", "sess-a", "Проект"), named?.chat)
        // Пустое имя — чат вне проектов: подпись подставляет приложение.
        assertEquals(ChatRef("k-a", "Альфа", null, ""), chatOf("""{"m":"chat","open":1,"key":"k-a","title":"Альфа","project":""}""")?.chat)
        for (field in listOf("", ""","project":null""", ""","project":7""", ""","project":"   """")) {
            assertNull(
                "проект прочитан там, где его нет: «$field»",
                chatOf("""{"m":"chat","open":1,"key":"k-a","title":"Альфа"$field}""")?.chat?.project,
            )
        }
        val long = JSONObject().put("m", "chat").put("open", 1).put("title", "Альфа").put("project", "я".repeat(200))
        assertEquals("я".repeat(128), (BridgeProtocol.parse(long.toString()) as BridgeMessage.Chat).project)
    }

    @Test
    fun titleCarriesProject() {
        fun titleOf(project: String): BridgeMessage.Title? =
            BridgeProtocol.parse("""{"m":"title","key":"/ws:sess-a","from":"Старое","id":"sess-a","title":"Новое"$project}""") as? BridgeMessage.Title

        assertEquals(
            BridgeMessage.Title("/ws:sess-a", "Старое", "sess-a", "Новое", "Проект"),
            titleOf(""","project":"Проект""""),
        )
        assertEquals("", titleOf(""","project":""""")?.project)
        // Отчёт без имени проекта: дерево страницы его не знает — сохранённое остаётся.
        assertEquals(BridgeMessage.Title("/ws:sess-a", "Старое", "sess-a", "Новое"), titleOf(""))
        assertNull(titleOf(""","project":7""")?.project)
    }

    @Test
    fun projectNameIsCutByCodePoints() {
        // Шим режет имя по кодовым точкам: 130 суррогатных пар дают 128 пар, а не 64.
        val star = "\uD83D\uDE80"
        val long = JSONObject().put("m", "chat").put("open", 1).put("title", "Альфа").put("project", star.repeat(130))
        assertEquals(star.repeat(128), (BridgeProtocol.parse(long.toString()) as BridgeMessage.Chat).project)
    }

    @Test
    fun activeChatCarriesProject() {
        fun itemOf(project: String): ActiveChat? =
            (BridgeProtocol.parse("""{"m":"status","items":[{"id":"sess-a","title":"Альфа","code":"running"$project}]}""") as? BridgeMessage.Statuses)
                ?.items
                ?.single()

        assertEquals("Проект", itemOf(""","project":"Проект"""")?.project)
        assertEquals("", itemOf(""","project":""""")?.project)
        // Отсутствующее, числовое и пробельное имя — проекта нет.
        assertNull(itemOf("")?.project)
        assertNull(itemOf(""","project":7""")?.project)
        assertNull(itemOf(""","project":"  """"")?.project)
    }

    @Test
    fun watchChatsScriptCarriesProject() {
        val script = BridgeProtocol.watchChatsScript(
            listOf(ChatRef("k-a", "Альфа", "sess-a", "Проект"), ChatRef(null, "Вне проекта", "sess-b", ""), ChatRef("k-c", "Гамма")),
        )
        val prefix = "window.ZcodeShim && window.ZcodeShim.watchChats("
        val list = JSONArray(script.removePrefix(prefix).removeSuffix(")"))
        assertEquals(3, list.length())
        assertTrue("запись ушла без имени проекта", list.getJSONObject(0).has("project"))
        assertEquals("Проект", list.getJSONObject(0).getString("project"))
        // Пустое имя — чат вне проектов: уходит и пустым; неизвестный проект — не уходит.
        assertEquals("", list.getJSONObject(1).getString("project"))
        assertTrue("запись без проекта ушла с полем project", !list.getJSONObject(2).has("project"))
    }

    @Test
    fun parsesTitleReport() {
        val message = BridgeProtocol.parse("""{"m":"title","key":"/ws:sess-a","from":"Старое","id":"sess-a","title":"Новое название"}""")
        assertEquals(BridgeMessage.Title("/ws:sess-a", "Старое", "sess-a", "Новое название"), message)
        // Запись без ключа узнаётся по названию from; посторонний ключ читается как отсутствие.
        assertEquals(
            BridgeMessage.Title(null, "Старое", "sess-a", "Новое"),
            BridgeProtocol.parse("""{"m":"title","key":"k a","from":"Старое","id":"sess-a","title":"Новое"}"""),
        )
        assertEquals("x".repeat(256), (BridgeProtocol.parse(titleJson("x".repeat(300))) as BridgeMessage.Title).title)
        for (json in listOf(
            """{"m":"title","key":"k-a","from":"Старое","title":"Новое"}""",
            """{"m":"title","key":"k-a","from":"Старое","id":"","title":"Новое"}""",
            """{"m":"title","key":"k-a","from":"Старое","id":"sess a","title":"Новое"}""",
            """{"m":"title","key":"k-a","from":"Старое","id":"sess-a","title":"   "}""",
        )) {
            assertNull("принят отчёт: ${json.take(60)}", BridgeProtocol.parse(json))
        }
    }

    private fun titleJson(title: String): String = JSONObject().put("m", "title").put("id", "sess-a").put("title", title).toString()

    @Test
    fun chatOfListAndDraftIsNull() {
        val list = BridgeProtocol.parse("""{"m":"chat"}""") as BridgeMessage.Chat
        val draft = BridgeProtocol.parse("""{"m":"chat","open":1}""") as BridgeMessage.Chat
        assertNull(list.chat)
        assertNull(draft.chat)
    }

    @Test
    fun chatWithoutTitleIsNoChat() {
        val message = BridgeProtocol.parse("""{"m":"chat","open":1,"key":"k-a"}""") as BridgeMessage.Chat
        assertNull("чат без названия не открывается запасным путём и не показывается в списке", message.chat)
    }

    @Test
    fun chatKeyRejectsSpacesAndLongValues() {
        val spaced = BridgeProtocol.parse("""{"m":"chat","open":1,"key":"k a","title":"Альфа"}""") as BridgeMessage.Chat
        assertNull("ключ с пробелом принят", spaced.key)
        assertEquals("Альфа", spaced.title)
        val long = BridgeProtocol.parse(
            JSONObject().put("m", "chat").put("open", 1).put("key", "k".repeat(513)).put("title", "Альфа").toString(),
        ) as BridgeMessage.Chat
        assertNull("ключ длиннее предела принят", long.key)
    }

    @Test
    fun chatWithoutOpenMeansList() {
        val message = BridgeProtocol.parse("""{"m":"chat"}""") as BridgeMessage.Chat
        assertFalse(message.open)
        assertNull(message.key)
        assertEquals("", message.title)
    }

    @Test
    fun oversizedMessageIsNull() {
        val message = """{"m":"diag","k":"guard"}"""
        assertEquals(
            "сообщение длиной ровно 4096 символов не разобрано",
            BridgeMessage.Counter("guard"),
            BridgeProtocol.parse(message + " ".repeat(4096 - message.length)),
        )
        assertNull(
            "сообщение длиннее 4096 символов принято",
            BridgeProtocol.parse(message + " ".repeat(4097 - message.length)),
        )
    }

    @Test
    fun longFieldsAreTruncated() {
        val message = BridgeProtocol.parse(
            """{"m":"notify","title":"${"t".repeat(300)}","body":"${"b".repeat(3000)}","tag":"${"g".repeat(200)}"}""",
        )
        assertTrue("сообщение notify с длинными полями не разобралось", message is BridgeMessage.Notify)
        val notify = message as BridgeMessage.Notify
        assertEquals("заголовок длиннее 256 символов", "t".repeat(256), notify.title)
        assertEquals("текст длиннее 2048 символов", "b".repeat(2048), notify.body)
        assertEquals("тег длиннее 128 символов", "g".repeat(128), notify.tag)
    }

    @Test
    fun unknownWsStateIsNull() {
        assertNull(
            "неразборчивое состояние соединения принято",
            BridgeProtocol.parse("""{"m":"ws","state":"reconnected"}"""),
        )
        assertNull("сообщение ws без состояния принято", BridgeProtocol.parse("""{"m":"ws"}"""))
        assertEquals(BridgeMessage.WebSocketState("open"), BridgeProtocol.parse("""{"m":"ws","state":"open"}"""))
        assertEquals(BridgeMessage.WebSocketState("close"), BridgeProtocol.parse("""{"m":"ws","state":"close"}"""))
    }

    @Test
    fun diagNameMustBePlainIdentifier() {
        val rejected = listOf("a\nb", "a.b", "a b", "g".repeat(41))
        for (name in rejected) {
            val message = JSONObject().put("m", "diag").put("k", name).toString()
            assertNull("принято имя счётчика с переводом строки, точкой, пробелом или длиннее 40 символов", BridgeProtocol.parse(message))
        }
        assertEquals(BridgeMessage.Counter("guard"), BridgeProtocol.parse("""{"m":"diag","k":"guard"}"""))
        val longest = JSONObject().put("m", "diag").put("k", "g".repeat(40)).toString()
        assertEquals("не принято имя счётчика длиной 40 символов", BridgeMessage.Counter("g".repeat(40)), BridgeProtocol.parse(longest))
    }

    @Test
    fun parsesNotifyIdAndTaskTitle() {
        assertEquals(
            BridgeMessage.Notify(
                title = "Görev tamamlandı",
                body = "Görev: Отчёт",
                tag = "tag-1",
                originOpen = true,
                id = "notification.completed",
                taskTitle = "Отчёт",
            ),
            notifyOf(
                """{"m":"notify","id":"notification.completed","title":"Görev tamamlandı","body":"Görev: Отчёт","tag":"tag-1","task":"Отчёт","open":1}""",
            ),
        )
        // Пустая, пробельная или не-строка — отсутствие названия: значение годится только строкой,
        // optString превратил бы true в «true», а на устройстве JSON null — в «null».
        for (absent in listOf<Any>("", "   ", JSONObject.NULL, 1, true, JSONObject())) {
            assertEquals(
                "название задачи собрано из значения $absent",
                completedEvent("notification.completed", null),
                shimNotify("notification.completed", absent),
            )
        }
    }

    @Test
    fun invalidNotifyIdIsNull() {
        val invalid = listOf<Any>(
            // не проходят шаблон ^[a-z][A-Za-z0-9_.]{0,63}$
            "",
            "Notification.completed",
            "_private",
            ".dotted",
            "1digit",
            "notif ication",
            "notification.completed\n",
            "notification-completed",
            "notification/completed",
            "notification[0]",
            "\u0430bc", // кириллическая «а» вместо латинской
            "n".repeat(65),
            // не строки: optString дал бы из true и false строки, подходящие под шаблон
            1,
            1.5,
            true,
            false,
            JSONObject.NULL,
            JSONObject(),
        )
        // Неверный id отбрасывается и не мешает разбору остальных полей.
        for (bad in invalid) {
            assertEquals("принят id «$bad»", completedEvent(null, "Отчёт"), shimNotify(bad, "Отчёт"))
        }
        assertEquals("не принят id длиной 64 символа", "n".repeat(64), shimNotify("n".repeat(64), "Отчёт").id)
        assertEquals(
            "не принят id с точкой, цифрой, подчёркиванием и заглавной после первой буквы",
            "a.B9_c",
            shimNotify("a.B9_c", "Отчёт").id,
        )
    }

    @Test
    fun longTaskTitleIsTruncatedWithoutSplittingSurrogatePair() {
        val emoji = "\uD83D\uDE00" // U+1F600: два char, суррогатная пара
        assertEquals(
            "название задачи длиннее 256 символов",
            "t".repeat(256),
            shimNotify("notification.completed", "t".repeat(300)).taskTitle,
        )
        assertEquals(
            "название ровно 256 символов обрезано",
            "t".repeat(256),
            shimNotify("notification.completed", "t".repeat(256)).taskTitle,
        )
        // Старшая половина пары стоит 256-й: уходит вместе с младшей, чтобы не оставить одиночный суррогат.
        assertEquals(
            "суррогатная пара разрезана на границе",
            "t".repeat(255),
            shimNotify("notification.completed", "t".repeat(255) + emoji + "x").taskTitle,
        )
        // Пара целиком внутри предела: 254 символа и пара дают ровно 256.
        assertEquals(
            "целая пара внутри предела отброшена",
            "t".repeat(254) + emoji,
            shimNotify("notification.completed", "t".repeat(254) + emoji + "x").taskTitle,
        )
    }

    @Test
    fun shimFieldsDoNotDisturbOtherFields() {
        val notify = notifyOf(
            """{"m":"notify","id":"notification.completed","task":"${"t".repeat(300)}","title":"${"n".repeat(300)}","body":"${"b".repeat(3000)}","tag":"${"g".repeat(200)}","open":0}""",
        )
        assertEquals("заголовок длиннее 256 символов", "n".repeat(256), notify.title)
        assertEquals("текст длиннее 2048 символов", "b".repeat(2048), notify.body)
        assertEquals("тег длиннее 128 символов", "g".repeat(128), notify.tag)
        assertEquals("признак открытого чата", false, notify.originOpen)
        assertEquals("название задачи длиннее 256 символов", "t".repeat(256), notify.taskTitle)
    }

    @Test
    fun parsesSessionStats() {
        assertEquals(BridgeMessage.Stats(2, 1), BridgeProtocol.parse("""{"m":"stats","active":2,"attention":1}"""))
    }

    @Test
    fun statsClampNegativeAndHuge() {
        fun statsOf(active: Any, attention: Any): BridgeMessage.Stats? =
            BridgeProtocol.parse(JSONObject().put("m", "stats").put("active", active).put("attention", attention).toString())
                as BridgeMessage.Stats?

        assertEquals("отрицательное и огромное числа", BridgeMessage.Stats(0, 9999), statsOf(-3, 10_000_000_000L))
        assertEquals("отсутствующие поля", BridgeMessage.Stats(0, 0), statsOf(JSONObject.NULL, JSONObject.NULL))
    }


    @Test
    fun parsesPageLink() {
        assertEquals(BridgeMessage.Link(true), BridgeProtocol.parse("""{"m":"link","on":1}"""))
        assertEquals(BridgeMessage.Link(false), BridgeProtocol.parse("""{"m":"link","on":0}"""))
    }

    @Test
    fun pageLinkNeedsKnownFlag() {
        fun linkOf(on: Any?): BridgeMessage.Link? =
            BridgeProtocol.parse(JSONObject().put("m", "link").put("on", on).toString()) as BridgeMessage.Link?

        assertEquals("отсутствующий флаг", null, linkOf(JSONObject.NULL))
        assertEquals("постороннее значение", null, linkOf(2))
        assertEquals("отрицательное значение", null, linkOf(-1))
    }

    private fun iconOf(json: String): BridgeMessage.Icon? = BridgeProtocol.parse(json) as BridgeMessage.Icon?

    /** Образец сообщений значка: тот же файл читает харнесс шима и сверяет с ним то, что шим отправляет. */
    private fun iconFixture(): JSONArray =
        JSONArray(javaClass.getResourceAsStream("/icon-messages.json")?.bufferedReader()?.readText() ?: "")

    @Test
    fun pageIconMessagesAreAccepted() {
        // Договор с шимом: сообщения, с которыми харнесс сверяет отправку шима, мост обязан принять.
        val fixture = iconFixture()
        assertTrue("образец сообщений значка не прочитан", fixture.length() >= 2)
        val parsed = (0 until fixture.length()).map {
            BridgeProtocol.parse(fixture.getJSONObject(it).toString()) as? BridgeMessage.Icon
        }
        assertEquals(
            listOf(BridgeMessage.Icon("success", null, 0xFF16A34A.toInt())),
            parsed.filter { it?.color != null },
        )
        // Шесть значков — активный чат и пять состояний, в порядке отправки шима.
        assertEquals(
            listOf("smartphone", "message-circle-question-mark", "shield-question-mark", "clock-alert", "loader-circle", "triangle-alert"),
            parsed.filter { it?.nodes != null }.map { it?.name },
        )
        // Служебный ключ React мост не переносит; контуры — данные бандлов вендора.
        assertEquals(
            listOf(
                BridgeMessage.IconNode("rect", mapOf("width" to "14", "height" to "20", "x" to "5", "y" to "2", "rx" to "2", "ry" to "2")),
                BridgeMessage.IconNode("path", mapOf("d" to "M12 18h.01")),
            ),
            parsed.filter { it?.nodes != null }[0]?.nodes,
        )
        assertEquals(
            listOf("M21 12a9 9 0 1 1-6.219-8.56"),
            parsed.filter { it?.nodes != null }[4]?.nodes?.map { it.attrs["d"] },
        )
    }

    @Test
    fun iconColorIsArgb() {
        assertEquals(
            BridgeMessage.Icon("success", null, 0xFF1E8A3E.toInt()),
            iconOf("""{"m":"icon","name":"success","color":"#1e8a3e"}"""),
        )
    }

    @Test
    fun iconColorNeedsLowerHex() {
        assertEquals(BridgeMessage.Icon("success", null, 0xFF112233.toInt()), iconOf("""{"m":"icon","name":"success","color":"#112233"}"""))
        for (color in listOf("#1E8A3E", "#1e8a3", "#1e8a3e00", "rgb(30, 138, 62)", "1e8a3e", "", "   ")) {
            assertNull("принят цвет «$color»", iconOf("""{"m":"icon","name":"success","color":"$color"}"""))
        }
        assertNull("принят цвет числом", iconOf("""{"m":"icon","name":"success","color":20023742}"""))
        assertNull("принят отсутствующий цвет", iconOf("""{"m":"icon","name":"success","color":null}"""))
    }

    @Test
    fun parsesIconNodes() {
        // Узлы значка smartphone — парами [тег, атрибуты], как у lucide; React-овский key в атрибутах не мешает.
        assertEquals(
            BridgeMessage.Icon(
                "smartphone",
                listOf(
                    BridgeMessage.IconNode(
                        "rect",
                        mapOf("width" to "14", "height" to "20", "x" to "5", "y" to "2", "rx" to "2", "ry" to "2"),
                    ),
                    BridgeMessage.IconNode("path", mapOf("d" to "M12 18h.01")),
                ),
                null,
            ),
            iconOf(
                """{"m":"icon","name":"smartphone","nodes":[["rect",{"width":"14","height":"20","x":"5","y":"2","rx":"2","ry":"2","key":"1yt0o3"}],["path",{"d":"M12 18h.01","key":"mhygvu"}]]}""",
            ),
        )
    }

    @Test
    fun iconNameMustBePlain() {
        val nodes = """{"m":"icon","name":"NAME","nodes":[["path",{"d":"M1 2"}]]}"""
        assertEquals(
            BridgeMessage.Icon("loader-circle", listOf(BridgeMessage.IconNode("path", mapOf("d" to "M1 2"))), null),
            iconOf(nodes.replace("NAME", "loader-circle")),
        )
        for (name in listOf("", "Smartphone", "smart_phone", "phone ", "-phone", "a".repeat(33), "смартфон")) {
            assertNull("принято имя «$name»", iconOf(nodes.replace("NAME", name)))
        }
        assertEquals("a".repeat(32), iconOf(nodes.replace("NAME", "a".repeat(32)))?.name)
    }

    @Test
    fun iconNeedsExactlyOnePayload() {
        assertEquals(BridgeMessage.Icon("x", null, 0xFF112233.toInt()), iconOf("""{"m":"icon","name":"x","color":"#112233"}"""))
        assertNull(
            "приняты и контуры, и цвет",
            iconOf("""{"m":"icon","name":"x","nodes":[["path",{"d":"M1 2"}]],"color":"#112233"}"""),
        )
        assertNull("принято сообщение без груза", iconOf("""{"m":"icon","name":"x"}"""))
        assertNull("принят null вместо узлов рядом с цветом", iconOf("""{"m":"icon","name":"x","nodes":null,"color":"#112233"}"""))
        assertNull(
            "принят null вместо цвета рядом с узлами",
            iconOf("""{"m":"icon","name":"x","nodes":[["path",{"d":"M1 2"}]],"color":null}"""),
        )
    }

    @Test
    fun iconRejectsBrokenNodes() {
        val node = """["path",{"d":"M1 2"}]"""
        // Граница: 16 узлов проходят, 17 — уже битое сообщение.
        val sixteen = """{"m":"icon","name":"x","nodes":[${List(16) { node }.joinToString(",")}]}"""
        assertEquals(16, iconOf(sixteen)?.nodes?.size)
        val broken = listOf(
            """{"m":"icon","name":"x","nodes":[${List(17) { node }.joinToString(",")}]}""",
            """{"m":"icon","name":"x","nodes":[]}""",
            """{"m":"icon","name":"x","nodes":[["path"]]}""",
            """{"m":"icon","name":"x","nodes":[["path",null]]}""",
            """{"m":"icon","name":"x","nodes":[["path",{"d":"M1 2"},"extra"]]}""",
            """{"m":"icon","name":"x","nodes":[["path",{"d":"M1 2"}],"path"]}""",
            """{"m":"icon","name":"x","nodes":[{"tag":"path","attrs":{"d":"M1 2"}}]}""",
            """{"m":"icon","name":"x","nodes":[["script",{"d":"M1 2"}]]}""",
            """{"m":"icon","name":"x","nodes":[["path",{"d":"M12 18 alert(1)"}]]}""",
            """{"m":"icon","name":"x","nodes":[["path",{"d":"${"M".repeat(513)}"}]]}""",
            """{"m":"icon","name":"x","nodes":[["polyline",{"points":"1 2 x"}]]}""",
            """{"m":"icon","name":"x","nodes":[["rect",{"width":"abc","height":"4"}]]}""",
            """{"m":"icon","name":"x","nodes":[["circle",{"cx":12,"cy":13,"r":1001}]]}""",
            """{"m":"icon","name":"x","nodes":[["circle",{"cx":12,"cy":13,"r":12e2}]]}""",
        )
        for (json in broken) assertNull("принято битое сообщение: ${json.take(80)}", iconOf(json))
    }

    @Test
    fun iconAcceptsOtherShapes() {
        // Числовые атрибуты могут прийти числами: читаются как строки; отрицательные и дробные — тоже.
        assertEquals(
            BridgeMessage.Icon(
                "x",
                listOf(
                    BridgeMessage.IconNode("circle", mapOf("cx" to "12", "cy" to "13", "r" to "8")),
                    BridgeMessage.IconNode("line", mapOf("x1" to "5", "y1" to "3", "x2" to "2", "y2" to "6")),
                    BridgeMessage.IconNode("polyline", mapOf("points" to "22 7 13.5 15.5 8.5 10.5 2 17")),
                    BridgeMessage.IconNode("ellipse", mapOf("cx" to "-.48", "cy" to "0", "rx" to "9", "ry" to "3")),
                    BridgeMessage.IconNode(
                        "rect",
                        mapOf("x" to "2", "y" to "4", "width" to "20", "height" to "16", "rx" to ".5"),
                    ),
                ),
                null,
            ),
            iconOf(
                """
                {"m":"icon","name":"x","nodes":[
                  ["circle",{"cx":12,"cy":13,"r":8,"key":"3y4lt7"}],
                  ["line",{"x1":5,"y1":3,"x2":2,"y2":6}],
                  ["polyline",{"points":"22 7 13.5 15.5 8.5 10.5 2 17"}],
                  ["ellipse",{"cx":"-.48","cy":0,"rx":9,"ry":3}],
                  ["rect",{"x":2,"y":4,"width":20,"height":16,"rx":".5"}]
                ]}
                """,
            ),
        )
    }

    @Test
    fun parsesActiveChats() {
        assertEquals(
            BridgeMessage.Statuses(
                listOf(ActiveChat("sess-a", "Альфа", StatusKind.ERROR), ActiveChat("sess-b", "Бета", StatusKind.RUNNING)),
            ),
            BridgeProtocol.parse(
                """{"m":"status","items":[{"id":"sess-a","title":"Альфа","code":"error"},{"id":"sess-b","title":"Бета","code":"running"}]}""",
            ),
        )
        // Пустой список — тоже сообщение: чатов в работе не осталось.
        assertEquals(BridgeMessage.Statuses(emptyList()), BridgeProtocol.parse("""{"m":"status","items":[]}"""))
    }

    @Test
    fun backgroundFlagIsReadOnlyForRunningChat() {
        fun backgroundOf(code: String, flag: String = ""): Boolean {
            val message = BridgeProtocol.parse(
                """{"m":"status","items":[{"id":"sess-a","title":"Альфа","code":"$code"$flag}]}""",
            )
            return (message as BridgeMessage.Statuses).items.single().background
        }
        // Признак фоновой работы — подсказка для показа: годится только у работающего чата и только числом,
        // равным 1, — нецелое усечением в «есть» не превращается.
        assertTrue(backgroundOf("running", ""","bg":1"""))
        assertTrue(backgroundOf("running", ""","bg":1.0"""))
        for (flag in listOf("", ""","bg":0""", ""","bg":1.5""", ",\"bg\":\"1\"", ",\"bg\":true")) {
            assertFalse("признак фона прочитан там, где его нет: «$flag»", backgroundOf("running", flag))
        }
        assertFalse(backgroundOf("error", ""","bg":1"""))
        assertFalse(backgroundOf("input", ""","bg":1"""))
    }

    @Test
    fun activeChatMustBeWhole() {
        for (items in listOf(
            """[{"id":"sess-a","code":"running"}]""",
            """[{"id":"sess-a","title":"  ","code":"running"}]""",
            """[{"id":"sess-a","title":"Альфа","code":"done"}]""",
            """[{"id":"bad id","title":"Альфа","code":"running"}]""",
            """[{"title":"Альфа","code":"running"}]""",
            """["sess-a"]""",
        )) {
            assertNull("битый элемент принят: $items", BridgeProtocol.parse("""{"m":"status","items":$items}"""))
        }
        assertNull(BridgeProtocol.parse("""{"m":"status"}"""))
    }

    @Test
    fun activeChatsAreCapped() {
        val chat = { it: Int -> """{"id":"sess-$it","title":"Чат $it","code":"running"}""" }
        assertNull("список сверх предела принят", BridgeProtocol.parse("""{"m":"status","items":[${(1..25).joinToString(",", transform = chat)}]}"""))
        assertEquals(24, (BridgeProtocol.parse("""{"m":"status","items":[${(1..24).joinToString(",", transform = chat)}]}""") as BridgeMessage.Statuses).items.size)
    }

    @Test
    fun failCarriesPageFailureReason() {
        assertEquals(
            BridgeMessage.PageFailure("session-not-found"),
            BridgeProtocol.parse("""{"m":"fail","reason":"session-not-found"}"""),
        )
    }

    @Test
    fun failWithoutReasonMeansScreenGone() {
        assertEquals(BridgeMessage.PageFailure(null), BridgeProtocol.parse("""{"m":"fail"}"""))
        assertEquals(BridgeMessage.PageFailure(null), BridgeProtocol.parse("""{"m":"fail","reason":null}"""))
    }

    @Test
    fun failDropsReasonOfForeignForm() {
        assertEquals(
            BridgeMessage.PageFailure(null),
            BridgeProtocol.parse("""{"m":"fail","reason":"Session Not Found"}"""),
        )
        assertEquals(
            BridgeMessage.PageFailure(null),
            BridgeProtocol.parse("""{"m":"fail","reason":"session.not.found"}"""),
        )
    }

    private fun styleOf(fields: String): BridgeMessage.Style? =
        BridgeProtocol.parse("""{"m":"style",$fields}""") as? BridgeMessage.Style

    // Обязательные поля отчёта о стиле страницы: палитра zai-light, размер шрифта страницы 14 px.
    private val styleFields = """"text":"#FF171717","surface":"#FFFFFFFF","base":14,"small":12"""

    private fun sizesOf(base: String, small: String): Pair<Int?, Int?>? =
        styleOf(""""text":"#FF171717","surface":"#FFFFFFFF","base":$base,"small":$small""")?.let { it.base to it.small }

    @Test
    fun parsesPageStyle() {
        // Оба столбца таблицы раздела 4.2 спецификации 7.22: цвет — восемь цифр AARRGGBB, размеры — числа.
        assertEquals(
            BridgeMessage.Style(text = 0xFFF5F5F5L, surface = 0xFF2B2B2BL, base = 14, small = 12, muted = 0x99D4D4D4L),
            styleOf(""""text":"#FFF5F5F5","muted":"#99D4D4D4","surface":"#FF2B2B2B","base":14,"small":12"""),
        )
        assertEquals(
            BridgeMessage.Style(text = 0xFF171717L, surface = 0xFFFFFFFFL, base = 14, small = 12, muted = 0xB3171717L),
            styleOf("$styleFields,\"muted\":\"#B3171717\""),
        )
    }

    @Test
    fun pageStyleSizesFollowPageFont() {
        // Размер шрифта страницы 18 и 12 px: малый — на два меньше; пределы 8 и 40 включительны.
        assertEquals(18 to 16, sizesOf("18", "16"))
        assertEquals(12 to 10, sizesOf("12", "10"))
        assertEquals(8 to 40, sizesOf("8", "40"))
        for (sizes in listOf("7" to "41", "7.5" to "12", "14" to "40.5")) {
            assertNull("размер вне 8..40 принят: ${sizes.first}, ${sizes.second}", sizesOf(sizes.first, sizes.second))
        }
    }

    @Test
    fun pageStyleSizeMustBeANumber() {
        for (size in listOf("\"14\"", "null", "true", "{}")) {
            assertNull("базовый размер не числом принят: $size", sizesOf(size, "12"))
            assertNull("малый размер не числом принят: $size", sizesOf("14", size))
        }
        assertNull("стиль без размеров принят", styleOf(""""text":"#FF171717","surface":"#FFFFFFFF""""))
    }

    @Test
    fun pageStyleColorsMustBeArgb() {
        for (color in listOf("\"#171717\"", "\"#FFFF171717\"", "\"#GG171717\"", "\"rgb(23, 23, 23)\"", "null", "171717")) {
            assertNull(
                "цвет текста не того вида принят: $color",
                styleOf(""""text":$color,"surface":"#FFFFFFFF","base":14,"small":12"""),
            )
            assertNull(
                "цвет фона не того вида принят: $color",
                styleOf(""""text":"#FF171717","surface":$color,"base":14,"small":12"""),
            )
        }
        assertNull("стиль без цвета текста принят", styleOf(""""surface":"#FFFFFFFF","base":14,"small":12"""))
        assertNull("стиль без цвета фона принят", styleOf(""""text":"#FF171717","base":14,"small":12"""))
        // Буквы цифр — в любом регистре.
        assertEquals(0xFF171717L, styleOf(""""text":"#ff171717","surface":"#FfFfFfFf","base":14,"small":12""")?.text)
    }

    @Test
    fun pageStyleMutedColorIsOptional() {
        // Без приглушённого цвета сообщение годно: строка имени возьмёт цвет темы приложения.
        assertEquals(
            BridgeMessage.Style(text = 0xFF171717L, surface = 0xFFFFFFFFL, base = 14, small = 12, muted = null),
            styleOf(styleFields),
        )
        // Не того вида или null — читается как отсутствующий, остальное сообщение остаётся годным.
        for (muted in listOf("\"muted\":\"#171717\"", "\"muted\":null")) {
            assertEquals(
                BridgeMessage.Style(text = 0xFF171717L, surface = 0xFFFFFFFFL, base = 14, small = 12, muted = null),
                styleOf("$styleFields,$muted"),
            )
        }
    }

    @Test
    fun oversizedPageStyleIsNull() {
        assertNull(BridgeProtocol.parse("""{"m":"style",$styleFields,"pad":"${"x".repeat(4096)}"}"""))
    }
}
