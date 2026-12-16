package ru.obutrimov.zcodeagent.chat

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import ru.obutrimov.zcodeagent.diag.Diag

/**
 * Чаты уровня процесса: страница, текущий чат и история открытых чатов — в памяти процесса,
 * избранное ещё и в DataStore. Сообщения шима приходят на главном потоке, там же меняется состояние.
 */
object ChatState {

    // Область создаётся лениво: состояние чатов меняется и без неё, поэтому проверяется юнит-тестами JVM.
    private val scope by lazy { CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate) }
    private val _header = MutableStateFlow(ChatHeader())
    private var started = false
    private var chatOpen = false
    private var current: ChatRef? = null
    private var history = ChatHistory()
    private var favorites = Favorites()
    private var store: FavoritesStore? = null

    val header: StateFlow<ChatHeader> = _header.asStateFlow()

    private val _watched = MutableStateFlow<List<ChatRef>>(emptyList())

    /** Чаты для сверки названий с индексом сессий: избранное, недавние и текущий без повторов. */
    val watched: StateFlow<List<ChatRef>> = _watched.asStateFlow()

    private val _active = MutableStateFlow<List<ActiveChat>>(emptyList())

    /**
     * Чаты в работе и требующие внимания — по дереву задач страницы, все проекты и «Задачи» вне проектов: какое бы
     * пространство ни было открыто, список один. Без дерева (страница грузится) остаётся прежний; конец сессии
     * очищает его.
     */
    val active: StateFlow<List<ActiveChat>> = _active.asStateFlow()

    private val _projects = MutableStateFlow<List<PageProject>>(emptyList())

    /**
     * Проекты страницы для выбора автоодобрения — по дереву задач; без дерева остаётся прежний список. Конец
     * сессии очищает его.
     */
    val projects: StateFlow<List<PageProject>> = _projects.asStateFlow()

    private val _references = MutableStateFlow<List<ChatRef>>(emptyList())

    /** Кандидаты отсылки к чатам при нескольких совпадениях; пустой список — диалога нет. */
    val references: StateFlow<List<ChatRef>> = _references.asStateFlow()

    /** Список кандидатов отсылки от шима — целиком: следующий список заменяет прежний. */
    fun onRefs(items: List<ChatRef>) {
        _references.value = items
    }

    /** Закрытие диалога выбора: кандидаты больше не нужны. */
    fun clearRefs() {
        _references.value = emptyList()
    }

    /** Список проектов от шима — целиком и только по изменению: следующий список заменяет прежний. */
    fun onProjects(items: List<PageProject>) {
        _projects.value = items
    }

    /** Список активных чатов от шима — целиком и только по изменению: следующий список заменяет прежний. */
    fun onStatuses(items: List<ActiveChat>) {
        _active.value = items
    }

    fun start(context: Context) {
        if (started) return
        started = true
        val favoritesStore = DataStoreFavoritesStore(context.applicationContext)
        store = favoritesStore
        scope.launch {
            // Избранное читается один раз: дальше его меняет только само приложение.
            val loaded = runCatching { favoritesStore.favorites.first() }
            loaded.onFailure { error ->
                // Отмена корутины — не сбой чтения.
                if (error is CancellationException) throw error
                // После сбоя чтения хранилище не перезаписывается: иначе нажатие сотрёт сохранённое.
                store = null
                Diag.event("favorite_save", mapOf("ok" to false))
            }
            // Нажатие, случившееся до окончания чтения, не затирается: сохранённое добавляется к нему.
            favorites = favorites.mergedWith(loaded.getOrElse { Favorites() })
            refresh()
        }
    }

    /**
     * Сообщение шима о странице: [open] — страница чата, [ref] — открытый чат или null для списка и черновика.
     * Проект, которого в сообщении нет, запись берёт у того же чата из известных записей: сообщение называет его
     * не всегда.
     */
    fun onChat(open: Boolean, ref: ChatRef?) {
        chatOpen = open
        val shown = ref?.withKnownProject(favorites.chats + history.chats + listOfNotNull(current))
        current = shown
        if (shown != null) history = history.pushed(shown)
        refresh()
    }

    /**
     * Отчёт шима о названии чата: совпавшие записи избранного, истории и текущего чата получают новое название и —
     * когда отчёт его знает ([project] не null) — имя проекта.
     */
    fun onTitle(key: String?, from: String, id: String, title: String, project: String?) {
        val renamed = applyTitle(ChatRef(key, from, id, project), title)
        Diag.event("chat_renamed", mapOf("ok" to renamed))
    }

    /**
     * Применяет отчёт шима о названии чата к состоянию; true — отчёт нашёл хоть одну запись. Отдельно от onTitle:
     * диагностика в юнит-тестах JVM недоступна.
     */
    internal fun applyTitle(report: ChatRef, title: String): Boolean {
        val renamed = renameChat(report, title, favorites, history, current)
        if (!renamed.renamed) return false
        history = renamed.history
        current = renamed.current
        if (renamed.favorites === favorites) refresh() else changeFavorites(renamed.favorites)
        return true
    }

    /** Звезда текущего чата: добавляет его в избранное или убирает. */
    fun toggleFavorite() {
        val ref = current.takeIf { chatOpen } ?: return
        changeFavorites(if (favorites.contains(ref)) favorites.without(ref) else favorites.with(ref))
        Diag.event("favorite_changed", mapOf("on" to favorites.contains(ref)))
    }

    fun removeFavorite(ref: ChatRef) {
        if (!favorites.contains(ref)) return
        changeFavorites(favorites.without(ref))
        Diag.event("favorite_changed", mapOf("on" to false))
    }

    /** Конец сессии: страница и история относятся к прежнему подключению, избранное остаётся. */
    fun reset() {
        chatOpen = false
        current = null
        history = ChatHistory()
        _active.value = emptyList()
        _projects.value = emptyList()
        _references.value = emptyList()
        refresh()
    }

    private fun changeFavorites(next: Favorites) {
        favorites = next
        refresh()
        val target = store ?: return
        scope.launch {
            runCatching { target.save(next) }
                .onFailure { error ->
                    if (error is CancellationException) throw error
                    Diag.event("favorite_save", mapOf("ok" to false))
                }
                .onSuccess { Diag.event("favorite_save", mapOf("ok" to true)) }
        }
    }

    private fun refresh() {
        _header.value = headerOf(chatOpen, current, history, favorites)
        _watched.value = watchedChats(favorites, history, current.takeIf { chatOpen })
    }
}
