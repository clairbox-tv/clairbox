package tv.clairbox.android.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import tv.clairbox.android.BuildConfig
import tv.clairbox.android.ClairboxViewModel
import tv.clairbox.android.HistoryEntry
import tv.clairbox.android.R
import tv.clairbox.android.UiState
import tv.clairbox.android.ui.catalogLanguage
import tv.clairbox.android.ui.components.CenteredMessage
import tv.clairbox.android.ui.components.ClairboxCard
import tv.clairbox.android.ui.components.ClairboxPage
import tv.clairbox.android.ui.components.SecondaryButton
import tv.clairbox.android.ui.components.StepHeader
import tv.clairbox.android.ui.components.TvGlyph
import tv.clairbox.android.ui.reasonRes
import tv.clairbox.android.ui.theme.ClairboxTheme
import tv.clairbox.android.ui.theme.Spacing
import tv.clairbox.core.catalog.CatalogEdition
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Boxes set up with this phone, each with "Undo everything". */
@Composable
fun HistoryScreen(state: UiState, model: ClairboxViewModel) {
    val history = state.history
    ClairboxPage(onBack = model::back) {
        item {
            StepHeader(step = null, title = stringResource(R.string.history_title), subtitle = stringResource(R.string.history_subtitle))
        }
        when {
            history.loading -> item {
                Column(Modifier.fillMaxWidth().padding(Spacing.xxxl), horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                }
            }
            history.entries.isEmpty() -> item {
                CenteredMessage(
                    stringResource(R.string.history_empty_title),
                    stringResource(R.string.history_empty_body),
                    modifier = Modifier.padding(top = Spacing.xxl),
                )
            }
            else -> items(history.entries.size, key = { history.entries[it].deviceId }) { index ->
                HistoryCard(history.entries[index], onUndo = { model.undoBox(history.entries[index]) })
            }
        }
    }
}

@Composable
private fun HistoryCard(entry: HistoryEntry, onUndo: () -> Unit) {
    val date = entry.lastChange?.let {
        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).format(it.atZone(ZoneId.systemDefault()))
    }
    ClairboxCard {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.l), verticalAlignment = Alignment.CenterVertically) {
            TvGlyph()
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(entry.box?.name ?: stringResource(R.string.history_unknown_box), style = MaterialTheme.typography.titleMedium)
                entry.box?.let { box ->
                    Text(box.host, style = MaterialTheme.typography.bodySmall, color = ClairboxTheme.colors.mutedText)
                }
            }
        }
        Text(
            text = if (entry.activeChanges == 0) {
                stringResource(R.string.history_nothing_active)
            } else {
                pluralStringResource(R.plurals.history_active, entry.activeChanges, entry.activeChanges)
            },
            style = MaterialTheme.typography.bodyLarge,
        )
        if (date != null) {
            Text(
                stringResource(R.string.history_last_change, date),
                style = MaterialTheme.typography.bodyMedium,
                color = ClairboxTheme.colors.mutedText,
            )
        }
        if (entry.activeChanges > 0) {
            SecondaryButton(stringResource(R.string.undo_everything), onClick = onUndo)
        }
    }
}

/** Edition, versions, licence and privacy. */
@Composable
fun AboutScreen(state: UiState, model: ClairboxViewModel) {
    val uriHandler = LocalUriHandler.current
    // The policy exists in English and French; every other language opens the English one.
    val privacyPolicyUrl = if (catalogLanguage() == "fr") PRIVACY_POLICY_URL_FR else PRIVACY_POLICY_URL
    ClairboxPage(onBack = model::back) {
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = Spacing.l),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Spacing.m),
            ) {
                Image(painterResource(R.drawable.clairbox_mark), contentDescription = null, modifier = Modifier.size(72.dp))
                CenteredMessage(stringResource(R.string.app_name), stringResource(R.string.welcome_promise))
            }
        }
        item {
            ClairboxCard {
                AboutLine(
                    stringResource(R.string.about_edition),
                    stringResource(if (state.edition == CatalogEdition.PLAY) R.string.about_edition_play else R.string.about_edition_full),
                )
                HorizontalDivider(color = ClairboxTheme.colors.border)
                AboutLine(stringResource(R.string.about_version), BuildConfig.VERSION_NAME)
                HorizontalDivider(color = ClairboxTheme.colors.border)
                AboutLine(
                    stringResource(R.string.about_catalog),
                    if (state.catalogRefused) {
                        stringResource(R.string.about_catalog_refused, stringResource(state.catalogError.reasonRes()))
                    } else {
                        stringResource(R.string.about_catalog_signed, state.catalogVersion ?: 0)
                    },
                )
                HorizontalDivider(color = ClairboxTheme.colors.border)
                AboutLine(stringResource(R.string.about_licence), stringResource(R.string.about_licence_value))
            }
        }
        item {
            ClairboxCard {
                Text(stringResource(R.string.about_privacy_title), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.about_privacy), style = MaterialTheme.typography.bodyMedium, color = ClairboxTheme.colors.mutedText)
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                SecondaryButton(stringResource(R.string.about_privacy_policy), onClick = { openLink(uriHandler::openUri, privacyPolicyUrl) })
                SecondaryButton(stringResource(R.string.about_source), onClick = { openLink(uriHandler::openUri, SOURCE_URL) })
                SecondaryButton(stringResource(R.string.about_notices), onClick = { openLink(uriHandler::openUri, NOTICES_URL) })
            }
        }
    }
}

@Composable
private fun AboutLine(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = ClairboxTheme.colors.mutedText)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}

/** Opens a page in the user's browser; nothing happens when the phone has no browser. */
private fun openLink(open: (String) -> Unit, url: String) {
    try {
        open(url)
    } catch (_: RuntimeException) {
        // No app can open links on this phone (ActivityNotFoundException, or IllegalArgumentException from Compose).
    }
}

private const val SOURCE_URL = "https://github.com/clairbox-tv/clairbox"
private const val PRIVACY_POLICY_URL = "https://github.com/clairbox-tv/clairbox/blob/main/docs/PRIVACY.md"
private const val PRIVACY_POLICY_URL_FR = "https://github.com/clairbox-tv/clairbox/blob/main/docs/PRIVACY.fr.md"
private const val NOTICES_URL = "https://github.com/clairbox-tv/clairbox/blob/main/THIRD_PARTY_NOTICES.md"
