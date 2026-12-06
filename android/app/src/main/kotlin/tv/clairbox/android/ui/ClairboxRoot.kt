package tv.clairbox.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import tv.clairbox.android.ClairboxViewModel
import tv.clairbox.android.R
import tv.clairbox.android.Screen
import tv.clairbox.android.UiState
import tv.clairbox.android.ui.screens.AboutScreen
import tv.clairbox.android.ui.screens.ApplyScreen
import tv.clairbox.android.ui.screens.BoxScreen
import tv.clairbox.android.ui.screens.CloseScreen
import tv.clairbox.android.ui.screens.ConnectScreen
import tv.clairbox.android.ui.screens.FindScreen
import tv.clairbox.android.ui.screens.HistoryScreen
import tv.clairbox.android.ui.screens.PairScreen
import tv.clairbox.android.ui.screens.PendingScreen
import tv.clairbox.android.ui.screens.PrepareScreen
import tv.clairbox.android.ui.screens.ReviewScreen
import tv.clairbox.android.ui.screens.UndoScreen
import tv.clairbox.android.ui.screens.WelcomeScreen

/**
 * The app: one screen at a time, chosen by [UiState.screen]. Screens slide a little and fade, forwards or backwards
 * along the flow; nothing waits for an animation. Back goes to the previous step, or asks before leaving a connected
 * box (access is then closed).
 */
@Composable
fun ClairboxRoot(model: ClairboxViewModel) {
    val state by model.state.collectAsState()

    BackHandler(enabled = model.handlesBack(state)) { model.back() }

    AnimatedContent(
        targetState = state.screen,
        transitionSpec = {
            val forward = targetState.ordinal >= initialState.ordinal
            val direction = if (forward) 1 else -1
            (fadeIn(tween(DURATION_IN, delayMillis = DELAY_IN)) + slideInHorizontally(tween(DURATION_SLIDE)) { it * direction / SLIDE_FRACTION })
                .togetherWith(fadeOut(tween(DURATION_OUT)) + slideOutHorizontally(tween(DURATION_SLIDE)) { -it * direction / SLIDE_FRACTION })
        },
        label = "screen",
    ) { screen ->
        ScreenContent(screen, state, model)
    }

    if (state.leaveDialog) {
        AlertDialog(
            onDismissRequest = model::dismissLeave,
            title = { Text(stringResource(R.string.leave_title)) },
            text = { Text(stringResource(R.string.leave_body)) },
            confirmButton = {
                TextButton(onClick = model::closeAccess) { Text(stringResource(R.string.leave_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = model::dismissLeave) { Text(stringResource(R.string.leave_stay)) }
            },
        )
    }
}

@Composable
private fun ScreenContent(screen: Screen, state: UiState, model: ClairboxViewModel) {
    when (screen) {
        Screen.LOADING -> Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
            Box(contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        }
        Screen.WELCOME -> WelcomeScreen(onAccept = model::acceptWelcome)
        Screen.PENDING -> PendingScreen(state, model)
        Screen.PREPARE -> PrepareScreen(state, model)
        Screen.FIND -> FindScreen(state, model)
        Screen.PAIR -> PairScreen(state, model)
        Screen.CONNECT -> ConnectScreen(state, model)
        Screen.BOX -> BoxScreen(state, model)
        Screen.REVIEW -> ReviewScreen(state, model)
        Screen.APPLY -> ApplyScreen(state, model)
        Screen.UNDO -> UndoScreen(state, model)
        Screen.CLOSE -> CloseScreen(state, model)
        Screen.HISTORY -> HistoryScreen(state, model)
        Screen.ABOUT -> AboutScreen(state, model)
    }
}

private const val DURATION_IN = 220
private const val DELAY_IN = 60
private const val DURATION_OUT = 140
private const val DURATION_SLIDE = 280
private const val SLIDE_FRACTION = 10
