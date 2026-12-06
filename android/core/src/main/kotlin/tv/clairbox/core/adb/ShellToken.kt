package tv.clairbox.core.adb

/**
 * One word of a command sent to `adb shell`. The box runs it through its own shell, so only a strict character set
 * is accepted: no spaces, quotes, redirections, separators or substitutions. Commands are lists of tokens; a shell
 * string is never built from user text.
 */
@JvmInline
public value class ShellToken private constructor(public val value: String) {
    override fun toString(): String = value

    public companion object {
        private val SAFE = Regex("^[A-Za-z0-9._:/@=+,%?-]{1,256}$")

        public fun isSafe(value: String?): Boolean = value != null && SAFE.matches(value)

        public fun of(value: String): ShellToken {
            require(isSafe(value)) { "Unsafe shell token: '$value'." }
            return ShellToken(value)
        }
    }
}

/** Builds a command from words, each one checked. */
public fun shell(vararg words: String): List<ShellToken> = words.map(ShellToken::of)

/** The command line sent to the box: tokens joined by single spaces (they cannot contain any). */
public fun List<ShellToken>.toCommandLine(): String = joinToString(" ") { it.value }
