package tv.clairbox.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import tv.clairbox.android.ApplyPhase
import tv.clairbox.android.ApplyState
import tv.clairbox.android.ClairboxViewModel
import tv.clairbox.android.R
import tv.clairbox.android.RowStatus
import tv.clairbox.android.RunRow
import tv.clairbox.android.Screen
import tv.clairbox.android.UiState
import tv.clairbox.android.UndoPhase
import tv.clairbox.android.ui.components.ClairboxCard
import tv.clairbox.android.ui.components.ClairboxPage
import tv.clairbox.android.ui.components.Notice
import tv.clairbox.android.ui.components.NoticeTone
import tv.clairbox.android.ui.components.PrimaryButton
import tv.clairbox.android.ui.components.ResultMark
import tv.clairbox.android.ui.components.SecondaryButton
import tv.clairbox.android.ui.components.StatusGlyph
import tv.clairbox.android.ui.components.StepHeader
import tv.clairbox.android.ui.reasonRes
import tv.clairbox.android.ui.theme.ClairboxTheme
import tv.clairbox.android.ui.theme.Spacing
import tv.clairbox.core.recipes.RollbackReport
import tv.clairbox.core.recipes.StepFailure

/** Step 5: the plan runs line by line; store installs pause for the user; a failure stops with a choice. */
@Composable
fun ApplyScreen(state: UiState, model: ClairboxViewModel) {
    val apply = state.apply ?: return
    ClairboxPage(
        onBack = if (apply.isBusy || apply.phase == ApplyPhase.WAITING_FOR_STORE) null else model::back,
        bottomBar = { ApplyActions(apply, model) },
    ) {
        item {
            StepHeader(
                step = Screen.APPLY.flowStep,
                title = stringResource(
                    when (apply.phase) {
                        ApplyPhase.RUNNING, ApplyPhase.WAITING_FOR_STORE -> R.string.apply_title_running
                        ApplyPhase.FINISHED -> R.string.apply_title_done
                        ApplyPhase.STOPPED -> R.string.apply_title_stopped
                        ApplyPhase.UNDOING -> R.string.undo_running
                        ApplyPhase.UNDONE -> R.string.undo_title_done
                    },
                ),
                subtitle = stringResource(
                    when (apply.phase) {
                        ApplyPhase.RUNNING -> R.string.apply_subtitle_running
                        ApplyPhase.WAITING_FOR_STORE -> R.string.apply_subtitle_store
                        ApplyPhase.FINISHED -> if (apply.partly) R.string.apply_done_partly else R.string.apply_done
                        ApplyPhase.STOPPED -> R.string.apply_stopped
                        ApplyPhase.UNDOING -> R.string.undo_running_subtitle
                        ApplyPhase.UNDONE -> R.string.undo_done_subtitle
                    },
                ),
            )
        }
        if (apply.phase == ApplyPhase.WAITING_FOR_STORE) {
            item {
                Notice(
                    NoticeTone.WARNING,
                    title = stringResource(R.string.store_title, apply.storeAppName ?: ""),
                    body = stringResource(R.string.store_body),
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                ) {
                    if (apply.storeNotInstalledYet) {
                        Text(
                            stringResource(R.string.store_not_installed_yet),
                            style = MaterialTheme.typography.bodyMedium,
                            color = ClairboxTheme.colors.danger,
                        )
                    }
                }
            }
        }
        if (apply.phase == ApplyPhase.STOPPED) {
            item {
                Notice(
                    NoticeTone.DANGER,
                    title = stringResource(R.string.apply_stopped_title),
                    body = stringResource((apply.stopFailure ?: StepFailure.NONE).reasonRes()),
                )
            }
        }
        apply.rollback?.let { report -> item { RollbackNotice(report) } }
        item {
            ClairboxCard {
                apply.rows.forEach { row -> RunLine(row, state) }
            }
        }
    }
}

@Composable
private fun ApplyActions(apply: ApplyState, model: ClairboxViewModel) {
    when (apply.phase) {
        ApplyPhase.RUNNING, ApplyPhase.UNDOING -> PrimaryButton(stringResource(R.string.apply_working), onClick = {}, busy = true)
        ApplyPhase.WAITING_FOR_STORE -> {
            PrimaryButton(stringResource(R.string.store_installed), onClick = model::confirmStoreInstall)
            SecondaryButton(stringResource(R.string.store_skip), onClick = model::skipStoreInstall)
        }
        ApplyPhase.FINISHED, ApplyPhase.UNDONE -> PrimaryButton(stringResource(R.string.action_continue), onClick = model::goToClose)
        ApplyPhase.STOPPED -> {
            PrimaryButton(stringResource(R.string.apply_keep), onClick = model::goToClose)
            SecondaryButton(stringResource(R.string.undo_everything), onClick = model::undoAfterStop)
        }
    }
}

@Composable
private fun RunLine(row: RunRow, state: UiState) {
    val detail = rowDetail(row)
    Row(
        horizontalArrangement = Arrangement.spacedBy(Spacing.m),
        verticalAlignment = Alignment.Top,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = Spacing.xs),
    ) {
        StatusGlyph(row.status, description = statusDescription(row.status))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(planItemText(row.item, state.catalog), style = MaterialTheme.typography.bodyLarge)
            Text(
                detail,
                style = MaterialTheme.typography.bodyMedium,
                color = when (row.status) {
                    RowStatus.FAILED -> ClairboxTheme.colors.danger
                    RowStatus.NEEDS_YOU, RowStatus.UNDONE -> ClairboxTheme.colors.warning
                    RowStatus.APPLIED -> ClairboxTheme.colors.success
                    else -> ClairboxTheme.colors.mutedText
                },
            )
        }
    }
}

@Composable
private fun RollbackNotice(report: RollbackReport) {
    if (report.succeeded) {
        Notice(NoticeTone.SUCCESS, stringResource(R.string.undo_done), pluralStringResource(R.plurals.undo_count, report.undone, report.undone))
    } else {
        Notice(NoticeTone.WARNING, stringResource(R.string.undo_failed_title), stringResource(R.string.undo_failed_body))
    }
}

/** Step 5 when coming from History: put back every change made to this box. */
@Composable
fun UndoScreen(state: UiState, model: ClairboxViewModel) {
    val undo = state.undo ?: return
    val name = state.box?.profile?.displayName?.ifBlank { null } ?: state.box?.address?.host.orEmpty()
    ClairboxPage(
        onBack = if (undo.phase == UndoPhase.UNDOING) null else model::back,
        bottomBar = {
            when {
                undo.phase == UndoPhase.UNDOING -> PrimaryButton(stringResource(R.string.undo_running), onClick = {}, busy = true)
                undo.phase == UndoPhase.DONE || undo.activeChanges == 0 ->
                    PrimaryButton(stringResource(R.string.action_continue), onClick = model::goToClose)
                else -> PrimaryButton(
                    pluralStringResource(R.plurals.undo_button, undo.activeChanges, undo.activeChanges),
                    onClick = model::undoEverything,
                )
            }
        },
    ) {
        item {
            StepHeader(
                step = Screen.UNDO.flowStep,
                title = stringResource(R.string.undo_title),
                subtitle = when {
                    undo.activeChanges == 0 -> stringResource(R.string.undo_nothing, name)
                    else -> pluralStringResource(R.plurals.undo_subtitle, undo.activeChanges, undo.activeChanges, name)
                },
            )
        }
        val report = undo.report
        if (undo.phase == UndoPhase.DONE && report != null) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = Spacing.l),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    ResultMark(success = report.succeeded)
                }
            }
            item { RollbackNotice(report) }
        }
    }
}
