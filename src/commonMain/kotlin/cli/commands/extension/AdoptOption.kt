package cli.commands.extension

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.UsageError
import com.github.ajalt.clikt.parameters.options.convert
import com.github.ajalt.clikt.parameters.options.help
import com.github.ajalt.clikt.parameters.options.multiple
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.options.unique
import domain.policy.normalizePathLexically

private const val ADOPT_OPTION = "--adopt"

fun CliktCommand.adoptOption() =
    option(ADOPT_OPTION, metavar = "<path>")
        .help("Back up this file and let Loadout manage it. Repeat for each file")
        .convert { path -> normalizePathLexically(path) }
        .multiple()
        .unique()

fun CliktCommand.requireNoAdoptions(
    adoptedPaths: Set<String>,
    conflictingOption: String,
) {
    if (adoptedPaths.isNotEmpty()) {
        throw UsageError("$ADOPT_OPTION cannot be used with $conflictingOption").also { error ->
            error.context = currentContext
        }
    }
}

internal fun SuggestedCommand.adopting(paths: Collection<String>): SuggestedCommand =
    copy(arguments = arguments + paths.map { path -> SuggestedArgument.Option(ADOPT_OPTION, path) })
