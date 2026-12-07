package tv.clairbox.android

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tv.clairbox.android.connect.AdbBoxConnector
import tv.clairbox.android.connect.ConnectAction
import tv.clairbox.android.connect.ConnectProblem
import tv.clairbox.android.connect.PairProblem
import tv.clairbox.android.data.CatalogLoad
import tv.clairbox.android.data.KnownBox
import tv.clairbox.android.scan.AddressParseResult
import tv.clairbox.android.scan.AddressParser
import tv.clairbox.android.scan.BoxAddress
import tv.clairbox.android.scan.BoxScanner
import tv.clairbox.android.scan.Ipv4
import tv.clairbox.android.scan.ScanUpdate
import tv.clairbox.android.setup.BoxOptions
import tv.clairbox.android.setup.GroupedPlan
import tv.clairbox.android.setup.PlanItem
import tv.clairbox.android.setup.PlanItems
import tv.clairbox.core.adb.AdbSession
import tv.clairbox.core.adb.pairing.WirelessDebuggingHints
import tv.clairbox.core.devices.DeviceProfiler
import tv.clairbox.core.recipes.DeviceIdentity
import tv.clairbox.core.recipes.RecipeEngine
import tv.clairbox.core.recipes.RollbackReport
import tv.clairbox.core.recipes.StepEvent
import tv.clairbox.core.recipes.StepFailure
import tv.clairbox.core.recipes.StepOutcome
import tv.clairbox.core.security.AdbAccessCloser
import tv.clairbox.core.security.CloseOutcome
import tv.clairbox.core.security.CloseReport
import tv.clairbox.core.security.PendingClose
import tv.clairbox.core.setup.CustomPrivateDns
import tv.clairbox.core.setup.PrivateDnsHost
import tv.clairbox.core.setup.PrivateDnsHostError
import tv.clairbox.core.setup.PrivateDnsHostResult
import tv.clairbox.core.setup.RunState
import tv.clairbox.core.setup.SetupChoices
import tv.clairbox.core.setup.SetupPlanner
import tv.clairbox.core.setup.SetupRun
import java.time.Instant

/**
 * Drives the whole app: one [UiState], changed only here. Holds the open ADB session and makes sure network access to
 * the box is closed at the end, including when the user leaves mid-way ([onCleared]) or the app is killed (a
 * [PendingClose] marker is written as soon as a session opens, and offered at the next launch).
 */
class ClairboxViewModel(private val deps: AppDependencies) : ViewModel(), ClairboxActions {
    private val _state = MutableStateFlow(UiState(edition = deps.edition))
    val state: StateFlow<UiState> = _state.asStateFlow()

    private val closer = AdbAccessCloser(deps.probe, deps.pendingCloses)

    /** One probe only: used at launch to see at once whether a box left open is still open. */
    private val quickCheck = AdbAccessCloser(deps.probe, deps.pendingCloses, attempts = 1)

    private var session: AdbSession? = null
    private var engine: RecipeEngine? = null
    private var setupRun: SetupRun? = null
    private var waitingRow: Int = -1

    private var scanJob: Job? = null
    private var connectJob: Job? = null
    private var pairJob: Job? = null
    private var countdownJob: Job? = null
    private var workJob: Job? = null

    init {
        viewModelScope.launch { start() }
    }

    private suspend fun start() {
        val load = deps.catalogSource.load()
        val markers = deps.pendingCloses.all()
        val known = deps.settings.knownBoxes()
        _state.update { state ->
            val withCatalog = when (load) {
                is CatalogLoad.Loaded -> state.copy(catalog = load.catalog, catalogVersion = load.version)
                is CatalogLoad.Refused -> state.copy(catalogRefused = true, catalogError = load.error)
            }
            val pending = if (markers.isEmpty()) {
                null
            } else {
                PendingState(markers.map { marker -> PendingBox(marker, known.values.firstOrNull { it.host == marker.host }?.name) })
            }
            withCatalog.copy(
                pending = pending,
                screen = when {
                    !deps.settings.welcomeAccepted -> Screen.WELCOME
                    pending != null -> Screen.PENDING
                    else -> Screen.PREPARE
                },
            )
        }
    }

    // region Welcome and boxes left open

    override fun acceptWelcome() {
        deps.settings.welcomeAccepted = true
        _state.update { it.copy(screen = if (it.pending != null) Screen.PENDING else Screen.PREPARE) }
    }

    /** Checks each box left open last time and closes the ones still open. */
    override fun closePendingBoxes() {
        val pending = _state.value.pending ?: return
        if (pending.working) return
        _state.update { it.copy(pending = pending.copy(working = true)) }
        workJob = viewModelScope.launch {
            for (index in pending.boxes.indices) {
                val marker = pending.boxes[index].marker
                setPendingStatus(index, PendingStatus.CHECKING)
                val status = closeLeftOpen(marker) { setPendingStatus(index, PendingStatus.ACCEPT_ON_TV) }
                setPendingStatus(index, status)
            }
            _state.update { state -> state.copy(pending = state.pending?.copy(working = false, finished = true)) }
        }
    }

    private suspend fun closeLeftOpen(marker: PendingClose, onApprovalNeeded: () -> Unit): PendingStatus {
        if (quickCheck.verify(marker.host, marker.sessionPort).outcome == CloseOutcome.CLOSED) return PendingStatus.CLOSED
        return try {
            val connected = deps.connector.connect(BoxAddress(marker.host, marker.sessionPort), onApprovalNeeded)
            val report = closeOnAppScope(connected.session, marker.host, marker.sessionPort, marker.sdkLevel, true).await()
            if (report.outcome == CloseOutcome.CLOSED) PendingStatus.CLOSED else PendingStatus.STILL_OPEN
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Debugging is off or the box is away: what matters is whether the port answers.
            if (closer.verify(marker.host, marker.sessionPort).outcome == CloseOutcome.CLOSED) {
                PendingStatus.CLOSED
            } else {
                PendingStatus.STILL_OPEN
            }
        }
    }

    private fun setPendingStatus(index: Int, status: PendingStatus) {
        _state.update { state ->
            val pending = state.pending ?: return@update state
            state.copy(
                pending = pending.copy(
                    boxes = pending.boxes.mapIndexed { i, box -> if (i == index) box.copy(status = status) else box },
                ),
            )
        }
    }

    /** Leaves the boxes left open for later (they are offered again at the next launch) or after checking them. */
    override fun leavePending() {
        workJob?.cancel()
        _state.update { it.copy(pending = null, screen = Screen.PREPARE) }
    }

    // endregion

    // region Prepare and find

    override fun chooseKind(kind: DeviceKind) {
        _state.update { it.copy(kind = kind) }
    }

    /** "My box is ready": go and look for it. */
    override fun boxIsReady() {
        _state.update { it.copy(screen = Screen.FIND, purpose = Purpose.Setup, manualError = null) }
        startScan()
    }

    override fun startScan() {
        scanJob?.cancel()
        val local = deps.network.current()
        if (local == null) {
            _state.update { it.copy(scan = ScanState(status = ScanStatus.NO_NETWORK)) }
            return
        }
        val hosts = Ipv4.scanRange(local.address, local.prefixLength)
        val known = deps.settings.knownBoxes().values
        _state.update {
            it.copy(scan = ScanState(status = ScanStatus.SCANNING, total = hosts.size, network = Ipv4.scannedNetwork(local.address, local.prefixLength)))
        }
        scanJob = viewModelScope.launch {
            BoxScanner(deps.probe).scan(hosts).collect { update ->
                _state.update { state ->
                    val scan = state.scan
                    when (update) {
                        is ScanUpdate.Progress -> state.copy(scan = scan.copy(done = update.done, total = update.total))
                        is ScanUpdate.Found -> {
                            val name = known.firstOrNull { it.host == update.address.host && it.port == update.address.port }?.name
                            val found = (scan.found + FoundBox(update.address, name))
                                .sortedBy { Ipv4.parse(it.address.host)?.toLong()?.and(0xffffffffL) ?: 0L }
                            state.copy(scan = scan.copy(found = found))
                        }
                    }
                }
            }
            _state.update { it.copy(scan = it.scan.copy(status = ScanStatus.DONE)) }
        }
    }

    override fun cancelScan() {
        scanJob?.cancel()
        _state.update { it.copy(scan = it.scan.copy(status = ScanStatus.DONE)) }
    }

    override fun updateManualAddress(text: String) {
        _state.update { it.copy(manualAddress = text.take(MAX_ADDRESS_LENGTH), manualError = null) }
    }

    override fun connectManual() {
        when (val parsed = AddressParser.parse(_state.value.manualAddress)) {
            is AddressParseResult.Valid -> connectTo(parsed.address)
            is AddressParseResult.Invalid -> _state.update { it.copy(manualError = parsed.error) }
        }
    }

    // endregion

    // region Connect

    override fun connectTo(address: BoxAddress) {
        scanJob?.cancel()
        if (_state.value.scan.status == ScanStatus.SCANNING) {
            _state.update { it.copy(scan = it.scan.copy(status = ScanStatus.DONE)) }
        }
        connectJob?.cancel()
        _state.update { it.copy(target = address, screen = Screen.CONNECT, connect = ConnectState.Connecting) }
        connectJob = viewModelScope.launch { connect(address) }
    }

    private suspend fun connect(address: BoxAddress) {
        val connected = try {
            deps.connector.connect(address) { startCountdown() }
        } catch (e: CancellationException) {
            countdownJob?.cancel()
            throw e
        } catch (e: Exception) {
            countdownJob?.cancel()
            _state.update { it.copy(connect = ConnectState.Failed(ConnectProblem.from(e))) }
            return
        }
        countdownJob?.cancel()
        val opened = connected.session
        session = opened
        _state.update { it.copy(connect = ConnectState.Reading) }

        try {
            deps.pendingCloses.put(PendingClose(address.host, address.port, 0, null, Instant.now()))
            val profile = DeviceProfiler(opened).read(address.serial, adbWasAlreadyOpen = false)
            val deviceId = DeviceIdentity.resolve(opened, address.serial)
            deps.pendingCloses.put(PendingClose(address.host, address.port, profile.sdkLevel, deviceId, Instant.now()))
            deps.settings.rememberBox(KnownBox(deviceId, profile.displayName.ifBlank { address.host }, address.host, address.port))
            val box = BoxInfo(address, profile, deviceId)
            engine = RecipeEngine(opened, deps.journal, deps.apkInstaller)
            when (val purpose = _state.value.purpose) {
                Purpose.Setup -> openBoxScreen(box)
                is Purpose.Undo -> {
                    if (purpose.deviceId != deviceId) {
                        _state.update { it.copy(box = box, connect = ConnectState.WrongBox) }
                    } else {
                        val active = engine?.activeChanges(deviceId)?.size ?: 0
                        _state.update { it.copy(box = box, undo = UndoState(active), screen = Screen.UNDO) }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The box dropped the connection while it was read: keep the marker, the user can try again.
            session = null
            engine = null
            opened.close()
            _state.update { it.copy(connect = ConnectState.Failed(ConnectProblem.from(e))) }
        }
    }

    private fun startCountdown() {
        countdownJob?.cancel()
        val total = AdbBoxConnector.APPROVAL_SECONDS
        countdownJob = viewModelScope.launch {
            for (left in total downTo 0) {
                _state.update { state ->
                    if (state.connect is ConnectState.Connecting || state.connect is ConnectState.WaitingForApproval) {
                        state.copy(connect = ConnectState.WaitingForApproval(left, total))
                    } else {
                        state
                    }
                }
                if (left > 0) delay(ONE_SECOND_MS)
            }
        }
    }

    override fun onConnectAction(action: ConnectAction) {
        when (action) {
            ConnectAction.RETRY -> _state.value.target?.let(::connectTo)
            ConnectAction.OPEN_GUIDE -> {
                connectJob?.cancel()
                _state.update { it.copy(screen = Screen.PREPARE, connect = ConnectState.Idle, purpose = Purpose.Setup) }
            }
            ConnectAction.CHANGE_ADDRESS -> {
                connectJob?.cancel()
                _state.update { it.copy(screen = Screen.FIND, connect = ConnectState.Idle) }
            }
            ConnectAction.PAIR_WITH_CODE -> {
                connectJob?.cancel()
                openPairing()
            }
        }
    }

    override fun cancelConnect() {
        connectJob?.cancel()
        countdownJob?.cancel()
        _state.update { it.copy(screen = Screen.FIND, connect = ConnectState.Idle) }
    }

    // endregion

    // region Pair (Android 11+ wireless debugging)

    /**
     * Shows "Pair with a code". After a box refused the phone over TLS, its address is kept: the host fills both
     * fields, and its port is the connection port (the pairing port is another one, shown in the pairing window).
     */
    override fun openPairing() {
        scanJob?.cancel()
        _state.update { state ->
            val target = state.target
            val hostPrefix = target?.let { "${it.host}:" }.orEmpty()
            val connection = when {
                target == null -> ""
                target.port != BoxAddress.DEFAULT_PORT -> target.serial
                else -> hostPrefix
            }
            val scan = if (state.scan.status == ScanStatus.SCANNING) state.scan.copy(status = ScanStatus.DONE) else state.scan
            state.copy(
                screen = Screen.PAIR,
                scan = scan,
                connect = ConnectState.Idle,
                pair = PairState(pairingAddress = hostPrefix, connectionAddress = connection),
            )
        }
    }

    override fun updatePairingAddress(text: String) = updatePair(PairField.PAIRING_ADDRESS) { it.copy(pairingAddress = text.take(MAX_ADDRESS_LENGTH)) }

    override fun updatePairingCode(text: String) = updatePair(PairField.CODE) { it.copy(code = text.take(MAX_CODE_LENGTH)) }

    override fun updateConnectionAddress(text: String) =
        updatePair(PairField.CONNECTION_ADDRESS) { it.copy(connectionAddress = text.take(MAX_ADDRESS_LENGTH)) }

    private fun updatePair(field: PairField, change: (PairState) -> PairState) {
        _state.update { state ->
            if (state.pair.working) return@update state
            val pair = change(state.pair)
            state.copy(pair = pair.copy(invalid = pair.invalid - field, problem = null))
        }
    }

    /** Pairs with the code, then connects to the connection address (no prompt on the TV: the phone is paired). */
    override fun pairAndConnect() {
        val pair = _state.value.pair
        if (pair.working) return
        val pairing = WirelessDebuggingHints.parseAddress(pair.pairingAddress)
        val code = WirelessDebuggingHints.parseCode(pair.code)
        val connection = WirelessDebuggingHints.parseAddress(pair.connectionAddress)
        val invalid = buildSet {
            if (pairing == null) add(PairField.PAIRING_ADDRESS)
            if (code == null) add(PairField.CODE)
            if (connection == null) add(PairField.CONNECTION_ADDRESS)
        }
        if (pairing == null || code == null || connection == null) {
            _state.update { it.copy(pair = it.pair.copy(invalid = invalid, problem = null)) }
            return
        }
        _state.update { it.copy(pair = it.pair.copy(invalid = emptySet(), working = true, problem = null)) }
        pairJob?.cancel()
        pairJob = viewModelScope.launch {
            try {
                deps.pairer.pair(BoxAddress(pairing.host, pairing.port), code)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(pair = it.pair.copy(working = false, problem = PairProblem.from(e))) }
                return@launch
            }
            _state.update { it.copy(pair = it.pair.copy(working = false, code = "")) }
            connectTo(BoxAddress(connection.host, connection.port))
        }
    }

    /** Leaves "Pair with a code" for the search screen; a pairing under way is abandoned. */
    override fun cancelPairing() {
        pairJob?.cancel()
        _state.update { it.copy(screen = Screen.FIND, pair = it.pair.copy(working = false, problem = null)) }
    }

    // endregion

    // region Choices and plan

    private fun openBoxScreen(box: BoxInfo) {
        val catalog = _state.value.catalog
        val options = catalog?.let { BoxOptions.build(it, box.profile, apkInstallsAvailable = deps.apkInstaller != null) }
        _state.update {
            it.copy(
                box = box,
                options = options,
                choices = Choices(lighten = options?.hasModelList == true),
                customDnsError = null,
                screen = Screen.BOX,
            )
        }
    }

    override fun setLighten(on: Boolean) = updateChoices { it.copy(lighten = on) }

    override fun chooseHome(recipeId: String?) = updateChoices { it.copy(homeRecipeId = recipeId) }

    override fun chooseDns(recipeId: String?) = updateChoices { it.copy(dnsRecipeId = recipeId) }

    override fun updateCustomDns(text: String) = updateChoices { it.copy(customDnsHost = text.take(PrivateDnsHost.MAX_LENGTH + 8)) }

    override fun toggleApp(recipeId: String) = updateChoices { choices ->
        val ids = choices.appRecipeIds
        choices.copy(appRecipeIds = if (recipeId in ids) ids - recipeId else ids + recipeId)
    }

    private fun updateChoices(change: (Choices) -> Choices) {
        _state.update { state ->
            val choices = change(state.choices)
            state.copy(choices = choices, customDnsError = customDnsError(choices))
        }
    }

    /** Shown only once the user typed something: an empty field is not an error yet, but blocks the review. */
    private fun customDnsError(choices: Choices): PrivateDnsHostError? {
        if (choices.dnsRecipeId != CustomPrivateDns.RECIPE_ID) return null
        return (PrivateDnsHost.parse(choices.customDnsHost) as? PrivateDnsHostResult.Invalid)?.error
    }

    /** Builds the plan and shows it. Nothing is sent to the box. */
    override fun review() {
        val state = _state.value
        val catalog = state.catalog ?: return
        val box = state.box ?: return
        if (!state.canReview) return
        val choices = state.choices
        val plan = SetupPlanner.plan(
            catalog,
            box.profile,
            SetupChoices(
                recipes = choices.appRecipeIds.toList(),
                modelList = choices.lighten && state.options?.hasModelList == true,
                homeRecipe = choices.homeRecipeId,
                dnsRecipe = choices.dnsRecipeId,
                customDnsHost = choices.customDnsHost,
            ),
        )
        _state.update { it.copy(plan = plan, grouped = PlanItems.group(plan), screen = Screen.REVIEW) }
    }

    // endregion

    // region Apply

    override fun startSetup() {
        val state = _state.value
        val plan = state.plan ?: return
        val box = state.box ?: return
        val catalog = state.catalog ?: return
        val engine = engine ?: return
        if (plan.isEmpty) return
        setupRun = SetupRun(engine, box.profile, box.deviceId, catalog, plan)
        val grouped = state.grouped
        val rows = grouped.items.mapIndexed { line, item -> RunRow(item, grouped.stepsPerLine[line]) }
        waitingRow = -1
        _state.update { it.copy(apply = ApplyState(rows), screen = Screen.APPLY) }
        workJob = viewModelScope.launch { continueRun() }
    }

    private suspend fun continueRun() {
        val run = setupRun ?: return
        updateApply { it.copy(phase = ApplyPhase.RUNNING, storeAppName = null, storeNotInstalledYet = false) }
        val outcome = try {
            run.run(::onStepEvent)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The connection dropped: what was done is journaled, the user can undo it from History.
            updateApply { it.copy(phase = ApplyPhase.STOPPED, stopFailure = StepFailure.REFUSED) }
            return
        }
        when (outcome) {
            RunState.Finished -> updateApply { it.copy(phase = ApplyPhase.FINISHED) }
            is RunState.WaitingForStore -> updateApply {
                it.copy(phase = ApplyPhase.WAITING_FOR_STORE, storeAppName = outcome.app?.name)
            }
            is RunState.Stopped -> updateApply {
                it.copy(phase = ApplyPhase.STOPPED, stopFailure = outcome.failed.result.failure)
            }
        }
    }

    private fun onStepEvent(event: StepEvent) {
        val grouped = _state.value.grouped
        when (event) {
            is StepEvent.Started -> updateRow(lineOf(grouped, event.index)) { row ->
                if (row.status == RowStatus.WAITING) row.copy(status = RowStatus.RUNNING) else row
            }
            is StepEvent.Finished -> {
                val line = lineOf(grouped, event.index)
                if (event.result.outcome == StepOutcome.WAITING_FOR_USER) waitingRow = line
                updateRow(line) { row -> finishStep(row, event.result.outcome, event.result.failure) }
            }
            is StepEvent.RecipeUndone -> updateApply { apply ->
                apply.copy(
                    rows = apply.rows.map { row ->
                        val item = row.item
                        val ofRecipe = (item is PlanItem.PrivateDns && item.recipeId == event.recipeId) ||
                            (item is PlanItem.CheckInternet && item.recipeId == event.recipeId)
                        if (ofRecipe) row.copy(status = RowStatus.UNDONE) else row
                    },
                )
            }
        }
    }

    private fun lineOf(grouped: GroupedPlan, stepIndex: Int): Int = grouped.lineOfStep.getOrElse(stepIndex) { -1 }

    override fun confirmStoreInstall() {
        val run = setupRun ?: return
        if (_state.value.apply?.phase != ApplyPhase.WAITING_FOR_STORE) return
        workJob = viewModelScope.launch {
            val installed = try {
                run.confirmStoreInstall()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            if (!installed) {
                updateApply { it.copy(storeNotInstalledYet = true) }
                return@launch
            }
            updateRow(waitingRow) { it.copy(status = RowStatus.APPLIED, installed = true) }
            waitingRow = -1
            continueRun()
        }
    }

    override fun skipStoreInstall() {
        val run = setupRun ?: return
        if (_state.value.apply?.phase != ApplyPhase.WAITING_FOR_STORE) return
        run.skipStoreInstall()
        updateRow(waitingRow) { it.copy(status = RowStatus.SKIPPED, passed = true) }
        waitingRow = -1
        workJob = viewModelScope.launch { continueRun() }
    }

    /** After a stop: put back everything Clairbox changed on this box. */
    override fun undoAfterStop() {
        val engine = engine ?: return
        val box = _state.value.box ?: return
        updateApply { it.copy(phase = ApplyPhase.UNDOING) }
        workJob = viewModelScope.launch {
            val report = try {
                engine.rollback(box.deviceId)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            updateApply { it.copy(phase = ApplyPhase.UNDONE, rollback = report ?: FAILED_ROLLBACK) }
        }
    }

    private fun finishStep(row: RunRow, outcome: StepOutcome, failure: StepFailure): RunRow {
        val finished = row.finished + 1
        val applied = row.applied + if (outcome == StepOutcome.APPLIED) 1 else 0
        val skipped = row.skipped + if (outcome == StepOutcome.SKIPPED) 1 else 0
        val lastFailure = if (failure != StepFailure.NONE) failure else row.failure
        val status = when {
            outcome == StepOutcome.FAILED -> RowStatus.FAILED
            outcome == StepOutcome.WAITING_FOR_USER -> RowStatus.NEEDS_YOU
            row.status == RowStatus.FAILED -> RowStatus.FAILED
            finished < row.steps -> RowStatus.RUNNING
            applied > 0 -> RowStatus.APPLIED
            else -> RowStatus.SKIPPED
        }
        return row.copy(status = status, finished = finished, applied = applied, skipped = skipped, failure = lastFailure)
    }

    private fun updateRow(line: Int, change: (RunRow) -> RunRow) {
        if (line < 0) return
        updateApply { apply ->
            apply.copy(rows = apply.rows.mapIndexed { index, row -> if (index == line) change(row) else row })
        }
    }

    private fun updateApply(change: (ApplyState) -> ApplyState) {
        _state.update { state -> state.apply?.let { state.copy(apply = change(it)) } ?: state }
    }

    // endregion

    // region Undo from History

    override fun undoEverything() {
        val engine = engine ?: return
        val box = _state.value.box ?: return
        val undo = _state.value.undo ?: return
        if (undo.phase != UndoPhase.READY) return
        _state.update { it.copy(undo = undo.copy(phase = UndoPhase.UNDOING)) }
        workJob = viewModelScope.launch {
            val report = try {
                engine.rollback(box.deviceId)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                FAILED_ROLLBACK
            }
            _state.update { state -> state.copy(undo = state.undo?.copy(phase = UndoPhase.DONE, report = report)) }
        }
    }

    // endregion

    // region Close access

    override fun goToClose() {
        _state.update { it.copy(screen = Screen.CLOSE, leaveDialog = false) }
    }

    override fun setTurnOffDebugging(on: Boolean) {
        _state.update { it.copy(close = it.close.copy(turnOffDebugging = on)) }
    }

    /** Closes network access to the box, then checks from the phone that it is really closed. */
    override fun closeAccess() {
        val state = _state.value
        if (state.close.phase == ClosePhase.CLOSING) return
        val address = state.box?.address ?: state.target ?: return
        val opened = session
        session = null
        engine = null
        setupRun = null
        connectJob?.cancel()
        _state.update { it.copy(screen = Screen.CLOSE, leaveDialog = false, close = it.close.copy(phase = ClosePhase.CLOSING, report = null)) }
        val work = if (opened != null) {
            closeOnAppScope(opened, address.host, address.port, state.box?.profile?.sdkLevel ?: 0, state.close.turnOffDebugging)
        } else {
            deps.appScope.async { closer.verify(address.host, address.port) }
        }
        workJob = viewModelScope.launch {
            val report = try {
                work.await()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                CloseReport(CloseOutcome.STILL_OPEN, listOf(address.port))
            }
            _state.update { it.copy(close = it.close.copy(phase = ClosePhase.DONE, report = report)) }
        }
    }

    /** After "still open": the user switched debugging off on the TV; check again. */
    override fun checkAgain() = closeAccess()

    /** The session is over: back to the start, ready for another box. */
    override fun finishSession() {
        workJob?.cancel()
        _state.update { state ->
            UiState(
                screen = Screen.PREPARE,
                edition = state.edition,
                catalog = state.catalog,
                catalogVersion = state.catalogVersion,
                catalogRefused = state.catalogRefused,
                catalogError = state.catalogError,
                kind = state.kind,
            )
        }
    }

    private fun closeOnAppScope(opened: AdbSession, host: String, port: Int, sdkLevel: Int, turnOff: Boolean): Deferred<CloseReport> =
        deps.appScope.async { closer.close(opened, host, port, sdkLevel, turnOff) }

    // endregion

    // region History and About

    override fun openHistory() {
        _state.update { it.copy(screen = Screen.HISTORY, history = HistoryState(loading = true)) }
        viewModelScope.launch {
            val known = deps.settings.knownBoxes()
            val entries = deps.journal.deviceIds().map { id ->
                val changes = deps.journal.read(id)
                HistoryEntry(id, known[id], changes.count { it.isActive }, changes.maxOfOrNull { it.time })
            }.sortedByDescending { it.lastChange }
            _state.update { it.copy(history = HistoryState(loading = false, entries = entries)) }
        }
    }

    /** "Undo everything" for a box of History: connect to it first. */
    override fun undoBox(entry: HistoryEntry) {
        val box = entry.box
        _state.update {
            it.copy(
                purpose = Purpose.Undo(entry.deviceId, box?.name),
                manualAddress = box?.let { known -> BoxAddress(known.host, known.port).label } ?: "",
                manualError = null,
                screen = Screen.FIND,
            )
        }
        startScan()
    }

    override fun openAbout() {
        _state.update { it.copy(aboutReturn = if (it.screen == Screen.ABOUT) it.aboutReturn else it.screen, screen = Screen.ABOUT) }
    }

    // endregion

    // region Back

    override fun requestLeave() {
        _state.update { it.copy(leaveDialog = true) }
    }

    override fun dismissLeave() {
        _state.update { it.copy(leaveDialog = false) }
    }

    /** True when the screen handles Back itself; false lets the system close the app. */
    fun handlesBack(state: UiState): Boolean = backTarget(state) != BackTarget.EXIT

    /** Back, from the system gesture or the arrow at the top. */
    override fun back() {
        val state = _state.value
        when (backTarget(state)) {
            BackTarget.EXIT, BackTarget.STAY -> Unit
            BackTarget.PREPARE -> {
                scanJob?.cancel()
                _state.update { it.copy(screen = Screen.PREPARE, purpose = Purpose.Setup, scan = ScanState()) }
            }
            BackTarget.HISTORY -> {
                scanJob?.cancel()
                _state.update { it.copy(purpose = Purpose.Setup, scan = ScanState()) }
                openHistory()
            }
            BackTarget.FIND -> cancelConnect()
            BackTarget.FIND_FROM_PAIR -> cancelPairing()
            BackTarget.LEAVE_DIALOG -> requestLeave()
            BackTarget.BOX -> _state.update { it.copy(screen = Screen.BOX) }
            BackTarget.CLOSE -> goToClose()
            BackTarget.FINISH -> finishSession()
            BackTarget.ABOUT_RETURN -> _state.update { it.copy(screen = it.aboutReturn) }
        }
    }

    private enum class BackTarget {
        EXIT, STAY, PREPARE, HISTORY, FIND, FIND_FROM_PAIR, LEAVE_DIALOG, BOX, CLOSE, FINISH, ABOUT_RETURN,
    }

    private fun backTarget(state: UiState): BackTarget = when (state.screen) {
        Screen.LOADING, Screen.WELCOME, Screen.PREPARE -> BackTarget.EXIT
        Screen.PENDING -> if (state.pending?.working == true) BackTarget.STAY else BackTarget.EXIT
        Screen.HISTORY -> BackTarget.PREPARE
        Screen.ABOUT -> BackTarget.ABOUT_RETURN
        Screen.FIND -> if (state.purpose is Purpose.Undo) BackTarget.HISTORY else BackTarget.PREPARE
        Screen.PAIR -> BackTarget.FIND_FROM_PAIR
        Screen.CONNECT -> when (state.connect) {
            ConnectState.Reading, ConnectState.WrongBox -> if (session != null) BackTarget.LEAVE_DIALOG else BackTarget.FIND
            else -> BackTarget.FIND
        }
        Screen.BOX -> BackTarget.LEAVE_DIALOG
        Screen.REVIEW -> BackTarget.BOX
        Screen.APPLY -> if (state.apply?.isBusy == true || state.apply?.phase == ApplyPhase.WAITING_FOR_STORE) {
            BackTarget.STAY
        } else {
            BackTarget.CLOSE
        }
        Screen.UNDO -> if (state.undo?.phase == UndoPhase.UNDOING) BackTarget.STAY else BackTarget.LEAVE_DIALOG
        Screen.CLOSE -> when (state.close.phase) {
            ClosePhase.CLOSING -> BackTarget.STAY
            ClosePhase.DONE -> BackTarget.FINISH
            ClosePhase.READY -> if (session != null && state.apply == null && state.undo == null) BackTarget.BOX else BackTarget.STAY
        }
    }

    // endregion

    /** The user left the app (activity finished): close access to the box on the app scope. */
    override fun onCleared() {
        val opened = session ?: return
        session = null
        val state = _state.value
        val address = state.box?.address ?: state.target ?: return
        closeOnAppScope(opened, address.host, address.port, state.box?.profile?.sdkLevel ?: 0, state.close.turnOffDebugging)
    }

    companion object {
        private const val ONE_SECOND_MS = 1_000L
        private const val MAX_ADDRESS_LENGTH = 32
        private const val MAX_CODE_LENGTH = 12

        /** Shown when the undo itself could not run (connection lost): everything stays in History. */
        private val FAILED_ROLLBACK = RollbackReport(0, listOf("connection"))

        fun factory(dependencies: AppDependencies): ViewModelProvider.Factory = viewModelFactory {
            initializer { ClairboxViewModel(dependencies) }
        }
    }
}
