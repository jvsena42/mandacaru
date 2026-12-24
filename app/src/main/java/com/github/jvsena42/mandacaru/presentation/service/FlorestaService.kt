package com.github.jvsena42.mandacaru.presentation.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.graphics.toColorInt
import com.github.jvsena42.mandacaru.R
import com.github.jvsena42.mandacaru.common.runSuspendCatching
import com.github.jvsena42.mandacaru.data.FlorestaRpc
import com.github.jvsena42.mandacaru.data.PreferenceKeys
import com.github.jvsena42.mandacaru.data.PreferencesDataSource
import com.github.jvsena42.mandacaru.data.network.NetworkPolicyManager
import com.github.jvsena42.mandacaru.domain.floresta.FlorestaDaemon
import com.github.jvsena42.mandacaru.domain.floresta.SyncPhase
import com.github.jvsena42.mandacaru.domain.floresta.SyncSnapshot
import com.github.jvsena42.mandacaru.domain.floresta.UtreexoBridgeAutoConnect
import com.github.jvsena42.mandacaru.domain.floresta.RescanCompletionTracker
import com.github.jvsena42.mandacaru.domain.floresta.RescanOutcome
import com.github.jvsena42.mandacaru.domain.floresta.WalletRescanGate
import com.github.jvsena42.mandacaru.domain.floresta.computeFilterSyncDecimal
import com.github.jvsena42.mandacaru.domain.floresta.computeHeaderSyncProgress
import com.github.jvsena42.mandacaru.domain.floresta.computeRescanProgressDecimal
import com.github.jvsena42.mandacaru.domain.floresta.isLikelyStalled
import com.github.jvsena42.mandacaru.domain.floresta.clearOwedRescan
import com.github.jvsena42.mandacaru.domain.floresta.getInt
import com.github.jvsena42.mandacaru.domain.floresta.phase
import com.github.jvsena42.mandacaru.domain.floresta.recordValidated
import com.github.jvsena42.mandacaru.domain.model.florestaRPC.response.PeerInfoResult
import com.github.jvsena42.mandacaru.domain.model.florestaRPC.response.Result as BlockchainInfo
import com.github.jvsena42.mandacaru.domain.pubky.AccumulatorSync
import com.github.jvsena42.mandacaru.domain.pubky.NodeRestarter
import com.github.jvsena42.mandacaru.presentation.ui.screens.main.MainActivity
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.android.ext.android.inject

class FlorestaService : Service() {
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val florestaDaemon: FlorestaDaemon by inject()
    private val florestaRpc: FlorestaRpc by inject()
    private val utreexoBridgeAutoConnect: UtreexoBridgeAutoConnect by inject()
    private val preferencesDataSource: PreferencesDataSource by inject()
    private val networkPolicyManager: NetworkPolicyManager by inject()
    private val accumulatorSync: AccumulatorSync by inject()
    private val nodeRestarter: NodeRestarter by inject()
    private val isStopping = AtomicBoolean(false)
    private val exitProcessOnDestroy = AtomicBoolean(false)
    private var notificationPollingJob: Job? = null
    private var wifiStateJob: Job? = null
    @Volatile private var waitingForWifi = false
    private var startupSeedDone = false
    private val walletRescanGate = WalletRescanGate()
    private val rescanCompletion = RescanCompletionTracker()
    private val rescanInFlight = AtomicBoolean(false)

    companion object {
        private const val TAG = "FlorestaService"
        private const val FLORESTA_NOTIFICATION_ID = 1000
        private const val CHANNEL_ID = "floresta_service_channel"
        private const val CHANNEL_NAME = "Mandacaru Service"

        const val ACTION_STOP_SERVICE = "com.github.jvsena42.mandacaru.ACTION_STOP_SERVICE"
        private const val EXIT_GRACE_MS = 500L
        const val ACTION_EXIT_APP = "com.github.jvsena42.mandacaru.ACTION_EXIT_APP"
        private const val STOP_TIMEOUT_MS = 10_000L
        private const val NOTIFICATION_POLL_INTERVAL_MS = 10_000L
        private const val COLOR_PRIMARY = "#FF815600"
        private const val COLOR_SYNCED = "#006D37"
        private const val FULL_SYNC_THRESHOLD = 1.0f
        private const val PERCENTAGE_MULTIPLIER = 100
        private const val MAINNET_CHAIN = "main"

        /** The node's answer to a rescan of an empty wallet. */
        private const val NO_ADDRESSES = "No addresses to rescan"
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(FLORESTA_NOTIFICATION_ID, createNotification())
        nodeRestarter.restartInBackground = ::restartInBackground
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            CHANNEL_NAME,
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Shows when Mandacaru is running"
            setShowBadge(false)
        }

        val notificationManager = getSystemService(NotificationManager::class.java)
        notificationManager?.createNotificationChannel(channel)
    }

    private fun createNotification(): Notification {
        // Intent to open the app when notification is clicked
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openAppPendingIntent = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // Intent to stop the service and exit app
        val stopIntent = Intent(this, FlorestaService::class.java).apply {
            action = ACTION_STOP_SERVICE
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Mandacaru")
            .setContentText("Starting node...")
            .setSubText("Initializing")
            .setSmallIcon(R.drawable.ic_notification)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setAutoCancel(false)
            .setOngoing(true)
            .setProgress(0, 0, true)
            .setColor(COLOR_PRIMARY.toColorInt())
            .setColorized(true)
            .setContentIntent(openAppPendingIntent)
            .addAction(
                R.drawable.ic_x,
                "Stop",
                stopPendingIntent
            )
            .build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.d(TAG, "onStartCommand: action=${intent?.action}")

        when (intent?.action) {
            ACTION_STOP_SERVICE -> {
                Log.d(TAG, "Stop service action received")
                stopServiceAndExitApp()
                return START_NOT_STICKY
            }
            else -> {
                runCatching {
                    ioScope.launch {
                        Log.d(TAG, "Starting Floresta daemon")
                        florestaDaemon.start()
                    }
                    startNotificationPolling()
                    observeWifiState()
                }.onFailure { e ->
                    Log.e(TAG, "onStartCommand error: ", e)
                }
            }
        }

        return START_STICKY
    }

    private fun observeWifiState() {
        wifiStateJob?.cancel()
        wifiStateJob = ioScope.launch {
            networkPolicyManager.isWaitingForWifi.collect { waiting ->
                waitingForWifi = waiting
                if (waiting) {
                    val notificationManager =
                        getSystemService(NotificationManager::class.java)
                    notificationManager?.notify(
                        FLORESTA_NOTIFICATION_ID,
                        createWaitingForWifiNotification()
                    )
                }
            }
        }
    }

    private fun startNotificationPolling() {
        notificationPollingJob?.cancel()
        notificationPollingJob = ioScope.launch {
            while (true) {
                delay(NOTIFICATION_POLL_INTERVAL_MS)
                runSuspendCatching {
                    florestaRpc.getBlockchainInfo().collect { result ->
                        result.onSuccess { data -> onBlockchainInfo(data.result) }
                    }
                }.onFailure { e ->
                    Log.d(TAG, "Notification poll failed: ${e.message}")
                }
            }
        }
    }

    private suspend fun onBlockchainInfo(info: BlockchainInfo) {
        if (info.chain == MAINNET_CHAIN) {
            preferencesDataSource.recordValidated(
                height = info.validated,
                headers = info.height,
                now = System.currentTimeMillis(),
            )
        }
        val peers = florestaRpc.getPeerInfo().firstOrNull()?.getOrNull()?.result.orEmpty()
        val stalled = isLikelyStalled(
            progress = info.progress,
            ibd = info.ibd,
            ourHeight = info.height,
            peers = peers,
        )
        val filterSyncDecimal = computeFilterSyncDecimal(
            filters = info.filters,
            height = info.height,
        )
        val snapshot = SyncSnapshot(
            ibd = info.ibd,
            progress = info.progress,
            filterSyncDecimal = filterSyncDecimal,
            stalled = stalled,
            rescanInProgress = info.rescanInProgress,
            rescanPending = preferencesDataSource
                .getBoolean(PreferenceKeys.WALLET_NEEDS_RESCAN, false),
        )

        updateSyncNotification(
            snapshot = snapshot,
            height = info.height,
            peers = peers,
            rescanProgressDecimal = computeRescanProgressDecimal(
                processed = info.rescanBlocksProcessed,
                total = info.rescanBlocksTotal,
            ),
        )

        if (!startupSeedDone) {
            startupSeedDone = true
            ioScope.launch { utreexoBridgeAutoConnect.seedOnStartup() }
        } else {
            ioScope.launch { utreexoBridgeAutoConnect.ensureUtreexoPeers() }
        }

        if (info.chain == MAINNET_CHAIN) ioScope.launch {
            runSuspendCatching { accumulatorSync.onPoll(info, isSynced = snapshot.isChainSynced()) }
                .onFailure { e -> Log.e(TAG, "Pubky sync failed", e) }
        }

        settleTriggeredRescan(info)
        maybeTriggerWalletRescan(
            snapshot = snapshot,
            // Compact filters must be downloaded all the way to the tip before
            // a rescan can find every relevant block. A null decimal means
            // cfilters are disabled or started from genesis — nothing to wait on.
            filtersComplete = filterSyncDecimal == null ||
                    filterSyncDecimal >= FULL_SYNC_THRESHOLD,
        )
    }

    private fun SyncSnapshot.isChainSynced(): Boolean =
        !ibd && progress >= FULL_SYNC_THRESHOLD && !stalled

    /**
     * `loaddescriptor` rescans on its own, up to the tip, but changing the
     * wallet birthday does not: the node only applies it to later rescans.
     * Trigger one rescan once the chain is fully validated AND filter headers
     * have reached the tip (with a grace window), then clear the
     * [PreferenceKeys.WALLET_NEEDS_RESCAN] flag so it only fires once. A rescan
     * downloads every filter in its range, so it must not fire needlessly.
     *
     * Skips while a rescan is already running so we never stack duplicates.
     * The UI reports "not synced" for as long as the flag is set, so a rescan
     * that keeps failing gives up rather than pinning it there forever.
     */
    private fun maybeTriggerWalletRescan(snapshot: SyncSnapshot, filtersComplete: Boolean) {
        // Called unconditionally so the gate keeps tracking how long we have
        // been at the tip, even while no rescan is owed.
        val shouldTrigger = walletRescanGate.shouldTrigger(
            chainFullySynced = snapshot.isChainSynced(),
            filtersComplete = filtersComplete,
            rescanInProgress = snapshot.rescanInProgress,
        )
        if (!shouldTrigger || !snapshot.rescanPending) return
        if (!rescanInFlight.compareAndSet(false, true)) return

        ioScope.launch {
            try {
                val fromHeight = preferencesDataSource.getInt(PreferenceKeys.WALLET_RESCAN_FROM)
                Log.i(TAG, "Triggering the owed rescanblockchain from height $fromHeight")
                val result = florestaRpc.rescan(fromHeight).firstOrNull()
                if (result?.isSuccess == true) {
                    walletRescanGate.onTriggered()
                    rescanCompletion.onTriggered()
                    Log.i(TAG, "Wallet rescan triggered; flag stays set until it completes")
                } else if (result?.exceptionOrNull()?.message.orEmpty().contains(NO_ADDRESSES)) {
                    // Nothing to find: there is no wallet yet, and loading one scans for it.
                    preferencesDataSource.clearOwedRescan()
                } else {
                    Log.w(TAG, "rescan failed: ${result?.exceptionOrNull()?.message}")
                    giveUpOnRescanIfExhausted()
                }
            } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                Log.w(TAG, "Wallet rescan trigger failed: ${e.message}")
                giveUpOnRescanIfExhausted()
            } finally {
                rescanInFlight.set(false)
            }
        }
    }

    /**
     * Clears [PreferenceKeys.WALLET_NEEDS_RESCAN] only once the rescan we triggered
     * is reported over without an error. One lost to a node restart is triggered
     * again by the gate; one that failed counts against the gate's budget.
     */
    private suspend fun settleTriggeredRescan(info: BlockchainInfo) {
        when (val outcome = rescanCompletion.onPoll(info.rescanInProgress, info.rescanError)) {
            null -> Unit
            RescanOutcome.Completed -> {
                preferencesDataSource.clearOwedRescan()
                Log.i(TAG, "Wallet rescan completed; flag cleared")
            }
            is RescanOutcome.Failed -> {
                Log.w(TAG, "Wallet rescan failed on the node: ${outcome.reason}")
                giveUpOnRescanIfExhausted()
            }
        }
    }

    private suspend fun giveUpOnRescanIfExhausted() {
        if (!walletRescanGate.onFailed()) return
        preferencesDataSource.clearOwedRescan()
        Log.w(TAG, "Wallet rescan gave up after repeated failures; flag cleared")
    }

    private fun updateSyncNotification(
        snapshot: SyncSnapshot,
        height: Int,
        peers: List<PeerInfoResult>,
        rescanProgressDecimal: Float?,
    ) {
        val notificationManager = getSystemService(NotificationManager::class.java) ?: return

        if (waitingForWifi) {
            notificationManager.notify(
                FLORESTA_NOTIFICATION_ID,
                createWaitingForWifiNotification()
            )
            return
        }

        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openAppPendingIntent = PendingIntent.getActivity(
            this, 0, openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, FlorestaService::class.java).apply {
            action = ACTION_STOP_SERVICE
        }
        val stopPendingIntent = PendingIntent.getService(
            this, 1, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val phase = snapshot.phase()
        val content = syncNotificationContent(
            phase = phase,
            snapshot = snapshot,
            headerSyncDecimal = if (phase == SyncPhase.HEADERS) {
                computeHeaderSyncProgress(height, peers)
            } else {
                null
            },
            rescanProgressDecimal = rescanProgressDecimal,
            height = height,
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Mandacaru")
            .setSmallIcon(R.drawable.ic_notification)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setAutoCancel(false)
            .setOngoing(true)
            .setContentIntent(openAppPendingIntent)
            .addAction(R.drawable.ic_x, "Stop", stopPendingIntent)
            .applySyncState(content)

        notificationManager.notify(FLORESTA_NOTIFICATION_ID, builder.build())
    }

    private fun NotificationCompat.Builder.applySyncState(
        content: SyncNotificationContent,
    ): NotificationCompat.Builder {
        setContentText(content.contentText)
            .setSubText(content.subText)
            .setColor(if (content.synced) COLOR_SYNCED.toColorInt() else COLOR_PRIMARY.toColorInt())
            .setColorized(true)
        when {
            content.indeterminate -> setProgress(0, 0, true)
            content.progressPercent != null ->
                setProgress(PERCENTAGE_MULTIPLIER, content.progressPercent, false)
        }
        return this
    }

    private fun stopServiceAndExitApp() {
        if (!isStopping.compareAndSet(false, true)) {
            Log.d(TAG, "stopServiceAndExitApp: already stopping, ignoring")
            return
        }
        Log.d(TAG, "stopServiceAndExitApp called")
        notificationPollingJob?.cancel()
        wifiStateJob?.cancel()

        // Update notification to show shutdown in progress
        val notificationManager = getSystemService(NotificationManager::class.java)
        notificationManager?.notify(FLORESTA_NOTIFICATION_ID, createStoppingNotification())

        ioScope.launch {
            // No timeout: the process ends right after, so giving up on the stop (for
            // example while a start is still loading the chain) would kill the node mid-write.
            Log.d(TAG, "Stopping Floresta daemon before exit")
            runSuspendCatching { florestaDaemon.stopForExit() }
                .onFailure { e -> Log.e(TAG, "Error stopping Floresta daemon", e) }

            // Send broadcast to close activities
            sendBroadcast(Intent(ACTION_EXIT_APP).setPackage(packageName))

            // Stop foreground service and remove notification; onDestroy ends the process.
            exitProcessOnDestroy.set(true)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    /**
     * Ends the process with no activity to bring it back: the system starts a sticky service
     * again, and with it the node.
     */
    private fun restartInBackground() {
        if (!isStopping.compareAndSet(false, true)) return
        notificationPollingJob?.cancel()
        ioScope.launch {
            runSuspendCatching { florestaDaemon.stopForExit() }
                .onFailure { e -> Log.e(TAG, "Error stopping the node before restart", e) }
            Process.killProcess(Process.myPid())
        }
    }

    private suspend fun stopDaemonWithTimeout() {
        Log.d(TAG, "Stopping Floresta daemon")
        runSuspendCatching {
            withTimeoutOrNull(STOP_TIMEOUT_MS) {
                florestaDaemon.stop()
            }
        }.onSuccess { result ->
            if (result == null) {
                Log.w(TAG, "Floresta daemon stop timed out after ${STOP_TIMEOUT_MS}ms")
            } else {
                Log.d(TAG, "Floresta daemon stopped successfully")
            }
        }.onFailure { e ->
            Log.e(TAG, "Error stopping daemon: ", e)
        }
    }

    private fun createWaitingForWifiNotification(): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openAppPendingIntent = PendingIntent.getActivity(
            this, 0, openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = Intent(this, FlorestaService::class.java).apply {
            action = ACTION_STOP_SERVICE
        }
        val stopPendingIntent = PendingIntent.getService(
            this, 1, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Mandacaru")
            .setContentText(getString(R.string.waiting_for_wifi))
            .setSubText(getString(R.string.waiting_for_wifi_subtitle))
            .setSmallIcon(R.drawable.ic_notification)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setAutoCancel(false)
            .setOngoing(true)
            .setColor(COLOR_PRIMARY.toColorInt())
            .setColorized(true)
            .setContentIntent(openAppPendingIntent)
            .addAction(R.drawable.ic_x, "Stop", stopPendingIntent)
            .build()
    }

    private fun createStoppingNotification(): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Mandacaru")
            .setContentText("Stopping node...")
            .setSubText("Shutting down")
            .setSmallIcon(R.drawable.ic_notification)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setAutoCancel(false)
            .setOngoing(true)
            .setProgress(0, 0, true)
            .setColor(COLOR_PRIMARY.toColorInt())
            .setColorized(true)
            .build()
    }

    override fun onDestroy() {
        super.onDestroy()
        Log.d(TAG, "onDestroy called")
        notificationPollingJob?.cancel()
        wifiStateJob?.cancel()
        if (isStopping.compareAndSet(false, true)) {
            // Only stop daemon here if stopServiceAndExitApp wasn't called
            runBlocking(Dispatchers.IO) {
                stopDaemonWithTimeout()
            }
        }
        ioScope.cancel()
        if (exitProcessOnDestroy.get()) {
            // The node's runtime, listeners and global logger live as long as the process and
            // can't be torn down from Kotlin, so a relaunch into this process could not start a
            // second node. "Stop" therefore ends the process once the activities have closed.
            // Posted on the main looper: ioScope is cancelled above.
            Handler(Looper.getMainLooper()).postDelayed(
                { Process.killProcess(Process.myPid()) },
                EXIT_GRACE_MS,
            )
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
