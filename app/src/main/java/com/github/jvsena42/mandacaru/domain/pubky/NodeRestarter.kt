package com.github.jvsena42.mandacaru.domain.pubky

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow

/**
 * Asks for the process to restart, which is the only way to start the node again. A visible
 * activity takes the request and comes back; otherwise the service does it in the background.
 */
class NodeRestarter {
    /** Collected by the activity while it is visible. */
    val foregroundRequests = MutableSharedFlow<Unit>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    /** Set by the running service. */
    @Volatile
    var restartInBackground: () -> Unit = {}

    fun restart() {
        if (foregroundRequests.subscriptionCount.value > 0) {
            foregroundRequests.tryEmit(Unit)
        } else {
            restartInBackground()
        }
    }
}
