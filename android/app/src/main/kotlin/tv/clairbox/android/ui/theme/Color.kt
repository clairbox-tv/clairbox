package tv.clairbox.android.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * The Clairbox colour tokens. Dark values are the desktop app's (src/Clairbox.Desktop/App.axaml); light values are
 * derived from them with the same roles and WCAG AA contrast (text 16:1, muted text over 6:1, accent text 5:1 on white).
 */
internal object ClairboxPalette {
    object Dark {
        val background = Color(0xFF111317)
        val surface = Color(0xFF1B1E24)
        val surfaceRaised = Color(0xFF262A32)
        val selectedSurface = Color(0xFF15314A)
        val border = Color(0xFF323844)
        val hoverBorder = Color(0xFF5A6270)
        val text = Color(0xFFF2F4F7)
        val mutedText = Color(0xFFA3AAB5)
        val accent = Color(0xFF4FB3FF)
        val onAccent = Color(0xFF111317)
        val success = Color(0xFF3DD68C)
        val successContainer = Color(0xFF123526)
        val danger = Color(0xFFFF6B6B)
        val dangerContainer = Color(0xFF3B1A1D)
        val warning = Color(0xFFFFC15E)
        val warningContainer = Color(0xFF3A2C12)
    }

    object Light {
        val background = Color(0xFFF5F7FA)
        val surface = Color(0xFFFFFFFF)
        val surfaceRaised = Color(0xFFECEFF3)
        val selectedSurface = Color(0xFFDDEEFF)
        val border = Color(0xFFD8DDE4)
        val hoverBorder = Color(0xFFAEB6C1)
        val text = Color(0xFF111317)
        val mutedText = Color(0xFF545C68)
        val accent = Color(0xFF0B6BBF)
        val onAccent = Color(0xFFFFFFFF)
        val success = Color(0xFF16794B)
        val successContainer = Color(0xFFE2F5EA)
        val danger = Color(0xFFC22F2F)
        val dangerContainer = Color(0xFFFCE8E8)
        val warning = Color(0xFF8A5700)
        val warningContainer = Color(0xFFFFF2D6)
    }

    /** The brand blue of the logo, the same in both themes (illustrations only, never text). */
    val brand = Color(0xFF4FB3FF)

    /** The green spark of the logo. */
    val spark = Color(0xFF3DD68C)

    /** The dark screen of the logo's TV. */
    val screen = Color(0xFF111317)
}
