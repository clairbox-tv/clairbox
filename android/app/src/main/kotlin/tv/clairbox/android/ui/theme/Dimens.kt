package tv.clairbox.android.ui.theme

import androidx.compose.ui.unit.dp

/** Spacing on the desktop's 4 dp grid, and the few fixed sizes of the app. */
object Spacing {
    val xs = 4.dp
    val s = 8.dp
    val m = 12.dp
    val l = 16.dp
    val xl = 20.dp
    val xxl = 24.dp
    val xxxl = 32.dp

    /** Side margin of every page. */
    val page = 24.dp

    /** Content never gets wider than this: centred on tablets and in landscape. */
    val contentMaxWidth = 560.dp

    /** Minimum touch target. */
    val touchTarget = 48.dp

    /** Height of the main buttons. */
    val buttonHeight = 56.dp
}
