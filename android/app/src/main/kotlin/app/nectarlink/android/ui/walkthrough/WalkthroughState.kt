// SPDX-License-Identifier: GPL-3.0-or-later
package app.nectarlink.android.ui.walkthrough

/** The steps of the first-run setup walkthrough for pairing and PC control. */
enum class WalkthroughStep(val index: Int, val title: String) {
    Welcome(0, "Welcome"),
    Permissions(1, "Permissions"),
    Pair(2, "Pair with your PC"),
    Done(3, "Setup complete"),
    ;

    val next: WalkthroughStep?
        get() = entries.getOrNull(index + 1)

    val previous: WalkthroughStep?
        get() = entries.getOrNull(index - 1)

    companion object {
        fun fromIndex(index: Int): WalkthroughStep =
            entries.firstOrNull { it.index == index.coerceIn(0, entries.lastIndex) } ?: Welcome
    }
}

/** Persisted walkthrough flags stored in shared preferences. */
@androidx.compose.runtime.Immutable
data class WalkthroughPersistence(
    val completed: Boolean = false,
    val currentStepIndex: Int = 0,
) {
    val currentStep: WalkthroughStep
        get() = WalkthroughStep.fromIndex(currentStepIndex)

    fun advanceStep(): WalkthroughPersistence {
        // Pairing is the last step that needs doing: the Done step is only shown
        // on the way out, so advancing past Pair finishes the walkthrough.
        val nextStep = currentStep.next?.takeIf { currentStep != WalkthroughStep.Pair }
        return if (nextStep != null) {
            copy(currentStepIndex = nextStep.index)
        } else {
            complete()
        }
    }

    fun previousStep(): WalkthroughPersistence {
        val prevStep = currentStep.previous ?: return this
        return copy(currentStepIndex = prevStep.index)
    }

    fun goToStep(step: WalkthroughStep): WalkthroughPersistence =
        copy(currentStepIndex = step.index)

    fun complete(): WalkthroughPersistence = copy(
        completed = true,
        currentStepIndex = 0,
    )

    fun skip(): WalkthroughPersistence = complete()

    fun reopen(): WalkthroughPersistence = copy(
        completed = false,
        currentStepIndex = WalkthroughStep.Welcome.index,
    )
}

/** Startup decision for whether to show the walkthrough or go straight to Home. */
@androidx.compose.runtime.Immutable
data class StartupWalkthroughResolution(
    val showWalkthrough: Boolean,
    val initialStep: WalkthroughStep,
    val markCompletedAutomatically: Boolean,
)

/**
 * A fresh install opens at Welcome, an interrupted setup resumes its step,
 * an upgrade that already has a paired PC skips it, and a completed user stays Home.
 */
fun resolveStartupWalkthrough(
    persistence: WalkthroughPersistence,
    hasPairedDevices: Boolean,
    walkthroughAlreadyActive: Boolean = false,
): StartupWalkthroughResolution {
    if (persistence.completed) {
        return StartupWalkthroughResolution(false, WalkthroughStep.Welcome, false)
    }
    if (persistence.currentStepIndex > 0 || walkthroughAlreadyActive) {
        return StartupWalkthroughResolution(true, persistence.currentStep, false)
    }
    if (hasPairedDevices) {
        return StartupWalkthroughResolution(false, WalkthroughStep.Welcome, true)
    }
    return StartupWalkthroughResolution(true, WalkthroughStep.Welcome, false)
}
