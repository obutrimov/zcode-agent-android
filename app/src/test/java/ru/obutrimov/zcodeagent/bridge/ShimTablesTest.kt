package ru.obutrimov.zcodeagent.bridge

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.obutrimov.zcodeagent.R
import ru.obutrimov.zcodeagent.contract.ZcodeShim
import ru.obutrimov.zcodeagent.notify.VendorNotificationResources
import ru.obutrimov.zcodeagent.notify.VendorTables
import ru.obutrimov.zcodeagent.web.shimScript

/**
 * Заголовки и префиксы страницы приходят шиму из ресурсов приложения — скриптом таблиц перед шимом; в тексте
 * самого шима переводов страницы нет. Шим ставится в документ только вместе с таблицами.
 */
class ShimTablesTest {

    private val tables: VendorTables = VendorNotificationResources.tables()

    @Test
    fun tablesScriptCarriesListsVerbatim() {
        val script = ZcodeShim.tablesScript(tables.needsInput, tables.bodyPrefixes)
        assertTrue("скрипт начинается присваиванием window.ZcodeShimTables", script.startsWith(PREFIX))
        assertTrue("скрипт — один оператор", script.endsWith(";") && !script.contains("\n"))
        val json = JSONObject(script.removePrefix(PREFIX).removeSuffix(";"))
        assertEquals(tables.needsInput, strings(json.getJSONArray("input")))
        assertEquals(tables.bodyPrefixes, strings(json.getJSONArray("prefixes")))
        // Кавычки, обратная косая черта и перевод строки остаются собой после JSON.
        val tricky = listOf("Кавычки \" и косая \\ , перевод\nстроки, ${'$'} и {x}")
        val escaped = JSONObject(
            ZcodeShim.tablesScript(tricky, emptyList()).removePrefix(PREFIX).removeSuffix(";"),
        )
        assertEquals(tricky, strings(escaped.getJSONArray("input")))
    }

    @Test
    fun scriptAsksForShimArrays() {
        // Ресурсы платформы в JVM недоступны: скрипт получает массивы по идентификатору — сверяются те, что он спрашивает.
        val script = shimScript { id -> arrayOf(id.toString()) }
        val line = script.substringBefore('\n')
        assertTrue("скрипт не начинается таблицами: ${line.take(60)}", line.startsWith(PREFIX))
        val json = JSONObject(line.removePrefix(PREFIX).removeSuffix(";"))
        assertEquals(listOf(R.array.vendor_titles_needs_input.toString()), strings(json.getJSONArray("input")))
        assertEquals(listOf(R.array.vendor_body_prefixes.toString()), strings(json.getJSONArray("prefixes")))
    }

    @Test
    fun tablesComeBeforeShim() {
        val script = ZcodeShim.withTables(tables.needsInput, tables.bodyPrefixes)
        assertTrue("скрипт не начинается таблицами", script.startsWith(PREFIX))
        assertTrue("шим идёт после таблиц", script.endsWith(ZcodeShim.SCRIPT))
    }

    @Test
    fun shimIsInstalledOnlyWithTables() {
        // Точки вставки читаются из дерева источников: WebView в юнит-тесте нет.
        for (name in listOf("WebViewConfig.kt", "PageSetup.kt")) {
            val source = sourceOf("app/src/main/java/ru/obutrimov/zcodeagent/web/$name")
            assertFalse("$name ставит шим без таблиц", source.contains("ZcodeShim.SCRIPT"))
            assertTrue("$name ставит шим не из ресурсов", source.contains(CALL))
        }
    }

    private fun strings(array: JSONArray): List<String> =
        (0 until array.length()).map { array.getString(it) }

    private fun sourceOf(path: String): String {
        val file = generateSequence(java.io.File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
            .take(5)
            .map { java.io.File(it, path) }
            .firstOrNull { it.isFile }
            ?: throw AssertionError("нет файла $path в дереве источников")
        return file.readText()
    }

    private companion object {
        const val PREFIX = "window.ZcodeShimTables = "
        const val CALL = "shimScript(webView.resources::getStringArray)"
    }
}