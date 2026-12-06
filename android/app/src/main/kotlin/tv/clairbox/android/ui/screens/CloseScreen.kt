package tv.clairbox.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import tv.clairbox.android.ClairboxViewModel
import tv.clairbox.android.ClosePhase
import tv.clairbox.android.R
import tv.clairbox.android.Screen
import tv.clairbox.android.UiState
import tv.clairbox.android.ui.components.CenteredMessage
import tv.clairbox.android.ui.components.ClairboxCard
import tv.clairbox.android.ui.components.ClairboxPage
import tv.clairbox.android.ui.components.NumberedStep
import tv.clairbox.android.ui.components.PrimaryButton
import tv.clairbox.android.ui.components.ResultMark
import tv.clairbox.android.ui.components.SecondaryButton
import tv.clairbox.android.ui.components.StepHeader
import tv.clairbox.android.ui.components.SwitchRow
import tv.clairbox.android.ui.theme.ClairboxTheme
import tv.clairbox.android.ui.theme.Spacing
import tv.clairbox.core.security.CloseOutcome

/** Step 6: close network access to the box, then check from the phone that nobody can reach it any more. */
@Composable
fun CloseScreen(state: UiState, model: ClairboxViewModel) {
    val close = state.close
    val report = close.report
    ClairboxPage(
        onBack = if (close.phase == ClosePhase.READY && state.apply == null && state.undo == null) model::back else null,
        bottomBar = {
            when (close.phase) {
                ClosePhase.READY -> PrimaryButton(stringResource(R.string.close_action), onClick = model::closeAccess)
                ClosePhase.CLOSING -> PrimaryButton(stringResource(R.string.close_closing), onClick = {}, busy = true)
                ClosePhase.DONE -> if (report?.outcome == CloseOutcome.CLOSED) {
                    PrimaryButton(stringResource(R.string.close_done), onClick = model::finishSession)
                } else {
                    PrimaryButton(stringResource(R.string.close_check_again), onClick = model::checkAgain)
                    SecondaryButton(stringResource(R.string.close_done), onClick = model::finishSession)
                }
            }
        },
    ) {
        item {
            StepHeader(
                step = Screen.CLOSE.flowStep,
                title = stringResource(R.string.close_title),
                subtitle = if (close.phase == ClosePhase.READY) stringResource(R.string.close_subtitle) else null,
            )
        }
        when (close.phase) {
            ClosePhase.READY -> item {
                ClairboxCard {
                    SwitchRow(
                        title = stringResource(R.string.close_turn_off),
                        description = stringResource(R.string.close_turn_off_description),
                        checked = close.turnOffDebugging,
                        onCheckedChange = model::setTurnOffDebugging,
                    )
                }
            }
            ClosePhase.CLOSING -> item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = Spacing.xxxl),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(Spacing.l),
                ) {
                    CircularProgressIndicator()
                    Text(
                        stringResource(R.string.close_closing),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            }
            ClosePhase.DONE -> {
                val closed = report?.outcome == CloseOutcome.CLOSED
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = Spacing.xxl)
                            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Assertive },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(Spacing.l),
                    ) {
                        ResultMark(success = closed, size = 96.dp)
                        if (closed) {
                            CenteredMessage(stringResource(R.string.close_closed_title), stringResource(R.string.close_closed_body))
                        } else {
                            val ports = report?.openPorts.orEmpty().joinToString(", ")
                            CenteredMessage(
                                stringResource(R.string.close_still_open_title),
                                stringResource(R.string.close_still_open_ports, ports),
                            )
                        }
                    }
                }
                if (!closed) {
                    item {
                        ClairboxCard {
                            Text(stringResource(R.string.close_still_open_body), style = MaterialTheme.typography.bodyLarge)
                            NumberedStep(1, stringResource(R.string.close_manual_step1))
                            NumberedStep(2, stringResource(R.string.close_manual_step2))
                            NumberedStep(3, stringResource(R.string.close_manual_step3))
                            Text(
                                stringResource(R.string.close_manual_then),
                                style = MaterialTheme.typography.bodyMedium,
                                color = ClairboxTheme.colors.mutedText,
                            )
                        }
                    }
                }
            }
        }
    }
}
