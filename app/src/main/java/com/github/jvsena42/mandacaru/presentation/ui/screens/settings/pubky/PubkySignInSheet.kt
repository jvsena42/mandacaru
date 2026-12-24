package com.github.jvsena42.mandacaru.presentation.ui.screens.settings.pubky

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PersistableBundle
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.core.net.toUri
import com.github.jvsena42.mandacaru.R
import com.github.jvsena42.mandacaru.presentation.utils.encodeQr
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
internal fun PubkySignInSheet(
    state: PubkySignInUiState,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        // The code holds the secret that opens Pubky Ring's answer, so it must not end up in a
        // screenshot or a recording.
        properties = ModalBottomSheetProperties(securePolicy = SecureFlagPolicy.SecureOn),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                // The sheet is its own window, so the setting on the activity's root misses it.
                .semantics { testTagsAsResourceId = true }
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = stringResource(R.string.pubky_sheet_title),
                style = MaterialTheme.typography.titleLarge,
            )
            when {
                state.error != null -> SignInError(message = stringResource(state.error), onRetry = onRetry)
                state.link != null -> SignInRequest(link = state.link)
                else -> CircularProgressIndicator(modifier = Modifier.padding(48.dp))
            }
            NoAccountHint()
        }
    }
}

@Composable
private fun SignInError(message: String, onRetry: () -> Unit) {
    Text(
        text = message,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.error,
        textAlign = TextAlign.Center,
        modifier = Modifier.testTag("pubky_sign_in_error"),
    )
    Button(
        onClick = onRetry,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("button_pubky_retry"),
    ) {
        Text(stringResource(R.string.pubky_sheet_retry))
    }
}

@Composable
private fun SignInRequest(link: String) {
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val copied = stringResource(R.string.pubky_sheet_copied)
    val isRingInstalled = remember { context.isPubkyRingInstalled() }
    val qr = remember(link) { encodeQr(link, size = QR_SIZE_PX) }

    Text(
        text = stringResource(R.string.pubky_sheet_body),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
    if (qr != null) {
        // White in dark mode too: scanners don't read an inverted code.
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(16.dp))
                .background(Color.White)
                .padding(16.dp),
        ) {
            Image(
                bitmap = qr,
                contentDescription = stringResource(R.string.pubky_sheet_qr_description),
                modifier = Modifier
                    .size(240.dp)
                    .testTag("pubky_sign_in_qr"),
            )
        }
    }
    Text(
        text = stringResource(R.string.pubky_sheet_waiting),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (isRingInstalled) {
        OutlinedButton(
            onClick = { context.openPubkyRing(link) },
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("button_pubky_open_ring"),
        ) {
            PubkyMark()
            Text(stringResource(R.string.pubky_sheet_open_ring))
        }
    }
    TextButton(
        onClick = {
            scope.launch {
                clipboard.setClipEntry(ClipEntry(sensitiveText(link)))
                // Newer versions of Android confirm a copy themselves.
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                    Toast.makeText(context, copied, Toast.LENGTH_SHORT).show()
                }
            }
        },
        modifier = Modifier.testTag("button_pubky_copy_link"),
    ) {
        Text(stringResource(R.string.pubky_sheet_copy))
    }
}

private const val QR_SIZE_PX = 1024
private const val PUBKY_RING_PACKAGE = "to.pubky.ring"

/** Keeps the link out of the clipboard preview. */
private fun sensitiveText(text: String) = ClipData.newPlainText(null, text).apply {
    // The constant needs API 33, but older versions ignore the key.
    description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
}

/** Aimed at Pubky Ring alone: the link holds a secret, and any app may claim its scheme. */
private fun ringIntent(link: String) =
    Intent(Intent.ACTION_VIEW, link.toUri()).setPackage(PUBKY_RING_PACKAGE)

private fun Context.isPubkyRingInstalled(): Boolean =
    packageManager.getLaunchIntentForPackage(PUBKY_RING_PACKAGE) != null

private fun Context.openPubkyRing(link: String) {
    runCatching { startActivity(ringIntent(link)) }.onFailure {
        if (it !is ActivityNotFoundException) throw it
        Toast.makeText(this, R.string.pubky_sheet_open_ring_failed, Toast.LENGTH_LONG).show()
    }
}
