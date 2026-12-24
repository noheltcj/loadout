package cli.commands

import cli.commands.extension.SuggestedArgument
import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.ProgramResult
import com.github.ajalt.clikt.parameters.arguments.argument
import com.github.ajalt.clikt.parameters.arguments.multiple

class RemovedCommand(
    name: String,
    private val replacement: ReplacementCommand,
) : CliktCommand(
    name = name,
) {
    override val hiddenFromHelp: Boolean = true
    override val treatUnknownOptionsAsArgs: Boolean = true

    override fun help(context: Context): String = "Replaced by ${replacement.commandLine}"

    /** Clikt drops only the first `--`, so a marker records each one that the user typed. */
    override fun aliases(): Map<String, List<String>> =
        mapOf(END_OF_OPTIONS to listOf(END_OF_OPTIONS, TYPED_END_OF_OPTIONS))

    private val typedArguments by argument()
        .multiple()

    override fun run() {
        echoReplacement(
            removedCommand = "loadout $commandName",
            replacement = replacement,
            arguments =
            typedArguments
                .filter { argument -> argument != END_OF_OPTIONS }
                .map { argument ->
                    SuggestedArgument.Typed(if (argument == TYPED_END_OF_OPTIONS) END_OF_OPTIONS else argument)
                },
        )
        throw ProgramResult(1)
    }

    companion object {
        private const val END_OF_OPTIONS = "--"

        /** No argument from a shell can contain NUL. */
        private const val TYPED_END_OF_OPTIONS = "\u0000"
    }
}
