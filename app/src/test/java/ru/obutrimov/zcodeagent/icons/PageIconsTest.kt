package ru.obutrimov.zcodeagent.icons

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.json.JSONArray
import ru.obutrimov.zcodeagent.bridge.BridgeMessage.IconNode

class PageIconsTest {

    @After
    fun resetHolder() {
        PageIcons.reset()
    }

    // Узлы значка smartphone из бандлов вендора 4.0.0 и 4.2.0.
    private val phone = listOf(
        IconNode("rect", mapOf("width" to "14", "height" to "20", "x" to "5", "y" to "2", "rx" to "2", "ry" to "2")),
        IconNode("path", mapOf("d" to "M12 18h.01")),
    )
    // Контуры smartphone: скруглённый прямоугольник корпуса и точка «домой».
    private val phonePath = listOf(
        "M7 2H17A2 2 0 0 1 19 4V20A2 2 0 0 1 17 22H7A2 2 0 0 1 5 20V4A2 2 0 0 1 7 2Z",
        "M12 18h.01",
    )

    // Узлы значка hourglass из бандлов вендора 4.0.0 и 4.2.0.
    private val hourglass = listOf(
        IconNode("path", mapOf("d" to "M5 22h14")),
        IconNode("path", mapOf("d" to "M5 2h14")),
        IconNode(
            "path",
            mapOf("d" to "M17 22v-4.172a2 2 0 0 0-.586-1.414L12 12l-4.414 4.414A2 2 0 0 0 7 17.828V22"),
        ),
        IconNode(
            "path",
            mapOf("d" to "M7 2v4.172a2 2 0 0 0 .586 1.414L12 12l4.414-4.414A2 2 0 0 0 17 6.172V2"),
        ),
    )

    @Test
    fun builtInPhoneIsThePageIcon() {
        assertEquals(phonePath, PageAssets().paths(PageAssets.ACTIVE_CHAT))
        assertEquals(LucidePaths.of(phone), PageAssets().paths(PageAssets.ACTIVE_CHAT))
        assertTrue(PageAssets().paths("unknown").isEmpty())
    }

    @Test
    fun pageIconWinsOverBuiltIn() {
        assertEquals(listOf("M1 2"), PageAssets(icons = mapOf("smartphone" to listOf("M1 2"))).paths("smartphone"))
        // Значок с другим именем запасной не подменяет.
        assertEquals(phonePath, PageAssets(icons = mapOf("other" to listOf("M1 2"))).paths("smartphone"))
        assertEquals(listOf("M1 2"), PageAssets(icons = mapOf("other" to listOf("M1 2"))).paths("other"))
    }

    @Test
    fun pageColorWinsOverBuiltIn() {
        assertEquals(0xFF16A34A.toInt(), PageAssets().tintArgb(PageAssets.SUCCESS, dark = false))
        assertEquals(0xFF22C55E.toInt(), PageAssets().tintArgb(PageAssets.SUCCESS, dark = true))
        // Цвет страницы действует в обеих темах: тема страницы может не совпадать с системной.
        assertEquals(
            0xFF1E8A3E.toInt(),
            PageAssets(colors = mapOf("success" to 0xFF1E8A3E.toInt())).tintArgb("success", dark = true),
        )
        assertNull(PageAssets().tintArgb("unknown", dark = false))
    }

    @Test
    fun holderKeepsSentAssets() {
        PageIcons.onIcon("smartphone", phone)
        PageIcons.onColor("success", 0xFF1E8A3E.toInt())
        PageIcons.onColor("question", 0xFFF0B100.toInt())
        assertEquals(
            PageAssets(
                icons = mapOf("smartphone" to phonePath),
                colors = mapOf("success" to 0xFF1E8A3E.toInt(), "question" to 0xFFF0B100.toInt()),
            ),
            PageIcons.state.value,
        )
        // Конец сессии возвращает к запасному набору.
        PageIcons.reset()
        assertEquals(PageAssets(), PageIcons.state.value)
    }

    @Test
    fun sentIconReplacesEarlierOne() {
        PageIcons.onIcon("smartphone", phone)
        assertEquals(mapOf("smartphone" to phonePath), PageIcons.state.value.icons)
        PageIcons.onIcon("smartphone", listOf(IconNode("path", mapOf("d" to "M1 2"))))
        assertEquals(mapOf("smartphone" to listOf("M1 2")), PageIcons.state.value.icons)
        // Значок без контура не запоминается: остаётся прежний, а не пустота.
        PageIcons.onIcon("smartphone", listOf(IconNode("path", emptyMap())))
        assertEquals(mapOf("smartphone" to listOf("M1 2")), PageIcons.state.value.icons)
    }

    @Test
    fun builtInStatusIconsAreThePageIcons() {
        // Контуры состояний — данные бандлов: у спиннера один контур, у отложенного — четыре.
        assertEquals(listOf("M21 12a9 9 0 1 1-6.219-8.56"), PageAssets().paths(PageAssets.RUNNING))
        assertEquals(3, PageAssets().paths(PageAssets.INPUT).size)
        assertEquals(4, PageAssets().paths(PageAssets.SNOOZED).size)
        assertEquals(listOf("M12 17h.01"), PageAssets().paths(PageAssets.ERROR).takeLast(1))
        assertEquals(PageAssets.ICONS, PageAssets.BUILTIN.icons.keys)
    }

    @Test
    fun builtInBackgroundIsThePageIcon() {
        val paths = PageAssets().paths(PageAssets.BACKGROUND)

        assertEquals(4, paths.size)
        assertEquals(listOf("M5 22h14"), paths.take(1))
        assertEquals(LucidePaths.of(hourglass), paths)
    }

    @Test
    fun holderKeepsHourglass() {
        PageIcons.onIcon(PageAssets.BACKGROUND, hourglass)

        assertEquals(
            mapOf(PageAssets.BACKGROUND to LucidePaths.of(hourglass)),
            PageIcons.state.value.icons,
        )
    }

    // Узлы значка pin из бандла вендора 4.2.0 (R-043): булавка с иглой.
    private val pin = listOf(
        IconNode("path", mapOf("d" to "M12 17v5")),
        IconNode(
            "path",
            mapOf(
                "d" to
                    "M9 10.76a2 2 0 0 1-1.11 1.79l-1.78.9A2 2 0 0 0 5 15.24V16a1 1 0 0 0 1 1h12a1 1 0 0 0 1-1v-.76a2 2 0 0 0-1.11-1.79l-1.78-.9A2 2 0 0 1 15 10.76V7a1 1 0 0 1 1-1 2 2 0 0 0 0-4H8a2 2 0 0 0 0 4 1 1 0 0 1 1 1z",
            ),
        ),
    )

    @Test
    fun builtInPinIsThePageIcon() {
        assertEquals(LucidePaths.of(pin), PageAssets().paths(PageAssets.PIN))
        assertTrue("у pin нет запасных контуров", PageAssets().paths(PageAssets.PIN).isNotEmpty())
    }

    @Test
    fun holderKeepsPin() {
        PageIcons.onIcon(PageAssets.PIN, pin)

        assertEquals(
            mapOf(PageAssets.PIN to LucidePaths.of(pin)),
            PageIcons.state.value.icons,
        )
    }

    @Test
    fun pinIsTheEighthIconName() {
        assertTrue("pin не входит в набор имён страницы", PageAssets.PIN in PageAssets.ICONS)
    }

    @Test
    fun builtInColorsFollowSystemPalette() {
        assertEquals(0xFFE7000B.toInt(), PageAssets().tintArgb(PageAssets.DESTRUCTIVE, dark = false))
        assertEquals(0xFFFB2C36.toInt(), PageAssets().tintArgb(PageAssets.DESTRUCTIVE, dark = true))
        assertEquals(0xFFD08700.toInt(), PageAssets().tintArgb(PageAssets.WARNING, dark = false))
        assertEquals(0xFFF0B100.toInt(), PageAssets().tintArgb(PageAssets.WARNING, dark = true))
        assertEquals(0xFF00A6F4.toInt(), PageAssets().tintArgb(PageAssets.UNREAD, dark = false))
        assertEquals(0xFF0084D1.toInt(), PageAssets().tintArgb(PageAssets.UNREAD, dark = true))
        // Жёлтый вопроса — yellow-500 страницы, один во всех темах.
        assertEquals(0xFFF0B100.toInt(), PageAssets().tintArgb(PageAssets.QUESTION, dark = false))
        assertEquals(0xFFF0B100.toInt(), PageAssets().tintArgb(PageAssets.QUESTION, dark = true))
    }

    @Test
    fun holderIgnoresUnknownNames() {
        // Шим присылает только известные имена: постороннее не занимает память процесса.
        PageIcons.onIcon("other", listOf(IconNode("path", mapOf("d" to "M1 2"))))
        PageIcons.onColor("other", 0xFF000000.toInt())
        assertEquals(PageAssets(), PageIcons.state.value)
    }
    @Test
    fun builtInIconsMatchTheMessageFixture() {
        // Запасной набор — те же узлы, что в образце сообщений, которым харнесс сверяет отправку шима.
        val fixture = JSONArray(javaClass.getResourceAsStream("/icon-messages.json")?.bufferedReader()?.readText() ?: "")
        val shapes = (0 until fixture.length()).map { fixture.getJSONObject(it) }.filter { it.has("nodes") }
        assertEquals(PageAssets.ICONS, shapes.map { it.getString("name") }.toSet())
        for (message in shapes) {
            val nodes = (0 until message.getJSONArray("nodes").length()).map { at ->
                val node = message.getJSONArray("nodes").getJSONArray(at)
                // Служебный ключ React в запасном наборе не хранится: сверка без него.
                val attrs = node.getJSONObject(1)
                IconNode(
                    node.getString(0),
                    attrs.keys().asSequence().filter { it != "key" }.associateWith { attrs.getString(it) },
                )
            }
            assertEquals(nodes, PageAssets.NODES[message.getString("name")])
        }
    }
}
