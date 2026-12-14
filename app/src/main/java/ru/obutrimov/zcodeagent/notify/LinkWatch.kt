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

/** Фаза соединения страницы — по ней пишется текст уведомлений. */
enum class LinkPhase { UP, DOWN, CHECK }

/** Сигнал об отдельном уведомлении о потере: показать или вернуть текст потери, сменить текст на проверку, снять. */
enum class LinkAlert { LOST, CHECK, NONE }

/**
 * Слежение за соединением страницы. Фаза [phase] ведёт текст уведомления сессии: потери короче удержания не
 * мигают, после показанной потери возврат связи держит текст проверки [stableMs], пока соединение не устоится.
 * В фоне потеря дольше [alertMs] даёт отдельное уведомление — одно на разрыв: короткие возвраты меняют его текст,
 * устойчивое соединение или передний план снимают.
 *
 * @param alerted уведомление о потере уже показано — пережило смерть процесса.
 */
class LinkWatch(
    scope: CoroutineScope,
    link: StateFlow<Boolean?>,
    foreground: StateFlow<Boolean>,
    holdMs: Long = HOLD_MS,
    alertMs: Long = ALERT_MS,
    stableMs: Long = STABLE_MS,
    alerted: Boolean = false,
    onAlert: (LinkAlert) -> Unit,
) {
    private val _phase = MutableStateFlow(if (alerted) LinkPhase.DOWN else LinkPhase.UP)

    /** Фаза соединения: уведомление сессии пишется по ней. */
    val phase: StateFlow<LinkPhase> = _phase.asStateFlow()

    private var posted = alerted

    // Переживший процесс сигнал: страница ещё не ответила (null) — верим показанному уведомлению.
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
                        LinkPhase.UP -> {
                            delay(holdMs)
                            _phase.value = LinkPhase.DOWN
                        }
                        LinkPhase.DOWN -> Unit
                    }
                    // Возврат: проверка, пока соединение не устоится.
                    state == true && _phase.value == LinkPhase.DOWN -> {
                        _phase.value = LinkPhase.CHECK
                        delay(stableMs)
                        _phase.value = LinkPhase.UP
                    }
                    state == null -> _phase.value = LinkPhase.UP
                }
            }
        }
        // Сигналы уведомления о потере — по самой связи: таймер считается с момента потери, как в пункте 7.16,
        // а не с фазы DOWN (она наступает лишь после удержания).
        jobs += scope.launch {
            combine(link, foreground) { state, active -> state to active }
                .distinctUntilChanged()
                .collectLatest { (state, active) ->
                    when {
                        // Передний план и конец сессии снимают уведомление.
                        active || state == null && !awaiting ->
                            if (posted) {
                                posted = false
                                onAlert(LinkAlert.NONE)
                            }
                        // Переживший процесс сигнал ждёт ответа страницы.
                        state == null -> Unit
                        state == false ->
                            if (posted) {
                                onAlert(LinkAlert.LOST)
                            } else {
                                delay(alertMs)
                                posted = true
                                onAlert(LinkAlert.LOST)
                            }
                        // Возврат при показанном уведомлении — текст проверки.
                        else -> if (posted) onAlert(LinkAlert.CHECK)
                    }
                }
        }
        // Соединение устоилось — уведомление о потере снято.
        jobs += scope.launch {
            _phase.collect { phase ->
                if (phase == LinkPhase.UP && posted) {
                    posted = false
                    onAlert(LinkAlert.NONE)
                }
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
    }
}
