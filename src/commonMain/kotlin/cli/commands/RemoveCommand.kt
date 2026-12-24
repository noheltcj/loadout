package cli.commands

import cli.commands.extension.SuggestedArgument
import cli.commands.extension.operand
import cli.echoError
import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.ProgramResult
import com.github.ajalt.clikt.parameters.arguments.argument
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.options.optionalValue
import domain.usecase.RemoveLoadoutUseCase

class RemoveCommand(
    private val removeLoadout: RemoveLoadoutUseCase,
) : CliktCommand(
    name = "remove",
) {
    override fun help(context: Context): String = "Remove a loadout"

    private val loadoutName by argument("name", help = "Name of the loadout to remove")

    private val unlinkedLoadoutName by option(HIDDEN_UNLINK_OPTION, hidden = true)
        .optionalValue("")

    init {
        // Clikt's error hints can name a hidden option, so none may be registered as `--from`.
        configureContext {
            transformToken = { token -> if (token == UNLINK_OPTION) HIDDEN_UNLINK_OPTION else token }
        }
    }

    override fun run() {
        unlinkedLoadoutName?.let { loadoutToUnlinkFrom ->
            echoReplacement(
                removedCommand = "loadout remove <path> $UNLINK_OPTION <loadout>",
                replacement = ReplacementCommand.FragmentUnlink,
                arguments =
                listOf(
                    operand(loadoutName),
                    SuggestedArgument.Option(UNLINK_OPTION, loadoutToUnlinkFrom.takeIf(String::isNotEmpty)),
                ),
            )
            throw ProgramResult(1)
        }

        removeLoadout(loadoutName).fold(
            onSuccess = { result ->
                echo("Removed loadout '${result.loadoutName}'")
                if (result.clearedCurrentLoadout) {
                    echo("Cleared the current loadout selection.")
                }
            },
            onError = { error ->
                echoError(error)
                throw ProgramResult(1)
            },
        )
    }

    companion object {
        private const val UNLINK_OPTION = "--from"
        private const val HIDDEN_UNLINK_OPTION = "--replaced-from"
    }
}
