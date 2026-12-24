package com.github.jvsena42.mandacaru.domain.pubky

import com.florestad.Network
import com.github.jvsena42.mandacaru.data.PreferenceKeys
import com.github.jvsena42.mandacaru.data.PreferencesDataSource
import com.github.jvsena42.mandacaru.domain.settings.TorMode
import com.github.jvsena42.mandacaru.domain.settings.getTorMode

/** Whether this node may talk to Pubky at all. */
enum class PubkyAccess {
    ALLOWED,

    /** The Pubky library cannot use a proxy, so its traffic would expose the user's IP address. */
    PAUSED_FOR_TOR,

    /** Accumulators are only synced for mainnet. */
    MAINNET_ONLY,
}

suspend fun PreferencesDataSource.pubkyAccess(): PubkyAccess = when {
    getString(PreferenceKeys.CURRENT_NETWORK, Network.BITCOIN.name) != Network.BITCOIN.name ->
        PubkyAccess.MAINNET_ONLY
    getTorMode() != TorMode.OFF -> PubkyAccess.PAUSED_FOR_TOR
    else -> PubkyAccess.ALLOWED
}
