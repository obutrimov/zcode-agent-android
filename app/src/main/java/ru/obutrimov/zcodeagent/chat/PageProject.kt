package ru.obutrimov.zcodeagent.chat

/**
 * Проект страницы для выбора автоодобрения: [key] — `hostId::id`; пустая строка — чаты вне проектов
 * («Задачи»), [name] — имя проекта из дерева страницы.
 */
data class PageProject(val key: String, val name: String)