package com.phoneuse.overlay

/**
 * Tells the agent's own last gesture from the person's finger by when it was made. A busy phone reports a touch only
 * after the gesture is over: taken for the person's, every such tap made the agent wait four seconds for itself.
 */
internal object OwnTouch {
    @Volatile private var from = Long.MAX_VALUE
    @Volatile private var to = 0L

    /** A gesture of the agent's begins at [at], in milliseconds since the phone started, as touches are timed. */
    fun begins(at: Long) {
        from = at
        to = Long.MAX_VALUE
    }

    fun ended(at: Long) {
        to = at
    }

    /** Whether a touch made at [at] and reported now was the agent's. */
    fun isOwn(at: Long): Boolean = at in from..to
}
