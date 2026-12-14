package ru.obutrimov.zcodeagent.session

import java.net.URI
import ru.obutrimov.zcodeagent.contract.ZcodeContract
import ru.obutrimov.zcodeagent.link.LinkParseResult
import ru.obutrimov.zcodeagent.link.LinkParser

/** Решение о принятии адреса страницы в качестве сохранённой ссылки. */
sealed interface LinkAdoption {

    /** Адрес не заменяет сохранённую ссылку. */
    data object NotAdopted : LinkAdoption

    /** Адрес заменяет сохранённую ссылку: [link] — нормализованный адрес без фрагмента. */
    data class Adopted(val link: String) : LinkAdoption
}

/** Принятый адрес страницы: новая сохранённая ссылка и имена изменившихся параметров для диагностики. */
data class AcceptedLink(val link: String, val changed: String)

/**
 * Правило принятия ссылки: заменяет ли адрес страницы [pageUrl] сохранённую ссылку [savedLink].
 * [LinkParser] даёт схему, хост, порт, наличие sid и запрос без фрагмента; путь он не проверяет,
 * поэтому страница удалённого управления узнаётся здесь по [ZcodeContract.PATH_PREFIX] с завершающим /
 * или без. [savedLink] — null, если сохранённой ссылки нет; [mainFrameFailed] — страница по адресу
 * не принята из-за ошибки основного фрейма. Совпадающий адрес не принимается.
 */
fun decideLinkAdoption(
    enabled: Boolean,
    savedLink: String?,
    pageUrl: String,
    mainFrameFailed: Boolean,
): LinkAdoption {
    if (!enabled || mainFrameFailed || savedLink == null) return LinkAdoption.NotAdopted
    val link = (LinkParser.parse(pageUrl) as? LinkParseResult.Valid)?.link?.url ?: return LinkAdoption.NotAdopted
    val path = runCatching { URI(link).rawPath }.getOrNull() ?: return LinkAdoption.NotAdopted
    if (path != ZcodeContract.PATH_PREFIX && path != ZcodeContract.PATH_PREFIX + "/") return LinkAdoption.NotAdopted
    return if (link == savedLink) LinkAdoption.NotAdopted else LinkAdoption.Adopted(link)
}

/**
 * Поле changed события link_adopted для перехода [savedLink] → [adoptedLink]: имена изменившихся
 * параметров из app_version, sid, mid, name через запятую; если изменилось иное — other.
 * Значения сравниваются как записаны, без декодирования: различие одного значения в кодировании
 * даёт лишнее имя в диагностике, на принятие ссылки не влияет.
 */
fun changedLinkParams(savedLink: String, adoptedLink: String): String {
    val before = rawParams(savedLink)
    val after = rawParams(adoptedLink)
    val changed = NAMED_LINK_PARAMS.filter { before[it] != after[it] }.toMutableList()
    // Различие только в форме записи ссылки (завершающая косая черта пути) — менялось иное.
    val otherChanged = savedLink != adoptedLink &&
        (before == after || (before.keys + after.keys).any { it !in NAMED_LINK_PARAMS && before[it] != after[it] })
    if (otherChanged) changed += "other"
    return changed.joinToString(",")
}

/**
 * Решение [decideLinkAdoption] для адреса, который страница отдала после загрузки или смены без
 * перезагрузки, вместе с полем changed события link_adopted: null — настройка выключена, сохранённой
 * ссылки нет или адрес её не заменяет.
 */
fun acceptPageLink(enabled: Boolean, savedLink: String?, pageUrl: String): AcceptedLink? {
    if (!enabled || savedLink == null) return null
    return when (val decision = decideLinkAdoption(enabled, savedLink, pageUrl, mainFrameFailed = false)) {
        LinkAdoption.NotAdopted -> null
        is LinkAdoption.Adopted -> AcceptedLink(decision.link, changedLinkParams(savedLink, decision.link))
    }
}

// Параметры ссылки, которые диагностика называет по имени; прочие меняются под именем other.
private val NAMED_LINK_PARAMS = listOf("app_version", "sid", "mid", "name")

/** Параметры запроса ссылки в сыром виде: имя до первого = и значение после него. */
private fun rawParams(link: String): Map<String, String> {
    val query = link.substringAfter('?', "").substringBefore('#')
    val params = LinkedHashMap<String, String>()
    for (pair in query.split('&')) {
        if (pair.isEmpty()) continue
        val name = pair.substringBefore('=')
        if (name !in params) params[name] = pair.substringAfter('=', "")
    }
    return params
}
