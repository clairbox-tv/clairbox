package tv.clairbox.android.ui.screens

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import tv.clairbox.android.ClairboxViewModel
import tv.clairbox.android.PairField
import tv.clairbox.android.R
import tv.clairbox.android.Screen
import tv.clairbox.android.UiState
import tv.clairbox.android.ui.bodyRes
import tv.clairbox.android.ui.components.ClairboxCard
import tv.clairbox.android.ui.components.ClairboxPage
import tv.clairbox.android.ui.components.Notice
import tv.clairbox.android.ui.components.NoticeTone
import tv.clairbox.android.ui.components.NumberedStep
import tv.clairbox.android.ui.components.PrimaryButton
import tv.clairbox.android.ui.components.StepHeader
import tv.clairbox.android.ui.theme.ClairboxTheme
import tv.clairbox.android.ui.titleRes

/**
 * Step 3 for Android 11+ wireless debugging: pair the phone once with the code shown on the TV, then connect to the
 * address of the Wireless debugging screen. Later sessions connect without a code.
 */
@Composable
fun PairScreen(state: UiState, model: ClairboxViewModel) {
    val pair = state.pair
    val focus = LocalFocusManager.current
    ClairboxPage(
        onBack = model::back,
        bottomBar = {
            PrimaryButton(
                stringResource(R.string.pair_action),
                onClick = {
                    focus.clearFocus()
                    model.pairAndConnect()
                },
                busy = pair.working,
            )
        },
    ) {
        item {
            StepHeader(
                step = Screen.PAIR.flowStep,
                title = stringResource(R.string.pair_title),
                subtitle = stringResource(R.string.pair_subtitle),
            )
        }
        item {
            ClairboxCard {
                stringArrayResource(R.array.pair_steps).forEachIndexed { index, text -> NumberedStep(index + 1, text) }
            }
        }
        item {
            ClairboxCard {
                Text(stringResource(R.string.pair_window_title), style = MaterialTheme.typography.titleMedium)
                PairTextField(
                    value = pair.pairingAddress,
                    onValueChange = model::updatePairingAddress,
                    label = stringResource(R.string.pair_address_label),
                    placeholder = stringResource(R.string.pair_address_placeholder),
                    error = if (PairField.PAIRING_ADDRESS in pair.invalid) stringResource(R.string.pair_error_address) else null,
                    keyboardType = KeyboardType.Uri,
                    enabled = !pair.working,
                    imeAction = ImeAction.Next,
                    onImeAction = { focus.moveFocus(FocusDirection.Down) },
                )
                PairTextField(
                    value = pair.code,
                    onValueChange = model::updatePairingCode,
                    label = stringResource(R.string.pair_code_label),
                    placeholder = stringResource(R.string.pair_code_placeholder),
                    error = if (PairField.CODE in pair.invalid) stringResource(R.string.pair_error_code) else null,
                    keyboardType = KeyboardType.NumberPassword,
                    enabled = !pair.working,
                    imeAction = ImeAction.Next,
                    onImeAction = { focus.moveFocus(FocusDirection.Down) },
                )
            }
        }
        item {
            ClairboxCard {
                Text(stringResource(R.string.pair_connection_title), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(R.string.pair_connection_where),
                    style = MaterialTheme.typography.bodyMedium,
                    color = ClairboxTheme.colors.mutedText,
                )
                PairTextField(
                    value = pair.connectionAddress,
                    onValueChange = model::updateConnectionAddress,
                    label = stringResource(R.string.pair_connection_label),
                    placeholder = stringResource(R.string.pair_connection_placeholder),
                    error = if (PairField.CONNECTION_ADDRESS in pair.invalid) stringResource(R.string.pair_error_address) else null,
                    keyboardType = KeyboardType.Uri,
                    enabled = !pair.working,
                    imeAction = ImeAction.Go,
                    onImeAction = {
                        focus.clearFocus()
                        model.pairAndConnect()
                    },
                )
            }
        }
        val problem = pair.problem
        if (problem != null) {
            item {
                Notice(
                    NoticeTone.DANGER,
                    stringResource(problem.titleRes()),
                    stringResource(problem.bodyRes()),
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                )
            }
        }
        if (pair.working) {
            item {
                Text(
                    stringResource(R.string.pair_working),
                    style = MaterialTheme.typography.bodyMedium,
                    color = ClairboxTheme.colors.mutedText,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
    }
}

@Composable
private fun PairTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    error: String?,
    keyboardType: KeyboardType,
    enabled: Boolean,
    imeAction: ImeAction,
    onImeAction: () -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        placeholder = { Text(placeholder) },
        singleLine = true,
        enabled = enabled,
        isError = error != null,
        supportingText = if (error != null) {
            { Text(error) }
        } else {
            null
        },
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction, autoCorrectEnabled = false),
        keyboardActions = KeyboardActions(onAny = { onImeAction() }),
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth(),
    )
}
