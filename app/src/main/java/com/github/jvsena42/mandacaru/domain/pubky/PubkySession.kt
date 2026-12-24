package com.github.jvsena42.mandacaru.domain.pubky

/**
 * A signed-in Pubky account.
 *
 * @property pubky the account's public key, z-base-32 without a prefix.
 * @property secret the credential that acts for the account within [capabilities]. Never log it.
 */
data class PubkySession(
    val pubky: String,
    val secret: String,
    val capabilities: List<String>,
) {
    override fun toString(): String = "PubkySession(pubky=$pubky, capabilities=$capabilities)"
}
