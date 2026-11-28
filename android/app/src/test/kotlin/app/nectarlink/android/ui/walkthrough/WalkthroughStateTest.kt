// SPDX-License-Identifier: GPL-3.0-or-later
package app.nectarlink.android.ui.walkthrough

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WalkthroughStateTest {
    @Test
    fun walkthroughStepsFollowExpectedOrderAndStorageKeys() {
        val steps = WalkthroughStep.entries
        assertEquals(4, steps.size)
        assertEquals(WalkthroughStep.Welcome, steps.first())
        assertEquals(WalkthroughStep.Done, steps.last())

        assertNull(WalkthroughStep.Welcome.previous)
        assertEquals(WalkthroughStep.Permissions, WalkthroughStep.Welcome.next)
        assertEquals(WalkthroughStep.Pair, WalkthroughStep.Permissions.next)
        assertEquals(WalkthroughStep.Done, WalkthroughStep.Pair.next)
        assertNull(WalkthroughStep.Done.next)

        for (step in steps) {
            assertEquals(step, WalkthroughStep.fromIndex(step.index))
        }
        assertEquals(WalkthroughStep.Welcome, WalkthroughStep.fromIndex(-1))
        assertEquals(WalkthroughStep.Done, WalkthroughStep.fromIndex(99))
    }

    @Test
    fun resolveStartupWalkthroughHandlesFreshInstallResumeAndExistingUsers() {
        val fresh = resolveStartupWalkthrough(
            persistence = WalkthroughPersistence(completed = false, currentStepIndex = WalkthroughStep.Welcome.index),
            hasPairedDevices = false,
        )
        assertTrue(fresh.showWalkthrough)
        assertEquals(WalkthroughStep.Welcome, fresh.initialStep)
        assertFalse(fresh.markCompletedAutomatically)

        val resumed = resolveStartupWalkthrough(
            persistence = WalkthroughPersistence(completed = false, currentStepIndex = WalkthroughStep.Pair.index),
            hasPairedDevices = false,
        )
        assertTrue(resumed.showWalkthrough)
        assertEquals(WalkthroughStep.Pair, resumed.initialStep)
        assertFalse(resumed.markCompletedAutomatically)

        val upgradeWithDevices = resolveStartupWalkthrough(
            persistence = WalkthroughPersistence(completed = false, currentStepIndex = WalkthroughStep.Welcome.index),
            hasPairedDevices = true,
        )
        assertFalse(upgradeWithDevices.showWalkthrough)
        assertTrue(upgradeWithDevices.markCompletedAutomatically)

        val pairedDuringActiveWelcome = resolveStartupWalkthrough(
            persistence = WalkthroughPersistence(completed = false, currentStepIndex = WalkthroughStep.Welcome.index),
            hasPairedDevices = true,
            walkthroughAlreadyActive = true,
        )
        assertTrue(pairedDuringActiveWelcome.showWalkthrough)
        assertEquals(WalkthroughStep.Welcome, pairedDuringActiveWelcome.initialStep)
        assertFalse(pairedDuringActiveWelcome.markCompletedAutomatically)

        val completed = resolveStartupWalkthrough(
            persistence = WalkthroughPersistence(completed = true, currentStepIndex = WalkthroughStep.Done.index),
            hasPairedDevices = true,
        )
        assertFalse(completed.showWalkthrough)
        assertFalse(completed.markCompletedAutomatically)
    }

    @Test
    fun persistenceMovesForwardBackAndCompletes() {
        val start = WalkthroughPersistence()
        assertEquals(WalkthroughStep.Permissions, start.advanceStep().currentStep)
        assertEquals(WalkthroughStep.Welcome, start.advanceStep().previousStep().currentStep)
        val done = WalkthroughPersistence(currentStepIndex = WalkthroughStep.Pair.index).advanceStep()
        assertTrue(done.completed)
        assertEquals(0, done.currentStepIndex)
        assertEquals(WalkthroughStep.Welcome, done.reopen().currentStep)
    }
}
