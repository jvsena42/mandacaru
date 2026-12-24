package com.github.jvsena42.mandacaru

import android.app.Application
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.SharedPreferencesMigration
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import com.github.jvsena42.mandacaru.data.AppUpdateRepository
import com.github.jvsena42.mandacaru.data.FlorestaRpc
import com.github.jvsena42.mandacaru.data.GeoIpDatabaseRepository
import com.github.jvsena42.mandacaru.data.PreferencesDataSource
import com.github.jvsena42.mandacaru.data.PreferencesDataSourceImpl
import com.github.jvsena42.mandacaru.data.WalletDescriptorRepository
import com.github.jvsena42.mandacaru.data.floresta.FlorestaDaemonImpl
import com.github.jvsena42.mandacaru.data.floresta.FlorestaRpcImpl
import com.github.jvsena42.mandacaru.data.geoip.GeoIpDatabase
import com.github.jvsena42.mandacaru.data.geoip.GeoIpDatabaseRepositoryImpl
import com.github.jvsena42.mandacaru.data.geoip.MmdbPeerCountryLookup
import com.github.jvsena42.mandacaru.data.network.NetworkPolicy
import com.github.jvsena42.mandacaru.data.network.NetworkPolicyManager
import com.github.jvsena42.mandacaru.data.pubky.EncryptedPubkySessionStore
import com.github.jvsena42.mandacaru.data.pubky.KeystoreSessionCipher
import com.github.jvsena42.mandacaru.data.pubky.PubkyClient
import com.github.jvsena42.mandacaru.data.pubky.PubkySessionStore
import com.github.jvsena42.mandacaru.data.pubky.UniffiPubkyClient
import com.github.jvsena42.mandacaru.data.tor.Socks5TorProxyProbe
import com.github.jvsena42.mandacaru.data.tor.TorProxyProbe
import com.github.jvsena42.mandacaru.data.update.AppUpdateRepositoryImpl
import com.github.jvsena42.mandacaru.data.wallet.WalletDescriptorRepositoryImpl
import com.github.jvsena42.mandacaru.domain.floresta.FlorestaDaemon
import com.github.jvsena42.mandacaru.domain.geoip.PeerCountryLookup
import com.github.jvsena42.mandacaru.domain.floresta.UtreexoBridgeAutoConnect
import com.github.jvsena42.mandacaru.domain.floresta.UtreexoSnapshotService
import com.github.jvsena42.mandacaru.domain.pubky.AccumulatorBackup
import com.github.jvsena42.mandacaru.domain.pubky.AccumulatorSharing
import com.github.jvsena42.mandacaru.domain.pubky.AccumulatorSync
import com.github.jvsena42.mandacaru.domain.pubky.AccumulatorUpload
import com.github.jvsena42.mandacaru.domain.pubky.AppliedCopyWatch
import com.github.jvsena42.mandacaru.domain.pubky.CatchUp
import com.github.jvsena42.mandacaru.domain.pubky.ConfirmedExports
import com.github.jvsena42.mandacaru.domain.pubky.FollowedAccounts
import com.github.jvsena42.mandacaru.domain.pubky.FriendsAccumulators
import com.github.jvsena42.mandacaru.domain.pubky.StartingAccumulator
import com.github.jvsena42.mandacaru.domain.pubky.StartingCopy
import com.github.jvsena42.mandacaru.domain.pubky.NodeRestarter
import com.github.jvsena42.mandacaru.domain.pubky.PubkyAccount
import com.github.jvsena42.mandacaru.domain.scan.BdkTransactionDecoder
import com.github.jvsena42.mandacaru.domain.scan.DefaultDescriptorQrScanner
import com.github.jvsena42.mandacaru.domain.scan.DefaultQrTransactionScanner
import com.github.jvsena42.mandacaru.domain.scan.DescriptorQrScanner
import com.github.jvsena42.mandacaru.domain.scan.QrTransactionScanner
import com.github.jvsena42.mandacaru.domain.scan.TransactionDecoder
import com.github.jvsena42.mandacaru.presentation.ui.screens.blockchain.BlockchainViewModel
import com.github.jvsena42.mandacaru.presentation.ui.screens.logs.DeveloperLogsViewModel
import com.github.jvsena42.mandacaru.presentation.ui.screens.main.MainViewModel
import com.github.jvsena42.mandacaru.presentation.ui.screens.node.NodeViewModel
import com.github.jvsena42.mandacaru.presentation.ui.screens.transaction.TransactionViewModel
import com.github.jvsena42.mandacaru.presentation.ui.screens.settings.SettingsViewModel
import com.github.jvsena42.mandacaru.presentation.ui.screens.settings.pubky.PubkySettingsViewModel
import com.github.jvsena42.mandacaru.presentation.ui.screens.settings.tor.TorSettingsViewModel
import com.google.gson.Gson
import org.koin.android.ext.koin.androidContext
import org.koin.android.ext.koin.androidLogger
import org.koin.android.ext.android.inject
import org.koin.core.context.startKoin
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.bind
import org.koin.dsl.module
import java.io.File

private const val GEOIP_DATABASE_FILE = "dbip-country.mmdb"
private const val PUBKY_SESSION_FILE = "pubky-session"

val Context.florestaDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "floresta",
    produceMigrations = { context ->
        listOf(SharedPreferencesMigration(context, "floresta"))
    }
)

class MandacaruApplication : Application() {
    private val networkPolicyManager: NetworkPolicyManager by inject()

    override fun onCreate() {
        super.onCreate()
        startKoin {
            androidLogger()
            androidContext(this@MandacaruApplication)
            modules(
                presentationModule,
                dataModule
            )
        }
        // Bind the process network before the service starts the daemon, so the
        // very first peer socket already respects the WiFi-only policy.
        networkPolicyManager.apply()
    }
}

val presentationModule = module {
    viewModel {
        NodeViewModel(
            florestaRpc = get(),
            snapshotService = get(),
            florestaDaemon = get(),
            preferencesDataSource = get(),
            networkPolicyManager = get(),
            peerCountryLookup = get(),
            torProxyProbe = get(),
        )
    }
    viewModel {
        SettingsViewModel(
            florestaRpc = get(),
            preferencesDataSource = get(),
            appUpdateRepository = get(),
            geoIpDatabaseRepository = get(),
            descriptorScanner = get(),
            walletDescriptorRepository = get(),
            florestaDaemon = get(),
            context = androidContext(),
        )
    }
    viewModel {
        MainViewModel(
            appUpdateRepository = get(),
            geoIpDatabaseRepository = get(),
            walletDescriptorRepository = get(),
        )
    }
    viewModel { TorSettingsViewModel(preferencesDataSource = get(), torProxyProbe = get()) }
    viewModel { 
        PubkySettingsViewModel(
            account = get(),
            sharing = get(),
            friends = get(),
            followedAccounts = get(),
            preferencesDataSource = get(),
        )
    }
    viewModel { DeveloperLogsViewModel(florestaDaemon = get(), context = androidContext()) }
    viewModel {
        TransactionViewModel(
            florestaRpc = get(),
            qrScanner = get(),
            transactionDecoder = get(),
        )
    }
    viewModel { BlockchainViewModel(florestaRpc = get()) }
}

val dataModule = module {
    single<FlorestaDaemon> {
        FlorestaDaemonImpl(
            datadir = androidContext().filesDir.toString(),
            preferencesDataSource = get(),
            startingAccumulator = get(),
        )
    }
    single<FlorestaRpc> {
        val daemon: FlorestaDaemon = get()
        FlorestaRpcImpl(
            gson = Gson(),
            preferencesDataSource = get(),
            rpcCookieFile = daemon::rpcCookieFile,
        )
    }
    single<AppUpdateRepository> {
        AppUpdateRepositoryImpl(gson = Gson(), preferencesDataSource = get())
    }
    single<WalletDescriptorRepository> { WalletDescriptorRepositoryImpl(florestaRpc = get()) }
    single { GeoIpDatabase(databaseFile = File(androidContext().filesDir, GEOIP_DATABASE_FILE)) }
    single<PeerCountryLookup> {
        MmdbPeerCountryLookup(database = get(), preferencesDataSource = get())
    }
    single<GeoIpDatabaseRepository> {
        GeoIpDatabaseRepositoryImpl(
            database = get(),
            preferencesDataSource = get(),
            networkPolicy = get(),
            cacheDir = androidContext().cacheDir,
        )
    }
    single<PreferencesDataSource> {
        PreferencesDataSourceImpl(
            dataStore = androidContext().florestaDataStore
        )
    }
    single {
        NetworkPolicyManager(
            context = androidContext(),
            preferencesDataSource = get()
        )
    } bind NetworkPolicy::class
    single { UtreexoBridgeAutoConnect(florestaRpc = get(), preferencesDataSource = get()) }
    single { UtreexoSnapshotService(daemon = get()) }
    single<PubkyClient> {
        UniffiPubkyClient(context = androidContext(), preferencesDataSource = get())
    }
    single<PubkySessionStore> {
        EncryptedPubkySessionStore(
            file = File(androidContext().noBackupFilesDir, PUBKY_SESSION_FILE),
            cipher = KeystoreSessionCipher(),
        )
    }
    single {
        PubkyAccount(
            client = get(),
            sessionStore = get(),
            preferences = get(),
            sharing = get(),
            backup = get(),
        )
    }
    single { AccumulatorSharing(client = get(), sessionStore = get(), preferences = get()) }
    single { AccumulatorBackup(client = get(), sessionStore = get(), preferences = get()) }
    single { FollowedAccounts(client = get()) }
    single { FriendsAccumulators(client = get(), followedAccounts = get(), preferences = get()) }
    single<StartingAccumulator> {
        StartingCopy(backup = get(), friends = get(), sessionStore = get(), preferences = get())
    }
    single { NodeRestarter() }
    single {
        AccumulatorSync(
            backup = get(),
            sharing = get(),
            sessionStore = get(),
            preferences = get(),
            upload = AccumulatorUpload(
                backup = get(),
                sharing = get(),
                exports = ConfirmedExports(florestaRpc = get(), snapshotService = get()),
                sessionStore = get(),
                preferences = get(),
            ),
            catchUp = CatchUp(
                backup = get(),
                friends = get(),
                preferences = get(),
                florestaRpc = get(),
                nodeRestarter = get(),
            ),
            watch = AppliedCopyWatch(
                backup = get(),
                sharing = get(),
                friends = get(),
                preferences = get(),
                florestaRpc = get(),
                daemon = get(),
                nodeRestarter = get(),
            ),
        )
    }
    single<TorProxyProbe> { Socks5TorProxyProbe() }
    factory<QrTransactionScanner> { DefaultQrTransactionScanner() }
    factory<DescriptorQrScanner> { DefaultDescriptorQrScanner() }
    single<TransactionDecoder> { BdkTransactionDecoder() }
}
