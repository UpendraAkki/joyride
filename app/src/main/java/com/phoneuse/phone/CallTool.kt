package com.phoneuse.phone

import com.phoneuse.i18n.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** The phone's outgoing calls; Android's is [AndroidCallSource]. */
interface CallSource {
    /** The CALL_PHONE permission is granted. */
    fun canCall(): Boolean

    /** Asks the phone to place the call; false when this device cannot make phone calls. */
    fun call(number: String): Boolean

    /** A call is being placed or is connected. */
    fun inCall(): Boolean
}

/**
 * call: places a phone call to a number or to the one contact a name matches. [confirm] decides whether the
 * call goes out (the confirmation card, or the user's own words); afterwards the tool checks that a call really
 * started, because the phone answers nothing when it refuses one.
 */
class CallTool(
    private val source: CallSource,
    private val resolver: RecipientResolver,
    private val wait: suspend (Long) -> Unit = { delay(it) },
) {
    /** [confirm] gets the recipient and the card's summary; nothing is dialled unless it returns true. */
    suspend fun call(
        to: String, onRequested: suspend () -> Unit = {}, confirm: suspend (Recipient.Found, String) -> Boolean,
    ): PhoneReply {
        val who = when (val r = withContext(Dispatchers.IO) { resolver.resolve(to) }) {
            is Recipient.Found -> r
            is Recipient.Unclear -> return PhoneReply.Failed(r.reason)
            Recipient.NeedsContacts -> return PhoneReply.PermissionNeeded(ContactsTool.LABEL, ContactsTool.PERMISSIONS)
        }
        withContext(Dispatchers.IO) { request(who, confirm) }?.let { return it }
        // The caller publishes on its collection context. Reading the phone and waiting for it stay on IO.
        onRequested()
        return withContext(Dispatchers.IO) { verify(who) }
    }

    private suspend fun request(who: Recipient.Found, confirm: suspend (Recipient.Found, String) -> Boolean): PhoneReply? {
        if (!source.canCall()) return NEEDED
        if (source.inCall()) return PhoneReply.Failed("already in a call, so no new call was placed")
        if (!confirm(who, confirmSummary(who))) return PhoneReply.Cancelled
        try {
            if (!source.call(who.number)) return PhoneReply.Failed("this device can't place calls")
        } catch (e: SecurityException) {
            return NEEDED
        }
        return null
    }

    private suspend fun verify(who: Recipient.Found): PhoneReply {
        repeat(VERIFY_TRIES) {
            wait(VERIFY_INTERVAL_MS)
            if (source.inCall()) {
                return PhoneReply.Ok(
                    "OK: calling ${who.shown}. The call screen is up: don't touch anything else, finish with stay_in_app=true.",
                    outcome = PhoneOutcome.callStarted,
                )
            }
        }
        // Not seen: never dial again (a second call on top of a slow first one).
        return PhoneReply.Ok(
            "Not confirmed: asked to call ${who.shown} but couldn't check that the call started. Don't call again; " +
                "ask the user to check the screen (emergency numbers only open the dialer).",
            outcome = PhoneOutcome.callRequested,
        )
    }

    companion object {
        val LABEL get() = tr("Phone calls", "전화 걸기")
        val PERMISSIONS = listOf("android.permission.CALL_PHONE")
        private val NEEDED get() = PhoneReply.PermissionNeeded(LABEL, PERMISSIONS)
        private const val VERIFY_TRIES = 8
        private const val VERIFY_INTERVAL_MS = 500L

        /** Starts the card summary of a call (see confirmCopy): the number, then the contact's name on its own line. */
        val CONFIRM_PREFIX get() = "" + tr("Call → ", "전화 걸기 → ")

        fun confirmSummary(who: Recipient.Found) = "$CONFIRM_PREFIX${who.number}\n${who.name.orEmpty()}"
    }
}
