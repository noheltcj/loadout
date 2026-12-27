package cli.commands

import cli.commands.extension.SuggestedCommand
import cli.commands.extension.adoptOption
import cli.commands.extension.echoLoadoutActivation
import cli.commands.extension.echoLoadoutOutputPreview
import cli.commands.extension.isComplete
import cli.commands.extension.operand
import cli.commands.extension.requireNoAdoptions
import cli.echoError
import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.ProgramResult
import com.github.ajalt.clikt.parameters.arguments.argument
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.help
import com.github.ajalt.clikt.parameters.options.option
import domain.usecase.UseLoadoutInput
import domain.usecase.UseLoadoutResult
import domain.usecase.UseLoadoutUseCase

class UseCommand(
    private val useLoadout: UseLoadoutUseCase,
) : CliktCommand(
    name = COMMAND_NAME,
),
    SkipsPostCommandSyncCheck {
    override fun help(context: Context): String = "Switch to and compose a loadout"

    private val loadoutName by argument("name", help = "Name of the loadout to use")

    private val stdOutOnly by option(STANDARD_OUTPUT_OPTION)
        .flag(default = false)
        .help("Print to std-out without writing files")

    private val adoptedPaths by adoptOption()

    override fun run() {
        val input =
            if (stdOutOnly) {
                requireNoAdoptions(adoptedPaths, conflictingOption = STANDARD_OUTPUT_OPTION)
                UseLoadoutInput.Print(loadoutName)
            } else {
                UseLoadoutInput.Activate(loadoutName, adoptedPaths)
            }

        useLoadout(input).fold(
            onSuccess = { useResult ->
                when (useResult) {
                    is UseLoadoutResult.PrintedToStandardOutput -> echoLoadoutOutputPreview(useResult.preview)

                    is UseLoadoutResult.Activated -> {
                        echoLoadoutActivation(
                            activation = useResult.activation,
                            retryCommand = SuggestedCommand(COMMAND_NAME, operand(loadoutName)),
                        )
                        if (!useResult.activation.isComplete) throw ProgramResult(1)
                    }
                }
            },
            onError = { error ->
                echoError(error)
                throw ProgramResult(1)
            },
        )
    }

    companion object {
        private const val COMMAND_NAME = "use"
        private const val STANDARD_OUTPUT_OPTION = "--std-out"
    }
}
