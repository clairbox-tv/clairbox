package tv.clairbox.android

import tv.clairbox.android.connect.ConnectProblem
import tv.clairbox.android.connect.PairProblem
import tv.clairbox.android.data.KnownBox
import tv.clairbox.android.scan.AddressError
import tv.clairbox.android.scan.BoxAddress
import tv.clairbox.android.setup.BoxOptions
import tv.clairbox.android.setup.GroupedPlan
import tv.clairbox.android.setup.PlanItem
import tv.clairbox.core.catalog.Catalog
import tv.clairbox.core.catalog.CatalogEdition
import tv.clairbox.core.catalog.CatalogError
import tv.clairbox.core.devices.DeviceProfile
import tv.clairbox.core.recipes.RollbackReport
import tv.clairbox.core.recipes.StepFailure
import tv.clairbox.core.security.CloseReport
import tv.clairbox.core.security.PendingClose
import tv.clairbox.core.setup.PrivateDnsHostError
import tv.clairbox.core.setup.SetupPlan
import java.time.Instant

/** The screens, in the order of the setup flow (the order gives the direction of the transition). */
enum class Screen {
    LOADING,
    WELCOME,
    PENDING,
    HISTORY,
    ABOUT,
    PREPARE,
    FIND,
    PAIR,
    CONNECT,
    BOX,
    REVIEW,
    APPLY,
    UNDO,
    CLOSE,
    ;

    /** Number of this screen in the setup flow, from 1 to [FLOW_STEPS], or null outside the flow. */
    val flowStep: Int?
        get() = when (this) {
            PREPARE -> 1
            FIND -> 2
            PAIR, CONNECT -> 3
            BOX, REVIEW -> 4
            APPLY, UNDO -> 5
            CLOSE -> 6
            else -> null
        }

    companion object {
        const val FLOW_STEPS = 6
    }
}

/** The device families the guide explains. */
enum class DeviceKind { GOOGLE_TV, ANDROID_TV, FIRE_TV }

/** Why the user connects to a box. */
sealed interface Purpose {
    /** Set the box up. */
    data object Setup : Purpose

    /** Put back every change made to the box [deviceId] (from History). */
    data class Undo(val deviceId: String, val name: String?) : Purpose
}

enum class ScanStatus { IDLE, SCANNING, DONE, NO_NETWORK }

/** A box that answered on the ADB port; [name] is known when this phone connected to it before. */
data class FoundBox(val address: BoxAddress, val name: String?)

data class ScanState(
    val status: ScanStatus = ScanStatus.IDLE,
    val done: Int = 0,
    val total: Int = 0,
    val found: List<FoundBox> = emptyList(),
    /** The network scanned, such as `192.168.1.0/24`. */
    val network: String? = null,
) {
    val progress: Float get() = if (total == 0) 0f else done.toFloat() / total
}

sealed interface ConnectState {
    data object Idle : ConnectState

    data object Connecting : ConnectState

    /** The TV shows "Allow USB debugging?": [secondsLeft] of [totalSeconds] remain to accept it. */
    data class WaitingForApproval(val secondsLeft: Int, val totalSeconds: Int) : ConnectState

    /** Connected: reading the box's details. */
    data object Reading : ConnectState

    data class Failed(val problem: ConnectProblem) : ConnectState

    /** Connected, but it is not the box chosen in History. */
    data object WrongBox : ConnectState
}

/** The "Pair with a code" form fields that were refused. */
enum class PairField { PAIRING_ADDRESS, CODE, CONNECTION_ADDRESS }

/**
 * Pairing with a code (Android 11+ wireless debugging): what the user typed from the TV, the fields refused, and the
 * last failure. [working] while the phone pairs.
 */
data class PairState(
    /** "IP address & Port" of the "Pair device with pairing code" window. */
    val pairingAddress: String = "",
    val code: String = "",
    /** "IP address & Port" of the Wireless debugging screen, used to connect once paired. */
    val connectionAddress: String = "",
    val invalid: Set<PairField> = emptySet(),
    val working: Boolean = false,
    val problem: PairProblem? = null,
)

/** The connected box. */
data class BoxInfo(val address: BoxAddress, val profile: DeviceProfile, val deviceId: String)

/** What the user picked on the box screen. Everything is off by default except the tested list, when one exists. */
data class Choices(
    val lighten: Boolean = false,
    val homeRecipeId: String? = null,
    val dnsRecipeId: String? = null,
    val customDnsHost: String = "",
    val appRecipeIds: Set<String> = emptySet(),
)

enum class RowStatus { WAITING, RUNNING, APPLIED, SKIPPED, FAILED, NEEDS_YOU, UNDONE }

/**
 * One line of the progress screen. [applied], [skipped] and [finished] count its steps; [failure] is the reason of the
 * last skipped or failed step. [installed] and [passed] are set after a store pause.
 */
data class RunRow(
    val item: PlanItem,
    val steps: Int,
    val status: RowStatus = RowStatus.WAITING,
    val applied: Int = 0,
    val skipped: Int = 0,
    val finished: Int = 0,
    val failure: StepFailure = StepFailure.NONE,
    val installed: Boolean = false,
    val passed: Boolean = false,
)

enum class ApplyPhase { RUNNING, WAITING_FOR_STORE, FINISHED, STOPPED, UNDOING, UNDONE }

data class ApplyState(
    val rows: List<RunRow>,
    val phase: ApplyPhase = ApplyPhase.RUNNING,
    /** The app whose store page is open on the TV. */
    val storeAppName: String? = null,
    /** "It's installed" was pressed but the app is not on the box yet. */
    val storeNotInstalledYet: Boolean = false,
    /** The failure that stopped the run. */
    val stopFailure: StepFailure? = null,
    val rollback: RollbackReport? = null,
) {
    val isBusy: Boolean get() = phase == ApplyPhase.RUNNING || phase == ApplyPhase.UNDOING

    /** Some lines could not run on this box (not in its store, protected...). */
    val partly: Boolean get() = rows.any { it.status == RowStatus.SKIPPED && it.failure != StepFailure.NONE }
}

enum class UndoPhase { READY, UNDOING, DONE }

data class UndoState(val activeChanges: Int, val phase: UndoPhase = UndoPhase.READY, val report: RollbackReport? = null)

enum class ClosePhase { READY, CLOSING, DONE }

data class CloseState(
    /** Recommended: debugging off, so the box is closed even after a restart. */
    val turnOffDebugging: Boolean = true,
    val phase: ClosePhase = ClosePhase.READY,
    val report: CloseReport? = null,
)

enum class PendingStatus { WAITING, CHECKING, ACCEPT_ON_TV, CLOSED, STILL_OPEN }

data class PendingBox(val marker: PendingClose, val name: String?, val status: PendingStatus = PendingStatus.WAITING)

data class PendingState(val boxes: List<PendingBox>, val working: Boolean = false, val finished: Boolean = false)

data class HistoryEntry(
    val deviceId: String,
    val box: KnownBox?,
    val activeChanges: Int,
    val lastChange: Instant?,
)

data class HistoryState(val loading: Boolean = true, val entries: List<HistoryEntry> = emptyList())

/** Everything the screens show. One immutable value, replaced at each change. */
data class UiState(
    val screen: Screen = Screen.LOADING,
    val edition: CatalogEdition = CatalogEdition.PLAY,
    val catalog: Catalog? = null,
    val catalogVersion: Int? = null,
    /** Set when the catalog was refused; [catalogError] is the reason, null when it could not be read. */
    val catalogRefused: Boolean = false,
    val catalogError: CatalogError? = null,
    val kind: DeviceKind? = null,
    val purpose: Purpose = Purpose.Setup,
    val scan: ScanState = ScanState(),
    val manualAddress: String = "",
    val manualError: AddressError? = null,
    val pair: PairState = PairState(),
    val target: BoxAddress? = null,
    val connect: ConnectState = ConnectState.Idle,
    val box: BoxInfo? = null,
    val options: BoxOptions? = null,
    val choices: Choices = Choices(),
    /** Why the typed custom DNS is refused; null when it is valid or not chosen. */
    val customDnsError: PrivateDnsHostError? = null,
    val plan: SetupPlan? = null,
    val grouped: GroupedPlan = GroupedPlan.EMPTY,
    val apply: ApplyState? = null,
    val undo: UndoState? = null,
    val close: CloseState = CloseState(),
    val history: HistoryState = HistoryState(),
    val pending: PendingState? = null,
    /** "Leave and close access?" is shown. */
    val leaveDialog: Boolean = false,
    /** Where About returns to. */
    val aboutReturn: Screen = Screen.PREPARE,
) {
    /** The choices can be reviewed: a custom DNS, when chosen, has a valid host name. */
    val canReview: Boolean get() = customDnsError == null
}
