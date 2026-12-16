package ru.obutrimov.zcodeagent.notify

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** Фаза соединения страницы — по ней пишется текст уведомления сессии. */
enum class LinkPhase { UP, DOWN, CHECK, RESTORED }

/** Публикация уведомления сессии со звуком: потеря дольше порога в фоне, восстановление после объявленной потери. */
enum class LinkAlert { LOST, RESTORED }

/**
 * Слежение за соединением страницы. Фаза [phase] ведёт текст уведомления сессии: потери короче удержания не
 * мигают, после потери возврат связи держит текст проверки [stableMs], пока соединение не устоится. Потеря
 * дольше [alertMs] в фоне объявляется звуком ([LinkAlert.LOST]) — один раз на разрыв; её возврат после порога —
 * текстом «восстановлено» со звуком ([LinkAlert.RESTORED]), который через [restoredMs] сменяют числа.
 * Проверка и неудавшийся возврат меняют текст беззвучно.
 *
 * @param alerted потеря этого разрыва уже объявлена — пережила смерть процесса ([announced]).
 */
class LinkWatch(
    scope: CoroutineScope,
    link: StateFlow<Boolean?>,
    foreground: StateFlow<Boolean>,
    holdMs: Long = HOLD_MS,
    alertMs: Long = ALERT_MS,
    stableMs: Long = STABLE_MS,
    restoredMs: Long = RESTORED_MS,
    alerted: Boolean = false,
    onAlert: (LinkAlert) -> Unit,
) {
    private val _phase = MutableStateFlow(if (alerted) LinkPhase.DOWN else LinkPhase.UP)

    /** Фаза соединения: уведомление сессии пишется по ней. */
    val phase: StateFlow<LinkPhase> = _phase.asStateFlow()

    private val _announced = MutableStateFlow(alerted)

    /** Потеря разрыва объявлена звуком: признак хранится вне процесса и переживает его смерть. */
    val announced: StateFlow<Boolean> = _announced.asStateFlow()

    // Переживший процесс признак: страница ещё не ответила (null) — верим объявлению прежнего процесса.
    private var awaiting = alerted && link.value == null

    private val jobs = mutableListOf<Job>()

    init {
        jobs += scope.launch {
            link.collectLatest { state ->
                if (state == null && awaiting) return@collectLatest
                awaiting = false
                when {
                    state == false -> when (_phase.value) {
                        // Возврат не удался — потеря возвращается сразу.
                        LinkPhase.CHECK -> _phase.value = LinkPhase.DOWN
                        // Потеря короче удержания не мигает.
                        LinkPhase.UP, LinkPhase.RESTORED -> {
                            delay(holdMs)
                            _phase.value = LinkPhase.DOWN
                        }
                        LinkPhase.DOWN -> Unit
                    }
                    // Возврат: проверка, пока соединение не устоится.
                    state == true && _phase.value == LinkPhase.DOWN -> {
                        _phase.value = LinkPhase.CHECK
                        delay(stableMs)
                        if (_announced.value) {
                            // Объявленной потере — объявленное восстановление.
                            _announced.value = false
                            _phase.value = LinkPhase.RESTORED
                            onAlert(LinkAlert.RESTORED)
                        } else {
                            _phase.value = LinkPhase.UP
                        }
                    }
                    // Конец сессии — не восстановление.
                    state == null -> _phase.value = LinkPhase.UP
                }
            }
        }
        // Объявление потери — по самой связи и только в фоне: таймер считается с момента потери, как в пункте 7.16,
        // а не с фазы DOWN (она наступает лишь после удержания).
        jobs += scope.launch {
            combine(link, foreground) { state, active -> state to active }
                .distinctUntilChanged()
                .collectLatest { (state, active) ->
                    when {
                        // Передний план и конец сессии закрывают разрыв: следующий ждёт своих 30 секунд.
                        active || state == null && !awaiting -> _announced.value = false
                        // Переживший процесс признак ждёт ответа страницы.
                        state == null -> Unit
                        state == false && !_announced.value -> {
                            delay(alertMs)
                            _announced.value = true
                            onAlert(LinkAlert.LOST)
                        }
                    }
                }
        }
        // «Восстановлено» держится [restoredMs], затем числа; смена фазы раньше отменяет ожидание.
        jobs += scope.launch {
            _phase.collectLatest { phase ->
                if (phase != LinkPhase.RESTORED) return@collectLatest
                delay(restoredMs)
                // Потеря в конце окна «восстановлено»: числа не показываем, DOWN поставит удержание.
                if (link.value != false) _phase.value = LinkPhase.UP
            }
        }
    }

    /** Слежение снято: корутины остановлены, новых сигналов не будет. */
    fun close() {
        jobs.forEach { it.cancel() }
    }

    companion object {
        const val HOLD_MS = 5_000L
        const val ALERT_MS = 30_000L
        const val STABLE_MS = 45_000L
        const val RESTORED_MS = 15_000L
    }
}
