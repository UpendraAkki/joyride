package com.phoneuse.app

import com.phoneuse.live.LiveRouter
import com.phoneuse.overlay.DockCard
import com.phoneuse.overlay.UserHands
import com.phoneuse.overlay.submitDockText
import com.phoneuse.service.PhoneUseAccessibilityService

/**
 * What the person says or types to the task that is running, from wherever they do it (Live, the side button, a widget):
 * "stop" ends it, words answer the question it asks, and anything else is what it does instead. False when no task
 * takes it. Main thread.
 */
internal fun AgentRunner.tell(text: String): Boolean {
    val words = text.trim()
    if (words.isEmpty() || !running.value) return false
    val overlay = PhoneUseAccessibilityService.instance?.overlay
    val open = overlay?.state?.value?.card
    // "No" and "go ahead" are answers while something is asked, and hold the task or let it go on otherwise.
    val asked = open is DockCard.Ask || open is DockCard.Confirm || chatGate.card.value != null
    when (LiveRouter.route(words)) {
        LiveRouter.Heard.Stop -> {
            stop()
            return true
        }
        LiveRouter.Heard.Wait -> if (!asked) {
            UserHands.hold(UserHands.WAIT_MS, show = true)
            return true
        }
        LiveRouter.Heard.GoOn -> if (!asked) {
            UserHands.handBack()
            return true
        }
        else -> Unit
    }
    UserHands.handBack()
    (chatGate.card.value as? ChatCard.Ask)?.let { return chatGate.answer(it.id, words) }
    return submitDockText(open, words, { id, t -> overlay?.onCardResult?.invoke(id, t) == true }, ::steer)
}
