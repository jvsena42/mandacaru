package com.github.jvsena42.mandacaru.data

import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey

enum class PreferenceKeys(val dataStoreKey: Preferences.Key<String>) {
    CURRENT_NETWORK(stringPreferencesKey("CURRENT_NETWORK")),
    CURRENT_RPC_PORT(stringPreferencesKey("CURRENT_RPC_PORT")),
    PENDING_UTREEXO_SNAPSHOT(stringPreferencesKey("PENDING_UTREEXO_SNAPSHOT")),
    WALLET_BIRTHDAY_YEAR(stringPreferencesKey("WALLET_BIRTHDAY_YEAR")),
    WALLET_NEEDS_RESCAN(stringPreferencesKey("WALLET_NEEDS_RESCAN")),
    /** Where the owed wallet rescan starts, or empty for the wallet birthday. */
    WALLET_RESCAN_FROM(stringPreferencesKey("WALLET_RESCAN_FROM")),

    /** The last mainnet block the node was seen to have validated. */
    NODE_VALIDATED_HEIGHT(stringPreferencesKey("NODE_VALIDATED_HEIGHT")),

    /** The mainnet block of the accumulator the node was last started from. */
    NODE_STARTED_FROM_HEIGHT(stringPreferencesKey("NODE_STARTED_FROM_HEIGHT")),

    /** When [NODE_VALIDATED_HEIGHT] was last seen. */
    NODE_VALIDATED_AT(stringPreferencesKey("NODE_VALIDATED_AT")),
    PUBKY_COPY_TO_APPLY(stringPreferencesKey("PUBKY_COPY_TO_APPLY")),

    /** The block the app last restarted for, so it never does so twice for the same one. */
    PUBKY_RESTARTED_FOR(stringPreferencesKey("PUBKY_RESTARTED_FOR")),
    PUBKY_RESTORED_HEIGHT(stringPreferencesKey("PUBKY_RESTORED_HEIGHT")),
    PUBKY_UPLOADED_HEIGHT(stringPreferencesKey("PUBKY_UPLOADED_HEIGHT")),
    PUBKY_UPLOADED_AT(stringPreferencesKey("PUBKY_UPLOADED_AT")),
    PUBKY_SHARING(stringPreferencesKey("PUBKY_SHARING")),

    /** The accounts that may have a public copy of the accumulator, separated by commas. */
    PUBKY_PUBLIC_COPIES(stringPreferencesKey("PUBKY_PUBLIC_COPIES")),
    PUBKY_SHARED_HEIGHT(stringPreferencesKey("PUBKY_SHARED_HEIGHT")),

    /** The account just signed in to, until its public folder is known to be empty. */
    PUBKY_LEFTOVERS_OF(stringPreferencesKey("PUBKY_LEFTOVERS_OF")),

    /** The homeserver turned the session down, so the user was signed out without asking. */
    PUBKY_ACCESS_LOST(stringPreferencesKey("PUBKY_ACCESS_LOST")),
    UPDATE_LAST_CHECK(stringPreferencesKey("UPDATE_LAST_CHECK")),
    UPDATE_LATEST_VERSION(stringPreferencesKey("UPDATE_LATEST_VERSION")),
    UPDATE_LATEST_APK_URL(stringPreferencesKey("UPDATE_LATEST_APK_URL")),
    UPDATE_SEEN_VERSION(stringPreferencesKey("UPDATE_SEEN_VERSION")),
    GEOIP_LAST_CHECK(stringPreferencesKey("GEOIP_LAST_CHECK")),
    GEOIP_DB_MONTH(stringPreferencesKey("GEOIP_DB_MONTH")),
    GEOIP_FLAGS_ENABLED(stringPreferencesKey("GEOIP_FLAGS_ENABLED")),
    USE_ALSO_MOBILE_DATA(stringPreferencesKey("USE_ALSO_MOBILE_DATA")),
    ENABLE_ADVANCED_FEATURES(stringPreferencesKey("ENABLE_ADVANCED_FEATURES")),
    CUSTOM_ELECTRUM_PORT(stringPreferencesKey("CUSTOM_ELECTRUM_PORT")),
    TOR_ENABLED(stringPreferencesKey("TOR_ENABLED")),
    CUSTOM_TOR_PROXY(stringPreferencesKey("CUSTOM_TOR_PROXY")),
    TOR_MODE(stringPreferencesKey("TOR_MODE"))
}
