package tv.clairbox.android.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import tv.clairbox.android.ClairboxViewModel
import tv.clairbox.android.R
import tv.clairbox.android.Screen
import tv.clairbox.android.UiState
import tv.clairbox.android.setup.BoxOptions
import tv.clairbox.android.setup.PlanItem
import tv.clairbox.android.setup.RecipeOption
import tv.clairbox.android.ui.components.CheckCard
import tv.clairbox.android.ui.components.ClairboxCard
import tv.clairbox.android.ui.components.ClairboxPage
import tv.clairbox.android.ui.components.Notice
import tv.clairbox.android.ui.components.NoticeTone
import tv.clairbox.android.ui.components.PrimaryButton
import tv.clairbox.android.ui.components.RadioCard
import tv.clairbox.android.ui.components.SecondaryButton
import tv.clairbox.android.ui.components.SectionTitle
import tv.clairbox.android.ui.components.StepHeader
import tv.clairbox.android.ui.components.SwitchRow
import tv.clairbox.android.ui.components.TvGlyph
import tv.clairbox.android.ui.messageRes
import tv.clairbox.android.ui.noteRes
import tv.clairbox.android.ui.reasonRes
import tv.clairbox.android.ui.summary
import tv.clairbox.android.ui.text
import tv.clairbox.android.ui.textRes
import tv.clairbox.android.ui.theme.ClairboxTheme
import tv.clairbox.android.ui.theme.Spacing
import tv.clairbox.core.catalog.CatalogEdition
import tv.clairbox.core.setup.CustomPrivateDns
import tv.clairbox.core.setup.PlanWarning

/** Step 4: what Clairbox read from the box, and what the user wants it to do. Nothing is sent yet. */
@Composable
fun BoxScreen(state: UiState, model: ClairboxViewModel) {
    val box = state.box ?: return
    val options = state.options
    ClairboxPage(
        onBack = model::back,
        bottomBar = {
            if (options == null) {
                PrimaryButton(stringResource(R.string.close_action), onClick = model::goToClose)
            } else {
                PrimaryButton(stringResource(R.string.box_review), onClick = model::review, enabled = state.canReview)
                if (!state.canReview) {
                    Text(
                        stringResource(R.string.dns_custom_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = ClairboxTheme.colors.mutedText,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
    ) {
        item {
            StepHeader(
                step = Screen.BOX.flowStep,
                title = stringResource(R.string.box_title),
                subtitle = stringResource(R.string.box_subtitle),
            )
        }
        item {
            ClairboxCard {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.l), verticalAlignment = Alignment.CenterVertically) {
                    TvGlyph(size = 48.dp)
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            box.profile.displayName.ifBlank { box.address.host },
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Text(box.profile.summary(), style = MaterialTheme.typography.bodyMedium, color = ClairboxTheme.colors.mutedText)
                        Text(box.address.label, style = MaterialTheme.typography.bodySmall, color = ClairboxTheme.colors.mutedText)
                    }
                }
            }
        }
        if (box.profile.suspicions.isNotEmpty()) {
            item {
                val lines = box.profile.suspicions.map { stringResource(it.textRes()) }
                Notice(NoticeTone.WARNING, stringResource(R.string.suspicion_title), lines.joinToString("\n") { "• $it" })
            }
        }
        if (options == null) {
            item {
                Notice(
                    NoticeTone.DANGER,
                    stringResource(R.string.catalog_refused_title),
                    stringResource(R.string.catalog_refused_body, stringResource(state.catalogError.reasonRes())),
                )
            }
            return@ClairboxPage
        }

        item { LightenSection(options, state.choices.lighten, model) }

        if (options.homes.isNotEmpty()) {
            item {
                SectionTitle(stringResource(R.string.home_title), supporting = stringResource(R.string.home_supporting))
            }
            item {
                RadioCard(
                    title = stringResource(R.string.home_keep),
                    description = stringResource(R.string.home_keep_description),
                    selected = state.choices.homeRecipeId == null,
                    onSelect = { model.chooseHome(null) },
                )
            }
            items(options.homes.size, key = { "home-" + options.homes[it].recipeId }) { index ->
                val home = options.homes[index]
                RadioCard(
                    title = home.app?.name ?: home.title.text(),
                    description = home.app?.let { stringResource(R.string.home_option_description, it.publisher) },
                    note = home.availability.noteRes()?.let { stringResource(it) },
                    selected = state.choices.homeRecipeId == home.recipeId,
                    enabled = home.isAvailable,
                    onSelect = { model.chooseHome(home.recipeId) },
                )
            }
        }

        item { DnsSection(state, options, model) }

        if (options.apps.isNotEmpty()) {
            item {
                SectionTitle(stringResource(R.string.apps_title), supporting = stringResource(R.string.apps_supporting))
            }
            items(options.apps.size, key = { "app-" + options.apps[it].recipeId }) { index ->
                val app = options.apps[index]
                CheckCard(
                    title = app.app?.name ?: app.title.text(),
                    description = app.description.text(),
                    note = app.availability.noteRes()?.let { stringResource(it) },
                    checked = app.recipeId in state.choices.appRecipeIds,
                    enabled = app.isAvailable,
                    onCheckedChange = { model.toggleApp(app.recipeId) },
                )
            }
        }
    }
}

@Composable
private fun LightenSection(options: BoxOptions, lighten: Boolean, model: ClairboxViewModel) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.l)) {
        SectionTitle(stringResource(R.string.lighten_title), supporting = stringResource(R.string.lighten_supporting))
        if (!options.hasModelList) {
            Notice(NoticeTone.INFO, title = null, body = stringResource(R.string.lighten_no_list))
        } else {
            ClairboxCard {
                SwitchRow(
                    title = pluralStringResource(R.plurals.lighten_switch, options.modelPackages.size, options.modelPackages.size),
                    description = stringResource(R.string.lighten_source),
                    checked = lighten,
                    onCheckedChange = model::setLighten,
                )
                PackageList(options.modelPackages, expanded, onToggle = { expanded = !expanded })
            }
        }
    }
}

/** "Show the list": the package names, for those who want to see exactly what is turned off. */
@Composable
private fun PackageList(packages: List<String>, expanded: Boolean, onToggle: () -> Unit) {
    TextButton(onClick = onToggle) {
        Text(stringResource(if (expanded) R.string.list_hide else R.string.list_show))
        Icon(
            if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
            contentDescription = null,
            modifier = Modifier.padding(start = Spacing.xs),
        )
    }
    AnimatedVisibility(
        visible = expanded,
        enter = fadeIn() + expandVertically(expandFrom = Alignment.Top),
        exit = fadeOut() + shrinkVertically(shrinkTowards = Alignment.Top),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            HorizontalDivider(color = ClairboxTheme.colors.border)
            packages.forEach { name ->
                Text(
                    name,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = ClairboxTheme.colors.mutedText,
                )
            }
        }
    }
}

@Composable
private fun DnsSection(state: UiState, options: BoxOptions, model: ClairboxViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.l)) {
        SectionTitle(stringResource(R.string.dns_title), supporting = stringResource(R.string.dns_supporting))
        if (!options.privateDnsSupported) {
            Notice(NoticeTone.INFO, title = null, body = stringResource(R.string.dns_not_on_box))
        } else {
            DnsChoices(state, options, model)
        }
    }
}

@Composable
private fun DnsChoices(state: UiState, options: BoxOptions, model: ClairboxViewModel) {
    val choices = state.choices
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.l)) {
        RadioCard(
            title = stringResource(R.string.dns_off),
            description = stringResource(R.string.dns_off_description),
            selected = choices.dnsRecipeId == null,
            onSelect = { model.chooseDns(null) },
        )
        options.dns.forEach { dns ->
            RadioCard(
                title = dns.title.text(),
                description = dnsDescription(state.edition, dns),
                note = dns.availability.noteRes()?.let { stringResource(it) },
                selected = choices.dnsRecipeId == dns.recipeId,
                enabled = dns.isAvailable,
                onSelect = { model.chooseDns(dns.recipeId) },
            )
        }
        RadioCard(
            title = stringResource(R.string.dns_custom),
            description = stringResource(R.string.dns_custom_description),
            selected = choices.dnsRecipeId == CustomPrivateDns.RECIPE_ID,
            onSelect = { model.chooseDns(CustomPrivateDns.RECIPE_ID) },
        )
        AnimatedVisibility(
            visible = choices.dnsRecipeId == CustomPrivateDns.RECIPE_ID,
            enter = fadeIn() + expandVertically(expandFrom = Alignment.Top),
            exit = fadeOut() + shrinkVertically(shrinkTowards = Alignment.Top),
        ) {
            val error = state.customDnsError
            // An empty field is not shown as an error: the button below simply waits for a host name.
            val shownError = error?.takeIf { choices.customDnsHost.isNotBlank() }
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                OutlinedTextField(
                    value = choices.customDnsHost,
                    onValueChange = model::updateCustomDns,
                    label = { Text(stringResource(R.string.dns_custom_label)) },
                    placeholder = { Text(stringResource(R.string.dns_custom_placeholder)) },
                    singleLine = true,
                    isError = shownError != null,
                    supportingText = if (shownError != null) {
                        { Text(stringResource(shownError.messageRes())) }
                    } else {
                        null
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done, autoCorrectEnabled = false),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    stringResource(R.string.dns_custom_trust),
                    style = MaterialTheme.typography.bodySmall,
                    color = ClairboxTheme.colors.mutedText,
                )
            }
        }
        if (options.privateDnsMayBeReset) {
            Notice(NoticeTone.INFO, title = null, body = stringResource(R.string.dns_fire_tv_note))
        }
    }
}

/** The Play edition uses its own wording for catalog resolvers (privacy and protection); the full one the catalog's. */
@Composable
private fun dnsDescription(edition: CatalogEdition, dns: RecipeOption): String =
    if (edition == CatalogEdition.PLAY) stringResource(R.string.dns_catalog_description) else dns.description.text()

/** Step 4, second part: the exact list of what will be done, before anything is sent. */
@Composable
fun ReviewScreen(state: UiState, model: ClairboxViewModel) {
    val plan = state.plan ?: return
    ClairboxPage(
        onBack = model::back,
        bottomBar = {
            if (plan.isEmpty) {
                PrimaryButton(stringResource(R.string.close_action), onClick = model::goToClose)
                SecondaryButton(stringResource(R.string.review_change), onClick = model::back)
            } else {
                PrimaryButton(stringResource(R.string.review_start), onClick = model::startSetup)
                SecondaryButton(stringResource(R.string.review_change), onClick = model::back)
            }
        },
    ) {
        item {
            StepHeader(
                step = Screen.REVIEW.flowStep,
                title = stringResource(R.string.review_title),
                subtitle = stringResource(R.string.review_subtitle),
            )
        }
        if (plan.isEmpty) {
            item { Notice(NoticeTone.INFO, stringResource(R.string.review_empty_title), stringResource(R.string.review_empty_body)) }
            return@ClairboxPage
        }
        item {
            ClairboxCard {
                state.grouped.items.forEachIndexed { index, item ->
                    if (index > 0) HorizontalDivider(color = ClairboxTheme.colors.border)
                    ReviewLine(item, state)
                }
            }
        }
        plan.warnings.forEach { warning ->
            item {
                Notice(
                    NoticeTone.WARNING,
                    title = null,
                    body = stringResource(
                        when (warning) {
                            PlanWarning.LOW_STORAGE -> R.string.warning_low_storage
                            PlanWarning.STEPS_LEFT_OUT -> R.string.warning_left_out
                            PlanWarning.NO_MODEL_LIST -> R.string.warning_no_model_list
                        },
                    ),
                )
            }
        }
    }
}

@Composable
private fun ReviewLine(item: PlanItem, state: UiState) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.m), verticalAlignment = Alignment.Top) {
            Box(modifier = Modifier.padding(top = 9.dp)) {
                Surface(color = MaterialTheme.colorScheme.primary, shape = CircleShape, modifier = Modifier.size(8.dp)) {}
            }
            Text(planItemText(item, state.catalog), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        }
        if (item is PlanItem.TurnOff) {
            Column(modifier = Modifier.padding(start = Spacing.l)) {
                PackageList(item.packages, expanded, onToggle = { expanded = !expanded })
            }
        }
    }
}
