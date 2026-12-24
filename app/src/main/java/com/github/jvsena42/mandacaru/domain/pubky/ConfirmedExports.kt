package com.github.jvsena42.mandacaru.domain.pubky

import com.github.jvsena42.mandacaru.data.FlorestaRpc
import com.github.jvsena42.mandacaru.domain.floresta.UtreexoSnapshotService
import com.github.jvsena42.mandacaru.domain.model.florestaRPC.response.Result as BlockchainInfo
import kotlinx.coroutines.flow.firstOrNull

/**
 * The node can only export the accumulator of its newest block. This keeps the last few in memory
 * until their blocks have confirmations. Not thread safe.
 */
class ConfirmedExports(
    private val florestaRpc: FlorestaRpc,
    private val snapshotService: UtreexoSnapshotService,
) {
    /** Oldest first. */
    private val recent = ArrayDeque<AccumulatorCopy>()

    fun clear() = recent.clear()

    /** Exports the accumulator of [info]'s block, unless it is already here. */
    suspend fun capture(info: BlockchainInfo) {
        if (recent.lastOrNull()?.blockHash == info.bestBlock) return
        val copy = snapshotService.dump().getOrNull()?.let(AccumulatorCopy::parse) ?: return
        val after = florestaRpc.getBlockchainInfo().firstOrNull()?.getOrNull()?.result ?: return
        // The node labels an export with its newest header, even when it hasn't validated that
        // block yet. Only an export between two looks at the same validated tip is sure to match.
        val isConsistent = after.validated == after.height &&
            after.bestBlock == info.bestBlock &&
            copy.blockHash == info.bestBlock &&
            copy.height == info.validated &&
            copy.roots == after.rootHashes
        if (!isConsistent) return
        recent.removeAll { it.height >= copy.height }
        recent.addLast(copy)
        while (recent.size > MAX_RECENT) recent.removeFirst()
    }

    /** The newest export that has enough confirmations and is still in the best chain. */
    suspend fun newestConfirmed(tip: Int): AccumulatorCopy? =
        recent.lastOrNull { it.height <= tip - CONFIRMATIONS }?.takeIf { isInBestChain(it) }

    suspend fun isInBestChain(copy: AccumulatorCopy): Boolean =
        florestaRpc.getBlockHash(copy.height).firstOrNull()?.getOrNull()?.result == copy.blockHash

    private companion object {
        const val CONFIRMATIONS = 2
        const val MAX_RECENT = 6
    }
}
