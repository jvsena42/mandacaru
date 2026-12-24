package com.github.jvsena42.mandacaru.domain.pubky

import com.github.jvsena42.mandacaru.domain.floresta.SnapshotCodec
import org.json.JSONArray
import org.json.JSONObject

fun blockHash(height: Int, fork: Char = '0') = fork + height.toString().padStart(63, '0')

fun rootsAt(height: Int) = listOf(height.toString().padStart(64, 'a'), height.toString().padStart(64, 'b'))

fun accumulatorText(
    height: Int,
    hash: String = blockHash(height),
    roots: List<String> = rootsAt(height),
    leaves: Long = 5,
    network: String = "bitcoin",
): String = SnapshotCodec.encodeCompact(
    JSONObject()
        .put("version", 1)
        .put("network", network)
        .put("block_hash", hash)
        .put("height", height)
        .put("leaves", leaves)
        .put("roots", JSONArray(roots))
        .toString(),
)

fun accumulator(height: Int) = checkNotNull(AccumulatorCopy.parse(accumulatorText(height)))
