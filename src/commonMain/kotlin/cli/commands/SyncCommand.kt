package cli.commands

import cli.commands.extension.adoptOption
import cli.commands.extension.echoLoadoutActivation
import cli.commands.extension.echoRepositorySettingsWarnings
import cli.commands.extension.isComplete
import cli.commands.extension.requireNoAdoptions
import cli.echoError
import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.ProgramResult
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.help
import com.github.ajalt.clikt.parameters.options.option
import domain.usecase.LoadoutActivation
import domain.usecase.SyncLoadoutInput
import domain.usecase.SyncLoadoutResult
import domain.usecase.SyncLoadoutUseCase
import domain.usecase.SyncSelection

class SyncCommand(
    private val syncLoadout: SyncLoadoutUseCase,
) : CliktCommand(
    name = COMMAND_NAME,
),
    ReportsOutputFiles {
    override fun help(context: Context): String = "Re-compose and synchronize the current loadout"

    private val stdOutOnly by option(STANDARD_OUTPUT_OPTION)
        .flag(default = false)
        .help("Print to std-out without writing files")

    private val autoSync by option(AUTO_OPTION)
        .flag(default = false)
        .help("Use the repository default loadout, or the active loadout when no default is set")

    private val adoptedPaths by adoptOption()

    override fun run() {
        syncLoadout(readInput()).fold(
            onSuccess = { syncResult ->
                when (syncResult) {
                    is SyncLoadoutResult.NoCurrentLoadout -> {
                        if (autoSync) {
                            echoRepositorySettingsWarnings(syncResult.repositorySettingsWarnings)
                            return
                        }
                        echo("No current loadout set. Use 'loadout list' to see available loadouts.", err = true)
                        throw ProgramResult(1)
                    }

                    is SyncLoadoutResult.PrintedToStandardOutput -> {
                        echoRepositorySettingsWarnings(syncResult.repositorySettingsWarnings)
                        echo(syncResult.composedOutput.content)
                    }

                    is SyncLoadoutResult.Activated -> {
                        echoLoadoutActivation(
                            activation = syncResult.activation,
                            composedContentLength = syncResult.composedOutput.content.length,
                            retryArguments = retryArguments(syncResult.activation),
                        )
                        if (!syncResult.activation.isComplete) throw ProgramResult(1)
                    }
                }
            },
            onError = { error ->
                echoError(error)
                throw ProgramResult(1)
            },
        )
    }

    private fun readInput(): SyncLoadoutInput {
        if (stdOutOnly) requireNoAdoptions(adoptedPaths, conflictingOption = STANDARD_OUTPUT_OPTION)
        if (autoSync) requireNoAdoptions(adoptedPaths, conflictingOption = AUTO_OPTION)

        return when {
            stdOutOnly && autoSync -> SyncLoadoutInput.Print(SyncSelection.RepositoryDefaultThenActive)
            stdOutOnly -> SyncLoadoutInput.Print(SyncSelection.ActiveLoadout)
            autoSync -> SyncLoadoutInput.ActivateAutomatically
            else -> SyncLoadoutInput.ActivateCurrent(adoptedPaths)
        }
    }

    /** Plain `sync` takes only the active loadout, which can differ from the one `--auto` chose or not exist. */
    private fun retryArguments(activation: LoadoutActivation): List<String> =
        if (autoSync) listOf("use", activation.plan.rendered.loadoutName) else listOf(COMMAND_NAME)

    companion object {
        private const val COMMAND_NAME = "sync"
        private const val STANDARD_OUTPUT_OPTION = "--std-out"
        private const val AUTO_OPTION = "--auto"
    }
}
