package tv.clairbox.android

import tv.clairbox.android.connect.ConnectAction
import tv.clairbox.android.scan.BoxAddress

/**
 * What the user can do on the screens. [ClairboxViewModel] is the only real implementation; the screens depend on this
 * interface so that they can also be drawn with a fixed [UiState] and no view model (the store screenshots).
 */
interface ClairboxActions {
    // Welcome and boxes left open
    fun acceptWelcome()

    fun closePendingBoxes()

    fun leavePending()

    // Prepare and find
    fun chooseKind(kind: DeviceKind)

    fun boxIsReady()

    fun startScan()

    fun cancelScan()

    fun updateManualAddress(text: String)

    fun connectManual()

    fun connectTo(address: BoxAddress)

    // Connect and pair
    fun onConnectAction(action: ConnectAction)

    fun cancelConnect()

    fun openPairing()

    fun updatePairingAddress(text: String)

    fun updatePairingCode(text: String)

    fun updateConnectionAddress(text: String)

    fun pairAndConnect()

    fun cancelPairing()

    // Choices and review
    fun setLighten(on: Boolean)

    fun chooseHome(recipeId: String?)

    fun chooseDns(recipeId: String?)

    fun updateCustomDns(text: String)

    fun toggleApp(recipeId: String)

    fun review()

    // Apply and undo
    fun startSetup()

    fun confirmStoreInstall()

    fun skipStoreInstall()

    fun undoAfterStop()

    fun undoEverything()

    // Close access
    fun goToClose()

    fun setTurnOffDebugging(on: Boolean)

    fun closeAccess()

    fun checkAgain()

    fun finishSession()

    // History, About, leaving
    fun openHistory()

    fun undoBox(entry: HistoryEntry)

    fun openAbout()

    fun requestLeave()

    fun dismissLeave()

    fun back()
}
