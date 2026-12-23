package cli

import cli.commands.extension.echoRepositorySettingsWarnings
import cli.commands.extension.echoUserSettingsWarnings
import com.github.ajalt.clikt.core.CliktCommand
import domain.entity.error.LoadoutError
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
                    "Fix ${Constants.REPOSITORY_SETTINGS_FILE} before you adopt files, " +
                        "because it can name the output files."

                SettingsLayer.User ->
                    "Fix your user settings before you adopt files, because they can name the output files."

                null -> null
            }

        is LoadoutError.UnreadableLocalState -> "Run 'loadout use <name>' to choose a loadout."
        else -> null
    }
