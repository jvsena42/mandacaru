package com.github.jvsena42.mandacaru.domain.pubky

import com.github.jvsena42.mandacaru.data.PreferencesDataSource
import com.github.jvsena42.mandacaru.data.pubky.PubkySessionStore
import com.github.jvsena42.mandacaru.domain.model.florestaRPC.response.Result as BlockchainInfo
import kotlinx.coroutines.sync.Mutex

/**
 * Keeps the user's accumulator on Pubky up to date while the node is synced, and catches up from
 * it while the node is behind. Driven by the service's poll of the node.
 */
class AccumulatorSync(
    private val backup: AccumulatorBackup,
    private val sharing: AccumulatorSharing,
    private val sessionStore: PubkySessionStore,
    private val preferences: PreferencesDataSource,
    private val upload: AccumulatorUpload,
    private val catchUp: CatchUp,
    private val watch: AppliedCopyWatch,
) {
    private val running = Mutex()

    /** [isSynced] is false while the node is behind or its sync looks stuck. */
    suspend fun onPoll(info: BlockchainInfo, isSynced: Boolean) {
        // An upload can outlast the poll interval. The next poll picks up whatever this one skips.
        if (!running.tryLock()) return
        try {
            // Also signed out: what is wrong with the node stays wrong.
            if (watch.onPoll(info)) return
            backup.onValidated(info.validated)
            val session = sessionStore.current()
            if (session == null || preferences.pubkyAccess() != PubkyAccess.ALLOWED) {
                upload.reset()
                catchUp.reset()
                return
            }
            sharing.withdrawIfUnwanted()
            when {
                isSynced && info.validated == info.height -> {
                    upload.onSynced(info)
                    catchUp.onSynced(session.pubky)
                }
                info.ibd || info.height - info.validated >= BEHIND -> catchUp.onBehind(info, session.pubky)
            }
        } finally {
            running.unlock()
        }
    }

    private companion object {
        /** Fewer blocks are quicker to validate than to look for. */
        const val BEHIND = 6
    }
}
