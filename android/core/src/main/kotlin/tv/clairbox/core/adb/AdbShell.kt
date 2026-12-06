package tv.clairbox.core.adb

/** Output of one shell command on the box. `exitCode` is null when the box's adbd does not report it. */
public data class ShellResult(val exitCode: Int?, val output: String, val timedOut: Boolean = false) {
    val succeeded: Boolean get() = !timedOut && (exitCode == null || exitCode == 0)
}

/**
 * An open ADB session with one box. Everything Clairbox sends goes through [shell], as validated tokens.
 * Implementations: the real protocol client ([tv.clairbox.core.adb.protocol]) and the fake box used in tests.
 */
public interface AdbShell : AutoCloseable {
    /** Runs one command and waits for its output. */
    public suspend fun shell(command: List<ShellToken>): ShellResult

    /** Closes the session. Never throws. */
    override fun close()
}
