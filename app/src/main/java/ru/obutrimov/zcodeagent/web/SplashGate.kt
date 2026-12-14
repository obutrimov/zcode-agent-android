package ru.obutrimov.zcodeagent.web

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import ru.obutrimov.zcodeagent.diag.Diag
import ru.obutrimov.zcodeagent.notify.EventNotifier

/**
 * Заставка запуска. Каждый запуск решает [onLaunch]: включённая настройка показывает заставку на [durationMs],
 * запуск без заставки — нет. Настройку, ещё не прочитанную, подставляет первый ответ — [onSettings]. Идущий показ
 * пересозданная Activity не начинает заново.
 */
class SplashGate(
    private val scope: CoroutineScope,
    private val durationMs: Long = DEFAULT_DURATION_MS,
    private val onShown: () -> Unit = {},
) {

    private val _visible = MutableStateFlow(false)

    val visible: StateFlow<Boolean> = _visible.asStateFlow()

    // true — запуск ждёт чтения настройки: покажет первый ответ настроек.
    private var awaitingSettings = false
    private var hideJob: Job? = null

    /**
     * Запуск приложения. Идущий показ продолжается — пересозданная Activity показывает его остаток. Иначе запуск
     * решает [show]: true — показать, false — этот запуск без заставки, null — настройка ещё не прочитана.
     */
    fun onLaunch(show: Boolean?) {
        if (_visible.value) return
        awaitingSettings = show == null
        if (show == true) show()
    }

    /**
     * Ответ настроек: решает только запуск, ждущий настройки. При показе и после решения настройки заставку
     * не меняют — следующий запуск прочитает их заново.
     */
    fun onSettings(show: Boolean) {
        if (!awaitingSettings) return
        awaitingSettings = false
        if (show) show()
    }

    private fun hide() {
        hideJob?.cancel()
        _visible.value = false
    }

    private fun show() {
        _visible.value = true
        onShown()
        hideJob = scope.launch {
            delay(durationMs)
            hide()
        }
    }

    companion object {
        const val DEFAULT_DURATION_MS = 5_000L
    }
}

/** Чем создана Activity — решает, будет ли новый показ заставки. */
enum class Launch {
    // Окно приложения появилось из ничего.
    START,
    // Запуск по уведомлению о событии чата.
    NOTICE,
    // Пересоздание после гибели рендерера.
    RECREATE,
}

/**
 * Вид создания Activity. Пересоздание после гибели рендерера важнее остальных: пересозданная Activity получает
 * прежний интент, в том числе действие уведомления. Запуск по уведомлению — только свежий: у воссозданной системой
 * Activity есть сохранённое состояние.
 */
fun launchOf(action: String?, restored: Boolean, recreated: Boolean): Launch = when {
    recreated -> Launch.RECREATE
    !restored && action == EventNotifier.ACTION_OPEN_EVENT -> Launch.NOTICE
    else -> Launch.START
}

/** Какие запуски показывают заставку — решения пользователя. */
data class SplashPolicy(
    // Возврат к активной сессии после гибели процесса в фоне — запуск (вариант A); false — не запуск (вариант B).
    val returnIsLaunch: Boolean = true,
    // Запуск по уведомлению показывает заставку.
    val noticeIsLaunch: Boolean = false,
)

/**
 * Показ заставки запуском: null — решает настройка, false — запуск без заставки. [sessionActive] — у приложения
 * работающая сессия: страница восстановлена без окна или Activity была уничтожена в фоне. [show] — прочитанная
 * настройка или null, если она ещё не прочитана.
 */
fun splashOf(launch: Launch, sessionActive: Boolean, policy: SplashPolicy, show: Boolean?): Boolean? = when (launch) {
    Launch.RECREATE -> false
    Launch.NOTICE -> if (policy.noticeIsLaunch) show else false
    Launch.START -> if (sessionActive && !policy.returnIsLaunch) false else show
}

/**
 * Имя вида запуска для diag: cold — процесс создан этим запуском, empty — процесс жил без сессии,
 * return — сессия активна.
 */
fun launchKind(launch: Launch, sessionActive: Boolean, firstInProcess: Boolean): String = when (launch) {
    Launch.NOTICE -> "notice"
    Launch.RECREATE -> "recreate"
    Launch.START -> when {
        sessionActive -> "return"
        firstInProcess -> "cold"
        else -> "empty"
    }
}

/** Заставка одна на процесс: держатель переживает Activity — пересозданная Activity продолжает тот же показ. */
object SplashState {

    private var gate: SplashGate? = null

    // Следующая Activity — первая в процессе: различает холодный запуск и повторный запуск в живом процессе.
    private var firstActivity = true

    // Activity пересоздаётся после гибели рендерера: её onCreate — не запуск.
    private var recreating = false

    fun gate(): SplashGate =
        gate
            ?: SplashGate(
                CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
                onShown = { Diag.event("splash_shown", emptyMap()) },
            ).also { gate = it }

    // Вызывается перед recreate() после гибели рендерера.
    fun recreating() {
        recreating = true
    }

    // Читает и снимает флаг пересоздания.
    fun takeRecreating(): Boolean = recreating.also { recreating = false }

    // Первая ли это Activity процесса.
    fun isFirstActivity(): Boolean = firstActivity

    // Запуск учтён: следующие создания Activity в этом процессе — не первые.
    fun launched() {
        firstActivity = false
    }
}
