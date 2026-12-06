package tv.clairbox.android.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import tv.clairbox.android.ui.theme.ClairboxTheme
import tv.clairbox.android.ui.theme.Spacing

/** The one main action of a screen: full width, 56 dp high. Shows a small spinner instead of acting when [busy]. */
@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, busy: Boolean = false) {
    Button(
        onClick = onClick,
        enabled = enabled && !busy,
        shape = MaterialTheme.shapes.large,
        contentPadding = PaddingValues(horizontal = Spacing.xxl, vertical = Spacing.m),
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = Spacing.buttonHeight),
    ) {
        if (busy) {
            CircularProgressIndicator(
                strokeWidth = 2.5.dp,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(Spacing.m))
        }
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

/** A second, quieter action: outlined, full width. */
@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        contentPadding = PaddingValues(horizontal = Spacing.xxl, vertical = Spacing.m),
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = Spacing.buttonHeight),
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

/** A text-only action, at least 48 dp high. */
@Composable
fun QuietButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    TextButton(onClick = onClick, enabled = enabled, modifier = modifier.heightIn(min = Spacing.touchTarget)) {
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

/** A card: surface colour, hairline border, 16 dp corners, 20 dp padding. */
@Composable
fun ClairboxCard(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.surfaceContainer,
    borderColor: Color = ClairboxTheme.colors.border,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        color = color,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(Spacing.xl),
            verticalArrangement = Arrangement.spacedBy(Spacing.m),
            content = content,
        )
    }
}

/** Kinds of notice, each with its colours. */
enum class NoticeTone { INFO, SUCCESS, WARNING, DANGER }

/** A soft coloured panel with a title and a text, for warnings, errors and good news. */
@Composable
fun Notice(tone: NoticeTone, title: String?, body: String?, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit = {}) {
    val colors = ClairboxTheme.colors
    val (background, accent) = when (tone) {
        NoticeTone.INFO -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.primary
        NoticeTone.SUCCESS -> colors.successContainer to colors.success
        NoticeTone.WARNING -> colors.warningContainer to colors.warning
        NoticeTone.DANGER -> colors.dangerContainer to colors.danger
    }
    Surface(
        color = background,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(Spacing.l), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
            if (title != null) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            }
            if (body != null) {
                Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
            }
            content()
        }
    }
}

/**
 * A choice among several (radio): the whole card is the touch target, the chosen one is tinted and framed in the
 * accent colour. A [note] explains why a choice is not available.
 */
@Composable
fun RadioCard(
    title: String,
    selected: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
    description: String? = null,
    note: String? = null,
    enabled: Boolean = true,
) {
    ChoiceSurface(selected = selected, enabled = enabled, modifier = modifier) { inner ->
        Row(
            modifier = inner
                .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onSelect)
                .padding(start = Spacing.s, end = Spacing.l, top = Spacing.m, bottom = Spacing.m),
            verticalAlignment = Alignment.Top,
        ) {
            RadioButton(selected = selected, onClick = null, enabled = enabled, modifier = Modifier.padding(Spacing.s))
            ChoiceTexts(title, description, note, enabled, Modifier.weight(1f).padding(top = Spacing.s))
        }
    }
}

/** A choice that can be added or not (checkbox), same look as [RadioCard]. */
@Composable
fun CheckCard(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    description: String? = null,
    note: String? = null,
    enabled: Boolean = true,
) {
    ChoiceSurface(selected = checked, enabled = enabled, modifier = modifier) { inner ->
        Row(
            modifier = inner
                .toggleable(value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = onCheckedChange)
                .padding(start = Spacing.s, end = Spacing.l, top = Spacing.m, bottom = Spacing.m),
            verticalAlignment = Alignment.Top,
        ) {
            Checkbox(checked = checked, onCheckedChange = null, enabled = enabled, modifier = Modifier.padding(Spacing.s))
            ChoiceTexts(title, description, note, enabled, Modifier.weight(1f).padding(top = Spacing.s))
        }
    }
}

/** An on/off option with a switch, the whole row being the touch target. */
@Composable
fun SwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    description: String? = null,
    enabled: Boolean = true,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = Spacing.touchTarget)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(vertical = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (description != null) {
                Text(description, style = MaterialTheme.typography.bodyMedium, color = ClairboxTheme.colors.mutedText)
            }
        }
        Spacer(Modifier.width(Spacing.l))
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
private fun ChoiceSurface(
    selected: Boolean,
    enabled: Boolean,
    modifier: Modifier,
    content: @Composable (Modifier) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        color = if (selected) scheme.primaryContainer else scheme.surfaceContainer,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) scheme.primary else ClairboxTheme.colors.border),
        modifier = modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else DISABLED_ALPHA),
    ) {
        Box { content(Modifier.fillMaxWidth()) }
    }
}

@Composable
private fun ChoiceTexts(title: String, description: String?, note: String?, enabled: Boolean, modifier: Modifier) {
    Column(modifier = modifier.padding(start = Spacing.xs), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (description != null) {
            Text(description, style = MaterialTheme.typography.bodyMedium, color = ClairboxTheme.colors.mutedText)
        }
        if (note != null) {
            Text(
                note,
                style = MaterialTheme.typography.bodySmall,
                color = if (enabled) ClairboxTheme.colors.warning else ClairboxTheme.colors.mutedText,
            )
        }
    }
}

/** A numbered list item: a round badge with the number, then the text. */
@Composable
fun NumberedStep(number: Int, text: String, modifier: Modifier = Modifier) {
    Row(modifier = modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.m)) {
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.primary,
            shape = MaterialTheme.shapes.extraLarge,
            modifier = Modifier.size(32.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(number.toString(), style = MaterialTheme.typography.labelLarge)
            }
        }
        Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f).padding(top = 3.dp))
    }
}

private const val DISABLED_ALPHA = 0.6f
