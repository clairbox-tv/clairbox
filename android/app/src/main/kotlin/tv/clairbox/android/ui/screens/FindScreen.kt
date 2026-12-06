package tv.clairbox.android.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import tv.clairbox.android.ClairboxViewModel
import tv.clairbox.android.DeviceKind
import tv.clairbox.android.FoundBox
import tv.clairbox.android.Purpose
import tv.clairbox.android.R
import tv.clairbox.android.ScanStatus
import tv.clairbox.android.Screen
import tv.clairbox.android.UiState
import tv.clairbox.android.ui.components.ClairboxCard
import tv.clairbox.android.ui.components.ClairboxPage
import tv.clairbox.android.ui.components.Notice
import tv.clairbox.android.ui.components.NoticeTone
import tv.clairbox.android.ui.components.QuietButton
import tv.clairbox.android.ui.components.SecondaryButton
import tv.clairbox.android.ui.components.SectionTitle
import tv.clairbox.android.ui.components.StepHeader
import tv.clairbox.android.ui.components.TvGlyph
import tv.clairbox.android.ui.messageRes
import tv.clairbox.android.ui.theme.ClairboxTheme
import tv.clairbox.android.ui.theme.Spacing

/** Step 2: the phone scans its Wi-Fi for boxes with debugging on; the address can also be typed. */
@Composable
fun FindScreen(state: UiState, model: ClairboxViewModel) {
    val scan = state.scan
    val purpose = state.purpose
    ClairboxPage(onBack = model::back) {
        item {
            StepHeader(
                step = Screen.FIND.flowStep,
                title = stringResource(R.string.find_title),
                subtitle = stringResource(R.string.find_subtitle),
            )
        }
        if (purpose is Purpose.Undo) {
            item {
                Notice(
                    NoticeTone.INFO,
                    title = null,
                    body = stringResource(R.string.find_undo_hint, purpose.name ?: stringResource(R.string.history_unknown_box)),
                )
            }
        }
        item { ScanCard(state, model) }
        if (scan.found.isNotEmpty()) {
            item { SectionTitle(stringResource(R.string.find_found_title)) }
            items(scan.found.size, key = { scan.found[it].address.serial }) { index ->
                FoundBoxRow(scan.found[index], onClick = { model.connectTo(scan.found[index].address) })
            }
        }
        item { ManualAddressCard(state, model) }
        // Fire TV has no wireless debugging: ADB debugging works on port 5555.
        if (state.kind != DeviceKind.FIRE_TV) {
            item { PairOfferCard(model) }
        }
    }
}

/** "Android 11 or newer with Wireless debugging?": the way to "Pair with a code". */
@Composable
private fun PairOfferCard(model: ClairboxViewModel) {
    ClairboxCard {
        Text(stringResource(R.string.find_pair_title), style = MaterialTheme.typography.titleMedium)
        Text(
            stringResource(R.string.find_pair_body),
            style = MaterialTheme.typography.bodyMedium,
            color = ClairboxTheme.colors.mutedText,
        )
        SecondaryButton(stringResource(R.string.action_pair_with_code), onClick = model::openPairing)
    }
}

@Composable
private fun ScanCard(state: UiState, model: ClairboxViewModel) {
    val scan = state.scan
    ClairboxCard {
        when (scan.status) {
            ScanStatus.SCANNING -> {
                Text(
                    stringResource(R.string.find_scanning, scan.network.orEmpty()),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
                LinearProgressIndicator(
                    progress = { scan.progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = Spacing.xs),
                )
                QuietButton(stringResource(R.string.action_stop), onClick = model::cancelScan)
            }
            ScanStatus.NO_NETWORK -> {
                Text(stringResource(R.string.find_no_wifi_title), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(R.string.find_no_wifi_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = ClairboxTheme.colors.mutedText,
                )
                SecondaryButton(stringResource(R.string.find_search_again), onClick = model::startScan)
            }
            ScanStatus.IDLE, ScanStatus.DONE -> {
                val count = scan.found.size
                Text(
                    text = if (count == 0) {
                        stringResource(R.string.find_none_title)
                    } else {
                        pluralStringResource(R.plurals.find_found_count, count, count)
                    },
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
                if (count == 0) {
                    Text(
                        stringResource(R.string.find_none_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = ClairboxTheme.colors.mutedText,
                    )
                }
                SecondaryButton(stringResource(R.string.find_search_again), onClick = model::startScan)
            }
        }
    }
}

@Composable
private fun FoundBoxRow(box: FoundBox, onClick: () -> Unit) {
    val label = box.name ?: stringResource(R.string.find_box_unknown)
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, ClairboxTheme.colors.border),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .clickable(role = Role.Button, onClickLabel = stringResource(R.string.action_connect), onClick = onClick)
                .heightIn(min = 72.dp)
                .padding(horizontal = Spacing.l, vertical = Spacing.m),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.l),
        ) {
            TvGlyph()
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(label, style = MaterialTheme.typography.titleMedium)
                Text(box.address.label, style = MaterialTheme.typography.bodyMedium, color = ClairboxTheme.colors.mutedText)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun ManualAddressCard(state: UiState, model: ClairboxViewModel) {
    val focus = LocalFocusManager.current
    val error = state.manualError
    ClairboxCard {
        Text(stringResource(R.string.find_manual_title), style = MaterialTheme.typography.titleMedium)
        Text(
            stringResource(R.string.find_manual_where),
            style = MaterialTheme.typography.bodyMedium,
            color = ClairboxTheme.colors.mutedText,
        )
        OutlinedTextField(
            value = state.manualAddress,
            onValueChange = model::updateManualAddress,
            label = { Text(stringResource(R.string.find_manual_label)) },
            placeholder = { Text(stringResource(R.string.find_manual_placeholder)) },
            singleLine = true,
            isError = error != null,
            supportingText = if (error != null) {
                { Text(stringResource(error.messageRes())) }
            } else {
                null
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go, autoCorrectEnabled = false),
            keyboardActions = KeyboardActions(onGo = {
                focus.clearFocus()
                model.connectManual()
            }),
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth(),
        )
        SecondaryButton(
            stringResource(R.string.action_connect),
            onClick = {
                focus.clearFocus()
                model.connectManual()
            },
        )
    }
}
