package ru.obutrimov.zcodeagent.bridge

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.obutrimov.zcodeagent.settings.AppSettings

/** Проводка настройки шима: configure несёт признак переднего плана (пункт 7.29) и блокировку телеметрии (пункт 7.35). */
class ShimConfigTest {

    @Test
    fun configureScriptCarriesForeground() {
        val settings = AppSettings()
        val on = ShimConfig.configureScript(settings, foreground = true)
        val off = ShimConfig.configureScript(settings, foreground = false)
        assertTrue("конфиг переднего плана не несёт признак: $on", on.contains("\"foreground\":true"))
        assertTrue("конфиг фона не несёт признак: $off", off.contains("\"foreground\":false"))
    }

    @Test
    fun configureScriptCarriesTelemetryBlock() {
        val on = ShimConfig.configureScript(AppSettings(blockTelemetry = true), foreground = false)
        val off = ShimConfig.configureScript(AppSettings(blockTelemetry = false), foreground = false)
        assertTrue("включённая блокировка не передана в configure: $on", on.contains("\"blockTelemetry\":true"))
        assertFalse("выключенная блокировка передана включённой: $off", off.contains("\"blockTelemetry\":true"))
    }
}
