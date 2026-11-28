// SPDX-License-Identifier: GPL-3.0-or-later
package app.nectarlink.android.service

/**
 * The pending-request queue kept from the camera/microphone auto-start flow.
 * The camera and microphone themselves are no longer offered to PCs, but the
 * one-shot, time-limited request semantics are kept and tested here.
 */
object PcAutoStart {
    enum class Kind { WEBCAM, MIC }

    internal data class Pending(val kind: Kind, val pcId: String, val at: Long)

    /** How long a request stays usable. */
    private const val PENDING_MS = 15_000L

    @Volatile private var pending: Pending? = null

    internal fun offer(request: Pending) {
        pending = request
    }

    /** The request that just came in, once; null when there's none or it's gone stale. */
    internal fun take(now: Long): Pending? {
        val request = pending ?: return null
        pending = null
        return request.takeIf { now - it.at in 0..PENDING_MS }
    }
}
