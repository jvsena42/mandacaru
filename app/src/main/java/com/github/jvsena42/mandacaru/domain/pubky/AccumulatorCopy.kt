package com.github.jvsena42.mandacaru.domain.pubky

import com.github.jvsena42.mandacaru.domain.floresta.SnapshotCodec
import org.json.JSONObject

/** A mainnet accumulator as it is stored on a homeserver: the text the app also shares as a QR. */
data class AccumulatorCopy(
    val height: Int,
    val blockHash: String,
    val roots: List<String>,
    /** The `UTREEXO1…` text. */
    val text: String,
) {
    /** The form the node takes. */
    fun toJson(): String = SnapshotCodec.normalizeToJson(text)

    companion object {
        private const val MAINNET = "bitcoin"
        private const val MAX_TEXT_LENGTH = 8_192

        /** Null for anything that is not a well-formed mainnet accumulator: the text is remote. */
        fun parse(text: String): AccumulatorCopy? = runCatching {
            require(text.length <= MAX_TEXT_LENGTH && SnapshotCodec.isCompact(text))
            val snapshot = JSONObject(SnapshotCodec.normalizeToJson(text))
            require(snapshot.getString("network") == MAINNET)
            val rootsJson = snapshot.getJSONArray("roots")
            val roots = List(rootsJson.length()) { rootsJson.getString(it) }
            // One root per perfect tree in the forest, so one per bit set in the leaf count.
            require(roots.size == snapshot.getLong("leaves").countOneBits())
            val height = Math.toIntExact(snapshot.getLong("height"))
            require(height > 0)
            AccumulatorCopy(height, snapshot.getString("block_hash"), roots, text.trim())
        }.getOrNull()
    }
}
