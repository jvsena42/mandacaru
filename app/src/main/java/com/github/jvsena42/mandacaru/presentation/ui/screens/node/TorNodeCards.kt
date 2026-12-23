package com.github.jvsena42.mandacaru.presentation.ui.screens.node

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import com.github.jvsena42.mandacaru.R
import com.github.jvsena42.mandacaru.domain.settings.TorMode
import com.github.jvsena42.mandacaru.domain.settings.TorRoute

@Composable
internal fun TorProxyUnreachableCard(route: TorRoute) {
    val message = when (route.mode) {
        TorMode.ONION_PEERS -> R.string.tor_proxy_unreachable_onion_peers_message
        TorMode.ALL, TorMode.OFF -> R.string.tor_proxy_unreachable_message
    }
    ErrorWarningCard(
        title = stringResource(R.string.tor_proxy_unreachable_title),
        message = stringResource(message, route.proxy.toString()),
        titleModifier = Modifier.testTag("node_tor_unreachable"),
    )
}

@Composable
internal fun TorRestartRequiredCard(onRestart: () -> Unit) {
    ErrorWarningCard(
        title = stringResource(R.string.tor_restart_required_title),
        message = stringResource(R.string.tor_restart_required_message),
        titleModifier = Modifier.testTag("node_tor_restart_required"),
    ) {
        RestartNowButton(onRestart, Modifier.testTag("button_restart_for_tor"))
    }
}

/** Stops the node and restarts the app. Reopening the app isn't enough: the node outlives it. */
@Composable
internal fun RestartNowButton(onRestart: () -> Unit, modifier: Modifier = Modifier) {
    TextButton(onClick = onRestart, modifier = modifier) {
        Text(
            stringResource(R.string.restart_now),
            color = MaterialTheme.colorScheme.onErrorContainer,
            fontWeight = FontWeight.SemiBold,
        )
    }
}
