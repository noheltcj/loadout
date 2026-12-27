package cli

import cli.commands.extension.UNTRUSTED_REPOSITORY_ROOT_REPAIR
import cli.commands.extension.echoRepositorySettingsWarnings
import cli.commands.extension.echoUserSettingsWarnings
import cli.commands.read.describeRecovery
import com.github.ajalt.clikt.core.CliktCommand
import domain.entity.error.LoadoutError
import domain.entity.error.ReadingError
import domain.policy.SettingsLayer

fun CliktCommand.echoError(
    error: LoadoutError,
    verbose: Boolean = false,
) {
    val cause = error.cause
    if (error is LoadoutError.AdoptionsRejected) {
        echoRepositorySettingsWarnings(error.repositorySettingsWarnings)
        echoUserSettingsWarnings(error.userSettingsWarnings)
    }
    echo(error.message, err = true)
    error.remediation()?.let { remediation -> echo(remediation, err = true) }
    if (verbose && cause != null) {
        echo("Cause: ${cause.message}", err = true)
    }
}

private fun LoadoutError.remediation(): String? =
    when (this) {
        is LoadoutError.UntrustedFragmentSourceHost -> "Trust it with 'loadout config --trust-fragment-host $host'."
        is LoadoutError.RepairableRepositorySettingsError ->
            "Fix ${Constants.REPOSITORY_SETTINGS_FILE} and run the command again."
        is LoadoutError.AdoptionsRejected ->
            when (layerToRepair) {
                SettingsLayer.Repository ->
                    "Fix ${Constants.REPOSITORY_SETTINGS_FILE} so Loadout can check which files you can adopt."

                SettingsLayer.User ->
                    "Fix your user settings so Loadout can check which files you can adopt."

                null -> null
            }

        is LoadoutError.UnreadableLocalState -> "Run 'loadout use <name>' to choose a loadout."
        is LoadoutError.UntrustedRepositoryRoot -> "$UNTRUSTED_REPOSITORY_ROOT_REPAIR, and then run the command again."
        is ReadingError -> describeRecovery()
        else -> null
    }
