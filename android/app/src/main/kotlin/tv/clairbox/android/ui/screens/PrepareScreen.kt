package tv.clairbox.android.ui.screens

import androidx.annotation.ArrayRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import tv.clairbox.android.ClairboxViewModel
import tv.clairbox.android.DeviceKind
import tv.clairbox.android.R
import tv.clairbox.android.Screen
import tv.clairbox.android.UiState
import tv.clairbox.android.ui.components.ClairboxCard
import tv.clairbox.android.ui.components.ClairboxPage
import tv.clairbox.android.ui.components.Notice
import tv.clairbox.android.ui.components.NoticeTone
import tv.clairbox.android.ui.components.NumberedStep
import tv.clairbox.android.ui.components.PrimaryButton
import tv.clairbox.android.ui.components.QuietButton
import tv.clairbox.android.ui.components.RadioCard
import tv.clairbox.android.ui.components.SectionTitle
import tv.clairbox.android.ui.components.StepHeader
import tv.clairbox.android.ui.components.TvAndPhoneIllustration
import tv.clairbox.android.ui.reasonRes
import tv.clairbox.android.ui.theme.ClairboxTheme
import tv.clairbox.android.ui.theme.Spacing

private data class Guide(
    val kind: DeviceKind,
    @StringRes val name: Int,
    @StringRes val examples: Int,
    @ArrayRes val steps: Int,
    @StringRes val note: Int,
)

private val GUIDES = listOf(
    Guide(DeviceKind.GOOGLE_TV, R.string.family_google_tv, R.string.guide_google_tv_examples, R.array.guide_google_tv, R.string.guide_google_tv_note),
    Guide(DeviceKind.ANDROID_TV, R.string.family_android_tv, R.string.guide_android_tv_examples, R.array.guide_android_tv, R.string.guide_android_tv_note),
    Guide(DeviceKind.FIRE_TV, R.string.family_fire_tv, R.string.guide_fire_tv_examples, R.array.guide_fire_tv, R.string.guide_fire_tv_note),
)

/** Step 1: turn debugging on, once. The user picks the device, then follows the exact path in the TV menus. */
@Composable
fun PrepareScreen(state: UiState, model: ClairboxViewModel) {
    val guide = GUIDES.firstOrNull { it.kind == state.kind }
    ClairboxPage(
        onBack = null,
        actions = {
            QuietButton(stringResource(R.string.history_title), onClick = model::openHistory)
            IconButton(onClick = model::openAbout) {
                Icon(Icons.Filled.Info, contentDescription = stringResource(R.string.about_title))
            }
        },
        bottomBar = {
            PrimaryButton(stringResource(R.string.prepare_ready), onClick = model::boxIsReady, enabled = guide != null)
            if (guide == null) {
                Text(
                    stringResource(R.string.prepare_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = ClairboxTheme.colors.mutedText,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
    ) {
        item {
            StepHeader(
                step = Screen.PREPARE.flowStep,
                title = stringResource(R.string.prepare_title),
                subtitle = stringResource(R.string.prepare_subtitle),
            )
        }
        if (state.catalogRefused) {
            item {
                Notice(
                    NoticeTone.DANGER,
                    stringResource(R.string.catalog_refused_title),
                    stringResource(R.string.catalog_refused_body, stringResource(state.catalogError.reasonRes())),
                )
            }
        }
        item {
            ClairboxCard {
                TvAndPhoneIllustration(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(ILLUSTRATION_RATIO)
                        .padding(vertical = Spacing.s),
                )
                Text(
                    stringResource(R.string.prepare_same_wifi),
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        item { SectionTitle(stringResource(R.string.prepare_which_device)) }
        items(GUIDES.size) { index ->
            val option = GUIDES[index]
            RadioCard(
                title = stringResource(option.name),
                description = stringResource(option.examples),
                selected = option.kind == state.kind,
                onSelect = { model.chooseKind(option.kind) },
            )
        }
        item {
            AnimatedVisibility(
                visible = guide != null,
                enter = fadeIn() + expandVertically(expandFrom = Alignment.Top),
                exit = fadeOut() + shrinkVertically(shrinkTowards = Alignment.Top),
            ) {
                if (guide != null) GuideSteps(guide)
            }
        }
    }
}

@Composable
private fun GuideSteps(guide: Guide) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.l)) {
        SectionTitle(stringResource(R.string.prepare_steps_title, stringResource(guide.name)))
        ClairboxCard {
            val steps = stringArrayResource(guide.steps)
            steps.forEachIndexed { index, text -> NumberedStep(index + 1, text) }
        }
        Notice(NoticeTone.INFO, title = null, body = stringResource(guide.note))
    }
}

private const val ILLUSTRATION_RATIO = 1.9f
