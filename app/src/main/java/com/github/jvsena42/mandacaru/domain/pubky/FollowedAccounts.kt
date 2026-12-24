package com.github.jvsena42.mandacaru.domain.pubky

import com.github.jvsena42.mandacaru.common.runSuspendCatching
import com.github.jvsena42.mandacaru.data.pubky.PubkyClient
import com.github.jvsena42.mandacaru.data.pubky.PubkyException
import org.json.JSONObject

/**
 * Who an account follows, from its public social records. An account keeps them in one of two
 * layouts: pubky-social-specs 1.x counts as soon as its profile exists there, and pubky-app-specs
 * 0.x until then. The move copies everything and leaves the old records behind.
 */
class FollowedAccounts(private val client: PubkyClient) {

    suspend fun of(pubky: String): Result<List<String>> = runSuspendCatching {
        val layout = layoutOf(pubky)
        val followed = linkedSetOf<String>()
        var cursor: String? = null
        repeat(MAX_PAGES) {
            val page = client.listPublic(pubky, layout.follows, cursor).getOrElse {
                // Nobody followed yet.
                if (it is PubkyException.NotFound) return@runSuspendCatching emptyList()
                throw it
            }
            page.entries.mapNotNullTo(followed) { followedIn(it, layout) }
            cursor = page.nextCursor
            if (cursor == null || followed.size >= MAX_FOLLOWED) return@runSuspendCatching followed.usable(pubky)
        }
        followed.usable(pubky)
    }

    /** The name [pubky] chose, or null. It is anybody's text: one short line of it is kept. */
    suspend fun nameOf(pubky: String): String? = runSuspendCatching {
        val profile = client.readPublic(pubky, layoutOf(pubky).profile).getOrThrow().decodeToString()
        JSONObject(profile).optString("name")
            .filterNot { it.isISOControl() || it.category == CharCategory.FORMAT }
            .trim()
            .take(MAX_NAME_LENGTH)
            // Cut in the middle of an emoji, it would end in half a character.
            .let { if (it.lastOrNull()?.isHighSurrogate() == true) it.dropLast(1) else it }
            .ifEmpty { null }
    }.getOrNull()

    private fun Set<String>.usable(self: String) = (this - self).take(MAX_FOLLOWED)

    private suspend fun layoutOf(pubky: String): Layout {
        val failure = client.readPublic(pubky, Layout.V1.profile).exceptionOrNull() ?: return Layout.V1
        if (failure is PubkyException.NotFound) return Layout.V0
        throw failure
    }

    private fun followedIn(entry: String, layout: Layout): String? = entry
        .substringAfter(layout.follows, missingDelimiterValue = "")
        .takeIf { it.endsWith(layout.followSuffix) }
        ?.removeSuffix(layout.followSuffix)
        ?.takeIf { PUBKY.matches(it) }

    private enum class Layout(val profile: String, val follows: String, val followSuffix: String) {
        V0("/pub/pubky.app/profile.json", "/pub/pubky.app/follows/", ""),
        V1("/pub/social/v1/profile.json", "/pub/social/v1/follows/", ".json"),
    }

    private companion object {
        /** A public key in z-base-32. Its last character holds a single bit. */
        val PUBKY = Regex("[ybndrfg8ejkmcpqxot1uwisza345h769]{51}[yo]")
        const val MAX_FOLLOWED = 1_000
        const val MAX_PAGES = 50
        const val MAX_NAME_LENGTH = 40
    }
}
