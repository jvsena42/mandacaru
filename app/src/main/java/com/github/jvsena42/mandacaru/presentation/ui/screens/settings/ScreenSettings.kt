package com.github.jvsena42.mandacaru.presentation.ui.screens.settings

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DataUsage
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.NetworkCheck
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Wallet
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.florestad.Network
import com.github.jvsena42.mandacaru.BuildConfig
import com.github.jvsena42.mandacaru.R
import com.github.jvsena42.mandacaru.domain.floresta.WalletBirthday
import com.github.jvsena42.mandacaru.domain.model.Constants
import com.github.jvsena42.mandacaru.domain.model.UpdateStatus
import com.github.jvsena42.mandacaru.domain.settings.TorMode
import com.github.jvsena42.mandacaru.presentation.ui.components.ExpandableHeader
import com.github.jvsena42.mandacaru.presentation.ui.screens.settings.pubky.PubkySettingsAction
import com.github.jvsena42.mandacaru.presentation.ui.screens.settings.pubky.PubkySettingsSection
import com.github.jvsena42.mandacaru.presentation.ui.screens.settings.pubky.PubkySettingsUiState
import com.github.jvsena42.mandacaru.presentation.ui.screens.settings.pubky.PubkySettingsViewModel
import com.github.jvsena42.mandacaru.presentation.ui.screens.settings.pubky.PubkySignInSheet
import com.github.jvsena42.mandacaru.presentation.ui.screens.settings.tor.TorSettingsAction
import com.github.jvsena42.mandacaru.presentation.ui.screens.settings.tor.TorSettingsSection
import com.github.jvsena42.mandacaru.presentation.ui.screens.settings.tor.TorSettingsUiState
import com.github.jvsena42.mandacaru.presentation.ui.screens.settings.tor.TorSettingsViewModel
import com.github.jvsena42.mandacaru.presentation.ui.theme.MandacaruTheme
import com.github.jvsena42.mandacaru.presentation.utils.rememberAdaptiveLayout
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import java.time.Year

@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun ScreenSettings(
    restartApplication: () -> Unit,
    modifier: Modifier = Modifier,
    bottomContentPadding: Dp = 0.dp,
    onOpenLogs: () -> Unit = {},
    focusDescriptors: Boolean = false,
    onFocusHandled: () -> Unit = {},
    viewModel: SettingsViewModel = koinViewModel(),
    torViewModel: TorSettingsViewModel = koinViewModel(),
    pubkyViewModel: PubkySettingsViewModel = koinViewModel(),
) {
    val uiState by viewModel.uiState.collectAsState()
    val torState by torViewModel.uiState.collectAsState()
    val pubkyState by pubkyViewModel.uiState.collectAsState()
    val currentRestartApplication by rememberUpdatedState(restartApplication)
    val currentOnOpenLogs by rememberUpdatedState(onOpenLogs)
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val shareLogsTitle = stringResource(R.string.share_logs)
    ScreenSettings(
        uiState = uiState,
        onAction = viewModel::onAction,
        modifier = modifier,
        bottomContentPadding = bottomContentPadding,
        focusDescriptors = focusDescriptors,
        onFocusHandled = onFocusHandled,
        torState = torState,
        onTorAction = torViewModel::onAction,
        pubkyState = pubkyState,
        onPubkyAction = pubkyViewModel::onAction,
    )
    LaunchedEffect(viewModel.eventFlow) {
        viewModel.eventFlow.collect { event ->
            when (event) {
                is SettingsEvents.OnNetworkChanged -> currentRestartApplication()
                is SettingsEvents.OnNetworkPolicyChanged -> currentRestartApplication()
                is SettingsEvents.OnBirthdayChanged -> currentRestartApplication()
                is SettingsEvents.OnElectrumPortChanged -> currentRestartApplication()
                is SettingsEvents.OnExportLogs -> {
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_STREAM, event.uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(
                        Intent.createChooser(shareIntent, shareLogsTitle)
                    )
                }
                is SettingsEvents.OpenReleasePage -> uriHandler.openUri(event.url)
                is SettingsEvents.OpenDeveloperLogs -> currentOnOpenLogs()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScreenSettings(
    uiState: SettingsUiState,
    onAction: (SettingsAction) -> Unit,
    modifier: Modifier = Modifier,
    bottomContentPadding: Dp = 0.dp,
    focusDescriptors: Boolean = false,
    onFocusHandled: () -> Unit = {},
    torState: TorSettingsUiState = TorSettingsUiState(),
    onTorAction: (TorSettingsAction) -> Unit = {},
    pubkyState: PubkySettingsUiState = PubkySettingsUiState(),
    onPubkyAction: (PubkySettingsAction) -> Unit = {},
) {
    val snackBarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val currentOnAction by rememberUpdatedState(onAction)
    val currentOnFocusHandled by rememberUpdatedState(onFocusHandled)
    val gridState = rememberLazyStaggeredGridState()

    LaunchedEffect(focusDescriptors) {
        if (!focusDescriptors) return@LaunchedEffect
        currentOnAction(SettingsAction.ExpandDescriptors)
        gridState.scrollToItem(DESCRIPTORS_ITEM_INDEX)
        currentOnFocusHandled()
    }

    LaunchedEffect(uiState.snackBarMessage) {
        if (uiState.snackBarMessage.isNotEmpty()) {
            scope.launch {
                snackBarHostState.showSnackbar(message = uiState.snackBarMessage)
                currentOnAction(SettingsAction.ClearSnackBarMessage)
            }
        }
    }

    // Outside the list, which drops an item's content when it scrolls away.
    pubkyState.signIn?.let {
        PubkySignInSheet(
            state = it,
            onRetry = { onPubkyAction(PubkySettingsAction.OnClickSignIn) },
            onDismiss = { onPubkyAction(PubkySettingsAction.OnDismissSignIn) },
        )
    }

    Scaffold(
        modifier = modifier,
        snackbarHost = {
            SnackbarHost(
                hostState = snackBarHostState,
                modifier = Modifier.padding(bottom = bottomContentPadding),
            )
        },
        contentWindowInsets = WindowInsets(0),
    ) { contentPadding ->
        val layout = rememberAdaptiveLayout()
        val isExpandedWidth = layout.isExpandedWidth
        val horizontalPadding = layout.horizontalPadding
        val maxContentWidth = layout.maxContentWidth
        val columns = if (layout.isMediumOrWider) {
            StaggeredGridCells.Adaptive(minSize = 360.dp)
        } else {
            StaggeredGridCells.Fixed(1)
        }
        val heroSpan = StaggeredGridItemSpan.FullLine

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(contentPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyVerticalStaggeredGrid(
                state = gridState,
                columns = columns,
                modifier = Modifier
                    .fillMaxHeight()
                    .widthIn(max = maxContentWidth),
                contentPadding = PaddingValues(
                    start = horizontalPadding,
                    top = if (isExpandedWidth) 0.dp else 16.dp,
                    end = horizontalPadding,
                    bottom = if (isExpandedWidth) bottomContentPadding else 16.dp + bottomContentPadding,
                ),
                verticalItemSpacing = 12.dp,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(span = heroSpan) {
                    Text(
                        stringResource(R.string.settings),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .fillMaxWidth()
                            .animateItem()
                            .padding(vertical = 16.dp),
                        textAlign = TextAlign.Center
                    )
                }
                item(span = heroSpan) {
                    AnimatedVisibility(
                        visible = uiState.isLoading,
                        modifier = Modifier.animateItem(),
                    ) {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                        )
                    }
                }

                item(span = heroSpan) {
                    val clipboardManager = LocalClipboardManager.current
                    val message = stringResource(R.string.node_address_copied_to_clipboard)

                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .animateItem()
                            .clickable {
                                clipboardManager.setText(AnnotatedString(uiState.electrumAddress))
                                scope.launch {
                                    snackBarHostState.showSnackbar(message = message)
                                }
                            },
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer
                        ),
                        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "Node Address",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    uiState.electrumAddress,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                            Icon(
                                Icons.Outlined.ContentCopy,
                                contentDescription = "Copy",
                                modifier = Modifier.size(24.dp),
                                tint = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }

                item {
                    SectionCard(
                        title = stringResource(R.string.descriptors),
                        icon = Icons.Outlined.Wallet,
                        isExpanded = uiState.isDescriptorsExpanded,
                        onToggle = { onAction(SettingsAction.ToggleDescriptorsExpanded) },
                        showBadge = uiState.needsDescriptor,
                        modifier = Modifier.animateItem(),
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            if (uiState.descriptors.isNotEmpty()) {
                                uiState.descriptors.forEach { descriptor ->
                                    Surface(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 4.dp)
                                            .clickable {
                                                onAction(SettingsAction.OnClickShareDescriptor(descriptor))
                                            }
                                            .testTag("button_share_descriptor"),
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.5f)
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(12.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = descriptor,
                                                fontFamily = FontFamily.Monospace,
                                                style = MaterialTheme.typography.bodySmall,
                                                maxLines = 2,
                                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Icon(
                                                Icons.Outlined.Share,
                                                contentDescription = stringResource(R.string.share_descriptor),
                                                modifier = Modifier
                                                    .padding(start = 12.dp)
                                                    .size(20.dp),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                            } else {
                                Text(
                                    text = stringResource(R.string.no_descriptors_loaded),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 16.dp)
                                )
                            }

                            OutlinedTextField(
                                value = uiState.descriptorText,
                                enabled = !uiState.isLoading,
                                onValueChange = { newText ->
                                    onAction(SettingsAction.OnDescriptorChanged(newText))
                                },
                                label = { Text(stringResource(R.string.set_your_wallet_descriptor)) },
                                placeholder = { Text(stringResource(R.string.descriptor_placeholder)) },
                                maxLines = 1,
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                keyboardOptions = KeyboardOptions.Default.copy(imeAction = ImeAction.Done),
                                keyboardActions = KeyboardActions(
                                    onDone = { onAction(SettingsAction.OnClickUpdateDescriptor) }
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("input_descriptor")
                            )

                            Spacer(modifier = Modifier.height(8.dp))

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Outlined.Info,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                                )
                                Text(
                                    stringResource(R.string.descriptor_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                                )
                            }

                            Spacer(modifier = Modifier.height(12.dp))

                            OutlinedButton(
                                onClick = { onAction(SettingsAction.OnClickScanDescriptor) },
                                enabled = !uiState.isLoading,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("button_scan_descriptor"),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(
                                    Icons.Outlined.QrCodeScanner,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(text = " ${stringResource(R.string.scan_descriptor)}")
                            }

                            Spacer(modifier = Modifier.height(8.dp))

                            Button(
                                onClick = { onAction(SettingsAction.OnClickUpdateDescriptor) },
                                enabled = !uiState.isLoading && uiState.descriptorText.isNotBlank(),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("button_update_descriptor"),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text(stringResource(R.string.update_descriptor))
                            }
                        }
                    }
                }


                // Search Transactions From Section (Bitcoin mainnet only)
                if (uiState.selectedNetwork == Network.BITCOIN.name) {
                    item {
                        SectionCard(
                            title = stringResource(R.string.search_transactions_from_title),
                            icon = Icons.Outlined.CalendarMonth,
                            isExpanded = uiState.isBirthdayExpanded,
                            onToggle = { onAction(SettingsAction.ToggleBirthdayExpanded) },
                            modifier = Modifier.animateItem(),
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    stringResource(R.string.search_transactions_from_body),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )

                                Spacer(modifier = Modifier.height(12.dp))

                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(16.dp),
                                    ) {
                                        Text(
                                            stringResource(R.string.search_transactions_from_year_label),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        )
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = uiState.walletBirthdayYear.toString(),
                                            style = MaterialTheme.typography.headlineMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.height(12.dp))

                                Button(
                                    onClick = { onAction(SettingsAction.OnClickChangeBirthdayYear) },
                                    enabled = !uiState.isLoading,
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                ) {
                                    Icon(
                                        Icons.Outlined.CalendarMonth,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.size(8.dp))
                                    Text(stringResource(R.string.search_transactions_from_change))
                                }
                            }
                        }
                    }
                }

                // Network Section
                if (uiState.enableAdvancedFeatures) {
                    item {
                        SectionCard(
                            title = stringResource(R.string.network),
                            icon = Icons.Outlined.NetworkCheck,
                            isExpanded = uiState.isNetworkExpanded,
                            onToggle = { onAction(SettingsAction.ToggleNetworkExpanded) },
                            modifier = Modifier.animateItem(),
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                var expanded by remember { mutableStateOf(false) }

                                ExposedDropdownMenuBox(
                                    expanded = expanded,
                                    onExpandedChange = { expanded = !expanded }
                                ) {
                                    OutlinedTextField(
                                        value = uiState.selectedNetwork,
                                        readOnly = true,
                                        onValueChange = { },
                                        label = { Text(stringResource(R.string.select_a_network)) },
                                        trailingIcon = {
                                            ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded)
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                                            .testTag("input_network")
                                    )

                                    ExposedDropdownMenu(
                                        expanded = expanded,
                                        onDismissRequest = { expanded = false }
                                    ) {
                                        uiState.network.forEach { network ->
                                            DropdownMenuItem(
                                                text = { Text(network.name) },
                                                onClick = {
                                                    onAction(SettingsAction.OnNetworkSelected(network.name))
                                                    expanded = false
                                                }
                                            )
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(12.dp))

                                Card(
                                    colors = CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.secondaryContainer
                                    )
                                ) {
                                    Text(
                                        stringResource(R.string.the_application_will_be_restarted_to_update_the_network),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.padding(12.dp)
                                    )
                                }

                                Spacer(modifier = Modifier.height(16.dp))

                                OutlinedTextField(
                                    value = uiState.electrumPortText,
                                    enabled = !uiState.isLoading,
                                    onValueChange = {
                                        onAction(SettingsAction.OnElectrumPortChanged(it))
                                    },
                                    label = { Text(stringResource(R.string.electrum_server_port)) },
                                    placeholder = { Text(uiState.defaultElectrumPort) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    isError = uiState.electrumPortError != null,
                                    supportingText = {
                                        Text(
                                            uiState.electrumPortError?.let { stringResource(it) }
                                                ?: stringResource(
                                                    R.string.electrum_port_supporting_text,
                                                    uiState.defaultElectrumPort,
                                                )
                                        )
                                    },
                                    keyboardOptions = KeyboardOptions.Default.copy(
                                        keyboardType = KeyboardType.Number,
                                        imeAction = ImeAction.Done,
                                    ),
                                    keyboardActions = KeyboardActions(
                                        onDone = { onAction(SettingsAction.OnClickApplyElectrumPort) }
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("input_electrum_port")
                                )

                                Spacer(modifier = Modifier.height(8.dp))

                                Button(
                                    onClick = { onAction(SettingsAction.OnClickApplyElectrumPort) },
                                    enabled = !uiState.isLoading &&
                                        uiState.electrumPortText != uiState.savedElectrumPort,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("button_apply_electrum_port"),
                                    shape = RoundedCornerShape(12.dp),
                                ) {
                                    Text(stringResource(R.string.apply_and_restart))
                                }
                            }
                        }
                    }
                }

                item {
                    PubkySettingsSection(
                        state = pubkyState,
                        onAction = onPubkyAction,
                        modifier = Modifier.animateItem(),
                    )
                }

                // Stays reachable while Tor is on so it can always be turned off again.
                if (uiState.enableAdvancedFeatures || torState.savedMode != TorMode.OFF) {
                    item {
                        TorSettingsSection(
                            state = torState,
                            onAction = onTorAction,
                            modifier = Modifier.animateItem(),
                        )
                    }
                }

                // Data usage Section
                item {
                    SectionCard(
                        title = stringResource(R.string.data_usage),
                        icon = Icons.Outlined.DataUsage,
                        isExpanded = uiState.isDataUsageExpanded,
                        onToggle = { onAction(SettingsAction.ToggleDataUsageExpanded) },
                        modifier = Modifier.animateItem(),
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.also_use_mobile_data),
                                        style = MaterialTheme.typography.bodyLarge,
                                    )
                                    Text(
                                        text = stringResource(R.string.also_use_mobile_data_subtitle),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Switch(
                                    checked = uiState.useAlsoMobileData,
                                    onCheckedChange = { onAction(SettingsAction.OnToggleMobileData(it)) },
                                    modifier = Modifier
                                        .padding(start = 12.dp)
                                        .testTag("toggle_mobile_data"),
                                )
                            }

                            Spacer(modifier = Modifier.height(12.dp))

                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.secondaryContainer
                                )
                            ) {
                                Text(
                                    stringResource(R.string.the_application_will_be_restarted_to_update_the_network),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }
                    }
                }

                // Peer country flags Section
                if (uiState.enableAdvancedFeatures) {
                    item {
                        SectionCard(
                            title = stringResource(R.string.peer_country_flags),
                            icon = Icons.Outlined.Flag,
                            isExpanded = uiState.isPeerFlagsExpanded,
                            onToggle = { onAction(SettingsAction.TogglePeerFlagsExpanded) },
                            modifier = Modifier.animateItem(),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = stringResource(R.string.peer_country_flags_subtitle),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                )
                                Switch(
                                    checked = uiState.isPeerFlagsEnabled,
                                    onCheckedChange = {
                                        onAction(SettingsAction.OnTogglePeerFlags(it))
                                    },
                                    modifier = Modifier
                                        .padding(start = 12.dp)
                                        .testTag("toggle_peer_flags"),
                                )
                            }
                        }
                    }
                }

                // Node Section
                item {
                    SectionCard(
                        title = stringResource(R.string.node),
                        icon = Icons.Outlined.Refresh,
                        isExpanded = uiState.isNodeExpanded,
                        onToggle = { onAction(SettingsAction.ToggleNodeExpanded) },
                        modifier = Modifier.animateItem(),
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            OutlinedTextField(
                                value = uiState.nodeAddress,
                                enabled = !uiState.isLoading,
                                onValueChange = { newText ->
                                    onAction(SettingsAction.OnNodeAddressChanged(newText))
                                },
                                label = { Text(stringResource(R.string.connect_directly_with_a_node)) },
                                placeholder = { Text(stringResource(R.string.node_address_placeholder)) },
                                maxLines = 1,
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                isError = uiState.nodeAddressError != null,
                                supportingText = uiState.nodeAddressError?.let { resId ->
                                    { Text(stringResource(resId)) }
                                },
                                keyboardOptions = KeyboardOptions.Default.copy(imeAction = ImeAction.Done),
                                keyboardActions = KeyboardActions(
                                    onDone = { onAction(SettingsAction.OnClickConnectNode) }
                                ),
                                modifier = Modifier.fillMaxWidth()
                            )

                            Spacer(modifier = Modifier.height(8.dp))

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Outlined.Info,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                                )
                                Text(
                                    stringResource(R.string.node_address_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                                )
                            }

                            Spacer(modifier = Modifier.height(12.dp))

                            Button(
                                onClick = { onAction(SettingsAction.OnClickConnectNode) },
                                enabled = !uiState.isLoading && uiState.isNodeAddressValid,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text(stringResource(R.string.connect))
                            }

                            Spacer(modifier = Modifier.height(16.dp))

                            HorizontalDivider()

                            Spacer(modifier = Modifier.height(16.dp))

                            FilledTonalButton(
                                onClick = { onAction(SettingsAction.OnClickRescan) },
                                enabled = !uiState.isLoading && !uiState.isRescanning &&
                                    uiState.descriptors.isNotEmpty(),
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                if (uiState.isRescanning) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Spacer(modifier = Modifier.size(8.dp))
                                    val total = uiState.rescanBlocksTotal
                                    val processed = uiState.rescanBlocksProcessed
                                    Text(
                                        if (total != null && total > 0 && processed != null) {
                                            stringResource(
                                                R.string.rescanning_progress,
                                                processed,
                                                total,
                                            )
                                        } else {
                                            stringResource(R.string.rescanning)
                                        }
                                    )
                                } else {
                                    Icon(
                                        Icons.Outlined.Refresh,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.size(8.dp))
                                    Text(stringResource(R.string.rescan))
                                }
                            }
                        }
                    }
                }

                // Donate Section
                item {
                    val clipboardManager = LocalClipboardManager.current
                    val donateAddress = "jvsena42@blink.sv"
                    val copiedMessage = stringResource(R.string.lightning_address_copied)

                    SectionCard(
                        title = stringResource(R.string.donate),
                        icon = Icons.Outlined.Favorite,
                        isExpanded = uiState.isDonateExpanded,
                        onToggle = { onAction(SettingsAction.ToggleDonateExpanded) },
                        modifier = Modifier.animateItem(),
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = stringResource(R.string.lightning_address),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        clipboardManager.setText(AnnotatedString(donateAddress))
                                        scope.launch {
                                            snackBarHostState.showSnackbar(message = copiedMessage)
                                        }
                                    },
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.5f)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = donateAddress,
                                        fontFamily = FontFamily.Monospace,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Icon(
                                        Icons.Outlined.ContentCopy,
                                        contentDescription = "Copy",
                                        modifier = Modifier.size(20.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }

                // About Section
                item {
                    val uriHandler = LocalUriHandler.current

                    SectionCard(
                        title = stringResource(R.string.about),
                        icon = Icons.Outlined.Info,
                        isExpanded = uiState.isAboutExpanded,
                        onToggle = { onAction(SettingsAction.ToggleAboutExpanded) },
                        showBadge = uiState.updateStatus.isBadgeVisible,
                        modifier = Modifier.animateItem(),
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = "${stringResource(R.string.app_name)} — ${
                                    stringResource(
                                        R.string.version,
                                        BuildConfig.VERSION_NAME
                                    )
                                }",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )

                            Spacer(modifier = Modifier.height(16.dp))

                            Text(
                                text = stringResource(R.string.suggestions_and_bugs),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.clickable {
                                    uriHandler.openUri("https://github.com/jvsena42/mandacaru/issues")
                                }
                            )

                            Spacer(modifier = Modifier.height(12.dp))

                            Text(
                                text = stringResource(R.string.license),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.clickable {
                                    uriHandler.openUri("https://github.com/jvsena42/mandacaru/blob/main/LICENSE")
                                }
                            )

                            Spacer(modifier = Modifier.height(12.dp))

                            // Required by the CC BY 4.0 license of the peer geolocation database.
                            Text(
                                text = stringResource(R.string.geoip_attribution),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.clickable {
                                    uriHandler.openUri("https://db-ip.com")
                                }
                            )

                            Spacer(modifier = Modifier.height(16.dp))

                            HorizontalDivider()

                            Spacer(modifier = Modifier.height(16.dp))

                            UpdateRow(
                                updateStatus = uiState.updateStatus,
                                onAction = onAction,
                            )
                        }
                    }
                }

                // Advanced Features toggle
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .animateItem(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer
                        ),
                        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.advanced_features),
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                                Text(
                                    text = stringResource(R.string.advanced_features_subtitle),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = uiState.enableAdvancedFeatures,
                                onCheckedChange = {
                                    onAction(SettingsAction.OnToggleAdvancedFeatures(it))
                                },
                                modifier = Modifier
                                    .padding(start = 12.dp)
                                    .testTag("toggle_advanced_features"),
                            )
                        }
                    }
                }

                // Developer Tools Section
                if (uiState.enableAdvancedFeatures) {
                    item {
                        SectionCard(
                            title = stringResource(R.string.developer_tools),
                            icon = Icons.Outlined.Code,
                            isExpanded = uiState.isDeveloperToolsExpanded,
                            onToggle = { onAction(SettingsAction.ToggleDeveloperToolsExpanded) },
                            modifier = Modifier.animateItem(),
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Button(
                                    onClick = { onAction(SettingsAction.OnClickViewLogs) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("button_view_logs"),
                                    shape = RoundedCornerShape(12.dp),
                                ) {
                                    Icon(
                                        Icons.Outlined.Description,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.size(8.dp))
                                    Text(stringResource(R.string.view_logs))
                                }

                                Spacer(modifier = Modifier.height(8.dp))

                                FilledTonalButton(
                                    onClick = { onAction(SettingsAction.OnClickExportLogs) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("button_export_logs"),
                                    shape = RoundedCornerShape(12.dp),
                                ) {
                                    Icon(
                                        Icons.Outlined.Share,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.size(8.dp))
                                    Text(stringResource(R.string.export_logs))
                                }
                            }
                        }
                    }
                }
            }
        }

        if (uiState.isBirthdayPickerOpen) {
            BirthdayYearPickerDialog(
                initialYear = uiState.walletBirthdayYear,
                onYearSelected = { year ->
                    currentOnAction(
                        SettingsAction.OnBirthdayYearSelected(
                            year
                        )
                    )
                },
                onDismiss = { currentOnAction(SettingsAction.OnDismissBirthdayPicker) },
            )
        }

        uiState.pendingBirthdayYear?.let { year ->
            BirthdayRestartConfirmDialog(
                year = year,
                onConfirm = { currentOnAction(SettingsAction.OnConfirmBirthdayRestart) },
                onDismiss = { currentOnAction(SettingsAction.OnCancelBirthdayRestart) },
            )
        }

        if (uiState.isDescriptorScanSheetOpen) {
            DescriptorScanSheet(
                progress = uiState.descriptorScanProgress,
                error = uiState.descriptorScanError,
                onFrameScanned = { currentOnAction(SettingsAction.OnDescriptorQrFrameScanned(it)) },
                onPasteSubmitted = { currentOnAction(SettingsAction.OnDescriptorQrFrameScanned(it)) },
                onDismiss = { currentOnAction(SettingsAction.OnDismissDescriptorScanner) },
            )
        }

        uiState.pendingScannedDescriptor?.let { pending ->
            DescriptorScanConfirmDialog(
                pending = pending,
                onConfirm = { currentOnAction(SettingsAction.OnConfirmScannedDescriptor) },
                onDismiss = { currentOnAction(SettingsAction.OnDismissScannedDescriptor) },
            )
        }

        uiState.descriptorToShare?.let { descriptor ->
            DescriptorShareSheet(
                descriptor = descriptor,
                onDismiss = { currentOnAction(SettingsAction.OnDismissDescriptorShareSheet) },
            )
        }
    }
}

@Composable
private fun BirthdayYearPickerDialog(
    initialYear: Int,
    onYearSelected: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val currentYear = Year.now().value
    val years = remember(currentYear) { (currentYear downTo WalletBirthday.MIN_YEAR).toList() }
    val initialIndex = years.indexOf(initialYear).coerceAtLeast(0)
    val gridState = rememberLazyGridState(initialFirstVisibleItemIndex = initialIndex)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.search_transactions_from_picker_title)) },
        text = {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                state = gridState,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp),
                contentPadding = PaddingValues(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(years, key = { it }) { year ->
                    val isSelected = year == initialYear
                    Surface(
                        onClick = { onYearSelected(year) },
                        shape = RoundedCornerShape(20.dp),
                        color = if (isSelected) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.height(48.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = year.toString(),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (isSelected) MaterialTheme.colorScheme.onPrimary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

@Composable
private fun BirthdayRestartConfirmDialog(
    year: Int,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.search_transactions_from_restart_dialog_title)) },
        text = {
            Text(stringResource(R.string.search_transactions_from_restart_dialog_body, year))
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

@Composable
private fun UpdateRow(
    updateStatus: UpdateStatus,
    onAction: (SettingsAction) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        when {
            updateStatus.isChecking -> {
                Text(
                    text = stringResource(R.string.checking_for_updates),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            updateStatus.isUpdateAvailable -> {
                Text(
                    text = stringResource(R.string.update_available),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.latest_version, updateStatus.latestVersion),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    onClick = { onAction(SettingsAction.OnClickGetUpdate) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(
                        Icons.AutoMirrored.Outlined.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(stringResource(R.string.get_update))
                }
            }

            updateStatus.checkFailed -> {
                Text(
                    text = stringResource(R.string.check_for_updates),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable {
                        onAction(SettingsAction.OnClickCheckForUpdates)
                    }
                )
            }

            else -> {
                Text(
                    text = stringResource(R.string.up_to_date),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.check_for_updates),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable {
                        onAction(SettingsAction.OnClickCheckForUpdates)
                    }
                )
            }
        }
    }
}

@Composable
internal fun SectionCard(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    isExpanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    showBadge: Boolean = false,
    content: @Composable () -> Unit
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            ExpandableHeader(
                title = title,
                icon = icon,
                isExpanded = isExpanded,
                onToggle = onToggle,
                showBadge = showBadge
            )

            AnimatedVisibility(
                visible = isExpanded,
                enter = expandVertically(
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow,
                    )
                ) + fadeIn(
                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow)
                ),
                exit = shrinkVertically(
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow,
                    )
                ) + fadeOut(
                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow)
                ),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        // ExpandableHeader already pads 16.dp below the title, so a full
                        // 20.dp here would stack into a 36.dp gap before the content.
                        .padding(start = 20.dp, end = 20.dp, bottom = 20.dp, top = 4.dp)
                ) {
                    content()
                }
            }
        }
    }
}

@PreviewLightDark
@Composable
private fun Preview() {
    MandacaruTheme {
        Surface {
            ScreenSettings(
                uiState = SettingsUiState(
                    electrumAddress = Constants.ELECTRUM_ADDRESS,
                    selectedNetwork = Network.BITCOIN.name,
                    descriptors = listOf(
                        "wpkh([d34db33f/84'/0'/0']xpub6CUGRUo...)",
                        "wpkh([d34db33f/84'/0'/1']xpub6CUGRUo...)"
                    )
                ),
                onAction = {}
            )
        }
    }
}

@Preview(name = "Tablet", widthDp = 840, heightDp = 1280)
@Preview(name = "Tablet landscape", widthDp = 1280, heightDp = 840)
@Composable
private fun TabletPreview() {
    MandacaruTheme {
        Surface {
            ScreenSettings(
                uiState = SettingsUiState(
                    electrumAddress = Constants.ELECTRUM_ADDRESS,
                    selectedNetwork = Network.BITCOIN.name,
                    descriptors = listOf(
                        "wpkh([d34db33f/84'/0'/0']xpub6CUGRUo...)",
                        "wpkh([d34db33f/84'/0'/1']xpub6CUGRUo...)"
                    ),
                    isDescriptorsExpanded = true,
                    isBirthdayExpanded = true,
                    isNetworkExpanded = true,
                    isNodeExpanded = true,
                    isDonateExpanded = true,
                    isAboutExpanded = true,
                ),
                onAction = {}
            )
        }
    }
}

// The title, the progress bar and the Node Address hero card all render unconditionally
// above the Descriptors section. Bump this if an item is inserted above it.
private const val DESCRIPTORS_ITEM_INDEX = 3
