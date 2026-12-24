package com.github.jvsena42.mandacaru.presentation.ui.screens.settings

import android.annotation.SuppressLint
import android.content.Context
import android.util.Log
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.jvsena42.mandacaru.R
import com.github.jvsena42.mandacaru.common.CoroutineDispatchers
import com.github.jvsena42.mandacaru.common.runSuspendCatching
import com.github.jvsena42.mandacaru.data.AppUpdateRepository
import com.github.jvsena42.mandacaru.data.FlorestaRpc
import com.github.jvsena42.mandacaru.data.GeoIpDatabaseRepository
import com.github.jvsena42.mandacaru.data.PreferenceKeys
import com.github.jvsena42.mandacaru.data.PreferencesDataSource
import com.github.jvsena42.mandacaru.data.WalletDescriptorRepository
import com.github.jvsena42.mandacaru.domain.floresta.FlorestaDaemon
import com.github.jvsena42.mandacaru.domain.floresta.WalletBirthday
import com.github.jvsena42.mandacaru.domain.floresta.oweFullRescan
import com.github.jvsena42.mandacaru.domain.geoip.isPeerFlagsEnabled
import com.github.jvsena42.mandacaru.domain.logs.LogFiles
import com.github.jvsena42.mandacaru.domain.logs.LogRedactor
import com.github.jvsena42.mandacaru.domain.model.florestaRPC.AddNodeCommand
import com.github.jvsena42.mandacaru.domain.model.getElectrumPort
import com.github.jvsena42.mandacaru.domain.model.getNetwork
import com.github.jvsena42.mandacaru.domain.model.getRpcPort
import com.github.jvsena42.mandacaru.domain.scan.DescriptorQrScanner
import com.github.jvsena42.mandacaru.domain.scan.DescriptorScanState
import com.github.jvsena42.mandacaru.domain.settings.ElectrumPortInput
import com.github.jvsena42.mandacaru.domain.settings.electrumPortFor
import com.github.jvsena42.mandacaru.domain.settings.electrumServerAddress
import com.github.jvsena42.mandacaru.domain.settings.getCustomElectrumPort
import com.github.jvsena42.mandacaru.domain.settings.getSelectedNetwork
import com.github.jvsena42.mandacaru.domain.settings.isAdvancedFeaturesEnabled
import com.github.jvsena42.mandacaru.domain.settings.parseElectrumPort
import com.github.jvsena42.mandacaru.domain.wallet.DescriptorUtils
import com.github.jvsena42.mandacaru.presentation.utils.EventFlow
import com.github.jvsena42.mandacaru.presentation.utils.EventFlowImpl
import com.github.jvsena42.mandacaru.presentation.utils.PeerAddressValidator
import com.github.jvsena42.mandacaru.presentation.utils.removeSpaces
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import com.florestad.Network as FlorestaNetwork


@Suppress("LongParameterList")
class SettingsViewModel(
    private val florestaRpc: FlorestaRpc,
    private val preferencesDataSource: PreferencesDataSource,
    private val appUpdateRepository: AppUpdateRepository,
    private val geoIpDatabaseRepository: GeoIpDatabaseRepository,
    private val descriptorScanner: DescriptorQrScanner,
    private val walletDescriptorRepository: WalletDescriptorRepository,
    private val florestaDaemon: FlorestaDaemon,
    @field:SuppressLint("StaticFieldLeak") private val context: Context,
    private val dispatchers: CoroutineDispatchers = CoroutineDispatchers(),
) : ViewModel(), EventFlow<SettingsEvents> by EventFlowImpl() {

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState = _uiState.asStateFlow()

    private var nodeAddressValidationJob: Job? = null
    private var descriptorScanErrorJob: Job? = null
    private var rescanPollJob: Job? = null
    private var wasRescanning = false

    init {
        viewModelScope.launch {
            val birthdayYear = preferencesDataSource
                .getString(PreferenceKeys.WALLET_BIRTHDAY_YEAR, "")
                .toIntOrNull()
                ?: WalletBirthday.defaultYear()
            val useAlsoMobileData = preferencesDataSource
                .getBoolean(PreferenceKeys.USE_ALSO_MOBILE_DATA, false)
            val enableAdvancedFeatures = preferencesDataSource.isAdvancedFeaturesEnabled()
            val isPeerFlagsEnabled = preferencesDataSource.isPeerFlagsEnabled()
            _uiState.update {
                it.copy(
                    selectedNetwork = preferencesDataSource.getString(
                        PreferenceKeys.CURRENT_NETWORK,
                        FlorestaNetwork.BITCOIN.name
                    ),
                    walletBirthdayYear = birthdayYear,
                    useAlsoMobileData = useAlsoMobileData,
                    enableAdvancedFeatures = enableAdvancedFeatures,
                    isPeerFlagsEnabled = isPeerFlagsEnabled,
                )
            }
            updateElectrumAddress()
        }
        observeDescriptors()
        observeUpdateStatus()
        observeRescanState()
    }

    /**
     * Polls the node for rescan state so the Rescan button reflects the real
     * background scan (driven by `rescan_in_progress` from `getblockchaininfo`)
     * instead of a fixed timer. Also surfaces a completion message and catches
     * rescans started elsewhere (e.g. the auto-rescan after a descriptor load).
     */
    private fun observeRescanState() {
        rescanPollJob?.cancel()
        rescanPollJob = viewModelScope.launch(dispatchers.io) {
            while (true) {
                val info = florestaRpc.getBlockchainInfo().firstOrNull()?.getOrNull()?.result
                if (info != null) {
                    val running = info.rescanInProgress
                    _uiState.update {
                        it.copy(
                            isRescanning = running,
                            rescanBlocksProcessed = info.rescanBlocksProcessed,
                            rescanBlocksTotal = info.rescanBlocksTotal,
                        )
                    }
                    if (wasRescanning && !running) {
                        _uiState.update { it.copy(snackBarMessage = "Rescan complete") }
                    }
                    wasRescanning = running
                }
                delay(RESCAN_POLL_INTERVAL_MS.milliseconds)
            }
        }
    }

    private fun observeUpdateStatus() {
        viewModelScope.launch { appUpdateRepository.refresh(force = true) }
        viewModelScope.launch {
            appUpdateRepository.updateStatus.collect { status ->
                _uiState.update { it.copy(updateStatus = status) }
            }
        }
    }

    @Suppress("CyclomaticComplexMethod", "LongMethod")
    fun onAction(action: SettingsAction) {
        when (action) {
            is SettingsAction.OnDescriptorChanged -> {
                _uiState.update {
                    it.copy(descriptorText = DescriptorUtils.sanitize(action.descriptor))
                }
            }

            is SettingsAction.OnClickUpdateDescriptor -> updateDescriptor()

            SettingsAction.OnClickScanDescriptor -> openDescriptorScanner()
            SettingsAction.OnDismissDescriptorScanner -> closeDescriptorScanner()
            is SettingsAction.OnDescriptorQrFrameScanned -> handleDescriptorFrame(action.raw)
            SettingsAction.OnConfirmScannedDescriptor -> confirmScannedDescriptor()
            SettingsAction.OnDismissScannedDescriptor -> _uiState.update {
                it.copy(pendingScannedDescriptor = null)
            }

            is SettingsAction.OnClickShareDescriptor -> _uiState.update {
                it.copy(descriptorToShare = action.descriptor)
            }

            SettingsAction.OnDismissDescriptorShareSheet -> _uiState.update {
                it.copy(descriptorToShare = null)
            }

            SettingsAction.OnClickRescan -> rescan()
            SettingsAction.ClearSnackBarMessage -> _uiState.update { it.copy(snackBarMessage = "") }
            SettingsAction.OnClickConnectNode -> connectNode()
            is SettingsAction.OnNodeAddressChanged -> {
                _uiState.update {
                    it.copy(
                        nodeAddress = action.address.removeSpaces(),
                        nodeAddressError = null,
                        isNodeAddressValid = false,
                    )
                }
                debouncedValidateNodeAddress()
            }

            is SettingsAction.OnNetworkSelected -> handleNetworkSelected(action)
            SettingsAction.ToggleDescriptorsExpanded -> _uiState.update {
                it.copy(
                    isDescriptorsExpanded = !it.isDescriptorsExpanded
                )
            }

            SettingsAction.ExpandDescriptors -> _uiState.update {
                it.copy(isDescriptorsExpanded = true)
            }

            SettingsAction.ToggleNetworkExpanded -> _uiState.update {
                it.copy(isNetworkExpanded = !it.isNetworkExpanded)
            }

            SettingsAction.ToggleNodeExpanded -> _uiState.update {
                it.copy(isNodeExpanded = !it.isNodeExpanded)
            }

            SettingsAction.ToggleAboutExpanded -> toggleAboutExpanded()

            SettingsAction.OnClickGetUpdate -> getUpdate()

            SettingsAction.OnClickCheckForUpdates -> checkForUpdates()

            SettingsAction.ToggleDonateExpanded -> _uiState.update {
                it.copy(isDonateExpanded = !it.isDonateExpanded)
            }

            SettingsAction.OnClickExportLogs -> exportLogs()

            SettingsAction.ToggleBirthdayExpanded -> _uiState.update {
                it.copy(isBirthdayExpanded = !it.isBirthdayExpanded)
            }

            SettingsAction.OnClickChangeBirthdayYear -> _uiState.update {
                it.copy(isBirthdayPickerOpen = true)
            }

            SettingsAction.OnDismissBirthdayPicker -> _uiState.update {
                it.copy(isBirthdayPickerOpen = false)
            }

            is SettingsAction.OnBirthdayYearSelected -> _uiState.update {
                it.copy(isBirthdayPickerOpen = false, pendingBirthdayYear = action.year)
            }

            SettingsAction.OnCancelBirthdayRestart -> _uiState.update {
                it.copy(pendingBirthdayYear = null)
            }

            SettingsAction.OnConfirmBirthdayRestart -> applyBirthdayYearAndRestart()
            SettingsAction.ToggleDataUsageExpanded -> _uiState.update {
                it.copy(isDataUsageExpanded = !it.isDataUsageExpanded)
            }
            is SettingsAction.OnToggleMobileData -> handleMobileDataToggled(action)
            SettingsAction.TogglePeerFlagsExpanded -> togglePeerFlagsExpanded()
            is SettingsAction.OnTogglePeerFlags -> handlePeerFlagsToggled(action)
            is SettingsAction.OnToggleAdvancedFeatures -> handleAdvancedFeaturesToggled(action)
            SettingsAction.ToggleDeveloperToolsExpanded -> _uiState.update {
                it.copy(isDeveloperToolsExpanded = !it.isDeveloperToolsExpanded)
            }

            SettingsAction.OnClickViewLogs -> viewModelScope.sendEvent(
                SettingsEvents.OpenDeveloperLogs
            )

            is SettingsAction.OnElectrumPortChanged -> _uiState.update {
                it.copy(
                    electrumPortText = action.port.filter(Char::isDigit).take(MAX_PORT_DIGITS),
                    electrumPortError = null,
                )
            }

            SettingsAction.OnClickApplyElectrumPort -> applyElectrumPortAndRestart()
        }
    }

    private fun togglePeerFlagsExpanded() = _uiState.update {
        it.copy(isPeerFlagsExpanded = !it.isPeerFlagsExpanded)
    }

    private fun handlePeerFlagsToggled(action: SettingsAction.OnTogglePeerFlags) {
        viewModelScope.launch(dispatchers.io) {
            // Persist first: both branches below read the preference back.
            preferencesDataSource.setBoolean(
                PreferenceKeys.GEOIP_FLAGS_ENABLED,
                action.enabled
            )
            _uiState.update { it.copy(isPeerFlagsEnabled = action.enabled) }

            if (action.enabled) {
                // Fetch now rather than leaving the user flagless until the next launch.
                geoIpDatabaseRepository.refresh()
            } else {
                geoIpDatabaseRepository.deleteDatabase()
            }
        }
    }

    private fun handleAdvancedFeaturesToggled(action: SettingsAction.OnToggleAdvancedFeatures) {
        viewModelScope.launch(dispatchers.io) {
            preferencesDataSource.setBoolean(
                PreferenceKeys.ENABLE_ADVANCED_FEATURES,
                action.enabled
            )
            _uiState.update {
                it.copy(
                    enableAdvancedFeatures = action.enabled,
                    isDeveloperToolsExpanded = action.enabled && it.isDeveloperToolsExpanded,
                )
            }
        }
    }

    private fun handleMobileDataToggled(action: SettingsAction.OnToggleMobileData) {
        viewModelScope.launch(dispatchers.io) {
            preferencesDataSource.setBoolean(
                PreferenceKeys.USE_ALSO_MOBILE_DATA,
                action.enabled
            )
            _uiState.update { it.copy(useAlsoMobileData = action.enabled, isLoading = true) }
            delay(2.seconds)
            viewModelScope.sendEvent(SettingsEvents.OnNetworkPolicyChanged)
        }
    }

    private fun toggleAboutExpanded() {
        val willExpand = !_uiState.value.isAboutExpanded
        _uiState.update { it.copy(isAboutExpanded = willExpand) }
        if (willExpand) {
            viewModelScope.launch { appUpdateRepository.markUpdateSeen() }
        }
    }

    private fun getUpdate() {
        val status = _uiState.value.updateStatus
        viewModelScope.sendEvent(SettingsEvents.OpenReleasePage(status.releasePageUrl))
    }

    private fun checkForUpdates() {
        viewModelScope.launch { appUpdateRepository.refresh(force = true) }
    }

    private fun applyBirthdayYearAndRestart() {
        val year = _uiState.value.pendingBirthdayYear ?: return
        viewModelScope.launch(dispatchers.io) {
            preferencesDataSource.setString(
                PreferenceKeys.WALLET_BIRTHDAY_YEAR,
                year.toString()
            )
            // The birthday is where Floresta starts rescans from, but it does not
            // rescan already loaded descriptors when it changes. Without this
            // flag an earlier birthday would not bring the older history in.
            preferencesDataSource.oweFullRescan()
            _uiState.update {
                it.copy(
                    walletBirthdayYear = year,
                    pendingBirthdayYear = null,
                    isLoading = true,
                )
            }
            delay(2.seconds)
            viewModelScope.sendEvent(SettingsEvents.OnBirthdayChanged)
        }
    }

    fun handleNetworkSelected(action: SettingsAction.OnNetworkSelected) {
        viewModelScope.launch(dispatchers.io) {
            //TODO MOVE TO A REPOSITORY
            preferencesDataSource.setString(PreferenceKeys.CURRENT_NETWORK, action.network)
            preferencesDataSource.setString(
                PreferenceKeys.CURRENT_RPC_PORT,
                action.network.getNetwork().getRpcPort()
            )
            _uiState.update { it.copy(selectedNetwork = action.network, isLoading = true) }
            updateElectrumAddress()
            delay(5.seconds)
            viewModelScope.sendEvent(SettingsEvents.OnNetworkChanged)
        }
    }

    private suspend fun updateElectrumAddress() {
        val network = preferencesDataSource.getSelectedNetwork()
        val port = preferencesDataSource.electrumPortFor(network)
        val customPort = preferencesDataSource.getCustomElectrumPort()
        _uiState.update {
            it.copy(
                electrumAddress = electrumServerAddress(port),
                electrumPortText = customPort,
                savedElectrumPort = customPort,
                defaultElectrumPort = network.getElectrumPort(),
                electrumPortError = parseElectrumPort(customPort, network).errorRes(),
            )
        }
    }

    private fun applyElectrumPortAndRestart() {
        val state = _uiState.value
        if (state.isLoading) return
        val parsed = parseElectrumPort(state.electrumPortText, state.selectedNetwork.getNetwork())
        val portToSave = when (parsed) {
            ElectrumPortInput.Default -> ""
            is ElectrumPortInput.Custom -> parsed.port.toString()
            else -> {
                _uiState.update { it.copy(electrumPortError = parsed.errorRes()) }
                return
            }
        }
        if (portToSave == state.savedElectrumPort) {
            _uiState.update { it.copy(electrumPortText = portToSave, electrumPortError = null) }
            return
        }
        _uiState.update { it.copy(isLoading = true) }
        viewModelScope.launch(dispatchers.io) {
            preferencesDataSource.setString(PreferenceKeys.CUSTOM_ELECTRUM_PORT, portToSave)
            updateElectrumAddress()
            delay(2.seconds)
            viewModelScope.sendEvent(SettingsEvents.OnElectrumPortChanged)
        }
    }

    private fun observeDescriptors() {
        viewModelScope.launch {
            walletDescriptorRepository.status.collect { status ->
                _uiState.update {
                    it.copy(
                        descriptors = status.descriptors,
                        needsDescriptor = status.needsDescriptor,
                    )
                }
            }
        }
    }

    private fun debouncedValidateNodeAddress() {
        nodeAddressValidationJob?.cancel()
        nodeAddressValidationJob = viewModelScope.launch {
            delay(VALIDATION_DEBOUNCE_MS.milliseconds)
            val address = _uiState.value.nodeAddress
            val result = PeerAddressValidator.validate(address)
            _uiState.update {
                when (result) {
                    PeerAddressValidator.Result.Valid -> it.copy(
                        isNodeAddressValid = true,
                        nodeAddressError = null,
                    )
                    PeerAddressValidator.Result.Empty -> it.copy(
                        isNodeAddressValid = false,
                        nodeAddressError = null,
                    )
                    PeerAddressValidator.Result.InvalidIpv4 -> it.copy(
                        isNodeAddressValid = false,
                        nodeAddressError = R.string.node_address_error_invalid_ipv4,
                    )
                    PeerAddressValidator.Result.InvalidIpv6 -> it.copy(
                        isNodeAddressValid = false,
                        nodeAddressError = R.string.node_address_error_invalid_ipv6,
                    )
                    PeerAddressValidator.Result.InvalidPort -> it.copy(
                        isNodeAddressValid = false,
                        nodeAddressError = R.string.node_address_error_invalid_port,
                    )
                    PeerAddressValidator.Result.InvalidFormat -> it.copy(
                        isNodeAddressValid = false,
                        nodeAddressError = R.string.node_address_error_invalid_format,
                    )
                }
            }
        }
    }

    private fun connectNode() {
        if (!_uiState.value.isNodeAddressValid) return
        val address = _uiState.value.nodeAddress
        if (address.isEmpty()) return
        _uiState.update { it.copy(isLoading = true) }
        viewModelScope.launch(dispatchers.io) {
            val onetryResult = florestaRpc.addNode(address, AddNodeCommand.ONETRY).firstOrNull()

            onetryResult?.onSuccess { data ->
                Log.d(TAG, "connectNode: onetry ok: $data")
                _uiState.update {
                    it.copy(
                        nodeAddress = "",
                        nodeAddressError = null,
                        isNodeAddressValid = false,
                        snackBarMessage = "Attempting connection to $address…"
                    )
                }
                florestaRpc.addNode(address, AddNodeCommand.ADD).firstOrNull()
                    ?.onFailure { Log.w(TAG, "connectNode: add (persist) failed: ${it.message}") }
            }?.onFailure { error ->
                Log.d(TAG, "connectNode: onetry failed: ${error.message}")
                _uiState.update { it.copy(snackBarMessage = error.message.toString()) }
            }

            delay(2.seconds)
            _uiState.update { it.copy(isLoading = false) }
        }
    }

    private fun updateDescriptor() {
        loadDescriptorString(_uiState.value.descriptorText) {
            _uiState.update { it.copy(descriptorText = "") }
        }
    }

    private fun loadDescriptorString(input: String, onSuccess: () -> Unit = {}) {
        viewModelScope.launch(dispatchers.io) {
            val rejection = withContext(dispatchers.default) { descriptorRejection(input) }
            if (rejection != null) {
                _uiState.update { it.copy(snackBarMessage = rejection) }
                return@launch
            }

            _uiState.update { it.copy(isLoading = true) }
            val descriptor = withContext(dispatchers.default) {
                DescriptorUtils.wrapDescriptorIfNeeded(input)
            }
            florestaRpc.loadDescriptor(descriptor)
                .collect { result ->
                    result.onSuccess { _ ->
                        onSuccess()
                        _uiState.update { it.copy(snackBarMessage = "Descriptor loaded successfully") }
                        walletDescriptorRepository.refresh()
                        Log.d(TAG, "loadDescriptorString: success")
                    }.onFailure { error ->
                        Log.d(TAG, "loadDescriptorString: failed")
                        _uiState.update { it.copy(snackBarMessage = error.message.toString()) }
                    }

                    delay(2.seconds)
                    _uiState.update { it.copy(isLoading = false) }
                }
        }
    }

    private fun descriptorRejection(input: String): String? = when {
        DescriptorUtils.isPrivateKey(input) ->
            "Private keys are not supported. Please use a public key (xpub, zpub, etc.) or a full descriptor."
        else -> DescriptorUtils.extendedKeyError(input)
    }

    private fun openDescriptorScanner() {
        descriptorScanErrorJob?.cancel()
        descriptorScanner.reset()
        _uiState.update {
            it.copy(
                isDescriptorScanSheetOpen = true,
                descriptorScanProgress = 0f,
                descriptorScanError = "",
                pendingScannedDescriptor = null,
            )
        }
    }

    private fun closeDescriptorScanner() {
        descriptorScanErrorJob?.cancel()
        descriptorScanner.reset()
        _uiState.update {
            it.copy(
                isDescriptorScanSheetOpen = false,
                descriptorScanProgress = 0f,
                descriptorScanError = "",
            )
        }
    }

    private fun handleDescriptorFrame(raw: String) {
        val current = _uiState.value
        if (current.pendingScannedDescriptor != null || current.descriptorScanError.isNotEmpty()) return
        when (val state = descriptorScanner.ingest(raw)) {
            is DescriptorScanState.Idle -> Unit
            is DescriptorScanState.InProgress -> _uiState.update {
                it.copy(descriptorScanProgress = state.progress, descriptorScanError = "")
            }
            is DescriptorScanState.Error -> showDescriptorScanError(state.reason)
            is DescriptorScanState.Complete -> onDescriptorScanned(state.descriptor)
        }
    }

    private fun onDescriptorScanned(descriptor: String) {
        val wrapped = DescriptorUtils.wrapDescriptorIfNeeded(descriptor)
        _uiState.update {
            it.copy(
                isDescriptorScanSheetOpen = false,
                descriptorScanProgress = 0f,
                descriptorScanError = "",
                pendingScannedDescriptor = PendingDescriptor(
                    descriptor = wrapped,
                    summary = DescriptorUtils.summarize(wrapped),
                ),
            )
        }
    }

    private fun confirmScannedDescriptor() {
        val pending = _uiState.value.pendingScannedDescriptor ?: return
        _uiState.update { it.copy(pendingScannedDescriptor = null) }
        loadDescriptorString(pending.descriptor)
    }

    private fun showDescriptorScanError(reason: String) {
        descriptorScanErrorJob?.cancel()
        _uiState.update { it.copy(descriptorScanError = reason, descriptorScanProgress = 0f) }
        descriptorScanErrorJob = viewModelScope.launch {
            delay(SCAN_ERROR_COOLDOWN_MS.milliseconds)
            descriptorScanner.reset()
            _uiState.update { it.copy(descriptorScanError = "", descriptorScanProgress = 0f) }
        }
    }

    private fun rescan() {
        if (_uiState.value.descriptors.isEmpty() || _uiState.value.isRescanning) return
        viewModelScope.launch(dispatchers.io) {
            florestaRpc.rescan().collect { result ->
                result.onSuccess { data ->
                    // Optimistically reflect the running state; observeRescanState
                    // takes over from here (progress + completion message).
                    wasRescanning = true
                    _uiState.update {
                        it.copy(isRescanning = true, snackBarMessage = "Rescan started")
                    }
                    Log.d(TAG, "rescan: Success: $data")
                }.onFailure { error ->
                    Log.d(TAG, "rescan: Fail: ${error.message}")
                    _uiState.update { it.copy(snackBarMessage = error.message.toString()) }
                }
            }
        }
    }

    private fun exportLogs() {
        viewModelScope.launch(dispatchers.io) {
            val logFiles = florestaDaemon.logFiles()
            if (logFiles.isEmpty()) {
                _uiState.update {
                    it.copy(snackBarMessage = context.getString(R.string.log_file_not_found))
                }
                return@launch
            }

            val cacheDir = File(context.cacheDir, "logs").apply { mkdirs() }
            val cachedLog = File(cacheDir, LogFiles.CURRENT)
            runSuspendCatching { LogRedactor.copyRedacted(logFiles, cachedLog) }.onFailure { error ->
                Log.e(TAG, "could not export the logs", error)
                cachedLog.delete()
                _uiState.update {
                    it.copy(snackBarMessage = context.getString(R.string.log_export_failed))
                }
                return@launch
            }

            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                cachedLog
            )
            viewModelScope.sendEvent(SettingsEvents.OnExportLogs(uri))
        }
    }

    override fun onCleared() {
        super.onCleared()
        nodeAddressValidationJob?.cancel()
        descriptorScanErrorJob?.cancel()
    }

    companion object {
        private const val TAG = "SettingsViewModel"
        private const val VALIDATION_DEBOUNCE_MS = 500L
        private const val RESCAN_POLL_INTERVAL_MS = 3000L
        private const val SCAN_ERROR_COOLDOWN_MS = 10000L
        private const val MAX_PORT_DIGITS = 5
    }
}

private fun ElectrumPortInput.errorRes(): Int? = when (this) {
    ElectrumPortInput.OutOfRange -> R.string.electrum_port_error_range
    ElectrumPortInput.ConflictsWithRpc -> R.string.electrum_port_error_rpc
    ElectrumPortInput.Default, is ElectrumPortInput.Custom -> null
}
