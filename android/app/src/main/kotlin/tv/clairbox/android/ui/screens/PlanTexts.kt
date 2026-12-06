package tv.clairbox.android.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import tv.clairbox.android.R
import tv.clairbox.android.RowStatus
import tv.clairbox.android.RunRow
import tv.clairbox.android.setup.PlanItem
import tv.clairbox.android.ui.reasonRes
import tv.clairbox.android.ui.text
import tv.clairbox.core.catalog.Catalog
import tv.clairbox.core.recipes.StepFailure
import tv.clairbox.core.setup.CustomPrivateDns

/** The sentence that describes a line of the plan. */
@Composable
fun planItemText(item: PlanItem, catalog: Catalog?): String = when (item) {
    is PlanItem.TurnOff -> pluralStringResource(R.plurals.plan_turn_off, item.packages.size, item.packages.size)
    is PlanItem.StoreInstall -> stringResource(R.string.plan_store_install, appName(catalog, item.appId))
    is PlanItem.OpenApp -> stringResource(R.string.plan_open_app, appName(catalog, item.appId))
    is PlanItem.PrivateDns -> stringResource(R.string.plan_dns, dnsName(catalog, item))
    is PlanItem.CheckInternet -> stringResource(R.string.plan_check_internet)
    is PlanItem.Setting -> stringResource(R.string.plan_setting, item.key, item.value)
}

/** What happened to a line, under its sentence on the progress screen. */
@Composable
fun rowDetail(row: RunRow): String = when (row.status) {
    RowStatus.WAITING -> stringResource(R.string.row_waiting)
    RowStatus.RUNNING -> if (row.item is PlanItem.TurnOff) {
        stringResource(R.string.row_progress, row.finished, row.steps)
    } else {
        stringResource(R.string.row_running)
    }
    RowStatus.APPLIED -> when {
        row.item is PlanItem.TurnOff -> stringResource(R.string.row_turned_off, row.applied, row.skipped)
        row.installed -> stringResource(R.string.row_installed)
        row.item is PlanItem.OpenApp -> stringResource(R.string.row_opened)
        row.item is PlanItem.CheckInternet -> stringResource(R.string.row_internet_ok)
        else -> stringResource(R.string.row_done)
    }
    RowStatus.SKIPPED -> when {
        row.passed -> stringResource(R.string.row_passed)
        row.item is PlanItem.TurnOff -> stringResource(R.string.row_turned_off, row.applied, row.skipped)
        row.failure != StepFailure.NONE -> stringResource(row.failure.reasonRes())
        else -> stringResource(R.string.row_already)
    }
    RowStatus.FAILED -> stringResource(row.failure.reasonRes())
    RowStatus.NEEDS_YOU -> stringResource(R.string.row_needs_you)
    RowStatus.UNDONE -> stringResource(R.string.row_dns_undone)
}

/** The state of a line in a few words, for TalkBack. */
@Composable
fun statusDescription(status: RowStatus): String = stringResource(
    when (status) {
        RowStatus.WAITING -> R.string.status_waiting
        RowStatus.RUNNING -> R.string.status_running
        RowStatus.APPLIED -> R.string.status_done
        RowStatus.SKIPPED -> R.string.status_skipped
        RowStatus.FAILED -> R.string.status_failed
        RowStatus.NEEDS_YOU -> R.string.status_needs_you
        RowStatus.UNDONE -> R.string.status_undone
    },
)

private fun appName(catalog: Catalog?, appId: String): String = catalog?.findApp(appId)?.name ?: appId

@Composable
private fun dnsName(catalog: Catalog?, item: PlanItem.PrivateDns): String {
    if (item.recipeId == CustomPrivateDns.RECIPE_ID) return item.host
    return catalog?.findRecipe(item.recipeId)?.title?.text() ?: item.host
}
