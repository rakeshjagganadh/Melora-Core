package com.maxrave.domain.gratitude

/**
 * Pure schedule for the occasional gratitude dialog: due once every [INTERVAL_LAUNCHES]
 * app launches, counted from the launch at which it was last shown (0 = never shown).
 * Persisted counters make the schedule survive restarts and process recreation; the
 * decision itself depends only on those two persisted values.
 */
object GratitudeDialogPolicy {
    const val INTERVAL_LAUNCHES = 25

    fun shouldShow(
        launchCount: Int,
        lastShownAtLaunch: Int,
    ): Boolean =
        launchCount >= INTERVAL_LAUNCHES &&
            launchCount - lastShownAtLaunch >= INTERVAL_LAUNCHES
}
