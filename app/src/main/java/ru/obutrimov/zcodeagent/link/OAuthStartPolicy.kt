package ru.obutrimov.zcodeagent.link

/**
 * Страница входа начинает OAuth навигацией в той же вкладке. Признак такого
 * начала — уход со страницы приложения на OAuth-хост.
 */
fun opensOAuthWindow(currentUrl: String?, targetUrl: String): Boolean {
    if (currentUrl.isNullOrBlank()) return false
    val currentPage = decideNavigation(currentUrl)
    return currentPage is NavigationDecision.Internal &&
        decideNavigation(targetUrl) is NavigationDecision.InternalOauth
}
