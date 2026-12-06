package tv.clairbox.android.setup

import tv.clairbox.core.catalog.CheckInternetStep
import tv.clairbox.core.catalog.DisablePackageStep
import tv.clairbox.core.catalog.InstallAppStep
import tv.clairbox.core.catalog.OpenAppStep
import tv.clairbox.core.catalog.SetSettingStep
import tv.clairbox.core.setup.SetupPlan

/**
 * One line of the plan as the user sees it. Several steps can share one line: every `disable-package` step is one
 * "turn off" line, and a private DNS (host name, then mode) is one line.
 */
sealed interface PlanItem {
    /** Turn off these pre-installed apps and services (each can be turned back on). */
    data class TurnOff(val packages: List<String>) : PlanItem

    /** Open the store page of [appId] on the TV; the user installs it with the remote. */
    data class StoreInstall(val recipeId: String, val appId: String) : PlanItem

    /** Open [appId] on the TV so that it guides the user (a new home screen). */
    data class OpenApp(val recipeId: String, val appId: String) : PlanItem

    /** Turn on the private DNS of [recipeId] with this [host] name. */
    data class PrivateDns(val recipeId: String, val host: String) : PlanItem

    /** Check that the box still reaches the Internet (after a private DNS change). */
    data class CheckInternet(val recipeId: String) : PlanItem

    /** Any other allowed setting a catalog recipe changes. */
    data class Setting(val recipeId: String, val namespace: String, val key: String, val value: String) : PlanItem
}

/** The lines of a plan and, for each step of the plan, the index of its line. */
data class GroupedPlan(val items: List<PlanItem>, val lineOfStep: List<Int>) {
    /** How many steps of the plan belong to each line. */
    val stepsPerLine: List<Int> = List(items.size) { line -> lineOfStep.count { it == line } }

    companion object {
        val EMPTY = GroupedPlan(emptyList(), emptyList())
    }
}

/** Groups the steps of a [SetupPlan] into the lines shown on the review and progress screens. Pure. */
object PlanItems {
    private const val DNS_SPECIFIER = "private_dns_specifier"
    private const val DNS_MODE = "private_dns_mode"

    fun group(plan: SetupPlan): GroupedPlan {
        val items = ArrayList<PlanItem>()
        val lineOfStep = ArrayList<Int>(plan.steps.size)
        var turnOffLine = -1
        val turnOffPackages = ArrayList<String>()
        val dnsLineOfRecipe = HashMap<String, Int>()

        fun newLine(item: PlanItem): Int {
            items += item
            return items.size - 1
        }

        for (planned in plan.steps) {
            val recipeId = planned.recipeId
            val line = when (val step = planned.step) {
                is DisablePackageStep -> {
                    turnOffPackages += step.packageName
                    if (turnOffLine < 0) turnOffLine = newLine(PlanItem.TurnOff(emptyList()))
                    turnOffLine
                }
                is InstallAppStep -> newLine(PlanItem.StoreInstall(recipeId, step.appId))
                is OpenAppStep -> newLine(PlanItem.OpenApp(recipeId, step.appId))
                is SetSettingStep -> when {
                    step.key == DNS_SPECIFIER -> newLine(PlanItem.PrivateDns(recipeId, step.value)).also {
                        dnsLineOfRecipe[recipeId] = it
                    }
                    step.key == DNS_MODE && recipeId in dnsLineOfRecipe -> dnsLineOfRecipe.getValue(recipeId)
                    else -> newLine(PlanItem.Setting(recipeId, step.namespace, step.key, step.value))
                }
                CheckInternetStep -> newLine(PlanItem.CheckInternet(recipeId))
            }
            lineOfStep += line
        }
        if (turnOffLine >= 0) items[turnOffLine] = PlanItem.TurnOff(turnOffPackages.toList())
        return GroupedPlan(items, lineOfStep)
    }
}
