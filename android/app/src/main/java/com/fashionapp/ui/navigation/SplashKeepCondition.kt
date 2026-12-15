package com.fashionapp.ui.navigation

/**
 * FR-22 (#174): keeps the system splash on screen until the first screen is decided
 * (login state check), but never longer than [maxMillis] from creation.
 * The clock is injected so the rule is testable without real time.
 */
class SplashKeepCondition(
    private val isReady: () -> Boolean,
    private val nowMillis: () -> Long,
    private val maxMillis: Long = MAX_SPLASH_MILLIS
) {
    private val startedAt = nowMillis()

    fun shouldKeepOnScreen(): Boolean {
        if (isReady()) return false
        return nowMillis() - startedAt < maxMillis
    }

    companion object {
        const val MAX_SPLASH_MILLIS = 2_000L
    }
}
