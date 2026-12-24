package com.phoneuse.stats

/** Where counts go: Google Analytics ([GoogleSink]), or a list in the tests. */
internal interface Sink {
    fun step(name: String, facts: Map<String, Any>)
    fun trait(name: String, value: String)

    /** Drops the random number the counts are kept under, so nothing links the old ones to this phone; [stop]: no new ones either. */
    fun forget(stop: Boolean)
}

/**
 * Holds steps in memory, and nowhere else, until it is clear whether they may be counted: then they go out in their
 * order, or are dropped.
 */
internal class StepCounter(private val limit: Int = 200) {
    private var sink: Sink? = null
    private var refused = false
    private val waiting = ArrayDeque<Pair<String, Map<String, Any>>>()
    private val traits = LinkedHashMap<String, String>()

    @Synchronized
    fun step(name: String, facts: Map<String, Any>) {
        val to = sink
        when {
            to != null -> to.step(name, facts)
            !refused && waiting.size < limit -> waiting += name to facts
        }
    }

    @Synchronized
    fun trait(name: String, value: String) {
        if (traits.put(name, value) != value) sink?.trait(name, value)
    }

    @Synchronized
    fun open(to: Sink) {
        if (sink != null) return
        sink = to
        refused = false
        traits.forEach(to::trait)
        waiting.forEach { (name, facts) -> to.step(name, facts) }
        waiting.clear()
    }

    @Synchronized
    fun close() {
        refused = true
        waiting.clear()
        sink?.forget(stop = true)
        sink = null
    }

    /** Everything before now belongs to someone who is gone (all data erased); counting goes on under a new number. */
    @Synchronized
    fun startOver() {
        val to = sink ?: return
        to.forget(stop = false)
        traits.forEach(to::trait)
    }
}
