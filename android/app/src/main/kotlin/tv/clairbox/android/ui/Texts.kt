package tv.clairbox.android.ui

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.res.stringResource
import tv.clairbox.android.R
import tv.clairbox.android.connect.ConnectAction
import tv.clairbox.android.connect.ConnectProblem
import tv.clairbox.android.connect.PairProblem
import tv.clairbox.android.scan.AddressError
import tv.clairbox.android.setup.OptionAvailability
import tv.clairbox.core.catalog.CatalogError
import tv.clairbox.core.catalog.LocalizedText
import tv.clairbox.core.devices.DeviceFamily
import tv.clairbox.core.devices.DeviceProfile
import tv.clairbox.core.devices.SuspicionSignal
import tv.clairbox.core.recipes.StepFailure
import tv.clairbox.core.setup.PrivateDnsHostError
import androidx.compose.ui.platform.LocalConfiguration

/** The language of the app's own texts (`en` or `fr`), used to pick the catalog's texts so both always match. */
@Composable
@ReadOnlyComposable
fun catalogLanguage(): String = stringResource(R.string.catalog_language)

/** A catalog text in the app's language. */
@Composable
@ReadOnlyComposable
fun LocalizedText.text(): String = resolve(catalogLanguage())

@StringRes
fun ConnectProblem.titleRes(): Int = when (this) {
    ConnectProblem.DEBUGGING_OFF -> R.string.problem_debugging_off_title
    ConnectProblem.UNREACHABLE -> R.string.problem_unreachable_title
    ConnectProblem.NOT_ACCEPTED_IN_TIME -> R.string.problem_not_accepted_title
    ConnectProblem.REFUSED_ON_TV -> R.string.problem_refused_title
    ConnectProblem.PAIRING_REQUIRED -> R.string.problem_pairing_title
    ConnectProblem.NO_ANSWER -> R.string.problem_no_answer_title
    ConnectProblem.UNEXPECTED_ANSWER -> R.string.problem_unexpected_title
    ConnectProblem.CONNECTION_LOST -> R.string.problem_lost_title
    ConnectProblem.UNKNOWN -> R.string.problem_unknown_title
}

@StringRes
fun ConnectProblem.bodyRes(): Int = when (this) {
    ConnectProblem.DEBUGGING_OFF -> R.string.problem_debugging_off_body
    ConnectProblem.UNREACHABLE -> R.string.problem_unreachable_body
    ConnectProblem.NOT_ACCEPTED_IN_TIME -> R.string.problem_not_accepted_body
    ConnectProblem.REFUSED_ON_TV -> R.string.problem_refused_body
    ConnectProblem.PAIRING_REQUIRED -> R.string.problem_pairing_body
    ConnectProblem.NO_ANSWER -> R.string.problem_no_answer_body
    ConnectProblem.UNEXPECTED_ANSWER -> R.string.problem_unexpected_body
    ConnectProblem.CONNECTION_LOST -> R.string.problem_lost_body
    ConnectProblem.UNKNOWN -> R.string.problem_unknown_body
}

@StringRes
fun ConnectAction.labelRes(): Int = when (this) {
    ConnectAction.RETRY -> R.string.action_try_again
    ConnectAction.OPEN_GUIDE -> R.string.action_open_guide
    ConnectAction.CHANGE_ADDRESS -> R.string.action_change_box
    ConnectAction.PAIR_WITH_CODE -> R.string.action_pair_with_code
}

@StringRes
fun PairProblem.titleRes(): Int = when (this) {
    PairProblem.WRONG_CODE -> R.string.pair_problem_wrong_code_title
    PairProblem.WINDOW_CLOSED -> R.string.pair_problem_window_closed_title
    PairProblem.UNREACHABLE -> R.string.problem_unreachable_title
    PairProblem.NO_ANSWER -> R.string.problem_no_answer_title
    PairProblem.FAILED -> R.string.pair_problem_failed_title
}

@StringRes
fun PairProblem.bodyRes(): Int = when (this) {
    PairProblem.WRONG_CODE -> R.string.pair_problem_wrong_code_body
    PairProblem.WINDOW_CLOSED -> R.string.pair_problem_window_closed_body
    PairProblem.UNREACHABLE -> R.string.problem_unreachable_body
    PairProblem.NO_ANSWER -> R.string.problem_no_answer_body
    PairProblem.FAILED -> R.string.pair_problem_failed_body
}

@StringRes
fun AddressError.messageRes(): Int = when (this) {
    AddressError.EMPTY -> R.string.address_error_empty
    AddressError.INVALID_ADDRESS -> R.string.address_error_invalid
    AddressError.INVALID_PORT -> R.string.address_error_port
}

@StringRes
fun PrivateDnsHostError.messageRes(): Int = when (this) {
    PrivateDnsHostError.EMPTY -> R.string.dns_custom_error_empty
    PrivateDnsHostError.IP_ADDRESS -> R.string.dns_custom_error_ip
    PrivateDnsHostError.NOT_JUST_A_NAME -> R.string.dns_custom_error_not_name
    PrivateDnsHostError.BAD_CHARACTERS -> R.string.dns_custom_error_characters
    PrivateDnsHostError.BAD_SHAPE -> R.string.dns_custom_error_shape
}

/** Why a step was skipped or failed, as the end of a sentence. */
@StringRes
fun StepFailure.reasonRes(): Int = when (this) {
    StepFailure.NONE -> R.string.failure_generic
    StepFailure.PROTECTED -> R.string.failure_protected
    StepFailure.NOT_ALLOWED -> R.string.failure_not_allowed
    StepFailure.NOT_SUPPORTED -> R.string.failure_not_supported
    StepFailure.NOT_IN_THIS_STORE -> R.string.failure_not_in_store
    StepFailure.NO_STORE_ON_BOX -> R.string.failure_no_store
    StepFailure.FILE_NOT_VERIFIED -> R.string.failure_file_not_verified
    StepFailure.DOWNLOAD -> R.string.failure_download
    StepFailure.REFUSED -> R.string.failure_refused
    StepFailure.CANNOT_CHECK -> R.string.failure_cannot_check
    StepFailure.NO_INTERNET -> R.string.failure_no_internet
}

/** Why a choice is not available, or null when it is. */
@StringRes
fun OptionAvailability.noteRes(): Int? = when (this) {
    OptionAvailability.AVAILABLE -> null
    OptionAvailability.DESKTOP_APP_ONLY -> R.string.option_desktop_only
    OptionAvailability.NOT_IN_THIS_STORE -> R.string.option_not_in_store
    OptionAvailability.NO_STORE_ON_BOX -> R.string.option_no_store
}

@StringRes
fun SuspicionSignal.textRes(): Int = when (this) {
    SuspicionSignal.TEST_KEYS -> R.string.suspicion_test_keys
    SuspicionSignal.ADB_WITHOUT_AUTHORIZATION -> R.string.suspicion_adb_secure
    SuspicionSignal.NO_PLAY_STORE -> R.string.suspicion_no_play_store
    SuspicionSignal.ADB_ALREADY_OPEN -> R.string.suspicion_adb_open
}

@StringRes
fun DeviceFamily.labelRes(): Int = when (this) {
    DeviceFamily.GOOGLE_TV -> R.string.family_google_tv
    DeviceFamily.ANDROID_TV -> R.string.family_android_tv
    DeviceFamily.FIRE_OS -> R.string.family_fire_tv
    DeviceFamily.OTHER_ANDROID -> R.string.family_other
}

@StringRes
fun CatalogError?.reasonRes(): Int = when (this) {
    CatalogError.SIGNATURE_MISSING, CatalogError.SIGNATURE_INVALID -> R.string.catalog_error_signature
    CatalogError.EXPIRED -> R.string.catalog_error_expired
    CatalogError.ROLLBACK -> R.string.catalog_error_rollback
    CatalogError.MALFORMED, CatalogError.INVALID, null -> R.string.catalog_error_damaged
}

/** "Google TV · Android 12 · 3.2 GB free". */
@Composable
fun DeviceProfile.summary(): String {
    val locale = LocalConfiguration.current.locales[0]
    val parts = ArrayList<String>()
    parts += stringResource(family.labelRes())
    val system = fireOsVersion?.let { stringResource(R.string.box_fire_os, it) }
        ?: androidVersion.takeIf { it.isNotBlank() }?.let { stringResource(R.string.box_android, it) }
    if (system != null) parts += system
    freeStorageBytes?.let { bytes ->
        val gigabytes = String.format(locale, "%.1f", bytes / BYTES_PER_GB)
        parts += stringResource(R.string.box_free_space, gigabytes)
    }
    return parts.joinToString(" · ")
}

private const val BYTES_PER_GB = 1_000_000_000.0
