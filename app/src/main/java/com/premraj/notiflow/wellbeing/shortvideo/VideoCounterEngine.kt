package com.premraj.notiflow.wellbeing.shortvideo

data class CounterDecision(val short: Boolean = false, val long: Boolean = false)

/** Inputs must be settled snapshots. Pager position is authoritative once available. */
class VideoCounterEngine {
    private data class State(var inShort: Boolean = false, var identity: String? = null,
        var index: Int? = null, var countedAt: Long = Long.MIN_VALUE, var watch: Boolean = false,
        var watchIdentity: String? = null, var navigationAt: Long? = null)
    private val states = mutableMapOf<String, State>()
    fun reset() { states.clear() }
    fun leave(pkg: String) { states.remove(pkg) }
    fun copy(): VideoCounterEngine = VideoCounterEngine().also { engine ->
        states.forEach { (pkg, state) -> engine.states[pkg] = state.copy() }
    }
    fun accept(pkg: String, surface: VideoSurface, at: Long, pageIndex: Int? = null,
        watchNavigation: Boolean = false, watchNavigationAt: Long = at): CounterDecision {
        val state = states.getOrPut(pkg) { State() }
        if (watchNavigation && state.watch && at - watchNavigationAt in 0..10_000)
            state.navigationAt = watchNavigationAt
        if (surface.mode == VideoMode.UNKNOWN || surface.mode == VideoMode.AD) return CounterDecision()
        if (surface.mode != VideoMode.SHORT) {
            val navigated = state.navigationAt?.let { at - it in 0..10_000 } == true
            val long = surface.watchPage && (!state.watch || (navigated &&
                state.watchIdentity != null && surface.identity != null && state.watchIdentity != surface.identity))
            state.watch = surface.watchPage
            if (long || !surface.watchPage) state.navigationAt = null
            if (surface.identity != null || !surface.watchPage) state.watchIdentity = surface.identity
            state.inShort = false
            state.identity = null
            state.index = null
            return CounterDecision(long = long)
        }
        state.watch = false
        state.watchIdentity = null
        state.navigationAt = null
        val initial = !state.inShort
        val indexedChange = pageIndex != null && state.index != null && pageIndex != state.index
        // Late captions cannot become a second signal for an already counted index change.
        val labelChange = state.index == null && pageIndex == null && surface.identity != null &&
            state.identity != null && surface.identity != state.identity
        val cooled = state.countedAt == Long.MIN_VALUE || at - state.countedAt >= 900
        val count = initial || indexedChange || (labelChange && cooled)
        state.inShort = true
        if (surface.identity != null) state.identity = surface.identity
        if (pageIndex != null) state.index = pageIndex
        if (count) state.countedAt = at
        return CounterDecision(short = count)
    }
}
