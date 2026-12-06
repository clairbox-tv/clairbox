package tv.clairbox.core.adb

/**
 * An [AdbShell] that can also ask the box's adbd to stop listening on the network. Only the session closer
 * ([tv.clairbox.core.security.AdbAccessCloser]) needs it.
 */
public interface AdbSession : AdbShell {
    /**
     * Opens adbd's `usb:` service (what `adb usb` does): adbd forgets its TCP port and restarts in USB mode, which
     * drops this connection. Best effort: returns what the box answered (usually `restarting in USB mode`), or an
     * empty result when the connection dropped before an answer came.
     */
    public suspend fun switchToUsb(): ShellResult
}
