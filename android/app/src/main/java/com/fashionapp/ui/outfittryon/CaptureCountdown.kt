package com.fashionapp.ui.outfittryon

/** What the camera shows after one frame check. */
sealed interface CountdownState {
    /** Not all checks pass: no countdown. */
    data object Idle : CountdownState

    /** All checks pass: [secondsLeft] (3, 2, 1) until the automatic shot. */
    data class Counting(val secondsLeft: Int) : CountdownState

    /** The countdown just finished: take the picture (reported once). */
    data object Fire : CountdownState
}

/**
 * FR-45: 3-second countdown while all three checks pass; any failing frame resets it. Time comes in as
 * [nowMillis] from the caller (no clock inside), so the rule is unit tested without waiting.
 * After [CountdownState.Fire] it stays idle until [reset] (the screen resets it after the shot).
 */
class CaptureCountdown(private val durationMillis: Long = DEFAULT_DURATION_MILLIS) {

    private var startedAt: Long? = null
    private var fired = false

    fun onFrame(ready: Boolean, nowMillis: Long): CountdownState {
        if (fired) return CountdownState.Idle
        if (!ready) {
            startedAt = null
            return CountdownState.Idle
        }
        val start = startedAt ?: nowMillis.also { startedAt = it }
        val elapsed = nowMillis - start
        if (elapsed >= durationMillis) {
            fired = true
            startedAt = null
            return CountdownState.Fire
        }
        val left = ((durationMillis - elapsed + 999) / 1000).toInt()
        return CountdownState.Counting(left)
    }

    fun reset() {
        startedAt = null
        fired = false
    }

    companion object {
        const val DEFAULT_DURATION_MILLIS = 3_000L
    }
}
