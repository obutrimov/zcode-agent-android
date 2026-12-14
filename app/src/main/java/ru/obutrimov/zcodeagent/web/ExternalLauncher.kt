package ru.obutrimov.zcodeagent.web

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.net.toUri
import ru.obutrimov.zcodeagent.diag.Diag
import java.net.URISyntaxException

/**
 * Переходы за пределы WebView: внешние http(s) — Custom Tabs, прочие схемы —
 * системный Intent. Не-http схемы в Custom Tabs не попадают никогда.
 */
object ExternalLauncher {

    /** Внутри полей diag только хост, без URL и query. */
    fun openExternal(context: Context, url: String) {
        val uri = url.toUri()
        val host = uri.host
        val intent = Intent(Intent.ACTION_VIEW, uri)
        val resolved = intent.resolveActivity(context.packageManager) != null

        Diag.event("nav_external", mapOf("host" to host))
        if (!resolved) return

        try {
            CustomTabsIntent.Builder()
                .setShowTitle(true)
                .build()
                .launchUrl(context, uri)
        } catch (_: ActivityNotFoundException) {
            try {
                context.startActivity(intent)
            } catch (_: ActivityNotFoundException) {
                // Цель исчезла между resolveActivity и запуском: выхода нет.
            }
        }
    }

    /**
     * Не-http схема (`mailto:`, `market:`, кастомная): только системный обработчик.
     * Явный компонент из URL отбрасывается — веб-страница не должна запускать
     * произвольный компонент; категория BROWSABLE добавляется, как в официальном
     * примере WebViewClient.
     */
    fun openScheme(context: Context, rawUrl: String) {
        val scheme = rawUrl.substringBefore(':').lowercase()
        val intent = try {
            Intent.parseUri(rawUrl, Intent.URI_INTENT_SCHEME)
        } catch (_: URISyntaxException) {
            Diag.event("scheme_system", mapOf("scheme" to scheme, "ok" to false))
            return
        }

        // Явно объявленные категории без BROWSABLE означают, что переход не
        // предназначен для просмотра: такой Intent не запускаем.
        val declaredCategories = intent.categories
        if (declaredCategories != null && Intent.CATEGORY_BROWSABLE !in declaredCategories) {
            Diag.event("scheme_system", mapOf("scheme" to scheme, "ok" to false))
            return
        }

        intent.addCategory(Intent.CATEGORY_BROWSABLE)
        intent.setComponent(null)
        intent.selector = null

        if (intent.resolveActivity(context.packageManager) == null) {
            Diag.event("scheme_system", mapOf("scheme" to scheme, "ok" to false))
            return
        }

        val launched = try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
        Diag.event("scheme_system", mapOf("scheme" to scheme, "ok" to launched))
    }
}
