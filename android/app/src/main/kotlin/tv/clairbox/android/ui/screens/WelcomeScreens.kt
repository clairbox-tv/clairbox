package tv.clairbox.android.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import tv.clairbox.android.ClairboxViewModel
import tv.clairbox.android.PendingStatus
import tv.clairbox.android.R
import tv.clairbox.android.RowStatus
import tv.clairbox.android.UiState
import tv.clairbox.android.ui.components.ClairboxCard
import tv.clairbox.android.ui.components.ClairboxPage
import tv.clairbox.android.ui.components.Notice
import tv.clairbox.android.ui.components.NoticeTone
import tv.clairbox.android.ui.components.PrimaryButton
import tv.clairbox.android.ui.components.SecondaryButton
import tv.clairbox.android.ui.components.StatusGlyph
import tv.clairbox.android.ui.components.StepHeader
import tv.clairbox.android.ui.theme.ClairboxTheme
import tv.clairbox.android.ui.theme.Spacing
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** First launch: what Clairbox does, and the disclaimer to accept once. */
@Composable
fun WelcomeScreen(onAccept: () -> Unit) {
    var accepted by rememberSaveable { mutableStateOf(false) }
    ClairboxPage(
        onBack = null,
        bottomBar = {
            PrimaryButton(text = stringResource(R.string.action_continue), onClick = onAccept, enabled = accepted)
        },
    ) {
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = Spacing.xxl),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Spacing.m),
            ) {
                Image(
                    painter = painterResource(R.drawable.clairbox_mark),
                    contentDescription = null,
                    modifier = Modifier.size(104.dp),
                )
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.headlineLarge,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = stringResource(R.string.welcome_promise),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        item {
            ClairboxCard {
                WelcomePoint(stringResource(R.string.welcome_point_reversible))
                WelcomePoint(stringResource(R.string.welcome_point_nothing_removed))
                WelcomePoint(stringResource(R.string.welcome_point_private))
            }
        }
        item {
            ClairboxCard {
                Text(stringResource(R.string.welcome_disclaimer_title), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(R.string.welcome_disclaimer),
                    style = MaterialTheme.typography.bodyMedium,
                    color = ClairboxTheme.colors.mutedText,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = Spacing.touchTarget)
                        .toggleable(value = accepted, role = Role.Checkbox, onValueChange = { accepted = it }),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = accepted, onCheckedChange = null)
                    Text(
                        stringResource(R.string.welcome_accept),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(start = Spacing.m),
                    )
                }
            }
        }
    }
}

@Composable
private fun WelcomePoint(text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.m), verticalAlignment = Alignment.Top) {
        StatusGlyph(RowStatus.APPLIED, description = null, size = 24.dp, modifier = Modifier.padding(top = 1.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
    }
}

/** At launch, when access to a box was left open last time (the app was closed mid-way). */
@Composable
fun PendingScreen(state: UiState, model: ClairboxViewModel) {
    val pending = state.pending ?: return
    ClairboxPage(
        onBack = null,
        bottomBar = {
            when {
                pending.finished -> PrimaryButton(stringResource(R.string.action_continue), onClick = model::leavePending)
                else -> {
                    PrimaryButton(
                        text = stringResource(R.string.pending_close),
                        onClick = model::closePendingBoxes,
                        busy = pending.working,
                    )
                    SecondaryButton(stringResource(R.string.pending_later), onClick = model::leavePending, enabled = !pending.working)
                }
            }
        },
    ) {
        item {
            StepHeader(
                step = null,
                title = stringResource(R.string.pending_title),
                subtitle = pluralStringResource(R.plurals.pending_body, pending.boxes.size, pending.boxes.size),
            )
        }
        items(pending.boxes.size) { index ->
            val box = pending.boxes[index]
            val time = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT)
                .format(box.marker.openedAt.atZone(ZoneId.systemDefault()))
            val statusText = stringResource(
                when (box.status) {
                    PendingStatus.WAITING -> R.string.pending_status_waiting
                    PendingStatus.CHECKING -> R.string.pending_status_checking
                    PendingStatus.ACCEPT_ON_TV -> R.string.pending_status_accept
                    PendingStatus.CLOSED -> R.string.pending_status_closed
                    PendingStatus.STILL_OPEN -> R.string.pending_status_still_open
                },
            )
            ClairboxCard {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.m), verticalAlignment = Alignment.CenterVertically) {
                    StatusGlyph(
                        status = when (box.status) {
                            PendingStatus.WAITING -> RowStatus.WAITING
                            PendingStatus.CHECKING -> RowStatus.RUNNING
                            PendingStatus.ACCEPT_ON_TV -> RowStatus.NEEDS_YOU
                            PendingStatus.CLOSED -> RowStatus.APPLIED
                            PendingStatus.STILL_OPEN -> RowStatus.FAILED
                        },
                        description = statusText,
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                        Text(box.name ?: box.marker.host, style = MaterialTheme.typography.titleMedium)
                        Text(
                            stringResource(R.string.pending_box_detail, box.marker.host, time),
                            style = MaterialTheme.typography.bodyMedium,
                            color = ClairboxTheme.colors.mutedText,
                        )
                        Text(statusText, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
        if (pending.boxes.any { it.status == PendingStatus.STILL_OPEN }) {
            item {
                Notice(NoticeTone.WARNING, stringResource(R.string.close_still_open_title), stringResource(R.string.close_still_open_body))
            }
        }
        item { Spacer(Modifier.height(Spacing.s)) }
    }
}
