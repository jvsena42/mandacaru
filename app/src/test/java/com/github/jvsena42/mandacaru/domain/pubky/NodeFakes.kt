package com.github.jvsena42.mandacaru.domain.pubky

import com.github.jvsena42.mandacaru.domain.floresta.FlorestaDaemon
import com.github.jvsena42.mandacaru.domain.floresta.SnapshotCodec
import com.github.jvsena42.mandacaru.domain.model.florestaRPC.response.GetBlockHashResponse
import com.github.jvsena42.mandacaru.domain.model.florestaRPC.response.GetBlockchainInfoResponse
import com.github.jvsena42.mandacaru.domain.model.florestaRPC.response.Result as BlockchainInfo
import com.github.jvsena42.mandacaru.fakes.FakeFlorestaRpc
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import java.io.File

fun nodeInfo(validated: Int, height: Int) = BlockchainInfo(
    bestBlock = blockHash(height), chain = "main", difficulty = 1f, height = height,
    ibd = false, latestBlockTime = 0, latestWork = "", leafCount = 5, rootCount = 2,
    rootHashes = rootsAt(validated), validated = validated,
)

class FakeNodeRpc : FakeFlorestaRpc() {
    lateinit var info: BlockchainInfo
    val reorged = mutableSetOf<Int>()
    override fun getBlockchainInfo(): Flow<Result<GetBlockchainInfoResponse>> =
        flowOf(Result.success(GetBlockchainInfoResponse(1, "2.0", info)))
    override fun getBlockHash(height: Int): Flow<Result<GetBlockHashResponse>> = flowOf(
        Result.success(
            GetBlockHashResponse(1, "2.0", blockHash(height, fork = if (height in reorged) 'f' else '0')),
        ),
    )
}

class FakeNodeDaemon : FlorestaDaemon {
    var dump = ""
    var logs = emptyList<File>()
    override suspend fun logFiles() = logs
    override suspend fun start() = Unit
    override suspend fun stop() = Unit
    override fun isRunning() = true
    override fun rpcCookieFile(): File? = null
    override suspend fun dumpUtreexoState() =
        Result.success(SnapshotCodec.normalizeToJson(dump))
    override suspend fun prepareForSnapshotImport() = Result.success(Unit)
}
