package ru.obutrimov.zcodeagent.link

/** Решение по текстам, прочтанным в кадре сканера QR. */
sealed interface ScanDecision {
    /** Прочтана годная ссылка подключения: подключиться. */
    data class Connect(val url: String) : ScanDecision

    /** Прочтана ссылка, которую валидатор не принял: показать причину и продолжать сканировать. */
    data class Rejected(val reason: LinkError, val text: String) : ScanDecision

    /** Ссылки подключения в кадре нет: молча продолжать. */
    data object Ignore : ScanDecision
}

// По этому признаку текст считается ссылкой; прочее (Wi-Fi, визитка, свободный текст) сканер не обсуждает.
private val LINK_SHAPE = Regex("^[A-Za-z][A-Za-z0-9+.-]*://")

/**
 * Решение по кадру: годная ссылка — первая среди годных, иначе причина отказа первой непринятой ссылки,
 * иначе [ScanDecision.Ignore]. Непринятая ссылка не закрывает годную в том же кадре.
 */
fun decideScan(texts: List<String>): ScanDecision {
    var rejected: ScanDecision? = null
    for (raw in texts) {
        val text = raw.trim()
        if (!LINK_SHAPE.containsMatchIn(text)) continue
        when (val result = LinkParser.parse(text)) {
            is LinkParseResult.Valid -> return ScanDecision.Connect(result.link.url)
            is LinkParseResult.Invalid -> {
                if (rejected == null) rejected = ScanDecision.Rejected(result.reason, text)
            }
        }
    }
    return rejected ?: ScanDecision.Ignore
}

/**
 * Пропуск кадров сканера: годная ссылка уходит один раз — дальше кадры не читаются, а отказ по одному и тому же
 * тексту показывается один раз, пока код в кадре тот же.
 */
class ScanGate {
    private var connected = false
    private val reported = HashSet<String>()

    fun accept(texts: List<String>): ScanDecision {
        if (connected) return ScanDecision.Ignore
        val decision = decideScan(texts)
        return when (decision) {
            is ScanDecision.Connect -> {
                connected = true
                decision
            }
            is ScanDecision.Rejected -> if (reported.add(decision.text)) decision else ScanDecision.Ignore
            ScanDecision.Ignore -> ScanDecision.Ignore
        }
    }
}
