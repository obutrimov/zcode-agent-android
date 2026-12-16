package ru.obutrimov.zcodeagent.web

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Структурные инварианты диалога выбора чата по отсылке: Compose в JVM не исполняется, поэтому вид строки,
 * порядок очистки кандидатов и проводка проверяются по исходникам — как в ChatRowStructureTest.
 */
class RefPickerDialogTest {

    @Test
    fun titleResourceExists() {
        val strings = source("src/main/res/values/strings.xml")

        assertTrue("нет ресурса chat_refs_title", strings.contains("name=\"chat_refs_title\""))
        assertTrue(
            "заголовок диалога должен быть «Какой чат открыть?»",
            strings.contains(">Какой чат открыть?</string>"),
        )
    }

    @Test
    fun dialogUsesPageTitleColorsAndCloseButton() {
        val source = refPickerSource()

        assertTrue("заголовок должен браться из chat_refs_title", source.contains("R.string.chat_refs_title"))
        assertTrue("стиль заголовка — из стиля страницы", source.contains("listTitleStyle(page)"))
        assertTrue("цвета диалога — из стиля страницы", source.contains("listColors("))
        assertTrue("цвета кнопки — из стиля страницы", source.contains("listButtonColors(page)"))
        assertTrue("кнопка закрытия — action_close", source.contains("R.string.action_close"))
    }

    @Test
    fun dialogListsCandidatesInLazyColumn() {
        val source = refPickerSource()

        assertTrue("кандидаты должны быть ленивым списком", source.contains("LazyColumn"))
        assertFalse(
            "у диалога отсылок нет пустого состояния — остаётся пустая клетка",
            source.contains("chats_active_empty"),
        )
    }

    @Test
    fun rowsCarryProjectStatusAndTwoLines() {
        val source = refPickerSource()

        assertTrue("строка должна получать проект кандидата", source.contains("project = ref.project"))
        assertTrue(
            "клетка состояния — rowStatusOf по активному списку",
            source.contains("status = rowStatusOf(ref, current, active)"),
        )
        assertTrue("строка двухстрочная: проект и название", source.contains("oneLine = false"))
    }

    @Test
    fun rowsFollowTitleScrollAndIconSettings() {
        val source = refPickerSource()

        assertTrue(
            "прокрутка названия — по настройке",
            source.contains("titleScroll = if (autoScrollTitles) titleScrollSpeed else null"),
        )
        assertTrue("значок фона — по настройке", source.contains("backgroundIcon = backgroundIcon"))
        assertTrue("миниатюра — по настройке", source.contains("showStatusMiniature = showStatusMiniature"))
    }

    @Test
    fun mainScreenOpensRefsFromChatState() {
        val source = source("src/main/java/ru/obutrimov/zcodeagent/web/MainScreen.kt")

        assertTrue("MainScreen должен собирать ChatState.references", source.contains("ChatState.references"))
        assertTrue(
            "открытие — эффектом по списку кандидатов",
            source.contains("LaunchedEffect(references)"),
        )
        assertTrue(
            "непустой список открывает ChatDialog.REFS",
            source.contains("dialogs.show(ChatDialog.REFS)"),
        )
    }

    @Test
    fun mainScreenClearsRefsBeforeHideAndPick() {
        val source = source("src/main/java/ru/obutrimov/zcodeagent/web/MainScreen.kt")
        val branch = source.substringAfter("ChatDialog.REFS ->", "")
        assertTrue("ветки ChatDialog.REFS нет", branch.isNotEmpty())

        val pick = branch.indexOf("onPickReference(ref)")
        assertTrue("выбор строки должен вызывать onPickReference", pick >= 0)
        val clearBeforePick = branch.lastIndexOf("ChatState.clearRefs()", pick)
        val hideBeforePick = branch.lastIndexOf("dialogs.hide()", pick)
        assertTrue("выбор строки должен сначала очищать кандидатов", clearBeforePick >= 0)
        assertTrue("при выборе hide идёт после clearRefs", hideBeforePick > clearBeforePick)

        val close = branch.indexOf("onClose")
        assertTrue("у диалога должен быть onClose", close >= 0)
        val clearAfterClose = branch.indexOf("ChatState.clearRefs()", close)
        val hideAfterClose = branch.indexOf("dialogs.hide()", clearAfterClose)
        assertTrue("закрытие должно очищать кандидатов", clearAfterClose >= 0)
        assertTrue("при закрытии hide идёт после clearRefs", hideAfterClose > clearAfterClose)
    }

    @Test
    fun webViewHolderRoutesRefsToChatState() {
        val source = source("src/main/java/ru/obutrimov/zcodeagent/web/WebViewHolder.kt")

        assertTrue("WebViewHolder должен передать onRefs в мост", source.contains("onRefs = {"))
        assertTrue("кандидаты должны попадать в ChatState", source.contains("ChatState.onRefs("))
    }

    @Test
    fun mainActivityOpensReferenceThroughSwitchChat() {
        val source = source("src/main/java/ru/obutrimov/zcodeagent/MainActivity.kt")

        assertTrue("MainActivity должен передать onPickReference", source.contains("onPickReference"))
        assertTrue(
            "переход по отсылке — switchChat с видом reference",
            source.contains("switchChat(ref, \"reference\")"),
        )
    }

    private fun refPickerSource(): String =
        source("src/main/java/ru/obutrimov/zcodeagent/web/RefPickerDialog.kt")

    /** Исходник или ресурс: каталог тестов — app/, но user.dir бывает и корнем репозитория. */
    private fun source(relative: String): String {
        var dir = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (true) {
            for (candidate in listOf(File(dir, relative), File(dir, "app/$relative"))) {
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile ?: error("$relative не найден от ${System.getProperty("user.dir")}")
        }
    }
}