package tech.arnav.twofac.cli.tui

import com.github.ajalt.mordant.animation.animation
import com.github.ajalt.mordant.input.KeyboardEvent
import com.github.ajalt.mordant.input.enterRawMode
import com.github.ajalt.mordant.terminal.Terminal
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.ExperimentalTime

internal fun <Event> processTuiIteration(
    state: TuiAppState,
    event: Event?,
    nowEpochSeconds: Long,
    onKey: (Event, TuiAppState) -> TuiAppState,
    onTick: (TuiAppState) -> TuiAppState,
): TuiAppState {
    val keyState = if (event == null) state else onKey(event, state)
    return onTick(
        keyState.copy(
            nowEpochSeconds = nowEpochSeconds,
            tick = keyState.tick + if (nowEpochSeconds != keyState.nowEpochSeconds) 1 else 0,
        )
    )
}

class TuiRenderLoop(
    private val terminal: Terminal,
) {
    @OptIn(ExperimentalTime::class)
    fun run(
        initialState: TuiAppState,
        render: (TuiAppState) -> com.github.ajalt.mordant.rendering.Widget,
        onKey: (KeyboardEvent, TuiAppState) -> TuiAppState,
        onTick: (TuiAppState) -> TuiAppState = { it },
    ): TuiAppState {
        var state = if (initialState.nowEpochSeconds == 0L) {
            initialState.copy(nowEpochSeconds = Clock.System.now().epochSeconds)
        } else {
            initialState
        }

        val animation = terminal.animation<TuiAppState> { appState ->
            render(appState)
        }

        terminal.cursor.hide(showOnExit = true)
        animation.update(state)

        terminal.enterRawMode().use { rawMode ->
            while (!state.shouldExit) {
                val event = rawMode.readKeyOrNull(250.milliseconds)
                val previousState = state
                state = processTuiIteration(
                    state = state,
                    event = event,
                    nowEpochSeconds = Clock.System.now().epochSeconds,
                    onKey = onKey,
                    onTick = onTick,
                )
                if (state != previousState) animation.update(state)
            }
        }

        animation.stop()
        return state
    }
}
