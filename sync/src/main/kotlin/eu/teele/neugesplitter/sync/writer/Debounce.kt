package eu.teele.neugesplitter.sync.writer

import kotlin.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Runs [action] once changes have stopped for [quiet], so that a burst of entries goes up as one
 * object (TR-14, SY-14). Each change starts the wait afresh, however long that holds it back, and a
 * manual sync cuts it short. [quiet] is asked again for each wait, and none runs at once. Changes
 * made while [action] runs start the next wait.
 *
 * [action] runs in [scope], one at a time, and is expected to handle its own failures.
 */
class Debounce(
    scope: CoroutineScope,
    private val quiet: suspend () -> Duration,
    private val action: suspend () -> Unit,
) {

    /** True for a run that does not wait. */
    private val signals = Channel<Boolean>(Channel.UNLIMITED)

    init {
        scope.launch {
            for (urgent in signals) {
                if (!urgent) settle()
                action()
            }
        }
    }

    /** Something changed that is to be written. */
    fun changed() {
        signals.trySend(false)
    }

    /** Runs without waiting any longer, as a manual sync does (SY-9). */
    fun now() {
        signals.trySend(true)
    }

    /** Waits until changes stop or a run is wanted now; with no wait, takes in those queued. */
    private suspend fun settle() {
        while (true) {
            val wait = quiet()
            val urgent =
                if (wait.isPositive()) withTimeoutOrNull(wait) { signals.receive() }
                else signals.tryReceive().getOrNull()
            if (urgent == null || urgent) return
        }
    }
}
