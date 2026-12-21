package com.phoneuse.app

import com.phoneuse.i18n.tr
import com.phoneuse.agent.AgentEvent
import com.phoneuse.model.WebSearchCall
import com.phoneuse.overlay.AgentPhase
import com.phoneuse.overlay.AgentUiState
import com.phoneuse.overlay.plainText

private const val MAX_LINES = 3

/** Appends [line], keeping only the most recent lines the dock can show. */
fun withLine(state: AgentUiState, line: String): AgentUiState =
    state.copy(lines = (state.lines + line).takeLast(MAX_LINES))

/**
 * The agent spoke: the card beside the cursor types it out (as plain words, no Markdown), and the history keeps it
 * (hold the card and slide to page through it). [whole]: the run's final reply, typed in full a page at a time
 * rather than cut to its first sentence.
 */
fun said(state: AgentUiState, text: String, whole: Boolean = false): AgentUiState {
    val t = plainText(text)
    if (t.isEmpty()) return state
    return state.copy(
        said = com.phoneuse.overlay.Said((state.said?.id ?: 0) + 1, t, whole = whole),
        saidLog = (state.saidLog + t).takeLast(MAX_SAID),
    )
}

private const val MAX_SAID = 40

/** Maps one loop event onto the overlay state. Cancellation is not an event; the runner handles it. */
fun reduce(state: AgentUiState, event: AgentEvent): AgentUiState = when (event) {
    AgentEvent.Thinking -> state.copy(phase = AgentPhase.THINKING)
    is AgentEvent.Acting -> withLine(state.copy(phase = AgentPhase.ACTING), event.description)
    is AgentEvent.PlanUpdated -> withLine(state.copy(phase = AgentPhase.ACTING), event.plan.heading)
    is AgentEvent.StepDetail, is AgentEvent.StepObserved -> state
    is AgentEvent.Log -> said(withLine(state, event.text), event.text)
    is AgentEvent.Usage -> state
    is AgentEvent.Card -> state
    is AgentEvent.Searching -> withLine(state, searchLine(event.call))
    is AgentEvent.Sources -> state
    is AgentEvent.Remembered -> withLine(state, tr("Remembered: ${event.memory.text}", "기억: ${event.memory.text}"))
    is AgentEvent.Forgot -> withLine(state, tr("Forgot: ${event.memory.text}", "기억 지움: ${event.memory.text}"))
    is AgentEvent.DeviceTaskDone -> state
    is AgentEvent.TextDelta -> state
    AgentEvent.TextReset -> state
    AgentEvent.DeviceUse -> state
    is AgentEvent.Finished -> finished(state, event.summary)
    is AgentEvent.Failed -> withLine(state.copy(phase = AgentPhase.IDLE, card = null), tr("Failed: ${event.message}", "실패: ${event.message}"))
    AgentEvent.Cancelled -> withLine(state.copy(phase = AgentPhase.IDLE, card = null), tr("Stopped", "중단됨"))
}

/**
 * The run's end: the dock says "Done: …", and the final reply is typed on the cursor's card whole (plain words, up
 * to five lines a page; the card plays the pages in turn, and holding it pages through them).
 */
private fun finished(state: AgentUiState, summary: String): AgentUiState {
    val plain = plainText(summary)
    val ended = withLine(state.copy(phase = AgentPhase.IDLE, card = null), tr("Done: $plain", "완료: $plain"))
    return said(ended, plain, whole = true)
}

/** A search shows its first query. Opening a page or finding text in it is not counted as a search, so it says so. */
private fun searchLine(call: WebSearchCall): String =
    if (!call.isSearch) tr("Read a web page", "웹 페이지 확인")
    else tr("Web search", "웹 검색") + (call.queries.firstOrNull()?.let { ": $it" } ?: "")
