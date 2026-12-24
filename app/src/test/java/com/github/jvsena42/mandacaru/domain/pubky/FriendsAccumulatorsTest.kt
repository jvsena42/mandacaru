package com.github.jvsena42.mandacaru.domain.pubky

import com.github.jvsena42.mandacaru.data.pubky.PubkyException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FriendsAccumulatorsTest {
    private val me = "y".repeat(52)
    private val alice = "a".repeat(51) + "o"
    private val bob = "b".repeat(51) + "o"
    private val client = FakePubkyClient()
    private val followed = FollowedAccounts(client)
    private val friends = FriendsAccumulators(client, followed, InMemoryPreferences())

    private fun follow(friend: String) { client.files["$me/pub/pubky.app/follows/$friend"] = byteArrayOf() }

    private fun share(friend: String, height: Int) {
        client.files["$friend/pub/mandacaru/mainnet-accumulator"] = accumulatorText(height).encodeToByteArray()
    }

    private fun copyOf(friend: String, height: Int, roots: List<String> = rootsAt(height)) =
        SourcedCopy(checkNotNull(AccumulatorCopy.parse(accumulatorText(height, roots = roots))), friend)

    @Test
    fun `reads the follows of the older layout`() = runTest {
        follow(alice)
        follow(me)
        follow("not-a-key")
        assertEquals(listOf(alice), followed.of(me).getOrThrow())
    }

    @Test
    fun `reads only the newer layout once its profile exists`() = runTest {
        follow(alice)
        client.files["$me/pub/social/v1/profile.json"] = "{}".encodeToByteArray()
        client.files["$me/pub/social/v1/follows/$bob.json"] = byteArrayOf()
        assertEquals(listOf(bob), followed.of(me).getOrThrow())
    }

    @Test
    fun `skips entries the specs don't allow`() = runTest {
        follow(alice)
        follow("$bob.json")
        follow("a".repeat(52))
        assertEquals(listOf(alice), followed.of(me).getOrThrow())
        client.files["$me/pub/social/v1/profile.json"] = "{}".encodeToByteArray()
        client.files["$me/pub/social/v1/follows/$alice"] = byteArrayOf()
        client.files["$me/pub/social/v1/follows/$bob.json"] = byteArrayOf()
        client.files["$me/pub/social/v1/follows/$alice.json.json"] = byteArrayOf()
        assertEquals(listOf(bob), followed.of(me).getOrThrow())
    }

    @Test
    fun `a name is not cut in the middle of an emoji`() = runTest {
        client.files["$alice/pub/pubky.app/profile.json"] =
            """{"name":"${"x".repeat(39)}🌵"}""".encodeToByteArray()
        assertEquals("x".repeat(39), followed.nameOf(alice))
    }

    @Test
    fun `a failure is not taken for following nobody`() = runTest {
        client.readFailure = PubkyException.Failed("offline")
        assertTrue(followed.of(me).isFailure)
    }

    @Test
    fun `a name is kept to one plain line`() = runTest {
        client.files["$alice/pub/pubky.app/profile.json"] =
            """{"name":"  Al\nice\u202E ${"x".repeat(60)}"}""".encodeToByteArray()
        assertEquals("Alice " + "x".repeat(34), followed.nameOf(alice))
        assertNull(followed.nameOf(bob))
    }

    @Test
    fun `asks nobody while the setting is off`() = runTest {
        follow(alice)
        share(alice, 1_000)
        assertTrue(friends.lookUp(me).getOrThrow().isEmpty())
        assertEquals(0, client.reads)
    }

    @Test
    fun `finds and remembers the friends that share`() = runTest {
        friends.setOn(true)
        follow(alice)
        follow(bob)
        share(alice, 1_000)
        assertEquals(listOf(copyOf(alice, 1_000)), friends.lookUp(me).getOrThrow())
        assertEquals(listOf(alice), friends.remembered())
    }

    @Test
    fun `an ignored friend stays ignored until the setting is reset`() = runTest {
        friends.setOn(true)
        follow(alice)
        share(alice, 1_000)
        friends.ignore(alice)
        assertTrue(friends.lookUp(me).getOrThrow().isEmpty())
        friends.setOn(false)
        friends.setOn(true)
        assertEquals(1, friends.lookUp(me).getOrThrow().size)
    }

    @Test
    fun `a friend's copy needs two blocks over the user's own`() {
        val own = accumulator(1_000)
        assertEquals(listOf(SourcedCopy(own)), rankCopies(own, listOf(copyOf(alice, 1_001))))
        assertEquals(
            listOf(copyOf(alice, 1_002), SourcedCopy(own)),
            rankCopies(own, listOf(copyOf(alice, 1_002))),
        )
    }

    @Test
    fun `copies that disagree about a block are all skipped`() {
        val wrong = rootsAt(7)
        val ranked = rankCopies(
            null,
            listOf(copyOf(alice, 1_010), copyOf(bob, 1_010, wrong), copyOf(bob, 1_005)),
        )
        assertEquals(listOf(copyOf(bob, 1_005)), ranked)
        assertEquals(
            listOf(copyOf(alice, 1_010)),
            rankCopies(null, listOf(copyOf(alice, 1_010), copyOf(bob, 1_010))),
        )
    }
}
