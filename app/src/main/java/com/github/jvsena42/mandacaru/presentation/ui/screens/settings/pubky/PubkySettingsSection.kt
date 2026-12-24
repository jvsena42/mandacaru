package com.github.jvsena42.mandacaru.presentation.ui.screens.settings.pubky

import android.text.format.DateUtils
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import com.github.jvsena42.mandacaru.R
import com.github.jvsena42.mandacaru.domain.pubky.PubkyAccess
import com.github.jvsena42.mandacaru.presentation.ui.screens.settings.SectionCard
import com.github.jvsena42.mandacaru.presentation.ui.theme.MandacaruTheme

@Composable
internal fun PubkySettingsSection(
    state: PubkySettingsUiState,
    onAction: (PubkySettingsAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    SectionCard(
        title = stringResource(R.string.pubky_title),
        icon = ImageVector.vectorResource(R.drawable.ic_pubky),
        isExpanded = state.isExpanded,
        onToggle = { onAction(PubkySettingsAction.ToggleExpanded) },
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (state.access) {
                PubkyAccess.ALLOWED -> Unit
                PubkyAccess.PAUSED_FOR_TOR -> Unavailable(R.string.pubky_paused_for_tor)
                PubkyAccess.MAINNET_ONLY -> Unavailable(R.string.pubky_mainnet_only)
            }
            if (state.pubky != null) {
                SignedIn(pubky = state.pubky, state = state, onAction = onAction)
            } else {
                SignedOut(canSignIn = state.access == PubkyAccess.ALLOWED, onAction = onAction)
            }
            if (state.isWithdrawalPending) Warning(state.withdrawalWarning())
            state.notice?.let { Warning(it) }
        }
    }
}

@StringRes
private fun PubkySettingsUiState.withdrawalWarning(): Int = when {
    pubky == null -> R.string.pubky_signed_out_still_public
    access == PubkyAccess.ALLOWED -> R.string.pubky_withdrawal_pending
    else -> R.string.pubky_withdrawal_paused
}

@Composable
private fun Warning(@StringRes message: Int) {
    Text(
        text = stringResource(message),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error,
    )
}

@Composable
private fun Unavailable(@StringRes message: Int) {
    Text(
        text = stringResource(message),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.error,
        modifier = Modifier.testTag("pubky_unavailable"),
    )
}

@Composable
private fun SignedOut(canSignIn: Boolean, onAction: (PubkySettingsAction) -> Unit) {
    Text(
        text = stringResource(R.string.pubky_subtitle),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Benefit(Icons.Outlined.Restore, R.string.pubky_benefit_restore)
    Benefit(Icons.Outlined.Devices, R.string.pubky_benefit_devices)
    Benefit(Icons.Outlined.Group, R.string.pubky_benefit_friends)
    Benefit(Icons.Outlined.Lock, R.string.pubky_benefit_wallet)
    if (!canSignIn) return
    Button(
        onClick = { onAction(PubkySettingsAction.OnClickSignIn) },
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("button_pubky_sign_in"),
    ) {
        PubkyMark()
        Text(stringResource(R.string.pubky_sign_in))
    }
    NoAccountHint()
}

/** In front of a button's text, to be recognized from the app the button leads to. */
@Composable
internal fun PubkyMark() {
    Icon(
        painter = painterResource(R.drawable.ic_pubky),
        contentDescription = null,
        modifier = Modifier.size(ButtonDefaults.IconSize),
    )
    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
}

@Composable
private fun Benefit(icon: ImageVector, @StringRes text: Int) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp),
        )
        Text(text = stringResource(text), style = MaterialTheme.typography.bodyMedium)
    }
}

/** Where to get an account and Pubky Ring, with each name opening its website. */
@Composable
internal fun NoAccountHint(modifier: Modifier = Modifier) {
    val html = stringResource(R.string.pubky_no_account)
    val linkColor = MaterialTheme.colorScheme.primary
    val text = remember(html, linkColor) {
        AnnotatedString.fromHtml(
            htmlString = html,
            linkStyles = TextLinkStyles(
                SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline),
            ),
        )
    }
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}

@Composable
private fun SignedIn(
    pubky: String,
    state: PubkySettingsUiState,
    onAction: (PubkySettingsAction) -> Unit,
) {
    SyncStatus(state)
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    FriendsSwitches(state = state, onAction = onAction)
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Account(pubky = pubky, state = state, onAction = onAction)
    if (state.isConfirmingDelete) DeleteConfirmDialog(onAction)
}

@Composable
private fun FriendsSwitches(state: PubkySettingsUiState, onAction: (PubkySettingsAction) -> Unit) {
    ToggleRow(
        title = R.string.pubky_share,
        description = R.string.pubky_share_description,
        isChecked = state.isSharing,
        isEnabled = !state.isLeaving,
        tag = "toggle_pubky_sharing",
        onToggle = { onAction(PubkySettingsAction.OnToggleSharing(it)) },
    )
    ToggleRow(
        title = R.string.pubky_use_friends,
        description = R.string.pubky_use_friends_description,
        isChecked = state.isUsingFriends,
        isEnabled = !state.isLeaving,
        tag = "toggle_pubky_use_friends",
        onToggle = { onAction(PubkySettingsAction.OnToggleFriends(it)) },
    )
    if (state.ignoredFriends > 0) {
        Text(
            text = pluralStringResource(
                R.plurals.pubky_ignored_friends,
                state.ignoredFriends,
                state.ignoredFriends,
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
    }
}

@Composable
private fun Account(
    pubky: String,
    state: PubkySettingsUiState,
    onAction: (PubkySettingsAction) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = stringResource(R.string.pubky_account), style = MaterialTheme.typography.bodyLarge)
        Text(
            text = pubky.shortened(),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("pubky_account"),
        )
    }
    // In line with the text above, which a text button's own padding would break.
    val padding = PaddingValues(vertical = 8.dp)
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        TextButton(
            onClick = { onAction(PubkySettingsAction.OnClickSignOut) },
            enabled = !state.isLeaving,
            contentPadding = padding,
            modifier = Modifier.testTag("button_pubky_sign_out"),
        ) {
            Text(
                stringResource(
                    if (state.isSigningOut) R.string.pubky_signing_out else R.string.pubky_sign_out,
                ),
            )
        }
        TextButton(
            onClick = { onAction(PubkySettingsAction.OnClickDelete) },
            enabled = !state.isLeaving && state.access == PubkyAccess.ALLOWED,
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            contentPadding = padding,
            modifier = Modifier.testTag("button_pubky_delete"),
        ) {
            Text(stringResource(if (state.isDeleting) R.string.pubky_deleting else R.string.pubky_delete))
        }
    }
}

@Composable
private fun DeleteConfirmDialog(onAction: (PubkySettingsAction) -> Unit) {
    AlertDialog(
        onDismissRequest = { onAction(PubkySettingsAction.OnDismissDelete) },
        title = { Text(stringResource(R.string.pubky_delete_title)) },
        text = { Text(stringResource(R.string.pubky_delete_body)) },
        confirmButton = {
            TextButton(
                onClick = { onAction(PubkySettingsAction.OnConfirmDelete) },
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) {
                Text(stringResource(R.string.pubky_delete_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = { onAction(PubkySettingsAction.OnDismissDelete) }) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

@Composable
private fun ToggleRow(
    @StringRes title: Int,
    @StringRes description: Int,
    isChecked: Boolean,
    isEnabled: Boolean,
    tag: String,
    onToggle: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = stringResource(title), style = MaterialTheme.typography.bodyLarge)
            Detail(stringResource(description))
        }
        Switch(
            checked = isChecked,
            onCheckedChange = onToggle,
            enabled = isEnabled,
            modifier = Modifier.testTag(tag),
        )
    }
}

/** The saved block comes first: it is what the user opens the card for. */
@Composable
private fun SyncStatus(state: PubkySettingsUiState) {
    val isSaved = state.uploadedHeight > 0
    Column(
        modifier = Modifier.testTag("pubky_sync_status"),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = if (isSaved) {
                stringResource(R.string.pubky_uploaded, state.uploadedHeight)
            } else {
                stringResource(R.string.pubky_not_uploaded)
            },
            style = MaterialTheme.typography.titleMedium,
        )
        Detail(
            if (isSaved) {
                DateUtils.getRelativeTimeSpanString(state.uploadedAt).toString()
            } else {
                stringResource(R.string.pubky_not_uploaded_detail)
            },
        )
        // Only a friend's copy is news: the node took it on trust.
        if (state.restoredHeight > 0 && state.restoredFrom != null) {
            Detail(
                stringResource(R.string.pubky_restored_from_friend, state.restoredFrom, state.restoredHeight),
            )
        }
    }
}

@Composable
private fun Detail(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Enough of a public key to tell one account from another. */
private fun String.shortened() = "${take(KEY_EDGE)}…${takeLast(KEY_EDGE)}"

private const val KEY_EDGE = 8

@PreviewLightDark
@Composable
private fun SignedOutPreview() {
    MandacaruTheme {
        Surface {
            PubkySettingsSection(state = PubkySettingsUiState(isExpanded = true), onAction = {})
        }
    }
}

@PreviewLightDark
@Composable
private fun SignedInPreview() {
    MandacaruTheme {
        Surface {
            PubkySettingsSection(
                state = PubkySettingsUiState(
                    isExpanded = true,
                    uploadedHeight = 929_340,
                    uploadedAt = System.currentTimeMillis(),
                    restoredHeight = 929_102,
                    restoredFrom = "Alice",
                    pubky = "o4dksfbqk85ogzdb5osziw6befigbuxmuxkuxq8434q89uj56uyy",
                ),
                onAction = {},
            )
        }
    }
}
