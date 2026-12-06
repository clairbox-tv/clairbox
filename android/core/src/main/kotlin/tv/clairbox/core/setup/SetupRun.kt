package tv.clairbox.core.setup

import tv.clairbox.core.catalog.Catalog
import tv.clairbox.core.catalog.CatalogApp
import tv.clairbox.core.catalog.InstallAppStep
import tv.clairbox.core.devices.DeviceProfile
import tv.clairbox.core.recipes.RecipeEngine
import tv.clairbox.core.recipes.RollbackReport
import tv.clairbox.core.recipes.StepEvent
import tv.clairbox.core.recipes.StepFailure
import tv.clairbox.core.recipes.StepOutcome
import tv.clairbox.core.recipes.StepResult

/** One step of the plan and what happened to it; [dnsUndone] is set when its recipe was put back. */
public data class RunStepResult(val planned: PlannedStep, val result: StepResult, val dnsUndone: RollbackReport? = null)

/** Where a [SetupRun] stopped. */
public sealed interface RunState {
    /** Every step ran. Steps that could not run on this box are in [SetupRun.results] as skipped with a failure. */
    public data object Finished : RunState

    /**
     * The store page of [app] is open on the TV. Call [SetupRun.confirmStoreInstall] once the user installed it, or
     * [SetupRun.skipStoreInstall], then [SetupRun.run] again.
     */
    public data class WaitingForStore(val app: CatalogApp?, val recipeId: String) : RunState

    /** A step failed: the run stops; the user chooses between keeping what was done and undoing it. */
    public data class Stopped(val failed: RunStepResult) : RunState
}

/**
 * Runs a [SetupPlan] on one box, step by step, as the desktop wizard does (port of its run loop):
 *
 * - a private DNS whose Internet check fails is undone at once ([RecipeEngine.undoRecipe]) and the run goes on;
 * - a store install pauses the run until the user confirms or skips it;
 * - any other failure stops the run.
 *
 * Not thread-safe: call it from one coroutine at a time.
 */
public class SetupRun(
    private val engine: RecipeEngine,
    private val device: DeviceProfile,
    private val deviceId: String,
    private val catalog: Catalog,
    public val plan: SetupPlan,
) {
    private val _results = ArrayList<RunStepResult>()
    private var waiting: RunState.WaitingForStore? = null

    /** Index of the next step to run. */
    public var nextStep: Int = 0
        private set

    /** What happened so far, in order. */
    public val results: List<RunStepResult> get() = _results.toList()

    /** True once every step ran. */
    public val isFinished: Boolean get() = nextStep >= plan.steps.size && waiting == null

    /** Runs from [nextStep] until the end, a store page, or a failure. [onEvent] gets every step's progress. */
    public suspend fun run(onEvent: (StepEvent) -> Unit = {}): RunState {
        waiting?.let { return it }
        val total = plan.steps.size
        while (nextStep < total) {
            val index = nextStep
            val planned = plan.steps[index]
            onEvent(StepEvent.Started(planned.recipeId, planned.step, index, total))
            val result = engine.applyStep(device, deviceId, catalog, planned.recipeId, planned.step)
            nextStep++
            onEvent(StepEvent.Finished(planned.recipeId, result, index, total))

            if (result.failure == StepFailure.NO_INTERNET) {
                // The private DNS cut the connection: put the previous setting back and go on.
                val undone = engine.undoRecipe(deviceId, planned.recipeId)
                onEvent(StepEvent.RecipeUndone(planned.recipeId, undone))
                _results += RunStepResult(planned, result, undone)
                continue
            }

            val entry = RunStepResult(planned, result)
            _results += entry
            when (result.outcome) {
                StepOutcome.WAITING_FOR_USER -> {
                    val appId = (planned.step as? InstallAppStep)?.appId
                    return RunState.WaitingForStore(appId?.let(catalog::findApp), planned.recipeId).also { waiting = it }
                }
                StepOutcome.FAILED -> return RunState.Stopped(entry)
                StepOutcome.APPLIED, StepOutcome.SKIPPED -> Unit
            }
        }
        return RunState.Finished
    }

    /**
     * The user says the store install is done. True when the app is really on the box (it is then journaled, so
     * "Undo everything" removes it) and the run can go on; false while it is not installed yet.
     */
    public suspend fun confirmStoreInstall(): Boolean {
        val current = waiting ?: return true
        val app = current.app
        if (app != null && !engine.confirmStoreInstall(device, deviceId, current.recipeId, app)) return false
        waiting = null
        return true
    }

    /** The user passes on the store install: nothing is journaled, the run can go on. */
    public fun skipStoreInstall() {
        waiting = null
    }
}
