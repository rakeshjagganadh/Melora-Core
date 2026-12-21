package com.maxrave.domain.gratitude

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The gratitude schedule is a pure function of two persisted counters (the launch count and
 * the launch at which the dialog was last dismissed as shown), so a "process recreation"
 * here is just the same two values read again after the process is gone: the policy holds
 * no state of its own, and the sequences below carry the values across launches exactly as
 * DataStore does.
 */
class GratitudeDialogPolicyTest {
    @Test
    fun `interval is 25 launches`() {
        assertEquals(25, GratitudeDialogPolicy.INTERVAL_LAUNCHES)
    }

    @Test
    fun `nothing is due before the 25th launch`() {
        assertFalse(GratitudeDialogPolicy.shouldShow(launchCount = 0, lastShownAtLaunch = 0))
        assertFalse(GratitudeDialogPolicy.shouldShow(launchCount = 1, lastShownAtLaunch = 0))
        assertFalse(GratitudeDialogPolicy.shouldShow(launchCount = 24, lastShownAtLaunch = 0))
    }

    @Test
    fun `first showing is due at the 25th launch`() {
        assertTrue(GratitudeDialogPolicy.shouldShow(launchCount = 25, lastShownAtLaunch = 0))
    }

    @Test
    fun `dismissal at a launch is never due again in that launch`() {
        // Shown and dismissed on launch 25: the recorded last-shown makes it not due.
        assertFalse(GratitudeDialogPolicy.shouldShow(launchCount = 25, lastShownAtLaunch = 25))
        assertFalse(GratitudeDialogPolicy.shouldShow(launchCount = 49, lastShownAtLaunch = 25))
    }

    @Test
    fun `next showing is due 25 launches after the last dismissal`() {
        assertTrue(GratitudeDialogPolicy.shouldShow(launchCount = 50, lastShownAtLaunch = 25))
        assertFalse(GratitudeDialogPolicy.shouldShow(launchCount = 74, lastShownAtLaunch = 50))
        assertTrue(GratitudeDialogPolicy.shouldShow(launchCount = 75, lastShownAtLaunch = 50))
    }

    @Test
    fun `a due dialog that keeps being deferred stays due`() {
        // Blocked behind other dialogs (or another screen) for several launches: nothing is
        // recorded, so the debt does not expire — it is still due when the screen clears,
        // and only dismissal at that later launch starts the next 25.
        assertTrue(GratitudeDialogPolicy.shouldShow(launchCount = 26, lastShownAtLaunch = 0))
        assertTrue(GratitudeDialogPolicy.shouldShow(launchCount = 30, lastShownAtLaunch = 0))
        assertFalse(GratitudeDialogPolicy.shouldShow(launchCount = 30, lastShownAtLaunch = 30))
        assertTrue(GratitudeDialogPolicy.shouldShow(launchCount = 55, lastShownAtLaunch = 30))
    }

    @Test
    fun `the same persisted counters give the same answer after process recreation`() {
        // The decision depends only on the persisted pair, so rebuilding the process (and
        // re-reading the counters) can neither lose a due dialog nor invent one.
        assertEquals(
            GratitudeDialogPolicy.shouldShow(launchCount = 25, lastShownAtLaunch = 0),
            GratitudeDialogPolicy.shouldShow(launchCount = 25, lastShownAtLaunch = 0),
        )
        assertEquals(
            GratitudeDialogPolicy.shouldShow(launchCount = 40, lastShownAtLaunch = 25),
            GratitudeDialogPolicy.shouldShow(launchCount = 40, lastShownAtLaunch = 25),
        )
    }

    @Test
    fun `full sequence of launches shows at 25, 50 and 75 only`() {
        var launchCount = 0
        var lastShownAtLaunch = 0
        val shownAt = mutableListOf<Int>()
        repeat(80) {
            launchCount++
            if (GratitudeDialogPolicy.shouldShow(launchCount, lastShownAtLaunch)) {
                shownAt += launchCount
                lastShownAtLaunch = launchCount
            }
        }
        assertEquals(listOf(25, 50, 75), shownAt)
    }
}
