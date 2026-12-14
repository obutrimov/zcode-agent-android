package ru.obutrimov.zcodeagent.link

import ru.obutrimov.zcodeagent.contract.ZcodeContract

/** Allowlist хостов: строгое равенство [ZcodeContract.HOST] или [ZcodeContract.OAUTH_REDIRECT_HOST]. */
fun isTrustedHost(host: String?): Boolean {
    if (host == null) return false
    val normalized = host.lowercase()
    return normalized == ZcodeContract.HOST || normalized == ZcodeContract.OAUTH_REDIRECT_HOST
}
