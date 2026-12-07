package tv.clairbox.android.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import tv.clairbox.android.ClairboxViewModel
import tv.clairbox.android.ConnectState
import tv.clairbox.android.R
import tv.clairbox.android.Screen
import tv.clairbox.android.UiState
import tv.clairbox.android.connect.ConnectProblem
import tv.clairbox.android.ui.bodyRes
import tv.clairbox.android.ui.components.ClairboxCard
import tv.clairbox.android.ui.components.ClairboxPage
import tv.clairbox.android.ui.components.Notice
import tv.clairbox.android.ui.components.NoticeTone
import tv.clairbox.android.ui.components.NumberedStep
import tv.clairbox.android.ui.components.PrimaryButton
import tv.clairbox.android.ui.components.SecondaryButton
import tv.clairbox.android.ui.components.StepHeader
import tv.clairbox.android.ui.components.drawSpark
import tv.clairbox.android.ui.labelRes
import tv.clairbox.android.ui.theme.ClairboxPalette
import tv.clairbox.android.ui.theme.ClairboxTheme
import tv.clairbox.android.ui.theme.Spacing
import tv.clairbox.android.ui.titleRes

/** Step 3: connect, and accept the phone on the TV the first time. */
@Composable
fun ConnectScreen(state: UiState, model: ClairboxViewModel) {
    val connect = state.connect
    val target = state.target?.label.orEmpty()
    ClairboxPage(
        onBack = model::back,
        bottomBar = {
            when (connect) {
                is ConnectState.Failed -> ProblemActions(connect.problem, model)
                ConnectState.WrongBox -> PrimaryButton(stringResource(R.string.close_action), onClick = model::closeAccess)
                ConnectState.Connecting, is ConnectState.WaitingForApproval ->
                    SecondaryButton(stringResource(R.string.action_cancel), onClick = model::cancelConnect)
                ConnectState.Idle, ConnectState.Reading -> Unit
            }
        },
    ) {
        item {
            StepHeader(
                step = Screen.CONNECT.flowStep,
                title = stringResource(R.string.connect_title),
                subtitle = stringResource(R.string.connect_target, target),
            )
        }
        item {
            AnimatedContent(
                targetState = connect,
                contentKey = { it::class },
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "connect",
            ) { current ->
                when (current) {
                    ConnectState.Idle, ConnectState.Connecting -> Waiting(stringResource(R.string.connect_connecting))
                    is ConnectState.WaitingForApproval -> ApprovalPanel(current)
                    ConnectState.Reading -> Waiting(stringResource(R.string.connect_reading))
                    is ConnectState.Failed -> Notice(
                        NoticeTone.DANGER,
                        stringResource(current.problem.titleRes()),
                        stringResource(current.problem.bodyRes()),
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                    )
                    ConnectState.WrongBox -> Notice(
                        NoticeTone.WARNING,
                        stringResource(R.string.connect_wrong_box_title),
                        stringResource(R.string.connect_wrong_box_body),
                    )
                }
            }
        }
    }
}

@Composable
private fun Waiting(text: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = Spacing.xxxl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.l),
    ) {
        CircularProgressIndicator(modifier = Modifier.size(48.dp))
        Text(
            text,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}

/** The big "Accept on your TV" panel, with a drawing of the TV prompt and the time left. */
@Composable
private fun ApprovalPanel(waiting: ConnectState.WaitingForApproval) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.l)) {
        Notice(NoticeTone.INFO, title = null, body = null) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Spacing.m),
            ) {
                TvPromptDrawing(Modifier.size(width = 200.dp, height = 120.dp))
                Text(
                    stringResource(R.string.connect_accept_title),
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                )
                Countdown(waiting.secondsLeft, waiting.totalSeconds)
            }
        }
        ClairboxCard {
            NumberedStep(1, stringResource(R.string.connect_accept_step1))
            NumberedStep(2, stringResource(R.string.connect_accept_step2))
            NumberedStep(3, stringResource(R.string.connect_accept_step3))
        }
    }
}

@Composable
private fun Countdown(secondsLeft: Int, totalSeconds: Int) {
    val description = pluralStringResource(R.plurals.connect_seconds_left, secondsLeft, secondsLeft)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(64.dp)
            .semantics { contentDescription = description },
    ) {
        CircularProgressIndicator(
            progress = { if (totalSeconds == 0) 0f else secondsLeft.toFloat() / totalSeconds },
            strokeWidth = 4.dp,
            trackColor = ClairboxTheme.colors.border,
            modifier = Modifier.size(64.dp),
        )
        Text(secondsLeft.toString(), style = MaterialTheme.typography.titleLarge)
    }
}

/** A TV showing a small dialog with a ticked box and an OK button (decorative). */
@Composable
private fun TvPromptDrawing(modifier: Modifier) {
    val accent = MaterialTheme.colorScheme.primary
    val frame = if (ClairboxTheme.colors.isDark) MaterialTheme.colorScheme.surfaceContainerHigh else ClairboxPalette.screen
    // Mirrored in right-to-left languages, like the real dialog on the TV.
    val mirror = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
    Canvas(modifier = modifier.scale(scaleX = mirror, scaleY = 1f)) {
        val w = size.width
        val h = size.height
        drawRoundRect(frame, cornerRadius = CornerRadius(h * 0.08f))
        val inset = h * 0.06f
        drawRoundRect(ClairboxPalette.screen, Offset(inset, inset), Size(w - 2 * inset, h - 2 * inset), CornerRadius(h * 0.05f))
        // The dialog.
        val dialogLeft = w * 0.2f
        val dialogTop = h * 0.2f
        val dialogWidth = w * 0.6f
        val dialogHeight = h * 0.6f
        drawRoundRect(
            Color.White,
            Offset(dialogLeft, dialogTop),
            Size(dialogWidth, dialogHeight),
            CornerRadius(h * 0.04f),
        )
        val line = Color(0xFFB5BDC8)
        drawRoundRect(line, Offset(dialogLeft + w * 0.04f, dialogTop + h * 0.08f), Size(dialogWidth * 0.75f, h * 0.05f), CornerRadius(h * 0.025f))
        // The ticked "Always allow" box.
        val boxSize = h * 0.1f
        val boxLeft = dialogLeft + w * 0.04f
        val boxTop = dialogTop + h * 0.22f
        drawRoundRect(accent, Offset(boxLeft, boxTop), Size(boxSize, boxSize), CornerRadius(boxSize * 0.2f))
        drawRoundRect(line, Offset(boxLeft + boxSize * 1.5f, boxTop + boxSize * 0.3f), Size(dialogWidth * 0.5f, h * 0.045f), CornerRadius(h * 0.02f))
        // The OK button.
        drawRoundRect(
            accent,
            Offset(dialogLeft + dialogWidth * 0.6f, dialogTop + dialogHeight * 0.68f),
            Size(dialogWidth * 0.32f, dialogHeight * 0.2f),
            CornerRadius(h * 0.03f),
        )
        drawRoundRect(
            accent,
            Offset(dialogLeft + dialogWidth * 0.6f - h * 0.02f, dialogTop + dialogHeight * 0.68f - h * 0.02f),
            Size(dialogWidth * 0.32f + h * 0.04f, dialogHeight * 0.2f + h * 0.04f),
            CornerRadius(h * 0.04f),
            style = Stroke(width = h * 0.015f),
        )
        drawSpark(Offset(w * 0.88f, h * 0.2f), h * 0.07f, ClairboxPalette.spark)
    }
}

@Composable
private fun ProblemActions(problem: ConnectProblem, model: ClairboxViewModel) {
    problem.actions.forEachIndexed { index, action ->
        if (index == 0) {
            PrimaryButton(stringResource(action.labelRes()), onClick = { model.onConnectAction(action) })
        } else {
            SecondaryButton(stringResource(action.labelRes()), onClick = { model.onConnectAction(action) })
        }
    }
}
