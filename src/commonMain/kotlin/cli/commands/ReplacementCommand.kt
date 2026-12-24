package cli.commands

import cli.commands.extension.SuggestedArgument
import cli.commands.extension.SuggestedCommand
import com.github.ajalt.clikt.core.CliktCommand

enum class ReplacementCommand(private val path: List<String>) {
    FragmentLink(listOf(FragmentCommand.COMMAND_NAME, LinkCommand.COMMAND_NAME)),
    FragmentUnlink(listOf(FragmentCommand.COMMAND_NAME, UnlinkCommand.COMMAND_NAME)),
    ;

    val commandLine: String = SuggestedCommand(path).commandLine

    fun commandLineWith(arguments: List<SuggestedArgument>): String = SuggestedCommand(path, arguments).commandLine
}

fun CliktCommand.echoReplacement(
    removedCommand: String,
    replacement: ReplacementCommand,
    arguments: List<SuggestedArgument>,
) {
    val suggestedArguments = arguments.ifEmpty { listOf(SuggestedArgument.Option("--help")) }

    echo("'$removedCommand' has been replaced by '${replacement.commandLine}'.", err = true)
    echo("Run: ${replacement.commandLineWith(suggestedArguments)}", err = true)
}
