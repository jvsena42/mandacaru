package com.github.jvsena42.mandacaru.domain.logs

import java.io.File

/**
 * Finds in the node's log how often a block could not be verified against the accumulator. The
 * node reports it nowhere else.
 */
object ProofFailures {
    /** The peer of each failure to verify [blockHash]: the node asks one after the other. */
    fun peers(logFiles: List<File>, blockHash: String): List<String> {
        // "Proof for block … is invalid, banning peer 7", or "Leaf data for block …".
        val failure = Regex("for block $blockHash is invalid, banning peer (\\d+)")
        return LogFiles.tail(logFiles, Int.MAX_VALUE).mapNotNull { failure.find(it)?.groupValues?.get(1) }
    }
}
