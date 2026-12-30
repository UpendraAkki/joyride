package com.phoneuse.live

/**
 * When Live's microphone may be open while the phone makes sound of its own, and what the screen says meanwhile. The
 * microphone closes and opens often (after every sentence, for every sound); what is shown changes only when something
 * changed for the person. Pure: times are passed in.
 */
internal class LiveEar {
    enum class Face { OPENING, LISTENING, PAUSED }

    /** What to do with the microphone now. [KEEP]: a sound began while they speak, and may be over at once. */
    enum class Mic { MAY_OPEN, KEEP, CLOSE, REST }

    private var soundSince: Long? = null
    private var restUntil = 0L
    private var openAt: Long? = null
    private var before = ""

    /** Closed by a sound, and not open again since. */
    private var shut = false

    /** What they had said when the sound began: words after that may be the sound's. */
    val saidBefore: String get() = before

    /** [sound]: the phone is playing something; [partial]: the words being heard; [open]: the microphone hears; [starting]: it was just asked to. */
    fun hear(now: Long, sound: Boolean, partial: String, open: Boolean, starting: Boolean = false): Mic {
        if (open && !sound) {
            openAt = now
            shut = false
        }
        val since = soundSince
        if (sound) {
            if (since == null) {
                soundSince = now
                before = partial
                opening = starting
            }
            // Some recognizers beep as they open: closing them for that would go round in circles.
            if ((before.isNotBlank() && open || opening && (open || starting)) && now - (since ?: now) < BLIP_MS) return Mic.KEEP
            shut = true
            return Mic.CLOSE
        }
        if (since != null) {
            soundSince = null
            // Through a blip the microphone stayed open: nothing to wait for.
            if (shut) restUntil = now + if (now - since >= LONG_MS) AFTER_LONG_MS else AFTER_MS
        }
        return if (now < restUntil) Mic.REST else Mic.MAY_OPEN
    }

    /** Waits [ms] before the microphone opens again. */
    fun rest(now: Long, ms: Long) {
        restUntil = maxOf(restUntil, now + ms)
    }

    /** What to show. [call]: the pause is a call, which is said at once. */
    fun face(now: Long, call: Boolean = false): Face {
        val since = soundSince
        val opened = openAt
        // At the start other apps are only just being asked to be quiet.
        val patience = if (opened == null) OPENING_MS else PAUSED_AFTER_MS
        return when {
            since != null && (call || now - since >= patience) -> Face.PAUSED.also { paused = true }
            opened == null -> if (paused && shut) Face.PAUSED else Face.OPENING
            // Between a sound's end and the open microphone it is still the same pause.
            paused && shut -> Face.PAUSED
            now - opened >= GAP_MS && since == null -> Face.OPENING
            else -> Face.LISTENING.also { paused = false }
        }
    }

    private var paused = false
    private var opening = false

    companion object {
        /** A sound shorter than this does not cut someone off who is speaking. */
        const val BLIP_MS = 400L

        /** Quiet after a sound before the microphone opens: a player often goes on after a breath. */
        const val AFTER_MS = 700L

        /** The same after something that played for [LONG_MS]: the next video or song follows soon. */
        const val AFTER_LONG_MS = 1_500L
        const val LONG_MS = 3_000L

        const val PAUSED_AFTER_MS = 500L
        const val OPENING_MS = 1_500L

        /** The microphone is closed for a moment between two sentences: for the person it listens on. */
        const val GAP_MS = 2_000L
    }
}
